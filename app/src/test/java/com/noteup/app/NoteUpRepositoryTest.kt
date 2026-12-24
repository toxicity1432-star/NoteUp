package com.noteup.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.noteup.app.data.db.NoteUpDatabase
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.repository.NoteUpRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class NoteUpRepositoryTest {

    private lateinit var db: NoteUpDatabase
    private lateinit var imageStorage: ImageStorageManager
    private lateinit var repo: NoteUpRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, NoteUpDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        imageStorage = ImageStorageManager(context)
        repo = NoteUpRepository(db, imageStorage)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun createSaveAndSearchNotesViaFtsAndTags() = runTest {
        val note = repo.createNote(title = "Summer Trip Packing")
        repo.saveNoteContent(
            noteId = note.id,
            title = "Summer Trip Packing",
            contentJson = """{"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":"Bring sunscreen and camera lenses"}]}]}""",
            plainText = "Bring sunscreen and camera lenses",
            activeImageIds = listOf("img-hero-1"),
        )
        val tag = repo.createOrGetTag("travel")
        repo.addTagToNote(note.id, tag.id)

        val bodyMatches = repo.searchActiveNotes("sunscreen").first()
        assertEquals(1, bodyMatches.size)
        assertEquals("img-hero-1", bodyMatches.first().note.previewImageId)

        val tagMatches = repo.searchActiveNotes("trav").first()
        assertEquals(1, tagMatches.size)
        assertEquals(note.id, tagMatches.first().note.id)
    }

    @Test
    fun softDeleteAndRestoreNestedFolderSubtreeAndNotes() = runTest {
        val parent = repo.createFolder("Work")
        val child = repo.createFolder("Design", parentId = parent.id)
        val note = repo.createNote(folderId = child.id, title = "Wireframes")

        repo.softDeleteFolder(parent.id, nowMillis = 1_000L)

        assertTrue(repo.observeActiveFolders().first().isEmpty())
        assertTrue(repo.observeAllActiveNotes().first().isEmpty())
        assertEquals(2, repo.observeTrashedFolders().first().size)
        assertEquals(1, repo.observeTrashedNotes().first().size)

        repo.restoreFolder(parent.id, nowMillis = 2_000L)

        assertEquals(2, repo.observeActiveFolders().first().size)
        assertEquals(1, repo.observeAllActiveNotes().first().size)
        assertEquals(note.id, repo.observeNotesInFolder(child.id).first().single().note.id)
    }

    @Test
    fun purgeExpiredTrashDeletesOnlyItemsOlderThan30Days() = runTest {
        val now = TimeUnit.DAYS.toMillis(100)
        val oldTime = now - TimeUnit.DAYS.toMillis(31)
        val recentTime = now - TimeUnit.DAYS.toMillis(5)

        val oldNote = repo.createNote(title = "Old trashed note", nowMillis = oldTime)
        val recentNote = repo.createNote(title = "Recent trashed note", nowMillis = recentTime)

        repo.softDeleteNote(oldNote.id, nowMillis = oldTime)
        repo.softDeleteNote(recentNote.id, nowMillis = recentTime)

        val purged = repo.purgeExpiredTrash(nowMillis = now)
        assertTrue(purged >= 1)
        assertNull(repo.getNoteById(oldNote.id))
        assertNotNull(repo.getNoteById(recentNote.id))
    }

    @Test
    fun importImageForNoteSavesLocalWebpAndMetadata() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sourceFile = java.io.File(context.cacheDir, "test_source.png")
        val bmp = android.graphics.Bitmap.createBitmap(200, 100, android.graphics.Bitmap.Config.ARGB_8888)
        java.io.FileOutputStream(sourceFile).use { fos ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, fos)
        }
        bmp.recycle()

        val note = repo.createNote(title = "Photo Note")
        val imported = repo.importImageForNote(note.id, android.net.Uri.fromFile(sourceFile))

        assertTrue(imported.fileName.endsWith(".webp"))
        assertEquals(200, imported.width)
        assertEquals(100, imported.height)
        assertTrue(imageStorage.resolveImageFile(imported.fileName).exists())
        assertTrue(imageStorage.resolveImageFile(imported.fileName).length() > 0L)
        assertEquals(1, db.noteImageDao().getImagesForNote(note.id).size)
    }

    @Test
    fun hashPrefixedTagSearchAndFavoritesAndMoveFolderWork() = runTest {
        val folderA = repo.createFolder("Recipes")
        val folderB = repo.createFolder("Favorites Bin")
        val note = repo.createNote(folderId = folderA.id, title = "Pasta Carbonara")
        val tag = repo.createOrGetTag("italian")
        repo.addTagToNote(note.id, tag.id)

        // Searching with leading '#' must still match tag name
        val hashMatches = repo.searchActiveNotes("#ital").first()
        assertEquals(1, hashMatches.size)
        assertEquals(note.id, hashMatches.first().note.id)

        // Favorites toggle
        repo.toggleFavorite(note.id)
        assertEquals(1, repo.observeFavoriteNotes().first().size)
        repo.toggleFavorite(note.id)
        assertTrue(repo.observeFavoriteNotes().first().isEmpty())

        // Move folder
        repo.moveNoteToFolder(note.id, folderB.id)
        assertTrue(repo.observeNotesInFolder(folderA.id).first().isEmpty())
        assertEquals(1, repo.observeNotesInFolder(folderB.id).first().size)
    }

    @Test
    fun titleOnlyEditPreservesMultipleImagesAndUndoRestoresImageRecord() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcFile = java.io.File(context.cacheDir, "multi_img.png")
        val bmp = android.graphics.Bitmap.createBitmap(120, 80, android.graphics.Bitmap.Config.ARGB_8888)
        java.io.FileOutputStream(srcFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val note = repo.createNote(title = "Gallery Note")
        val img1 = repo.importImageForNote(note.id, android.net.Uri.fromFile(srcFile))
        val img2 = repo.importImageForNote(note.id, android.net.Uri.fromFile(srcFile))
        repo.saveNoteContent(
            noteId = note.id,
            title = "Gallery Note",
            contentJson = """{"type":"doc","content":[]}""",
            plainText = "Two photos",
            activeImageIds = listOf(img1.id, img2.id),
        )

        // Title-only edit must preserve BOTH image records & previewImageId
        repo.updateNoteTitle(note.id, "Renamed Gallery Note")
        assertEquals(2, db.noteImageDao().getImagesForNote(note.id).size)
        assertEquals(img1.id, repo.getNoteById(note.id)?.previewImageId)

        // Simulate deleting img2 in editor, then immediately undoing back to [img1, img2]
        repo.saveNoteContent(note.id, "Renamed Gallery Note", "{}", "One photo", listOf(img1.id))
        assertEquals(1, db.noteImageDao().getImagesForNote(note.id).size)
        repo.saveNoteContent(note.id, "Renamed Gallery Note", "{}", "Two photos", listOf(img1.id, img2.id))
        assertEquals(2, db.noteImageDao().getImagesForNote(note.id).size)

        // Orphan cleanup must keep both files intact
        repo.cleanupOrphanImages()
        assertTrue(imageStorage.resolveImageFile(img1.fileName).exists())
        assertTrue(imageStorage.resolveImageFile(img2.fileName).exists())
    }

    @Test
    fun hardDeleteTrashedFolderCleansUpItsTrashedNotesAndOrphanImages() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcFile = java.io.File(context.cacheDir, "trash_img.png")
        val bmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        java.io.FileOutputStream(srcFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val folder = repo.createFolder("Archive")
        val note = repo.createNote(folderId = folder.id, title = "Old Photo")
        val img = repo.importImageForNote(note.id, android.net.Uri.fromFile(srcFile))
        repo.saveNoteContent(note.id, "Old Photo", "{}", "", listOf(img.id))

        repo.softDeleteFolder(folder.id, nowMillis = 1_000L)
        repo.hardDeleteFolder(folder.id)

        assertNull(repo.getNoteById(note.id))
        assertTrue(repo.observeTrashedFolders().first().isEmpty())
        assertTrue(!imageStorage.resolveImageFile(img.fileName).exists())
    }
}
