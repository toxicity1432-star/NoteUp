package com.noteup.app.data.media

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.NoteEntity
import com.noteup.app.data.db.NoteImageEntity
import com.noteup.app.data.db.NoteTagCrossRef
import com.noteup.app.data.db.NoteUpDatabase
import com.noteup.app.data.db.SyncState
import com.noteup.app.data.db.TagEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupSummary(
    val noteCount: Int,
    val folderCount: Int,
    val tagCount: Int,
    val imageCount: Int,
)

@Serializable
data class BackupFolderDto(
    val id: String,
    val parentId: String? = null,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: String = SyncState.PENDING.name,
)

@Serializable
data class BackupNoteDto(
    val id: String,
    val folderId: String? = null,
    val title: String = "",
    val contentJson: String = "",
    val plainText: String = "",
    val previewImageId: String? = null,
    val isFavorite: Boolean = false,
    val isPinned: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: String = SyncState.PENDING.name,
)

@Serializable
data class BackupTagDto(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val syncState: String = SyncState.PENDING.name,
)

@Serializable
data class BackupNoteTagDto(
    val noteId: String,
    val tagId: String,
)

@Serializable
data class BackupNoteImageDto(
    val id: String,
    val noteId: String,
    val fileName: String,
    val width: Int,
    val height: Int,
    val createdAt: Long,
    val deletedAt: Long? = null,
)

@Serializable
data class BackupSnapshot(
    val version: Int = CURRENT_BACKUP_VERSION,
    val exportedAt: Long,
    val folders: List<BackupFolderDto> = emptyList(),
    val notes: List<BackupNoteDto> = emptyList(),
    val tags: List<BackupTagDto> = emptyList(),
    val noteTags: List<BackupNoteTagDto> = emptyList(),
    val noteImages: List<BackupNoteImageDto> = emptyList(),
) {
    companion object {
        const val CURRENT_BACKUP_VERSION = 1
    }
}

/**
 * Exports and imports complete offline `.zip` backups containing `backup.json`
 * and referenced `images/<fileName>` WebP assets.
 */
class LocalBackupManager(
    private val context: Context,
    private val db: NoteUpDatabase,
    private val imageStorage: ImageStorageManager,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }

    suspend fun exportBackupToUri(destUri: Uri): Result<BackupSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val snapshot = db.withTransaction {
                val folders = db.folderDao().getAllFolders()
                val notes = db.noteDao().getAllNotes()
                val tags = db.tagDao().getAllTags()
                val noteTags = db.tagDao().getAllNoteTagCrossRefs()
                val noteImages = db.noteImageDao().getAllNoteImages()

                BackupSnapshot(
                    version = BackupSnapshot.CURRENT_BACKUP_VERSION,
                    exportedAt = System.currentTimeMillis(),
                    folders = folders.map { it.toDto() },
                    notes = notes.map { it.toDto() },
                    tags = tags.map { it.toDto() },
                    noteTags = noteTags.map { BackupNoteTagDto(noteId = it.noteId, tagId = it.tagId) },
                    noteImages = noteImages.map { it.toDto() },
                )
            }

            val outputStream = context.contentResolver.openOutputStream(destUri)
                ?: error("Unable to open backup destination URI")

            var exportedImages = 0
            outputStream.use { rawOut ->
                ZipOutputStream(BufferedOutputStream(rawOut)).use { zipOut ->
                    val jsonBytes = json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
                    zipOut.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
                    zipOut.write(jsonBytes)
                    zipOut.closeEntry()

                    val writtenNames = HashSet<String>()
                    for (image in snapshot.noteImages) {
                        val fileName = image.fileName
                        if (!isSafeImageFileName(fileName) || !writtenNames.add(fileName)) continue
                        val imageFile = imageStorage.resolveImageFile(fileName)
                        if (!imageFile.exists() || !imageFile.isFile) continue

                        zipOut.putNextEntry(ZipEntry("$IMAGES_PREFIX$fileName"))
                        imageFile.inputStream().use { input ->
                            input.copyTo(zipOut)
                        }
                        zipOut.closeEntry()
                        exportedImages++
                    }
                    zipOut.flush()
                }
            }

            BackupSummary(
                noteCount = snapshot.notes.size,
                folderCount = snapshot.folders.size,
                tagCount = snapshot.tags.size,
                imageCount = exportedImages,
            )
        }
    }

    suspend fun importBackupFromUri(srcUri: Uri): Result<BackupSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val inputStream = context.contentResolver.openInputStream(srcUri)
                ?: error("Unable to open backup source URI")

            val imagesDir = imageStorage.imagesDir
            val imagesDirCanonical = imagesDir.canonicalPath
            var snapshot: BackupSnapshot? = null
            var extractedImages = 0

            inputStream.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn)).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        val name = entry.name
                        validateZipEntryPath(name)

                        if (!entry.isDirectory) {
                            when {
                                name == BACKUP_JSON_ENTRY -> {
                                    val jsonText = readEntryBytesLimited(zipIn, MAX_JSON_BYTES)
                                        .toString(Charsets.UTF_8)
                                    val parsed = json.decodeFromString<BackupSnapshot>(jsonText)
                                    require(parsed.version >= 1) {
                                        "Unsupported backup version: ${parsed.version}"
                                    }
                                    snapshot = parsed
                                }

                                name.startsWith(IMAGES_PREFIX) && name.endsWith(".webp") -> {
                                    val fileName = name.removePrefix(IMAGES_PREFIX)
                                    require(isSafeImageFileName(fileName)) {
                                        "Unsafe image entry in backup: $name"
                                    }
                                    val outFile = File(imagesDir, fileName)
                                    require(
                                        outFile.canonicalPath.startsWith(imagesDirCanonical + File.separator)
                                    ) {
                                        "Zip path traversal detected for $name"
                                    }
                                    val tmpFile = File(imagesDir, "$fileName.tmp")
                                    try {
                                        FileOutputStream(tmpFile).use { fos ->
                                            zipIn.copyTo(fos)
                                            fos.flush()
                                            runCatching { fos.fd.sync() }
                                        }
                                        if (!tmpFile.renameTo(outFile)) {
                                            error("Failed to extract image $fileName")
                                        }
                                        extractedImages++
                                    } catch (t: Throwable) {
                                        tmpFile.delete()
                                        throw t
                                    }
                                }
                            }
                        }
                        zipIn.closeEntry()
                    }
                }
            }

            val parsedSnapshot = snapshot ?: error("Backup archive is missing $BACKUP_JSON_ENTRY")

            db.withTransaction {
                if (parsedSnapshot.folders.isNotEmpty()) {
                    db.folderDao().upsertFolders(parsedSnapshot.folders.map { it.toEntity() })
                }
                if (parsedSnapshot.notes.isNotEmpty()) {
                    db.noteDao().upsertNotes(parsedSnapshot.notes.map { it.toEntity() })
                }
                if (parsedSnapshot.tags.isNotEmpty()) {
                    db.tagDao().upsertTags(parsedSnapshot.tags.map { it.toEntity() })
                }
                if (parsedSnapshot.noteTags.isNotEmpty()) {
                    db.tagDao().insertNoteTagCrossRefs(
                        parsedSnapshot.noteTags.map { NoteTagCrossRef(noteId = it.noteId, tagId = it.tagId) }
                    )
                }
                if (parsedSnapshot.noteImages.isNotEmpty()) {
                    db.noteImageDao().insertImages(parsedSnapshot.noteImages.map { it.toEntity() })
                }
            }

            BackupSummary(
                noteCount = parsedSnapshot.notes.size,
                folderCount = parsedSnapshot.folders.size,
                tagCount = parsedSnapshot.tags.size,
                imageCount = extractedImages,
            )
        }
    }

    private fun validateZipEntryPath(entryName: String) {
        if (
            entryName.isEmpty() ||
            entryName.startsWith("/") ||
            entryName.startsWith("\\") ||
            entryName.contains("..") ||
            entryName.contains("\\")
        ) {
            throw SecurityException("Unsafe zip entry path: $entryName")
        }
    }

    private fun isSafeImageFileName(fileName: String): Boolean =
        fileName.isNotBlank() &&
            !fileName.contains("/") &&
            !fileName.contains("\\") &&
            !fileName.contains("..")

    private fun readEntryBytesLimited(input: ZipInputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                error("Backup JSON exceeds maximum allowed size")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun parseSyncState(value: String): SyncState =
        runCatching { SyncState.valueOf(value) }.getOrDefault(SyncState.PENDING)

    private fun FolderEntity.toDto() = BackupFolderDto(
        id = id,
        parentId = parentId,
        name = name,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        syncState = syncState.name,
    )

    private fun BackupFolderDto.toEntity() = FolderEntity(
        id = id,
        parentId = parentId,
        name = name,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        syncState = parseSyncState(syncState),
    )

    private fun NoteEntity.toDto() = BackupNoteDto(
        id = id,
        folderId = folderId,
        title = title,
        contentJson = contentJson,
        plainText = plainText,
        previewImageId = previewImageId,
        isFavorite = isFavorite,
        isPinned = isPinned,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        syncState = syncState.name,
    )

    private fun BackupNoteDto.toEntity() = NoteEntity(
        id = id,
        folderId = folderId,
        title = title,
        contentJson = contentJson,
        plainText = plainText,
        previewImageId = previewImageId,
        isFavorite = isFavorite,
        isPinned = isPinned,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        syncState = parseSyncState(syncState),
    )

    private fun TagEntity.toDto() = BackupTagDto(
        id = id,
        name = name,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        syncState = syncState.name,
    )

    private fun BackupTagDto.toEntity() = TagEntity(
        id = id,
        name = name,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        syncState = parseSyncState(syncState),
    )

    private fun NoteImageEntity.toDto() = BackupNoteImageDto(
        id = id,
        noteId = noteId,
        fileName = fileName,
        width = width,
        height = height,
        createdAt = createdAt,
        deletedAt = deletedAt,
    )

    private fun BackupNoteImageDto.toEntity() = NoteImageEntity(
        id = id,
        noteId = noteId,
        fileName = fileName,
        width = width,
        height = height,
        createdAt = createdAt,
        deletedAt = deletedAt,
    )

    companion object {
        private const val BACKUP_JSON_ENTRY = "backup.json"
        private const val IMAGES_PREFIX = "images/"
        private const val MAX_JSON_BYTES = 50 * 1024 * 1024
    }
}
