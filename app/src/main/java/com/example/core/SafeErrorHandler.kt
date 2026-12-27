package com.example.core

import android.content.Context
import android.util.Log
import com.example.MyScreenReaderApp
import com.example.service.KeepAliveForegroundService
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * Central crash guard and error speaker so unexpected errors never silently kill
 * MyScreenReader or leave the user without spoken feedback.
 */
object SafeErrorHandler {

    private const val TAG = "MyScreenReaderSafety"
    private const val MIN_SPEAK_INTERVAL_MS = 6_000L

    @Volatile
    private var installed = false

    @Volatile
    private var lastSpokenErrorAtMs = 0L

    @Volatile
    private var appContextRef: Context? = null

    fun install(context: Context) {
        appContextRef = context.applicationContext
        if (installed) return
        installed = true

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            handleUncaughtException(thread, throwable, previousHandler)
        }
    }

    fun coroutineHandler(source: String): CoroutineExceptionHandler {
        return CoroutineExceptionHandler { _, throwable ->
            reportError(appContextRef, source, throwable)
        }
    }

    fun reportError(
        context: Context?,
        source: String,
        error: Throwable,
        spokenMessage: String = "Sorry, a small error happened in $source, but MyScreenReader is still running.",
        speak: Boolean = true
    ) {
        runCatching {
            Log.e(TAG, "Caught error in $source: ${error.javaClass.simpleName}: ${error.message}", error)
        }
        if (!speak) return
        val now = System.currentTimeMillis()
        if (now - lastSpokenErrorAtMs < MIN_SPEAK_INTERVAL_MS) return
        lastSpokenErrorAtMs = now
        val ctx = context ?: appContextRef ?: return
        speakSafely(ctx, spokenMessage)
    }

    fun speakSafely(context: Context?, message: String) {
        val ctx = context ?: appContextRef ?: return
        if (message.isBlank()) return
        runCatching {
            val app = ctx.applicationContext as? MyScreenReaderApp
            app?.container?.ttsManager?.speak(
                text = message,
                flushQueue = false,
                recordAsLast = false
            )
        }
    }

    private fun handleUncaughtException(
        thread: Thread,
        throwable: Throwable,
        previousHandler: Thread.UncaughtExceptionHandler?
    ) {
        val ctx = appContextRef
        runCatching {
            Log.e(TAG, "Uncaught exception on thread ${thread.name}", throwable)
        }
        if (ctx != null) {
            runCatching {
                if (KeepAliveForegroundService.isAccessibilityServiceEnabled(ctx)) {
                    KeepAliveForegroundService.scheduleRestart(ctx, delayMs = 1_000L)
                }
            }
            speakSafely(ctx, "MyScreenReader had an error and is recovering.")
        }

        // Background threads can be safely absorbed so the AccessibilityService keeps running.
        val isMainThread = thread.name.equals("main", ignoreCase = true)
        if (!isMainThread) {
            return
        }

        // For main-thread crashes, wait briefly for AlarmManager/TTS handoff, then let Android restart cleanly.
        runCatching { Thread.sleep(250L) }
        previousHandler?.uncaughtException(thread, throwable)
    }
}
