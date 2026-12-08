package com.futureink.teslashortcuts.run

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.futureink.teslashortcuts.App
import com.futureink.teslashortcuts.R
import com.futureink.teslashortcuts.app
import com.futureink.teslashortcuts.ui.MainActivity
import com.futureink.teslashortcuts.widget.ShortcutWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/**
 * Foreground service that runs shortcuts. Started by widgets, launcher shortcuts and the app.
 * Runs are queued so two taps never talk to the car at the same time.
 */
class RunService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queueLock = Mutex()
    private val pending = AtomicInteger(0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(EXTRA_SHORTCUT_ID)
        startInForeground(progressNotification("Starting…", "Tesla Shortcuts"))
        if (id == null) {
            if (pending.get() == 0) stopSelf(startId)
            return START_NOT_STICKY
        }
        pending.incrementAndGet()
        scope.launch {
            queueLock.withLock { runOne(id) }
            if (pending.decrementAndGet() == 0) {
                ServiceCompat.stopForeground(this@RunService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runOne(id: String) {
        val shortcut = app.shortcuts.get(id)
        val nm = getSystemService(NotificationManager::class.java)
        if (shortcut == null) {
            nm.notify(RESULT_NOTIFICATION_BASE, resultNotification("Shortcut not found", "It may have been deleted.", false))
            return
        }
        val title = "${shortcut.emoji} ${shortcut.name}"
        _running.value = id
        ShortcutWidget.refreshAll(this)
        val result = ShortcutRunner(app.settings, app.tesla).run(shortcut) { step ->
            nm.notify(PROGRESS_NOTIFICATION_ID, progressNotification(step, title))
        }
        _running.value = null
        ShortcutWidget.refreshAll(this)
        val notification = when (result) {
            RunResult.Success -> resultNotification(title, "Done ✓", true)
            is RunResult.PartialFailure -> resultNotification(
                title, result.failed.joinToString("\n") { (step, why) -> "✗ $step: $why" }, false
            )
            is RunResult.Failure -> resultNotification(title, "✗ ${result.message}", false)
        }
        nm.notify(RESULT_NOTIFICATION_BASE + (id.hashCode() and 0xFFFF), notification)
    }

    private fun startInForeground(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, PROGRESS_NOTIFICATION_ID, notification, type)
    }

    private fun openAppIntent() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
    )

    private fun progressNotification(text: String, title: String) =
        NotificationCompat.Builder(this, App.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setContentIntent(openAppIntent())
            .build()

    private fun resultNotification(title: String, text: String, success: Boolean) =
        NotificationCompat.Builder(this, App.CHANNEL_RESULT)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setTimeoutAfter(if (success) 15_000 else 0)
            .setContentIntent(openAppIntent())
            .build()

    override fun onDestroy() {
        scope.cancel()
        _running.value = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SHORTCUT_ID = "shortcut_id"
        private const val PROGRESS_NOTIFICATION_ID = 1
        private const val RESULT_NOTIFICATION_BASE = 1000

        private val _running = MutableStateFlow<String?>(null)
        /** Id of the shortcut currently running, for UI feedback. */
        val running: StateFlow<String?> = _running

        fun intent(context: Context, shortcutId: String) =
            Intent(context, RunService::class.java).putExtra(EXTRA_SHORTCUT_ID, shortcutId)

        fun start(context: Context, shortcutId: String) {
            context.startForegroundService(intent(context, shortcutId))
        }
    }
}
