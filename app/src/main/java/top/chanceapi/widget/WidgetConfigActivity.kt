package top.chanceapi.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.AdapterView
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** One configuration screen serves the launcher setup flow and later edits. */
class WidgetConfigActivity : AppCompatActivity() {
    private lateinit var groupSpinner: Spinner
    private lateinit var styleSpinner: Spinner
    private lateinit var message: TextView
    private lateinit var progress: ProgressBar
    private lateinit var save: Button
    private lateinit var reload: Button
    private lateinit var connection: Button
    private var entries: List<WidgetGroup> = emptyList()
    private var loadedConfig: String? = null
    private var generation = 0
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_CANCELED, resultIntent())
        if (!WidgetGroups.owns(this, widgetId)) { finish(); return }
        setContentView(R.layout.activity_widget_config)
        groupSpinner = findViewById(R.id.config_group)
        styleSpinner = findViewById(R.id.config_style)
        message = findViewById(R.id.config_message)
        progress = findViewById(R.id.config_progress)
        save = findViewById(R.id.config_save)
        reload = findViewById(R.id.config_reload)
        connection = findViewById(R.id.config_connection)
        groupSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = updateSaveEnabled()
            override fun onNothingSelected(parent: AdapterView<*>?) = updateSaveEnabled()
        }
        styleSpinner.adapter = ArrayAdapter.createFromResource(this, R.array.widget_styles,
            android.R.layout.simple_spinner_item).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        val binding = WidgetGroups.binding(this, widgetId)
        val style = savedInstanceState?.getInt("style") ?: when (binding?.style ?: Prefs.getStyle(this)) {
            Prefs.STYLE_LIGHT -> 1
            Prefs.STYLE_DARK -> 2
            else -> 0
        }
        styleSpinner.setSelection(style)
        save.setOnClickListener { saveSelection() }
        reload.setOnClickListener { load() }
        connection.setOnClickListener { startActivity(Intent(this, MainActivity::class.java)) }
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing && loadedConfig != Prefs.configKey(this)) load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (::styleSpinner.isInitialized) outState.putInt("style", styleSpinner.selectedItemPosition)
        super.onSaveInstanceState(outState)
    }

    private fun load() {
        val run = ++generation
        val previouslySelected = entries.getOrNull(groupSpinner.selectedItemPosition - 1)?.id
            ?: WidgetGroups.binding(this, widgetId)?.id
        val url = Prefs.getUrl(this)
        val token = Prefs.getToken(this)
        val config = Prefs.configKey(url, token)
        loadedConfig = config
        entries = emptyList()
        groupSpinner.adapter = spinnerAdapter(listOf("请选择分组"))
        groupSpinner.isEnabled = false
        save.isEnabled = false
        if (url.isBlank() || token.isBlank()) {
            progress.visibility = View.GONE
            reload.isEnabled = false
            message.text = "请先在连接设置中填写接口地址和 Token。"
            return
        }
        progress.visibility = View.VISIBLE
        message.text = "正在读取可用分组…"
        reload.isEnabled = false
        Thread {
            val result = runCatching { Api.fetchGroups(url, token) }
                .getOrElse { GroupsResult.Failure(FetchResult.NetworkError) }
            runOnUiThread {
                if (isFinishing || isDestroyed || run != generation) return@runOnUiThread
                if (config != Prefs.configKey(this)) { load(); return@runOnUiThread }
                progress.visibility = View.GONE
                reload.isEnabled = true
                when (result) {
                    is GroupsResult.Success -> {
                        entries = result.groups
                        groupSpinner.adapter = spinnerAdapter(listOf("请选择分组") + entries.map {
                            "${it.name} · ${it.accountCount} 个账号"
                        })
                        val index = entries.indexOfFirst { it.id == previouslySelected }
                        groupSpinner.setSelection(index + 1)
                        groupSpinner.isEnabled = entries.isNotEmpty()
                        updateSaveEnabled()
                        message.text = when {
                            entries.isEmpty() -> "当前连接没有可用分组。"
                            previouslySelected != null && index == -1 -> "原分组不可用，请重新选择。"
                            else -> "请选择此组件要显示的分组。"
                        }
                    }
                    is GroupsResult.Failure -> {
                        message.text = if (result.error is FetchResult.HttpError && result.error.code == 404) {
                            "此接口尚未提供分组。请确认服务端已更新。"
                        } else RefreshManager.errorMessage(this, result.error)
                    }
                }
            }
        }.start()
    }

    private fun updateSaveEnabled() {
        save.isEnabled = groupSpinner.isEnabled && entries.getOrNull(groupSpinner.selectedItemPosition - 1) != null
    }

    private fun spinnerAdapter(items: List<String>) = ArrayAdapter(this,
        android.R.layout.simple_spinner_item, items).apply {
        setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
    }

    private fun saveSelection() {
        if (!WidgetGroups.owns(this, widgetId)) { finish(); return }
        if (loadedConfig != Prefs.configKey(this)) { load(); return }
        val selected = entries.getOrNull(groupSpinner.selectedItemPosition - 1)
        if (selected == null) { message.text = "请先选择一个分组。"; return }
        val style = when (styleSpinner.selectedItemPosition) {
            1 -> Prefs.STYLE_LIGHT
            2 -> Prefs.STYLE_DARK
            else -> Prefs.STYLE_SYSTEM
        }
        WidgetGroups.bind(this, widgetId, selected, style)
        UsageWidgetProvider.render(this, widgetId)
        sendBroadcast(Intent(this, UsageWidgetProvider::class.java).setAction(UsageWidgetProvider.ACTION_REFRESH)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        setResult(RESULT_OK, resultIntent())
        finish()
    }

    private fun resultIntent() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
}
