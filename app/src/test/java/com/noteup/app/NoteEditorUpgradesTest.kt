package com.noteup.app

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.noteup.app.data.db.NoteUpDatabase
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.repository.NoteUpRepository
import com.noteup.app.editor.DocumentUpdatePayload
import com.noteup.app.editor.SelectionState
import com.noteup.app.ui.editor.NoteEditorViewModel
import com.noteup.app.ui.editor.NoteFormattingBottomBar
import com.noteup.app.ui.theme.NoteUpTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi", application = android.app.Application::class)
class NoteEditorUpgradesTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var db: NoteUpDatabase
    private lateinit var imageStorage: ImageStorageManager
    private lateinit var repo: NoteUpRepository
    private lateinit var viewModelStore: ViewModelStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NoteUpDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        imageStorage = ImageStorageManager(context)
        repo = NoteUpRepository(db, imageStorage)
        viewModelStore = ViewModelStore()
    }

    @After
    fun tearDown() {
        viewModelStore.clear()
        ShadowLooper.idleMainLooper()
        db.close()
    }

    private fun createEditorViewModel(noteId: String): NoteEditorViewModel =
        ViewModelProvider(
            viewModelStore,
            NoteEditorViewModel.factory(noteId, repo, imageStorage),
        )["vm_$noteId", NoteEditorViewModel::class.java]

    @Test
    fun latestContentForAttachReturnsLatestEditedJsonAcrossRotation() {
        val note = runBlocking { repo.createNote(title = "Draft") }
        val vm = createEditorViewModel(note.id)

        waitUntil { vm.initialContentJson.value != null }
        val initialJson = vm.initialContentJson.value
        assertEquals(NoteUpRepository.EMPTY_TIPTAP_DOC, initialJson)
        assertEquals(initialJson, vm.latestContentForAttach())

        val editedJson = """{"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":"Edited before rotation"}]}]}"""
        vm.onDocumentChanged(
            DocumentUpdatePayload(
                contentJson = editedJson,
                plainText = "Edited before rotation",
                imageIds = emptyList(),
            ),
        )
        waitUntil {
            runBlocking { repo.getNoteById(note.id)?.plainText == "Edited before rotation" }
        }

        // latestContentForAttach() must return the fresh edited JSON, while initialContentJson
        // stays unchanged so LaunchedEffect(initialContentJson) does not re-trigger on keystrokes.
        assertEquals(editedJson, vm.latestContentForAttach())
        assertEquals(initialJson, vm.initialContentJson.value)
    }

    @Test
    fun persistOrDiscardOnExitDiscardsBlankNoteAndPersistsNonBlankNote() {
        // 1. Untouched blank note is discarded cleanly on exit
        val blankNote = runBlocking { repo.createNote() }
        val blankVm = createEditorViewModel(blankNote.id)
        waitUntil { blankVm.initialContentJson.value != null }

        var blankExitFinished = false
        blankVm.persistOrDiscardOnExit(
            flushedPayload = DocumentUpdatePayload(
                contentJson = NoteUpRepository.EMPTY_TIPTAP_DOC,
                plainText = "   ",
                imageIds = emptyList(),
            ),
            onFinished = { blankExitFinished = true },
        )
        waitUntil { blankExitFinished }
        val deletedNote = runBlocking { repo.getNoteById(blankNote.id) }
        assertNull(deletedNote)

        // 2. Non-blank note is persisted cleanly on exit
        val populatedNote = runBlocking { repo.createNote() }
        val populatedVm = createEditorViewModel(populatedNote.id)
        waitUntil { populatedVm.initialContentJson.value != null }

        populatedVm.onTitleChanged("Meeting Notes")
        val savedJson = """{"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":"Action items"}]}]}"""
        var populatedExitFinished = false
        populatedVm.persistOrDiscardOnExit(
            flushedPayload = DocumentUpdatePayload(
                contentJson = savedJson,
                plainText = "Action items",
                imageIds = emptyList(),
            ),
            onFinished = { populatedExitFinished = true },
        )
        waitUntil { populatedExitFinished }

        val persisted = runBlocking { repo.getNoteById(populatedNote.id) }
        assertNotNull(persisted)
        assertEquals("Meeting Notes", persisted?.title)
        assertEquals("Action items", persisted?.plainText)
        assertEquals(savedJson, persisted?.contentJson)
    }

    @Test
    fun formattingBarContextualImageStripDispatchesAllImageCommands() {
        val dispatched = mutableListOf<Pair<String, Any?>>()
        var previewClicks = 0

        composeRule.setContent {
            NoteUpTheme {
                NoteFormattingBottomBar(
                    selection = SelectionState(
                        selectedImageId = "img-123",
                        selectedImageWrap = "center",
                        selectedImageWidth = 50,
                    ),
                    isFormattingExpanded = false,
                    onToggleFormatting = {},
                    onInsertImageClick = {},
                    onCommand = { cmd, arg -> dispatched.add(cmd to arg) },
                    onPreviewSelectedImage = { previewClicks++ },
                )
            }
        }

        composeRule.onNodeWithText("Wrap Left").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithText("L").performScrollTo().assertIsDisplayed().performClick()
        composeRule.onNodeWithContentDescription("Move image up").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Move image down").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Preview image").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Delete image").performScrollTo().performClick()

        assertEquals(
            listOf(
                "setImageWrap" to "left",
                "setImageWidth" to 75,
                "moveImageUp" to null,
                "moveImageDown" to null,
                "deleteSelectedImage" to null,
            ),
            dispatched,
        )
        assertEquals(1, previewClicks)
    }

    @Test
    fun formattingBarExpandedRowDispatchesNewGoogleDocsCommands() {
        val dispatched = mutableListOf<Pair<String, Any?>>()
        var linkClicks = 0

        composeRule.setContent {
            NoteUpTheme {
                NoteFormattingBottomBar(
                    selection = SelectionState(
                        canIndent = true,
                        canOutdent = true,
                    ),
                    isFormattingExpanded = true,
                    onToggleFormatting = {},
                    onInsertImageClick = {},
                    onCommand = { cmd, arg -> dispatched.add(cmd to arg) },
                    onInsertLinkClick = { linkClicks++ },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Indent").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Outdent").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Blockquote").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Code block").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Horizontal divider").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Insert link").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("Clear formatting").performScrollTo().performClick()

        assertEquals(
            listOf("indent", "outdent", "blockquote", "codeBlock", "horizontalRule", "clearFormatting"),
            dispatched.map { it.first },
        )
        assertEquals(1, linkClicks)
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            ShadowLooper.idleMainLooper()
            if (System.currentTimeMillis() >= deadline) {
                throw AssertionError("Condition was not met within ${timeoutMs}ms")
            }
            Thread.sleep(10)
        }
    }
}
