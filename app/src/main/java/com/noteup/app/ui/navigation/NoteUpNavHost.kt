package com.noteup.app.ui.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.noteup.app.AppContainer
import com.noteup.app.data.prefs.ThemeMode
import com.noteup.app.ui.editor.NoteEditorScreen
import com.noteup.app.ui.editor.NoteEditorViewModel
import com.noteup.app.ui.home.HomeScreen
import com.noteup.app.ui.home.HomeViewModel
import kotlinx.serialization.Serializable

@Serializable
private data object HomeRoute

@Serializable
private data class EditorRoute(val noteId: String)

@Composable
fun NoteUpNavHost(
    container: AppContainer,
    themeMode: ThemeMode,
) {
    val navController = rememberNavController()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
    ) {
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            enterTransition = { fadeIn(animationSpec = tween(160)) },
            exitTransition = { fadeOut(animationSpec = tween(160)) },
            popEnterTransition = { fadeIn(animationSpec = tween(160)) },
            popExitTransition = { fadeOut(animationSpec = tween(160)) },
        ) {
            composable<HomeRoute> {
                val homeViewModel: HomeViewModel = viewModel(
                    factory = HomeViewModel.factory(
                        repository = container.repository,
                        preferences = container.preferences,
                        imageStorage = container.imageStorage,
                        backupManager = container.backupManager,
                    ),
                )
                HomeScreen(
                    viewModel = homeViewModel,
                    onOpenNote = { noteId ->
                        val currentEntry = navController.currentBackStackEntry
                        val alreadyOnNote = currentEntry?.destination?.hasRoute<EditorRoute>() == true &&
                            runCatching { currentEntry.toRoute<EditorRoute>().noteId == noteId }.getOrDefault(false)
                        if (!alreadyOnNote) {
                            navController.navigate(EditorRoute(noteId)) {
                                launchSingleTop = true
                            }
                        }
                    },
                )
            }

            composable<EditorRoute> { backStackEntry ->
                val noteId = backStackEntry.toRoute<EditorRoute>().noteId
                val editorViewModel: NoteEditorViewModel = viewModel(
                    key = "editor_$noteId",
                    factory = NoteEditorViewModel.factory(
                        noteId = noteId,
                        repository = container.repository,
                        imageStorage = container.imageStorage,
                    ),
                )
                NoteEditorScreen(
                    viewModel = editorViewModel,
                    themeMode = themeMode,
                    onNavigateBack = { navController.popBackStack() },
                    webViewPool = container.webViewPool,
                )
            }
        }
    }
}
