package com.phigros.next

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.phigros.next.ui.PhigrosApp
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

class HomeActivity : ComponentActivity() {
    companion object {
        const val EXTRA_FORCE_CONSOLE = "phigros_next_force_console"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Store.EMBEDDED_OFFLINE_MODE
            && !intent.getBooleanExtra(EXTRA_FORCE_CONSOLE, false)
            && getSharedPreferences("phigros_next_ui", MODE_PRIVATE).getBoolean("disclaimer_accepted_v1", false)
            && Store.loadModule(this).autoLaunchGame
        ) {
            OfflineUnityActivity.launch(this)
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            val dark = isSystemInDarkTheme()
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                )
                if (Build.VERSION.SDK_INT >= 29) {
                    window.isNavigationBarContrastEnforced = false
                }
                onDispose {}
            }
            val controller = remember { ThemeController(ColorSchemeMode.System) }
            MiuixTheme(controller = controller) {
                PhigrosApp()
            }
        }
    }
}
