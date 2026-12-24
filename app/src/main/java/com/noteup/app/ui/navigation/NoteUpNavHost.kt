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
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.noteup.app.AppContainer
import com.noteup.app.data.prefs.ThemeMode
import com.noteup.app.ui.editor.NoteEditorScreen
import com.noteup.app.ui.editor.NoteEditorViewModel
import com.noteup.app.ui.home.HomeScreen
import com.noteup.app.ui.home.HomeViewModel

private object Routes {
    const val HOME = "home"
    const val EDITOR = "editor/{noteId}"
    fun editor(noteId: String) = "editor/$noteId"
}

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
            startDestination = Routes.HOME,
            enterTransition = { fadeIn(animationSpec = tween(160)) },
            exitTransition = { fadeOut(animationSpec = tween(160)) },
            popEnterTransition = { fadeIn(animationSpec = tween(160)) },
            popExitTransition = { fadeOut(animationSpec = tween(160)) },
        ) {
            composable(Routes.HOME) {
                val homeViewModel: HomeViewModel = viewModel(
                    factory = HomeViewModel.factory(
                        repository = container.repository,
                        preferences = container.preferences,
                        imageStorage = container.imageStorage,
                    ),
                )
                HomeScreen(
                    viewModel = homeViewModel,
                    onOpenNote = { noteId -> navController.navigate(Routes.editor(noteId)) },
                )
            }

            composable(
                route = Routes.EDITOR,
                arguments = listOf(navArgument("noteId") { type = NavType.StringType }),
            ) { backStackEntry ->
                val noteId = backStackEntry.arguments?.getString("noteId") ?: return@composable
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
                )
            }
        }
    }
}
