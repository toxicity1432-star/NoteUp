package com.noteup.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.NoteEntity
import com.noteup.app.data.db.NoteImageEntity
import com.noteup.app.data.db.NoteTagCrossRef
import com.noteup.app.data.db.NoteUpDatabase
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.media.BackupSummary
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.media.LocalBackupManager
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class LocalBackupManagerTest {

    private lateinit var context: Context
    private lateinit var db: NoteUpDatabase
    private lateinit var imageStorage: ImageStorageManager
    private lateinit var backupManager: LocalBackupManager
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, NoteUpDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        imageStorage = ImageStorageManager(context)
        imageStorage.imagesDir.listFiles()?.forEach { it.delete() }
        backupManager = LocalBackupManager(context, db, imageStorage)
    }

    @After
    fun tearDown() {
        db.close()
        imageStorage.imagesDir.listFiles()?.forEach { it.delete() }
        tempFiles.forEach { it.delete() }
        tempFiles.clear()
    }

    @Test
    fun exportAndImportRoundTripPreservesFoldersPinnedFavoriteNotesTagsCrossRefsAndImages() = runTest {
        val now = 1_760_000_000_000L
        val folder = FolderEntity(
            id = "folder-work",
            parentId = null,
            name = "Work",
            createdAt = now,
            updatedAt = now,
        )
        val imageId = "img-backup-1"
        val imageFileName = "$imageId.webp"
        val imageBytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x10, 0x00, 0x00, 0x00, 0x57, 0x45, 0x42, 0x50)
        imageStorage.resolveImageFile(imageFileName).writeBytes(imageBytes)

        val note = NoteEntity(
            id = "note-pinned-fav",
            folderId = folder.id,
            title = "Quarterly Roadmap",
            contentJson = """{"type":"doc","content":[{"type":"paragraph","content":[{"type":"text","text":"Ship v1.1.0"}]}]}""",
            plainText = "Ship v1.1.0",
            previewImageId = imageId,
            isFavorite = true,
            isPinned = true,
            createdAt = now,
            updatedAt = now + 1000L,
        )
        val tag = TagEntity(
            id = "tag-release",
            name = "release",
            updatedAt = now,
        )
        val crossRef = NoteTagCrossRef(noteId = note.id, tagId = tag.id)
        val noteImage = NoteImageEntity(
            id = imageId,
            noteId = note.id,
            fileName = imageFileName,
            width = 320,
            height = 240,
            createdAt = now,
        )

        db.folderDao().upsertFolders(listOf(folder))
        db.noteDao().upsertNotes(listOf(note))
        db.tagDao().upsertTags(listOf(tag))
        db.tagDao().insertNoteTagCrossRefs(listOf(crossRef))
        db.noteImageDao().insertImages(listOf(noteImage))

        val backupZip = File(context.cacheDir, "roundtrip_backup.zip").also { tempFiles += it }
        val exportResult = backupManager.exportBackupToUri(Uri.fromFile(backupZip))
        assertTrue("Export should succeed: ${exportResult.exceptionOrNull()}", exportResult.isSuccess)
        assertEquals(
            BackupSummary(noteCount = 1, folderCount = 1, tagCount = 1, imageCount = 1),
            exportResult.getOrThrow(),
        )

        // Wipe database and images directory completely before importing.
        db.clearAllTables()
        imageStorage.imagesDir.listFiles()?.forEach { it.delete() }
        assertTrue(db.noteDao().getAllNotes().isEmpty())
        assertTrue(db.folderDao().getAllFolders().isEmpty())
        assertFalse(imageStorage.resolveImageFile(imageFileName).exists())

        val importResult = backupManager.importBackupFromUri(Uri.fromFile(backupZip))
        assertTrue("Import should succeed: ${importResult.exceptionOrNull()}", importResult.isSuccess)
        assertEquals(
            BackupSummary(noteCount = 1, folderCount = 1, tagCount = 1, imageCount = 1),
            importResult.getOrThrow(),
        )

        val restoredFolders = db.folderDao().getAllFolders()
        val restoredNotes = db.noteDao().getAllNotes()
        val restoredTags = db.tagDao().getAllTags()
        val restoredCrossRefs = db.tagDao().getAllNoteTagCrossRefs()
        val restoredImages = db.noteImageDao().getAllNoteImages()

        assertEquals(listOf(folder), restoredFolders)
        assertEquals(1, restoredNotes.size)
        val restoredNote = restoredNotes.single()
        assertEquals(note.id, restoredNote.id)
        assertEquals(folder.id, restoredNote.folderId)
        assertEquals("Quarterly Roadmap", restoredNote.title)
        assertTrue(restoredNote.isPinned)
        assertTrue(restoredNote.isFavorite)
        assertEquals(imageId, restoredNote.previewImageId)
        assertEquals(listOf(tag), restoredTags)
        assertEquals(listOf(crossRef), restoredCrossRefs)
        assertEquals(listOf(noteImage), restoredImages)

        val restoredFile = imageStorage.resolveImageFile(imageFileName)
        assertTrue(restoredFile.exists())
        assertArrayEquals(imageBytes, restoredFile.readBytes())
    }

    @Test
    fun importRejectsZipSlipPathTraversalEntriesWithoutWritingOutsideImagesDir() = runTest {
        val maliciousZip = File(context.cacheDir, "malicious_backup.zip").also { tempFiles += it }
        ZipOutputStream(FileOutputStream(maliciousZip)).use { zipOut ->
            zipOut.putNextEntry(ZipEntry("backup.json"))
            zipOut.write("""{"version":1,"exportedAt":1760000000000}""".toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()

            zipOut.putNextEntry(ZipEntry("images/../../evil.webp"))
            zipOut.write("malicious-payload".toByteArray(Charsets.UTF_8))
            zipOut.closeEntry()
        }

        val result = backupManager.importBackupFromUri(Uri.fromFile(maliciousZip))
        assertTrue("Zip-slip entry must fail import", result.isFailure)
        assertTrue(
            "Expected SecurityException but got ${result.exceptionOrNull()}",
            result.exceptionOrNull() is SecurityException,
        )

        assertFalse(File(context.filesDir, "evil.webp").exists())
        assertFalse(File(context.filesDir.parentFile, "evil.webp").exists())
        assertFalse(File(imageStorage.imagesDir, "evil.webp").exists())
    }

    @Test
    fun importFromBytesAndReadImageDimensionsWriteAtomicWebp() = runTest {
        val bitmap = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(42, 128, 220))
        val pngBytes = ByteArrayOutputStream().use { out ->
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            out.toByteArray()
        }
        bitmap.recycle()

        val imported = imageStorage.importFromBytes(pngBytes)
        assertEquals(120, imported.width)
        assertEquals(80, imported.height)
        assertEquals("${imported.id}.webp", imported.fileName)

        val savedFile = imageStorage.resolveImageFile(imported.fileName)
        assertTrue("Encoded WebP file should exist", savedFile.exists())
        assertTrue("Encoded WebP file should be non-empty", savedFile.length() > 0L)
        assertTrue(
            "No stale .tmp files should remain after atomic rename",
            imageStorage.imagesDir.listFiles()?.none { it.name.endsWith(".tmp") } == true,
        )

        assertEquals(120 to 80, imageStorage.readImageDimensions(savedFile))
        assertEquals(0 to 0, imageStorage.readImageDimensions(File(imageStorage.imagesDir, "missing.webp")))
    }
}
