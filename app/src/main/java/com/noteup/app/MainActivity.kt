package com.noteup.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noteup.app.data.prefs.ThemeMode
import com.noteup.app.ui.navigation.NoteUpNavHost
import com.noteup.app.ui.theme.NoteUpTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as NoteUpApp).container
        var isThemeLoaded = false
        splashScreen.setKeepOnScreenCondition { !isThemeLoaded }

        setContent {
            val loadedThemeMode by container.preferences.themeMode
                .collectAsStateWithLifecycle(initialValue = null)
            val themeMode = loadedThemeMode ?: ThemeMode.SYSTEM
            SideEffect {
                if (loadedThemeMode != null) {
                    isThemeLoaded = true
                }
            }
            NoteUpTheme(themeMode = themeMode) {
                NoteUpNavHost(
                    container = container,
                    themeMode = themeMode,
                )
            }
        }
    }
}
