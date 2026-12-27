package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.core.SafeErrorHandler

/**
 * Restarts the keep-alive foreground service after task removal, system kill,
 * device reboot, or app update if MyScreenReader AccessibilityService is enabled.
 */
class ServiceRestartReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context?.applicationContext ?: return
        val action = intent?.action.orEmpty()
        val allowed = action == KeepAliveForegroundService.ACTION_RESTART_BROADCAST ||
            action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        if (!allowed) return

        try {
            if (KeepAliveForegroundService.isAccessibilityServiceEnabled(ctx) ||
                ScreenReaderAccessibilityService.isRunning.value
            ) {
                KeepAliveForegroundService.start(ctx)
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(
                ctx,
                "auto restart",
                t,
                "MyScreenReader could not restart automatically. Please open the app.",
                speak = false
            )
        }
    }
}
