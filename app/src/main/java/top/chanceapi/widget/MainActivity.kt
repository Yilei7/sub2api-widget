package top.chanceapi.widget

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import android.widget.Spinner
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var etUrl: EditText
    private lateinit var etToken: EditText
    private lateinit var tvPreview: TextView
    private lateinit var tvStatusLine: TextView
    private var tokenVisible = false
    private val refreshListener: () -> Unit = { updateUi() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etUrl = findViewById(R.id.et_url)
        etToken = findViewById(R.id.et_token)
        tvPreview = findViewById(R.id.tv_preview)
        tvStatusLine = findViewById(R.id.tv_status_line)
        val btnSave = findViewById<Button>(R.id.btn_save)
        val btnToggle = findViewById<TextView>(R.id.btn_toggle_token)
        val spStyle = findViewById<Spinner>(R.id.sp_style)
        spStyle.setSelection(when (Prefs.getStyle(this)) {
            Prefs.STYLE_LIGHT -> 1
            Prefs.STYLE_DARK -> 2
            else -> 0
        })
        val spDensity = findViewById<Spinner>(R.id.sp_density)
        spDensity.setSelection(if (Prefs.getDensity(this) == Prefs.DENSITY_COMPACT) 1 else 0)

        etUrl.setText(Prefs.getUrl(this))
        etToken.setText(Prefs.getToken(this))

        btnToggle.setOnClickListener {
            tokenVisible = !tokenVisible
            etToken.inputType = if (tokenVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            etToken.setSelection(etToken.text.length)
            btnToggle.text = getString(if (tokenVisible) R.string.hide_token else R.string.show_token)
        }

        btnSave.setOnClickListener {
            val url = etUrl.text.toString().trim()
            val token = etToken.text.toString().trim()
            etUrl.error = null
            etToken.error = null
            if (url.isBlank()) {
                etUrl.error = getString(R.string.err_url_empty)
                return@setOnClickListener
            }
            if (!url.startsWith("https://", ignoreCase = true)) {
                etUrl.error = getString(R.string.err_url_https)
                return@setOnClickListener
            }
            if (token.isBlank()) {
                etToken.error = getString(R.string.err_token_empty)
                return@setOnClickListener
            }

            Prefs.save(this, url, token)
            Prefs.saveStyle(this, when (spStyle.selectedItemPosition) {
                1 -> Prefs.STYLE_LIGHT
                2 -> Prefs.STYLE_DARK
                else -> Prefs.STYLE_SYSTEM
            })
            Prefs.saveDensity(this, if (spDensity.selectedItemPosition == 1) Prefs.DENSITY_COMPACT else Prefs.DENSITY_STANDARD)
            UsageWidgetProvider.renderAll(this)
            Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
            RefreshManager.refresh(this)
            sendBroadcast(Intent(this, UsageWidgetProvider::class.java).setAction(UsageWidgetProvider.ACTION_REFRESH_ALL))
        }

        val btnUpdate = findViewById<Button>(R.id.btn_check_update)
        val tvUpdate = findViewById<TextView>(R.id.tv_update_status)
        val version = currentVersion()
        tvUpdate.text = getString(R.string.update_current, version)
        btnUpdate.setOnClickListener {
            btnUpdate.isEnabled = false
            tvUpdate.text = getString(R.string.update_checking)
            Thread {
                val latest = UpdateChecker.fetchLatest()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    btnUpdate.isEnabled = true
                    when {
                        latest == null -> tvUpdate.text = getString(R.string.update_failed)
                        UpdateChecker.isNewer(latest.version, version) -> {
                            tvUpdate.text = getString(R.string.update_found, latest.version)
                            try {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(latest.apkUrl ?: latest.url)))
                            } catch (_: Exception) {
                                tvUpdate.text = getString(R.string.update_open_failed, latest.url)
                            }
                        }
                        else -> tvUpdate.text = getString(R.string.update_latest, version)
                    }
                }
            }.start()
        }
    }

    private fun currentVersion(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    override fun onResume() {
        super.onResume()
        RefreshManager.addListener(refreshListener)
        updateUi()
    }

    override fun onPause() {
        RefreshManager.removeListener(refreshListener)
        super.onPause()
    }

    private fun updateUi() {
        val refreshing = RefreshManager.isRefreshing(this)
        val error = RefreshManager.lastError(this)
        val snapshot = Prefs.readSnapshot(this)
        val accounts = Api.cachedAccounts(this)

        tvStatusLine.text = when {
            refreshing -> getString(R.string.preview_refreshing)
            error != null -> getString(R.string.status_line_failed, error)
            snapshot != null -> getString(
                R.string.status_line_ok,
                TimeText.short(snapshot.fetchedAt),
                accounts.size
            )
            else -> getString(R.string.status_line_idle)
        }

        if (accounts.isEmpty()) {
            tvPreview.text = if (snapshot != null) {
                getString(R.string.msg_empty)
            } else {
                getString(R.string.preview_empty)
            }
            return
        }
        tvPreview.text = accounts.joinToString("\n") { a ->
            val h5 = a.h5?.usedPercent?.let { "${it.toInt()}%" } ?: "—"
            val d7 = a.d7?.usedPercent?.let { "${it.toInt()}%" } ?: "—"
            "${a.name}（${a.short}）　5h $h5 / 7d $d7"
        }
    }
}
