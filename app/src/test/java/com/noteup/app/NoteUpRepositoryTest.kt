package com.noteup.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.noteup.app.data.db.NoteUpDatabase
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.prefs.NoteSortOrder
import com.noteup.app.data.repository.NoteUpRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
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
        val restoredImages = db.noteImageDao().getImagesForNote(note.id)
        assertEquals(2, restoredImages.size)
        val restoredImg2 = restoredImages.first { it.id == img2.id }
        assertEquals(120, restoredImg2.width)
        assertEquals(80, restoredImg2.height)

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

    @Test
    fun noteSummaryWithTagsIncludesImageCountAndTruncatedSnippet() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcFile = File(context.cacheDir, "summary_img.png")
        val bmp = android.graphics.Bitmap.createBitmap(64, 64, android.graphics.Bitmap.Config.ARGB_8888)
        java.io.FileOutputStream(srcFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()

        val note = repo.createNote(title = "Long Article", nowMillis = 1_000L)
        val img1 = repo.importImageForNote(note.id, android.net.Uri.fromFile(srcFile))
        val img2 = repo.importImageForNote(note.id, android.net.Uri.fromFile(srcFile))
        val longText = "A".repeat(400)
        repo.saveNoteContent(
            noteId = note.id,
            title = "Long Article",
            contentJson = """{"type":"doc","content":[]}""",
            plainText = longText,
            activeImageIds = listOf(img1.id, img2.id),
            nowMillis = 2_000L,
        )
        val tag = repo.createOrGetTag("reading")
        repo.addTagToNote(note.id, tag.id)

        val summary = repo.observeAllActiveNoteSummaries().first().single()
        assertEquals(note.id, summary.note.id)
        assertEquals(240, summary.note.snippet.length)
        assertEquals(2, summary.note.imageCount)
        assertEquals(img1.id, summary.note.previewImageId)
        assertEquals(listOf("reading"), summary.tags.map { it.name })
    }

    @Test
    fun pinningAndSortOrdersOrderSummariesCorrectly() = runTest {
        val alpha = repo.createNote(title = "Alpha", nowMillis = 1_000L)
        val beta = repo.createNote(title = "Beta", nowMillis = 2_000L)
        val gamma = repo.createNote(title = "Gamma", nowMillis = 3_000L)

        // Update Alpha most recently so UPDATED_DESC != CREATED_DESC
        repo.updateNoteTitle(alpha.id, "Alpha", nowMillis = 5_000L)
        // Pin Beta with an older timestamp to verify pinned always stays on top
        repo.togglePinned(beta.id, nowMillis = 2_500L)

        val byUpdated = repo.observeAllActiveNoteSummaries(NoteSortOrder.UPDATED_DESC).first()
        assertEquals(listOf(beta.id, alpha.id, gamma.id), byUpdated.map { it.note.id })
        assertTrue(byUpdated.first().note.isPinned)

        val byCreated = repo.observeAllActiveNoteSummaries(NoteSortOrder.CREATED_DESC).first()
        assertEquals(listOf(beta.id, gamma.id, alpha.id), byCreated.map { it.note.id })

        val byTitle = repo.observeAllActiveNoteSummaries(NoteSortOrder.TITLE_ASC).first()
        assertEquals(listOf(beta.id, alpha.id, gamma.id), byTitle.map { it.note.id })
    }

    @Test
    fun searchHandlesPunctuationOnlySubstringTitleRankingAndFilters() = runTest {
        val folderA = repo.createFolder("Cooking")
        val folderB = repo.createFolder("Notes")

        val bodyMatch = repo.createNote(folderId = folderB.id, title = "Dinner Ideas", nowMillis = 1_000L)
        repo.saveNoteContent(
            noteId = bodyMatch.id,
            title = "Dinner Ideas",
            contentJson = "{}",
            plainText = "Make creamy carbonara tonight",
            activeImageIds = emptyList(),
            nowMillis = 4_000L,
        )

        val titleMatch = repo.createNote(folderId = folderA.id, title = "Pasta Carbonara", nowMillis = 2_000L)
        repo.saveNoteContent(
            noteId = titleMatch.id,
            title = "Pasta Carbonara",
            contentJson = "{}",
            plainText = "Eggs, pecorino, guanciale",
            activeImageIds = emptyList(),
            nowMillis = 2_000L,
        )
        repo.toggleFavorite(titleMatch.id, nowMillis = 2_500L)

        // Punctuation-only queries must return empty, never all notes
        assertTrue(repo.searchActiveNotes("!!!").first().isEmpty())
        assertTrue(repo.searchActiveNoteSummaries("###").first().isEmpty())
        assertTrue(repo.searchActiveNoteSummaries("...").first().isEmpty())

        // Mid-word substring search matches both, ranking title match ahead of body match
        val subMatches = repo.searchActiveNoteSummaries("bonar").first()
        assertEquals(listOf(titleMatch.id, bodyMatch.id), subMatches.map { it.note.id })

        // Filter by favoritesOnly and folderId
        val favOnly = repo.searchActiveNoteSummaries("bonar", favoritesOnly = true).first()
        assertEquals(listOf(titleMatch.id), favOnly.map { it.note.id })

        val folderOnly = repo.searchActiveNoteSummaries("bonar", folderId = folderB.id).first()
        assertEquals(listOf(bodyMatch.id), folderOnly.map { it.note.id })

        // Filter-only (blank query) works too
        val blankFavFilter = repo.searchActiveNoteSummaries("", favoritesOnly = true).first()
        assertEquals(listOf(titleMatch.id), blankFavFilter.map { it.note.id })
    }

    @Test
    fun bulkOperationsUpdateMultipleNotesAtomically() = runTest {
        val folder = repo.createFolder("Projects")
        val tag = repo.createOrGetTag("q4")
        val n1 = repo.createNote(title = "Spec 1")
        val n2 = repo.createNote(title = "Spec 2")
        val n3 = repo.createNote(title = "Unrelated")

        repo.bulkMoveNotesToFolder(listOf(n1.id, n2.id), folder.id, nowMillis = 2_000L)
        assertEquals(
            setOf(n1.id, n2.id),
            repo.observeNoteSummariesInFolder(folder.id).first().map { it.note.id }.toSet(),
        )

        repo.bulkSetFavorite(listOf(n1.id, n2.id), isFavorite = true, nowMillis = 3_000L)
        assertEquals(2, repo.observeFavoriteNoteCount().first())

        repo.bulkAddTagToNotes(listOf(n1.id, n2.id), tag.id)
        assertEquals(
            setOf(n1.id, n2.id),
            repo.observeNoteSummariesByTag(tag.id).first().map { it.note.id }.toSet(),
        )

        repo.bulkSoftDeleteNotes(listOf(n1.id, n2.id), nowMillis = 4_000L)
        assertEquals(listOf(n3.id), repo.observeAllActiveNoteSummaries().first().map { it.note.id })
        assertEquals(2, repo.observeTrashedNoteCount().first())
    }

    @Test
    fun deleteNoteIfBlankDeletesOnlyTrulyEmptyNotes() = runTest {
        val blankNote = repo.createNote(title = "   ")
        val titledNote = repo.createNote(title = "Keep Me")
        val bodyNote = repo.createNote(title = "")
        repo.saveNoteContent(bodyNote.id, "", "{}", "Some text", emptyList())

        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcFile = File(context.cacheDir, "blank_check.png")
        val bmp = android.graphics.Bitmap.createBitmap(32, 32, android.graphics.Bitmap.Config.ARGB_8888)
        java.io.FileOutputStream(srcFile).use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        val imageOnlyNote = repo.createNote(title = "")
        repo.importImageForNote(imageOnlyNote.id, android.net.Uri.fromFile(srcFile))

        assertTrue(repo.deleteNoteIfBlank(blankNote.id))
        assertNull(repo.getNoteById(blankNote.id))

        assertFalse(repo.deleteNoteIfBlank(titledNote.id))
        assertNotNull(repo.getNoteById(titledNote.id))

        assertFalse(repo.deleteNoteIfBlank(bodyNote.id))
        assertNotNull(repo.getNoteById(bodyNote.id))

        assertFalse(repo.deleteNoteIfBlank(imageOnlyNote.id))
        assertNotNull(repo.getNoteById(imageOnlyNote.id))
    }

    @Test
    fun noteCountsTrackActiveFavoritesTrashFoldersAndTags() = runTest {
        val folderA = repo.createFolder("Folder A")
        val folderB = repo.createFolder("Folder B")
        val tag = repo.createOrGetTag("urgent")

        val n1 = repo.createNote(folderId = folderA.id, title = "One")
        val n2 = repo.createNote(folderId = folderA.id, title = "Two")
        val n3 = repo.createNote(folderId = folderB.id, title = "Three")
        repo.toggleFavorite(n1.id)
        repo.addTagToNote(n1.id, tag.id)
        repo.addTagToNote(n3.id, tag.id)
        repo.softDeleteNote(n3.id)

        assertEquals(2, repo.observeActiveNoteCount().first())
        assertEquals(1, repo.observeFavoriteNoteCount().first())
        assertEquals(1, repo.observeTrashedNoteCount().first())
        assertEquals(mapOf(folderA.id to 2), repo.observeFolderNoteCounts().first())
        assertEquals(mapOf(tag.id to 1), repo.observeTagNoteCounts().first())
    }

    @Test
    fun purgeExpiredTrashSweepsOldOrphanImagesWhilePreservingRecentUndoOrphans() = runTest {
        val oldOrphan = File(imageStorage.imagesDir, "old-orphan.webp").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            setLastModified(System.currentTimeMillis() - TimeUnit.HOURS.toMillis(26))
        }
        val recentOrphan = File(imageStorage.imagesDir, "recent-orphan.webp").apply {
            writeBytes(byteArrayOf(4, 5, 6))
            setLastModified(System.currentTimeMillis() - TimeUnit.MINUTES.toMillis(5))
        }

        // Even with 0 expired trashed notes, purgeExpiredTrash sweeps >24h orphans
        val purged = repo.purgeExpiredTrash()
        assertEquals(0, purged)
        assertFalse(oldOrphan.exists())
        assertTrue(recentOrphan.exists())

        // Clean up test file
        recentOrphan.delete()
    }

    @Test
    fun migration1To2PassesRoomSchemaValidationAndRebuildsUnicode61Fts() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_v1_v2.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // Create an exact v1 Room database on disk matching schemas/.../1.json
        val v1Db = android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        try {
            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `folders` (`id` TEXT NOT NULL, `parent_id` TEXT, `name` TEXT NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, `sync_state` TEXT NOT NULL, PRIMARY KEY(`id`))"
            )
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_folders_parent_id` ON `folders` (`parent_id`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_folders_deleted_at` ON `folders` (`deleted_at`)")

            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `notes` (`id` TEXT NOT NULL, `folder_id` TEXT, `title` TEXT NOT NULL, " +
                    "`content_json` TEXT NOT NULL, `plain_text` TEXT NOT NULL, `preview_image_id` TEXT, `is_favorite` INTEGER NOT NULL, " +
                    "`created_at` INTEGER NOT NULL, `updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, `sync_state` TEXT NOT NULL, " +
                    "PRIMARY KEY(`id`), FOREIGN KEY(`folder_id`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )"
            )
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_folder_id` ON `notes` (`folder_id`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_is_favorite` ON `notes` (`is_favorite`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_updated_at` ON `notes` (`updated_at`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_notes_deleted_at` ON `notes` (`deleted_at`)")

            v1Db.execSQL(
                "CREATE VIRTUAL TABLE IF NOT EXISTS `notes_fts` USING FTS4(`title` TEXT NOT NULL, `plain_text` TEXT NOT NULL, content=`notes`)"
            )
            v1Db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_notes_fts_BEFORE_UPDATE BEFORE UPDATE ON `notes` " +
                    "BEGIN DELETE FROM `notes_fts` WHERE `docid`=OLD.`rowid`; END"
            )
            v1Db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_notes_fts_BEFORE_DELETE BEFORE DELETE ON `notes` " +
                    "BEGIN DELETE FROM `notes_fts` WHERE `docid`=OLD.`rowid`; END"
            )
            v1Db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_notes_fts_AFTER_UPDATE AFTER UPDATE ON `notes` " +
                    "BEGIN INSERT INTO `notes_fts`(`docid`, `title`, `plain_text`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`plain_text`); END"
            )
            v1Db.execSQL(
                "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_notes_fts_AFTER_INSERT AFTER INSERT ON `notes` " +
                    "BEGIN INSERT INTO `notes_fts`(`docid`, `title`, `plain_text`) VALUES (NEW.`rowid`, NEW.`title`, NEW.`plain_text`); END"
            )

            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `tags` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                    "`updated_at` INTEGER NOT NULL, `deleted_at` INTEGER, `sync_state` TEXT NOT NULL, PRIMARY KEY(`id`))"
            )
            v1Db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tags_name` ON `tags` (`name`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_tags_deleted_at` ON `tags` (`deleted_at`)")

            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `note_tags` (`note_id` TEXT NOT NULL, `tag_id` TEXT NOT NULL, " +
                    "PRIMARY KEY(`note_id`, `tag_id`), FOREIGN KEY(`note_id`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , " +
                    "FOREIGN KEY(`tag_id`) REFERENCES `tags`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_note_tags_note_id` ON `note_tags` (`note_id`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_note_tags_tag_id` ON `note_tags` (`tag_id`)")

            v1Db.execSQL(
                "CREATE TABLE IF NOT EXISTS `note_images` (`id` TEXT NOT NULL, `note_id` TEXT NOT NULL, `file_name` TEXT NOT NULL, " +
                    "`width` INTEGER NOT NULL, `height` INTEGER NOT NULL, `created_at` INTEGER NOT NULL, `deleted_at` INTEGER, " +
                    "PRIMARY KEY(`id`), FOREIGN KEY(`note_id`) REFERENCES `notes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
            )
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_note_images_note_id` ON `note_images` (`note_id`)")
            v1Db.execSQL("CREATE INDEX IF NOT EXISTS `index_note_images_deleted_at` ON `note_images` (`deleted_at`)")

            v1Db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            v1Db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '36841805d3ff62e4b33208de3b34f94d')"
            )
            v1Db.execSQL(
                "INSERT INTO `notes` (`id`, `folder_id`, `title`, `content_json`, `plain_text`, `preview_image_id`, " +
                    "`is_favorite`, `created_at`, `updated_at`, `deleted_at`, `sync_state`) " +
                    "VALUES ('v1-note', NULL, 'Café Notes', '{}', 'Espresso and résumé', NULL, 0, 1000, 2000, NULL, 'PENDING')"
            )
            v1Db.version = 1
        } finally {
            v1Db.close()
        }

        val migratedDb = Room.databaseBuilder(context, NoteUpDatabase::class.java, dbName)
            .addMigrations(NoteUpDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            val migratedRepo = NoteUpRepository(migratedDb, imageStorage)
            val note = migratedRepo.getNoteById("v1-note")
            assertNotNull(note)
            assertEquals("Café Notes", note!!.title)
            assertFalse(note.isPinned)

            // Verify FTS4 was rebuilt with unicode61 tokenizer (diacritic-insensitive search)
            val matches = migratedRepo.searchActiveNoteSummaries("cafe").first()
            assertEquals(listOf("v1-note"), matches.map { it.note.id })
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }
}
