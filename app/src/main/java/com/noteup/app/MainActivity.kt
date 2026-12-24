package com.noteup.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.noteup.app.data.prefs.ThemeMode
import com.noteup.app.ui.navigation.NoteUpNavHost
import com.noteup.app.ui.theme.NoteUpTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as NoteUpApp).container

        setContent {
            val themeMode by container.preferences.themeMode.collectAsState(initial = ThemeMode.SYSTEM)
            NoteUpTheme(themeMode = themeMode) {
                NoteUpNavHost(
                    container = container,
                    themeMode = themeMode,
                )
            }
        }
    }
}
