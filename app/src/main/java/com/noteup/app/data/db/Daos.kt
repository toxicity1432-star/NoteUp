package com.noteup.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface NoteDao {
    @Transaction
    @Query("SELECT * FROM notes WHERE deleted_at IS NULL ORDER BY is_pinned DESC, updated_at DESC")
    fun observeAllActiveNotes(): Flow<List<NoteWithTags>>

    @Transaction
    @Query("SELECT * FROM notes WHERE deleted_at IS NULL AND is_favorite = 1 ORDER BY is_pinned DESC, updated_at DESC")
    fun observeFavoriteNotes(): Flow<List<NoteWithTags>>

    @Transaction
    @Query("SELECT * FROM notes WHERE deleted_at IS NULL AND folder_id = :folderId ORDER BY is_pinned DESC, updated_at DESC")
    fun observeNotesInFolder(folderId: String): Flow<List<NoteWithTags>>

    @Transaction
    @Query(
        """
        SELECT notes.* FROM notes
        INNER JOIN note_tags ON notes.id = note_tags.note_id
        WHERE notes.deleted_at IS NULL AND note_tags.tag_id = :tagId
        ORDER BY notes.is_pinned DESC, notes.updated_at DESC
        """
    )
    fun observeNotesByTag(tagId: String): Flow<List<NoteWithTags>>

    @Transaction
    @Query("SELECT * FROM notes WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC")
    fun observeTrashedNotes(): Flow<List<NoteWithTags>>

    @Transaction
    @Query(
        """
        SELECT DISTINCT notes.* FROM notes
        LEFT JOIN note_tags ON notes.id = note_tags.note_id
        LEFT JOIN tags ON note_tags.tag_id = tags.id AND tags.deleted_at IS NULL
        WHERE notes.deleted_at IS NULL
          AND (
            notes.rowid IN (SELECT docid FROM notes_fts WHERE notes_fts MATCH :ftsQuery)
            OR tags.name LIKE :likeQuery ESCAPE '\'
            OR notes.title LIKE :likeQuery ESCAPE '\'
            OR notes.plain_text LIKE :likeQuery ESCAPE '\'
          )
        ORDER BY
          notes.is_pinned DESC,
          CASE WHEN notes.title LIKE :likeQuery ESCAPE '\' THEN 0 ELSE 1 END,
          notes.updated_at DESC
        """
    )
    fun searchActiveNotes(ftsQuery: String, likeQuery: String): Flow<List<NoteWithTags>>

    // =========================================================================
    // Lightweight NoteSummaryWithTags queries (excluding content_json)
    // =========================================================================

    @Transaction
    @Query(
        """
        SELECT
            notes.id,
            notes.folder_id,
            notes.title,
            SUBSTR(notes.plain_text, 1, 240) AS snippet,
            notes.preview_image_id,
            (SELECT COUNT(*) FROM note_images WHERE note_id = notes.id) AS image_count,
            notes.is_favorite,
            notes.is_pinned,
            notes.created_at,
            notes.updated_at,
            notes.deleted_at
        FROM notes
        WHERE notes.deleted_at IS NULL
        ORDER BY
            notes.is_pinned DESC,
            CASE WHEN :sortOrder = 'TITLE_ASC' THEN LOWER(notes.title) END ASC,
            CASE WHEN :sortOrder = 'CREATED_DESC' THEN notes.created_at END DESC,
            notes.updated_at DESC
        """
    )
    fun observeAllActiveNoteSummaries(sortOrder: String = "UPDATED_DESC"): Flow<List<NoteSummaryWithTags>>

    @Transaction
    @Query(
        """
        SELECT
            notes.id,
            notes.folder_id,
            notes.title,
            SUBSTR(notes.plain_text, 1, 240) AS snippet,
            notes.preview_image_id,
            (SELECT COUNT(*) FROM note_images WHERE note_id = notes.id) AS image_count,
            notes.is_favorite,
            notes.is_pinned,
            notes.created_at,
            notes.updated_at,
            notes.deleted_at
        FROM notes
        WHERE notes.deleted_at IS NULL AND notes.is_favorite = 1
        ORDER BY
            notes.is_pinned DESC,
            CASE WHEN :sortOrder = 'TITLE_ASC' THEN LOWER(notes.title) END ASC,
            CASE WHEN :sortOrder = 'CREATED_DESC' THEN notes.created_at END DESC,
            notes.updated_at DESC
        """
    )
    fun observeFavoriteNoteSummaries(sortOrder: String = "UPDATED_DESC"): Flow<List<NoteSummaryWithTags>>

    @Transaction
    @Query(
        """
        SELECT
            notes.id,
            notes.folder_id,
            notes.title,
            SUBSTR(notes.plain_text, 1, 240) AS snippet,
            notes.preview_image_id,
            (SELECT COUNT(*) FROM note_images WHERE note_id = notes.id) AS image_count,
            notes.is_favorite,
            notes.is_pinned,
            notes.created_at,
            notes.updated_at,
            notes.deleted_at
        FROM notes
        WHERE notes.deleted_at IS NULL AND notes.folder_id = :folderId
        ORDER BY
            notes.is_pinned DESC,
            CASE WHEN :sortOrder = 'TITLE_ASC' THEN LOWER(notes.title) END ASC,
            CASE WHEN :sortOrder = 'CREATED_DESC' THEN notes.created_at END DESC,
            notes.updated_at DESC
        """
    )
    fun observeNoteSummariesInFolder(
        folderId: String,
        sortOrder: String = "UPDATED_DESC",
    ): Flow<List<NoteSummaryWithTags>>

    @Transaction
    @Query(
        """
        SELECT
            notes.id,
            notes.folder_id,
            notes.title,
            SUBSTR(notes.plain_text, 1, 240) AS snippet,
            notes.preview_image_id,
            (SELECT COUNT(*) FROM note_images WHERE note_id = notes.id) AS image_count,
            notes.is_favorite,
            notes.is_pinned,
            notes.created_at,
            notes.updated_at,
            notes.deleted_at
        FROM notes
        INNER JOIN note_tags ON notes.id = note_tags.note_id
        WHERE notes.deleted_at IS NULL AND note_tags.tag_id = :tagId
        ORDER BY
            notes.is_pinned DESC,
            CASE WHEN :sortOrder = 'TITLE_ASC' THEN LOWER(notes.title) END ASC,
            CASE WHEN :sortOrder = 'CREATED_DESC' THEN notes.created_at END DESC,
            notes.updated_at DESC
        """
    )
    fun observeNoteSummariesByTag(
        tagId: String,
        sortOrder: String = "UPDATED_DESC",
    ): Flow<List<NoteSummaryWithTags>>

    @Transaction
    @Query(
        """
        SELECT
            notes.id,
            notes.folder_id,
            notes.title,
            SUBSTR(notes.plain_text, 1, 240) AS snippet,
            notes.preview_image_id,
            (SELECT COUNT(*) FROM note_images WHERE note_id = notes.id) AS image_count,
            notes.is_favorite,
            notes.is_pinned,
            notes.created_at,
            notes.updated_at,
            notes.deleted_at
        FROM notes
        WHERE notes.deleted_at IS NOT NULL
        ORDER BY notes.deleted_at DESC
        """
    )
    fun observeTrashedNoteSummaries(): Flow<List<NoteSummaryWithTags>>

    @Transaction
    @Query(
        """
        SELECT
            notes.id,
            notes.folder_id,
            notes.title,
            SUBSTR(notes.plain_text, 1, 240) AS snippet,
            notes.preview_image_id,
            (SELECT COUNT(*) FROM note_images WHERE note_id = notes.id) AS image_count,
            notes.is_favorite,
            notes.is_pinned,
            notes.created_at,
            notes.updated_at,
            notes.deleted_at
        FROM notes
        WHERE notes.deleted_at IS NULL
          AND (:favoritesOnly = 0 OR notes.is_favorite = 1)
          AND (:folderId IS NULL OR notes.folder_id = :folderId)
          AND (:hasImagesOnly = 0 OR EXISTS (SELECT 1 FROM note_images WHERE note_id = notes.id))
        ORDER BY notes.is_pinned DESC, notes.updated_at DESC
        """
    )
    fun filterActiveNoteSummaries(
        hasImagesOnly: Int = 0,
        favoritesOnly: Int = 0,
        folderId: String? = null,
    ): Flow<List<NoteSummaryWithTags>>

    @Transaction
    @Query(
        """
        SELECT DISTINCT
            notes.id,
            notes.folder_id,
            notes.title,
            SUBSTR(notes.plain_text, 1, 240) AS snippet,
            notes.preview_image_id,
            (SELECT COUNT(*) FROM note_images WHERE note_id = notes.id) AS image_count,
            notes.is_favorite,
            notes.is_pinned,
            notes.created_at,
            notes.updated_at,
            notes.deleted_at
        FROM notes
        LEFT JOIN note_tags ON notes.id = note_tags.note_id
        LEFT JOIN tags ON note_tags.tag_id = tags.id AND tags.deleted_at IS NULL
        WHERE notes.deleted_at IS NULL
          AND (:favoritesOnly = 0 OR notes.is_favorite = 1)
          AND (:folderId IS NULL OR notes.folder_id = :folderId)
          AND (:hasImagesOnly = 0 OR EXISTS (SELECT 1 FROM note_images WHERE note_id = notes.id))
          AND (
            notes.rowid IN (SELECT docid FROM notes_fts WHERE notes_fts MATCH :ftsQuery)
            OR tags.name LIKE :likeQuery ESCAPE '\'
            OR notes.title LIKE :likeQuery ESCAPE '\'
            OR notes.plain_text LIKE :likeQuery ESCAPE '\'
          )
        ORDER BY
            notes.is_pinned DESC,
            CASE WHEN notes.title LIKE :likeQuery ESCAPE '\' THEN 0 ELSE 1 END,
            notes.updated_at DESC
        """
    )
    fun searchActiveNoteSummaries(
        ftsQuery: String,
        likeQuery: String,
        hasImagesOnly: Int = 0,
        favoritesOnly: Int = 0,
        folderId: String? = null,
    ): Flow<List<NoteSummaryWithTags>>

    // =========================================================================
    // Counts
    // =========================================================================

    @Query("SELECT COUNT(*) FROM notes WHERE deleted_at IS NULL")
    fun observeActiveNoteCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM notes WHERE deleted_at IS NULL AND is_favorite = 1")
    fun observeFavoriteNoteCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM notes WHERE deleted_at IS NOT NULL")
    fun observeTrashedNoteCount(): Flow<Int>

    @Query(
        """
        SELECT folder_id AS id, COUNT(*) AS cnt
        FROM notes
        WHERE deleted_at IS NULL AND folder_id IS NOT NULL
        GROUP BY folder_id
        """
    )
    fun observeFolderNoteCounts(): Flow<List<IdCount>>

    @Query(
        """
        SELECT note_tags.tag_id AS id, COUNT(DISTINCT notes.id) AS cnt
        FROM note_tags
        INNER JOIN notes ON notes.id = note_tags.note_id
        WHERE notes.deleted_at IS NULL
        GROUP BY note_tags.tag_id
        """
    )
    fun observeTagNoteCounts(): Flow<List<IdCount>>

    @Transaction
    @Query("SELECT * FROM notes WHERE id = :noteId LIMIT 1")
    fun observeNoteWithTags(noteId: String): Flow<NoteWithTags?>

    @Query("SELECT * FROM notes WHERE id = :noteId LIMIT 1")
    suspend fun getNoteById(noteId: String): NoteEntity?

    @Query("SELECT * FROM notes")
    suspend fun getAllNotes(): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNote(note: NoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNotes(notes: List<NoteEntity>)

    @Query(
        """
        UPDATE notes
        SET title = :title,
            content_json = :contentJson,
            plain_text = :plainText,
            preview_image_id = :previewImageId,
            updated_at = :updatedAt,
            sync_state = :syncState
        WHERE id = :noteId
        """
    )
    suspend fun updateContent(
        noteId: String,
        title: String,
        contentJson: String,
        plainText: String,
        previewImageId: String?,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE notes SET title = :title, updated_at = :updatedAt, sync_state = :syncState WHERE id = :noteId")
    suspend fun updateTitle(
        noteId: String,
        title: String,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE notes SET is_favorite = :isFavorite, updated_at = :updatedAt, sync_state = :syncState WHERE id = :noteId")
    suspend fun setFavorite(
        noteId: String,
        isFavorite: Boolean,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE notes SET is_pinned = :isPinned, updated_at = :updatedAt, sync_state = :syncState WHERE id = :noteId")
    suspend fun setPinned(
        noteId: String,
        isPinned: Boolean,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE notes SET folder_id = :folderId, updated_at = :updatedAt, sync_state = :syncState WHERE id = :noteId")
    suspend fun moveToFolder(
        noteId: String,
        folderId: String?,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE notes SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = :syncState WHERE id = :noteId")
    suspend fun softDeleteNote(
        noteId: String,
        deletedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE notes SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = :syncState WHERE id IN (:noteIds)")
    suspend fun bulkSoftDeleteNotes(
        noteIds: List<String>,
        deletedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE notes SET folder_id = :folderId, updated_at = :updatedAt, sync_state = :syncState WHERE id IN (:noteIds)")
    suspend fun bulkMoveNotesToFolder(
        noteIds: List<String>,
        folderId: String?,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE notes SET is_favorite = :isFavorite, updated_at = :updatedAt, sync_state = :syncState WHERE id IN (:noteIds)")
    suspend fun bulkSetFavorite(
        noteIds: List<String>,
        isFavorite: Boolean,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE notes SET deleted_at = NULL, updated_at = :updatedAt, sync_state = :syncState WHERE id = :noteId")
    suspend fun restoreNote(
        noteId: String,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query(
        """
        UPDATE notes
        SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = :syncState
        WHERE folder_id IN (:folderIds) AND deleted_at IS NULL
        """
    )
    suspend fun softDeleteNotesInFolders(
        folderIds: List<String>,
        deletedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query(
        """
        UPDATE notes
        SET deleted_at = NULL, updated_at = :updatedAt, sync_state = :syncState
        WHERE folder_id IN (:folderIds) AND deleted_at IS NOT NULL
        """
    )
    suspend fun restoreNotesInFolders(
        folderIds: List<String>,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("DELETE FROM notes WHERE id = :noteId")
    suspend fun hardDeleteNote(noteId: String)

    @Query("DELETE FROM notes WHERE folder_id IN (:folderIds) AND deleted_at IS NOT NULL")
    suspend fun hardDeleteTrashedNotesInFolders(folderIds: List<String>)

    @Query("DELETE FROM notes WHERE deleted_at IS NOT NULL")
    suspend fun hardDeleteAllTrashedNotes()

    @Query("DELETE FROM notes WHERE deleted_at IS NOT NULL AND deleted_at < :cutoffMillis")
    suspend fun hardDeleteExpiredNotes(cutoffMillis: Long): Int
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders WHERE deleted_at IS NULL ORDER BY name COLLATE NOCASE ASC")
    fun observeActiveFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC")
    fun observeTrashedFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders")
    suspend fun getAllFolders(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :folderId LIMIT 1")
    suspend fun getFolderById(folderId: String): FolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: FolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolders(folders: List<FolderEntity>)

    @Query("UPDATE folders SET name = :name, updated_at = :updatedAt, sync_state = :syncState WHERE id = :folderId")
    suspend fun renameFolder(
        folderId: String,
        name: String,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE folders SET parent_id = :parentId, updated_at = :updatedAt, sync_state = :syncState WHERE id = :folderId")
    suspend fun moveFolder(
        folderId: String,
        parentId: String?,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE folders SET deleted_at = :deletedAt, updated_at = :deletedAt, sync_state = :syncState WHERE id IN (:folderIds)")
    suspend fun softDeleteFolders(
        folderIds: List<String>,
        deletedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("UPDATE folders SET deleted_at = NULL, updated_at = :updatedAt, sync_state = :syncState WHERE id IN (:folderIds)")
    suspend fun restoreFolders(
        folderIds: List<String>,
        updatedAt: Long,
        syncState: SyncState = SyncState.PENDING,
    )

    @Query("DELETE FROM folders WHERE id IN (:folderIds)")
    suspend fun hardDeleteFolders(folderIds: List<String>)

    @Query("DELETE FROM folders WHERE deleted_at IS NOT NULL")
    suspend fun hardDeleteAllTrashedFolders()

    @Query("DELETE FROM folders WHERE deleted_at IS NOT NULL AND deleted_at < :cutoffMillis")
    suspend fun hardDeleteExpiredFolders(cutoffMillis: Long): Int
}

@Dao
interface TagDao {
    @Query("SELECT * FROM tags WHERE deleted_at IS NULL ORDER BY name COLLATE NOCASE ASC")
    fun observeActiveTags(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags")
    suspend fun getAllTags(): List<TagEntity>

    @Query("SELECT * FROM note_tags")
    suspend fun getAllNoteTagCrossRefs(): List<NoteTagCrossRef>

    @Query("SELECT * FROM tags WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun getTagByName(name: String): TagEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTag(tag: TagEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTags(tags: List<TagEntity>)

    @Query("DELETE FROM tags WHERE id = :tagId")
    suspend fun hardDeleteTag(tagId: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTagToNote(crossRef: NoteTagCrossRef)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNoteTagCrossRefs(crossRefs: List<NoteTagCrossRef>)

    @Query("DELETE FROM note_tags WHERE note_id = :noteId AND tag_id = :tagId")
    suspend fun removeTagFromNote(noteId: String, tagId: String)
}

@Dao
interface NoteImageDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImage(image: NoteImageEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertImages(images: List<NoteImageEntity>)

    @Query("SELECT * FROM note_images WHERE note_id = :noteId")
    suspend fun getImagesForNote(noteId: String): List<NoteImageEntity>

    @Query("SELECT * FROM note_images")
    suspend fun getAllNoteImages(): List<NoteImageEntity>

    @Query("SELECT file_name FROM note_images")
    suspend fun getAllReferencedFileNames(): List<String>

    @Query("DELETE FROM note_images WHERE note_id = :noteId AND id NOT IN (:activeImageIds)")
    suspend fun deleteRemovedImagesForNote(noteId: String, activeImageIds: List<String>)

    @Query("DELETE FROM note_images WHERE note_id = :noteId")
    suspend fun deleteAllImagesForNote(noteId: String)
}
