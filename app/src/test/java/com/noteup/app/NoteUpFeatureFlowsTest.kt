package com.noteup.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.noteup.app.data.db.NoteUpDatabase
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.prefs.UserPreferences
import com.noteup.app.data.repository.NoteUpRepository
import com.noteup.app.editor.SelectionState
import com.noteup.app.ui.editor.NoteFormattingBottomBar
import com.noteup.app.ui.home.HomeScreen
import com.noteup.app.ui.home.HomeViewModel
import com.noteup.app.ui.theme.NoteUpTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi", application = android.app.Application::class)
class NoteUpFeatureFlowsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: NoteUpDatabase
    private lateinit var repo: NoteUpRepository
    private lateinit var imageStorage: ImageStorageManager
    private lateinit var prefs: UserPreferences
    private lateinit var viewModelStore: ViewModelStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NoteUpDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        imageStorage = ImageStorageManager(context)
        repo = NoteUpRepository(db, imageStorage)
        prefs = UserPreferences(context)
        viewModelStore = ViewModelStore()
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        Thread.sleep(50)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        db.close()
    }

    @Test
    fun formattingBarTogglesAndDispatchesAllCommands() {
        val dispatched = mutableListOf<Pair<String, Any?>>()
        var imagePickerClicks = 0

        composeRule.setContent {
            var expanded by remember { mutableStateOf(false) }
            NoteUpTheme {
                NoteFormattingBottomBar(
                    selection = SelectionState(canUndo = true, canRedo = true),
                    isFormattingExpanded = expanded,
                    onToggleFormatting = { expanded = !expanded },
                    onInsertImageClick = { imagePickerClicks++ },
                    onCommand = { cmd, arg -> dispatched.add(cmd to arg) },
                )
            }
        }

        // Insert image button & Undo/Redo always reachable
        composeRule.onNodeWithContentDescription("Insert image").performClick()
        assertEquals(1, imagePickerClicks)

        composeRule.onNodeWithContentDescription("Undo").performClick()
        composeRule.onNodeWithContentDescription("Redo").performClick()

        // Expand Aa formatting bar and scroll/trigger H1, Bold, Italic, Underline, Strike, Lists, Alignment, Font Size
        composeRule.onNodeWithText("Aa").performClick()
        composeRule.onNodeWithText("H1").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Bold").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Italic").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Underline").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Strikethrough").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Bullet list").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Numbered list").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Align center").performScrollTo().performClick()

        // Open Font Size strip and pick 24px
        composeRule.onNodeWithText("16px").performScrollTo().performClick()
        composeRule.onNodeWithText("24").performScrollTo().assertIsDisplayed().performClick()

        val expected = listOf(
            "undo", "redo", "heading", "bold", "italic",
            "underline", "strike", "bulletList", "orderedList", "textAlign", "fontSize",
        )
        val commands = dispatched.map { it.first }
        assertEquals(expected, commands)
        assertEquals(24, dispatched.last { it.first == "fontSize" }.second)
    }

    @Test
    fun homeScreenListsNotesSearchesByTextAndTagAndCreatesNewNote() {
        runBlocking {
            val n1 = repo.createNote(title = "Tokyo Itinerary")
            repo.saveNoteContent(n1.id, "Tokyo Itinerary", "{}", "Visit Shibuya and ramen shops", emptyList())
            val tag = repo.createOrGetTag("japan")
            repo.addTagToNote(n1.id, tag.id)

            val n2 = repo.createNote(title = "Grocery List")
            repo.saveNoteContent(n2.id, "Grocery List", "{}", "Milk, eggs, coffee", emptyList())
        }

        val vm = ViewModelProvider(
            viewModelStore,
            HomeViewModel.factory(repo, prefs, imageStorage),
        )[HomeViewModel::class.java]
        var openedNoteId: String? = null

        composeRule.setContent {
            NoteUpTheme {
                HomeScreen(
                    viewModel = vm,
                    onOpenNote = { openedNoteId = it },
                )
            }
        }

        // Wait for notes to emit
        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            runCatching {
                composeRule.onNodeWithText("Tokyo Itinerary").assertIsDisplayed()
                composeRule.onNodeWithText("Grocery List").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // Toggle List -> Grid view
        composeRule.onNodeWithContentDescription("Toggle list or grid view").performClick()
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        composeRule.onNodeWithText("Tokyo Itinerary").assertIsDisplayed()

        // Search by #tag filters down to Tokyo Itinerary and hides Grocery List
        composeRule.onNodeWithContentDescription("Search notes").performClick()
        composeRule.onNodeWithText("Search notes, text, or tags…").performTextInput("#japan")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS)
            runCatching {
                composeRule.onNodeWithText("Tokyo Itinerary").assertIsDisplayed()
                composeRule.onNodeWithText("Grocery List").assertDoesNotExist()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithContentDescription("Close search").performClick()

        // Tap New note FAB creates a note and invokes onOpenNote
        composeRule.onNodeWithContentDescription("New note").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            openedNoteId != null
        }
        assertNotNull(openedNoteId)
    }

    @Test
    fun homeScreenSearchQuickFiltersUndoTrashAndCounts() {
        runBlocking {
            val favNote = repo.createNote(title = "Pinned Favorite")
            repo.saveNoteContent(favNote.id, "Pinned Favorite", "{}", "Important travel plan", emptyList())
            repo.toggleFavorite(favNote.id)

            val regularNote = repo.createNote(title = "Scratchpad")
            repo.saveNoteContent(regularNote.id, "Scratchpad", "{}", "Temporary draft", emptyList())
        }

        val vm = ViewModelProvider(
            viewModelStore,
            HomeViewModel.factory(repo, prefs, imageStorage),
        )[HomeViewModel::class.java]

        composeRule.setContent {
            NoteUpTheme {
                HomeScreen(
                    viewModel = vm,
                    onOpenNote = {},
                )
            }
        }

        // Wait for both notes and drawer counts to emit
        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.activeNoteCount.value == 2 && vm.favoriteNoteCount.value == 1
        }
        assertEquals(2, vm.activeNoteCount.value)
        assertEquals(1, vm.favoriteNoteCount.value)

        // Open search and filter by Favorites quick-filter chip
        composeRule.onNodeWithContentDescription("Search notes").performClick()
        composeRule.onNode(
            androidx.compose.ui.test.hasTestTag("search_chip_favorites"),
        ).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            runCatching {
                composeRule.onNodeWithText("Pinned Favorite").assertIsDisplayed()
                composeRule.onNodeWithText("Scratchpad").assertDoesNotExist()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithContentDescription("Close search").performClick()

        // Move the first visible note to Trash via overflow menu and verify Undo snackbar restores it
        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            runCatching {
                composeRule.onNodeWithText("Scratchpad").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onAllNodes(
            androidx.compose.ui.test.hasContentDescription("Note actions"),
        )[0].performClick()
        composeRule.onNodeWithText("Move to Trash").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            runCatching {
                composeRule.onNodeWithText("Note moved to Trash").assertIsDisplayed()
                composeRule.onNodeWithText("Undo").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithText("Undo").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            vm.activeNoteCount.value == 2 && vm.trashedNoteCount.value == 0
        }
        assertEquals(2, vm.activeNoteCount.value)
        assertEquals(0, vm.trashedNoteCount.value)
    }
}
