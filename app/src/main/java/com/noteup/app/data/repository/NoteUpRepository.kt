package com.noteup.app.data.repository

import android.net.Uri
import androidx.room.withTransaction
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.NoteEntity
import com.noteup.app.data.db.NoteImageEntity
import com.noteup.app.data.db.NoteTagCrossRef
import com.noteup.app.data.db.NoteUpDatabase
import com.noteup.app.data.db.NoteWithTags
import com.noteup.app.data.db.SyncState
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.media.ImportedImage
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import java.util.concurrent.TimeUnit

class NoteUpRepository(
    private val db: NoteUpDatabase,
    private val imageStorage: ImageStorageManager,
) {
    private val noteDao = db.noteDao()
    private val folderDao = db.folderDao()
    private val tagDao = db.tagDao()
    private val imageDao = db.noteImageDao()

    // =========================================================================
    // Observations & Search
    // =========================================================================

    fun observeAllActiveNotes(): Flow<List<NoteWithTags>> = noteDao.observeAllActiveNotes()

    fun observeFavoriteNotes(): Flow<List<NoteWithTags>> = noteDao.observeFavoriteNotes()

    fun observeNotesInFolder(folderId: String): Flow<List<NoteWithTags>> =
        noteDao.observeNotesInFolder(folderId)

    fun observeNotesByTag(tagId: String): Flow<List<NoteWithTags>> =
        noteDao.observeNotesByTag(tagId)

    fun observeTrashedNotes(): Flow<List<NoteWithTags>> = noteDao.observeTrashedNotes()

    fun observeNoteWithTags(noteId: String): Flow<NoteWithTags?> =
        noteDao.observeNoteWithTags(noteId)

    fun observeActiveFolders(): Flow<List<FolderEntity>> = folderDao.observeActiveFolders()

    fun observeTrashedFolders(): Flow<List<FolderEntity>> = folderDao.observeTrashedFolders()

    fun observeActiveTags(): Flow<List<TagEntity>> = tagDao.observeActiveTags()

    fun searchActiveNotes(rawQuery: String): Flow<List<NoteWithTags>> {
        val ftsQuery = buildSafeFtsQuery(rawQuery)
        if (ftsQuery.isEmpty()) {
            return observeAllActiveNotes()
        }
        val cleanTagQuery = rawQuery.trim().removePrefix("#").trim()
        val likeQuery = "%$cleanTagQuery%"
        return noteDao.searchActiveNotes(ftsQuery, likeQuery)
    }

    // =========================================================================
    // Note CRUD & Autosave
    // =========================================================================

    suspend fun createNote(
        folderId: String? = null,
        title: String = "",
        nowMillis: Long = System.currentTimeMillis(),
    ): NoteEntity {
        val note = NoteEntity(
            id = UUID.randomUUID().toString(),
            folderId = folderId,
            title = title,
            contentJson = EMPTY_TIPTAP_DOC,
            plainText = "",
            previewImageId = null,
            isFavorite = false,
            createdAt = nowMillis,
            updatedAt = nowMillis,
            deletedAt = null,
            syncState = SyncState.PENDING,
        )
        noteDao.upsertNote(note)
        return note
    }

    suspend fun getNoteById(noteId: String): NoteEntity? = noteDao.getNoteById(noteId)

    suspend fun updateNoteTitle(
        noteId: String,
        title: String,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        noteDao.updateTitle(
            noteId = noteId,
            title = title,
            updatedAt = nowMillis,
            syncState = SyncState.PENDING,
        )
    }

    suspend fun saveNoteContent(
        noteId: String,
        title: String,
        contentJson: String,
        plainText: String,
        activeImageIds: List<String>,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val previewImageId = activeImageIds.firstOrNull()
        db.withTransaction {
            noteDao.updateContent(
                noteId = noteId,
                title = title,
                contentJson = contentJson,
                plainText = plainText,
                previewImageId = previewImageId,
                updatedAt = nowMillis,
                syncState = SyncState.PENDING,
            )
            if (activeImageIds.isEmpty()) {
                imageDao.deleteAllImagesForNote(noteId)
            } else {
                imageDao.deleteRemovedImagesForNote(noteId, activeImageIds)
                // Re-ensure DB rows for images brought back via editor Undo
                val existingIds = imageDao.getImagesForNote(noteId).map { it.id }.toSet()
                for (imgId in activeImageIds) {
                    if (imgId !in existingIds) {
                        val file = imageStorage.resolveImageFileById(imgId)
                        if (file.exists()) {
                            imageDao.insertImage(
                                NoteImageEntity(
                                    id = imgId,
                                    noteId = noteId,
                                    fileName = file.name,
                                    width = 0,
                                    height = 0,
                                    createdAt = nowMillis,
                                    deletedAt = null,
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    suspend fun toggleFavorite(noteId: String, nowMillis: Long = System.currentTimeMillis()) {
        val existing = noteDao.getNoteById(noteId) ?: return
        noteDao.setFavorite(noteId, !existing.isFavorite, nowMillis)
    }

    suspend fun moveNoteToFolder(
        noteId: String,
        folderId: String?,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        noteDao.moveToFolder(noteId, folderId, nowMillis)
    }

    suspend fun softDeleteNote(noteId: String, nowMillis: Long = System.currentTimeMillis()) {
        noteDao.softDeleteNote(noteId, nowMillis)
    }

    suspend fun restoreNote(noteId: String, nowMillis: Long = System.currentTimeMillis()) {
        db.withTransaction {
            val note = noteDao.getNoteById(noteId) ?: return@withTransaction
            // If parent folder is trashed, place restored note at Root so it isn't hidden
            val folderId = note.folderId
            if (folderId != null) {
                val folder = folderDao.getFolderById(folderId)
                if (folder == null || folder.deletedAt != null) {
                    noteDao.moveToFolder(noteId, null, nowMillis)
                }
            }
            noteDao.restoreNote(noteId, nowMillis)
        }
    }

    suspend fun hardDeleteNote(noteId: String) {
        noteDao.hardDeleteNote(noteId)
        cleanupOrphanImages()
    }

    // =========================================================================
    // Images
    // =========================================================================

    suspend fun importImageForNote(
        noteId: String,
        uri: Uri,
        nowMillis: Long = System.currentTimeMillis(),
    ): ImportedImage {
        val imported = imageStorage.importFromUri(uri)
        imageDao.insertImage(
            NoteImageEntity(
                id = imported.id,
                noteId = noteId,
                fileName = imported.fileName,
                width = imported.width,
                height = imported.height,
                createdAt = nowMillis,
                deletedAt = null,
            )
        )
        return imported
    }

    suspend fun cleanupOrphanImages() {
        val referenced = imageDao.getAllReferencedFileNames().toSet()
        imageStorage.cleanupOrphanFiles(referenced)
    }

    // =========================================================================
    // Nested Folders (with subtree soft-delete & restore)
    // =========================================================================

    suspend fun createFolder(
        name: String,
        parentId: String? = null,
        nowMillis: Long = System.currentTimeMillis(),
    ): FolderEntity {
        val trimmed = name.trim().ifEmpty { "Untitled Folder" }
        val folder = FolderEntity(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            name = trimmed,
            createdAt = nowMillis,
            updatedAt = nowMillis,
            deletedAt = null,
            syncState = SyncState.PENDING,
        )
        folderDao.upsertFolder(folder)
        return folder
    }

    suspend fun renameFolder(
        folderId: String,
        newName: String,
        nowMillis: Long = System.currentTimeMillis(),
    ) {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            folderDao.renameFolder(folderId, trimmed, nowMillis)
        }
    }

    /**
     * Soft-deletes the folder, all nested descendant folders, and all notes inside them.
     */
    suspend fun softDeleteFolder(folderId: String, nowMillis: Long = System.currentTimeMillis()) {
        db.withTransaction {
            val allFolders = folderDao.getAllFolders()
            val subtreeIds = collectSubtreeFolderIds(folderId, allFolders)
            if (subtreeIds.isEmpty()) return@withTransaction
            folderDao.softDeleteFolders(subtreeIds, nowMillis)
            noteDao.softDeleteNotesInFolders(subtreeIds, nowMillis)
        }
    }

    /**
     * Restores a trashed folder, its nested subfolders, and notes within them.
     * If its own parent folder is still trashed, promotes it to root so it is immediately visible.
     */
    suspend fun restoreFolder(folderId: String, nowMillis: Long = System.currentTimeMillis()) {
        db.withTransaction {
            val allFolders = folderDao.getAllFolders()
            val byId = allFolders.associateBy { it.id }
            val target = byId[folderId] ?: return@withTransaction
            val parent = target.parentId?.let { byId[it] }
            if (parent != null && parent.deletedAt != null) {
                folderDao.moveFolder(folderId, null, nowMillis)
            }
            val subtreeIds = collectSubtreeFolderIds(folderId, allFolders)
            folderDao.restoreFolders(subtreeIds, nowMillis)
            noteDao.restoreNotesInFolders(subtreeIds, nowMillis)
        }
    }

    suspend fun hardDeleteFolder(folderId: String) {
        db.withTransaction {
            val allFolders = folderDao.getAllFolders()
            val subtreeIds = collectSubtreeFolderIds(folderId, allFolders)
            if (subtreeIds.isNotEmpty()) {
                noteDao.hardDeleteTrashedNotesInFolders(subtreeIds)
                folderDao.hardDeleteFolders(subtreeIds)
            }
        }
        cleanupOrphanImages()
    }

    // =========================================================================
    // Tags
    // =========================================================================

    suspend fun createOrGetTag(
        name: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): TagEntity {
        val cleaned = name.trim().removePrefix("#").trim()
        require(cleaned.isNotEmpty()) { "Tag name cannot be blank" }
        val existing = tagDao.getTagByName(cleaned)
        if (existing != null) {
            if (existing.deletedAt != null) {
                val revived = existing.copy(
                    deletedAt = null,
                    updatedAt = nowMillis,
                    syncState = SyncState.PENDING,
                )
                tagDao.upsertTag(revived)
                return revived
            }
            return existing
        }
        val tag = TagEntity(
            id = UUID.randomUUID().toString(),
            name = cleaned,
            updatedAt = nowMillis,
            deletedAt = null,
            syncState = SyncState.PENDING,
        )
        tagDao.upsertTag(tag)
        return tag
    }

    suspend fun addTagToNote(noteId: String, tagId: String) {
        tagDao.addTagToNote(NoteTagCrossRef(noteId = noteId, tagId = tagId))
    }

    suspend fun removeTagFromNote(noteId: String, tagId: String) {
        tagDao.removeTagFromNote(noteId, tagId)
    }

    suspend fun deleteTag(tagId: String) {
        tagDao.hardDeleteTag(tagId)
    }

    // =========================================================================
    // Trash Auto-Purge (30 days) & Empty Trash
    // =========================================================================

    suspend fun purgeExpiredTrash(nowMillis: Long = System.currentTimeMillis()): Int {
        val cutoff = nowMillis - TRASH_RETENTION_MILLIS
        val deletedCount = db.withTransaction {
            val notesPurged = noteDao.hardDeleteExpiredNotes(cutoff)
            val foldersPurged = folderDao.hardDeleteExpiredFolders(cutoff)
            notesPurged + foldersPurged
        }
        if (deletedCount > 0) {
            cleanupOrphanImages()
        }
        return deletedCount
    }

    suspend fun emptyTrash() {
        db.withTransaction {
            noteDao.hardDeleteAllTrashedNotes()
            folderDao.hardDeleteAllTrashedFolders()
        }
        cleanupOrphanImages()
    }

    companion object {
        const val EMPTY_TIPTAP_DOC = """{"type":"doc","content":[{"type":"paragraph"}]}"""
        val TRASH_RETENTION_MILLIS: Long = TimeUnit.DAYS.toMillis(30)

        internal fun collectSubtreeFolderIds(
            rootId: String,
            allFolders: List<FolderEntity>,
        ): List<String> {
            val byId = allFolders.associateBy { it.id }
            if (rootId !in byId) return emptyList()
            val childrenByParent = allFolders.groupBy { it.parentId }
            val result = mutableListOf<String>()
            val queue = ArrayDeque<String>()
            queue.add(rootId)
            val visited = HashSet<String>()
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                if (!visited.add(current)) continue
                result.add(current)
                childrenByParent[current].orEmpty().forEach { child ->
                    queue.add(child.id)
                }
            }
            return result
        }

        internal fun buildSafeFtsQuery(raw: String): String {
            val tokens = raw
                .trim()
                .split(Regex("\\s+"))
                .map { token -> token.replace(Regex("[^\\p{L}\\p{N}_]"), "") }
                .filter { it.isNotEmpty() }
            return tokens.joinToString(" ") { "$it*" }
        }
    }
}
