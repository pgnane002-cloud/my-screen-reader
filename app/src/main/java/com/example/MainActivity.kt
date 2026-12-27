package com.example

import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MainViewModel
import com.example.ui.navigation.AppNavigation
import com.example.ui.theme.MyScreenReaderTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val settings by viewModel.speechSettings.collectAsStateWithLifecycle()
            val windowBrightness by viewModel.windowBrightness.collectAsStateWithLifecycle()

            LaunchedEffect(windowBrightness) {
                val attrs = window.attributes
                attrs.screenBrightness = windowBrightness
                window.attributes = attrs
            }

            MyScreenReaderTheme(
                forceHighContrastDark = settings.forceHighContrastDark
            ) {
                AppNavigation(viewModel = viewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as? MyScreenReaderApp
        runCatching {
            if (com.example.service.KeepAliveForegroundService.isAccessibilityServiceEnabled(this) ||
                viewModel.isServiceRunning.value
            ) {
                com.example.service.KeepAliveForegroundService.start(this)
            }
        }
        runCatching {
            if (viewModel.speechSettings.value.motionGesturesEnabled) {
                app?.container?.sensorGestureDetector?.start()
            }
        }
    }

    override fun onPause() {
        super.onPause()
        val app = application as? MyScreenReaderApp
        // Keep sensor running only while AccessibilityService is active when app is backgrounded
        runCatching {
            if (!viewModel.isServiceRunning.value) {
                app?.container?.sensorGestureDetector?.stop()
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val app = application as? MyScreenReaderApp
        val handler = app?.container?.poojaVolumeKeyHandler
        if (handler != null && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            handler()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
