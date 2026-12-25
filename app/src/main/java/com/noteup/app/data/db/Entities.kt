package com.noteup.app.data.db

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import androidx.room.TypeConverter

enum class SyncState {
    PENDING,
    SYNCED,
    CONFLICT,
}

class NoteUpTypeConverters {
    @TypeConverter
    fun fromSyncState(state: SyncState): String = state.name

    @TypeConverter
    fun toSyncState(value: String): SyncState =
        runCatching { SyncState.valueOf(value) }.getOrDefault(SyncState.PENDING)
}

@Entity(
    tableName = "folders",
    indices = [
        Index(value = ["parent_id"]),
        Index(value = ["deleted_at"]),
    ]
)
data class FolderEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "parent_id")
    val parentId: String? = null,
    val name: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: SyncState = SyncState.PENDING,
)

@Entity(
    tableName = "notes",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["folder_id"],
            onDelete = ForeignKey.SET_NULL,
        )
    ],
    indices = [
        Index(value = ["folder_id"]),
        Index(value = ["is_favorite"]),
        Index(value = ["updated_at"]),
        Index(value = ["deleted_at"]),
        Index(value = ["deleted_at", "is_pinned", "updated_at"]),
        Index(value = ["folder_id", "deleted_at", "is_pinned", "updated_at"]),
        Index(value = ["is_favorite", "deleted_at", "is_pinned", "updated_at"]),
    ]
)
data class NoteEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "folder_id")
    val folderId: String? = null,
    val title: String = "",
    @ColumnInfo(name = "content_json")
    val contentJson: String = "",
    @ColumnInfo(name = "plain_text")
    val plainText: String = "",
    @ColumnInfo(name = "preview_image_id")
    val previewImageId: String? = null,
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean = false,
    @ColumnInfo(name = "is_pinned")
    val isPinned: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: SyncState = SyncState.PENDING,
)

@Fts4(contentEntity = NoteEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "notes_fts")
data class NoteFtsEntity(
    val title: String,
    @ColumnInfo(name = "plain_text")
    val plainText: String,
)

@Entity(
    tableName = "tags",
    indices = [
        Index(value = ["name"], unique = true),
        Index(value = ["deleted_at"]),
    ]
)
data class TagEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
    @ColumnInfo(name = "sync_state")
    val syncState: SyncState = SyncState.PENDING,
)

@Entity(
    tableName = "note_tags",
    primaryKeys = ["note_id", "tag_id"],
    foreignKeys = [
        ForeignKey(
            entity = NoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["note_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tag_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["note_id"]),
        Index(value = ["tag_id"]),
    ]
)
data class NoteTagCrossRef(
    @ColumnInfo(name = "note_id")
    val noteId: String,
    @ColumnInfo(name = "tag_id")
    val tagId: String,
)

@Entity(
    tableName = "note_images",
    foreignKeys = [
        ForeignKey(
            entity = NoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["note_id"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [
        Index(value = ["note_id"]),
        Index(value = ["deleted_at"]),
    ]
)
data class NoteImageEntity(
    @PrimaryKey
    val id: String,
    @ColumnInfo(name = "note_id")
    val noteId: String,
    @ColumnInfo(name = "file_name")
    val fileName: String,
    val width: Int,
    val height: Int,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long? = null,
)

data class NoteWithTags(
    @Embedded
    val note: NoteEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = NoteTagCrossRef::class,
            parentColumn = "note_id",
            entityColumn = "tag_id",
        )
    )
    val tags: List<TagEntity>,
)

@Immutable
data class NoteSummary(
    val id: String,
    @ColumnInfo(name = "folder_id")
    val folderId: String?,
    val title: String,
    val snippet: String,
    @ColumnInfo(name = "preview_image_id")
    val previewImageId: String?,
    @ColumnInfo(name = "image_count")
    val imageCount: Int,
    @ColumnInfo(name = "is_favorite")
    val isFavorite: Boolean,
    @ColumnInfo(name = "is_pinned")
    val isPinned: Boolean,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "deleted_at")
    val deletedAt: Long?,
)

@Immutable
data class NoteSummaryWithTags(
    @Embedded
    val note: NoteSummary,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = NoteTagCrossRef::class,
            parentColumn = "note_id",
            entityColumn = "tag_id",
        )
    )
    val tags: List<TagEntity>,
)

data class IdCount(
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "cnt")
    val count: Int,
)
