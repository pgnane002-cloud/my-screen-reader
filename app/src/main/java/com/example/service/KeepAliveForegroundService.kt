package com.example.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.core.SafeErrorHandler

/**
 * Low-importance START_STICKY foreground service that anchors the MyScreenReader process
 * so clearing recent apps / pressing "Close all" does not kill the AccessibilityService.
 */
class KeepAliveForegroundService : Service() {

    companion object {
        private const val TAG = "KeepAliveFGS"
        const val CHANNEL_ID = "myscreenreader_keep_alive"
        const val NOTIFICATION_ID = 4101
        const val ACTION_START = "com.example.action.KEEP_ALIVE_START"
        const val ACTION_STOP = "com.example.action.KEEP_ALIVE_STOP"
        const val ACTION_TURN_OFF_DIRECT_MODE = "com.example.action.TURN_OFF_DIRECT_MODE"
        const val ACTION_RESTART_BROADCAST = "com.example.action.RESTART_KEEP_ALIVE"
        private const val RESTART_REQUEST_CODE = 4102
        private const val DIRECT_OFF_REQUEST_CODE = 4103

        fun refreshNotification(context: Context) {
            val appCtx = context.applicationContext
            if (!isAccessibilityServiceEnabled(appCtx) && !ScreenReaderAccessibilityService.isRunning.value) return
            val intent = Intent(appCtx, KeepAliveForegroundService::class.java).apply {
                action = ACTION_START
            }
            runCatching { appCtx.startService(intent) }
        }

        @Volatile
        private var explicitStopRequested = false

        fun start(context: Context) {
            explicitStopRequested = false
            val appCtx = context.applicationContext
            val intent = Intent(appCtx, KeepAliveForegroundService::class.java).apply {
                action = ACTION_START
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "startForegroundService failed, trying startService fallback", t)
                runCatching { appCtx.startService(intent) }
                    .onFailure { err ->
                        Log.w(TAG, "Fallback startService also blocked by system", err)
                    }
            }
        }

        fun stop(context: Context) {
            explicitStopRequested = true
            val appCtx = context.applicationContext
            cancelScheduledRestart(appCtx)
            runCatching {
                appCtx.stopService(Intent(appCtx, KeepAliveForegroundService::class.java))
            }
        }

        fun scheduleRestart(context: Context, delayMs: Long = 1_500L) {
            if (explicitStopRequested) return
            val appCtx = context.applicationContext
            if (!isAccessibilityServiceEnabled(appCtx) && !ScreenReaderAccessibilityService.isRunning.value) {
                return
            }
            runCatching {
                val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val restartIntent = Intent(appCtx, ServiceRestartReceiver::class.java).apply {
                    action = ACTION_RESTART_BROADCAST
                    setPackage(appCtx.packageName)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
                val pi = PendingIntent.getBroadcast(appCtx, RESTART_REQUEST_CODE, restartIntent, flags)
                val triggerAt = SystemClock.elapsedRealtime() + delayMs.coerceAtLeast(800L)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                } else {
                    alarmManager.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
                }
            }.onFailure { err ->
                Log.w(TAG, "Could not schedule restart alarm", err)
            }
        }

        fun cancelScheduledRestart(context: Context) {
            val appCtx = context.applicationContext
            runCatching {
                val alarmManager = appCtx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
                val restartIntent = Intent(appCtx, ServiceRestartReceiver::class.java).apply {
                    action = ACTION_RESTART_BROADCAST
                    setPackage(appCtx.packageName)
                }
                val flags = PendingIntent.FLAG_NO_CREATE or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
                val existing = PendingIntent.getBroadcast(appCtx, RESTART_REQUEST_CODE, restartIntent, flags)
                if (existing != null) {
                    alarmManager.cancel(existing)
                    existing.cancel()
                }
            }
        }

        fun isAccessibilityServiceEnabled(context: Context): Boolean {
            return runCatching {
                val expected = ComponentName(context, ScreenReaderAccessibilityService::class.java).flattenToString()
                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return@runCatching false
                val splitter = TextUtils.SimpleStringSplitter(':')
                splitter.setString(enabled)
                while (splitter.hasNext()) {
                    val item = splitter.next()
                    if (item.equals(expected, ignoreCase = true) ||
                        ComponentName.unflattenFromString(item)?.className == ScreenReaderAccessibilityService::class.java.name
                    ) {
                        return@runCatching true
                    }
                }
                false
            }.getOrDefault(false)
        }
    }

    override fun onCreate() {
        super.onCreate()
        SafeErrorHandler.install(this)
        try {
            ensureNotificationChannel()
            promoteToForeground()
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(
                this,
                "background service",
                t,
                "MyScreenReader background helper had an error, retrying.",
                speak = true
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (intent?.action == ACTION_STOP) {
                explicitStopRequested = true
                cancelScheduledRestart(this)
                stopForegroundSafe()
                stopSelf()
                return START_NOT_STICKY
            }
            if (intent?.action == ACTION_TURN_OFF_DIRECT_MODE) {
                ScreenReaderAccessibilityService.activeService.value?.setDirectModeEnabled(false, speakFeedback = true)
            }
            explicitStopRequested = false
            ensureNotificationChannel()
            promoteToForeground()
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(
                this,
                "background service",
                t,
                "MyScreenReader background helper had an error, still running.",
                speak = false
            )
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        try {
            if (!explicitStopRequested && (isAccessibilityServiceEnabled(this) || ScreenReaderAccessibilityService.isRunning.value)) {
                scheduleRestart(this, delayMs = 1_000L)
                promoteToForeground()
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "task cleanup", t, speak = false)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ FGS timeout safety: stop gracefully and reschedule if service is still enabled
        runCatching {
            stopForegroundSafe()
            stopSelf(startId)
            scheduleRestart(this, delayMs = 2_000L)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            if (!explicitStopRequested && isAccessibilityServiceEnabled(this)) {
                scheduleRestart(this, delayMs = 1_500L)
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "background service stop", t, speak = false)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun promoteToForeground() {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "startForeground threw ${t.javaClass.simpleName}", t)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                runCatching { startForeground(NOTIFICATION_ID, notification) }
            }
        }
    }

    private fun stopForegroundSafe() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.keep_alive_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.keep_alive_channel_desc)
            setShowBadge(false)
            enableVibration(false)
            enableLights(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pendingIntent = PendingIntent.getActivity(this, 0, openIntent, piFlags)

        val directOn = ScreenReaderAccessibilityService.directModeEnabled.value
        val title = if (directOn) {
            "Direct Touch Mode is ON"
        } else {
            getString(R.string.keep_alive_notification_title)
        }
        val text = if (directOn) {
            "Real finger swipes active. Tap Turn Off below or hold 4s to exit."
        } else {
            getString(R.string.keep_alive_notification_text)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(pendingIntent)

        if (directOn) {
            val turnOffIntent = Intent(this, KeepAliveForegroundService::class.java).apply {
                action = ACTION_TURN_OFF_DIRECT_MODE
            }
            val turnOffPi = PendingIntent.getService(this, DIRECT_OFF_REQUEST_CODE, turnOffIntent, piFlags)
            builder.addAction(0, "Turn Off Direct Mode", turnOffPi)
        }

        return builder.build()
    }
}
