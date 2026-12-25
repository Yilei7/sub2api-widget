package top.chanceapi.widget

import android.app.job.JobParameters
import android.app.job.JobService

/**
 * 由 JobScheduler 调度的后台刷新任务。
 * 即使 App 进程在请求途中被系统回收，JobScheduler 也会重新拉起进程执行任务，
 * 完成后清理刷新标记并重绘组件，避免小组件卡在“刷新中”。
 */
class RefreshJobService : JobService() {

    @Volatile
    private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = applicationContext
        val marker = Prefs.getRefreshStartedAt(app)
        if (marker <= 0L || System.currentTimeMillis() - marker >= RefreshManager.REFRESH_TIMEOUT_MS) {
            RefreshManager.expireIfStale(app)
            return false
        }
        val t = Thread {
            try {
                RefreshManager.executeFetch(app, marker)
            } catch (_: Throwable) {
            } finally {
                runCatching { jobFinished(params, false) }
            }
        }
        worker = t
        t.start()
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.interrupt()
        return false
    }
}
