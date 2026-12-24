package com.noteup.app.ui.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.NoteWithTags
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.media.ImportedImage
import com.noteup.app.data.repository.NoteUpRepository
import com.noteup.app.editor.DocumentUpdatePayload
import com.noteup.app.editor.SelectionState
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class NoteEditorViewModel(
    val noteId: String,
    private val repository: NoteUpRepository,
    val imageStorage: ImageStorageManager,
) : ViewModel() {

    val noteWithTags: StateFlow<NoteWithTags?> = repository.observeNoteWithTags(noteId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val allFolders: StateFlow<List<FolderEntity>> = repository.observeActiveFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val allTags: StateFlow<List<TagEntity>> = repository.observeActiveTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _title = MutableStateFlow("")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _initialContentJson = MutableStateFlow<String?>(null)
    val initialContentJson: StateFlow<String?> = _initialContentJson.asStateFlow()

    private val _selectionState = MutableStateFlow(SelectionState())
    val selectionState: StateFlow<SelectionState> = _selectionState.asStateFlow()

    private var latestPayload: DocumentUpdatePayload? = null
    private var titleSaveJob: Job? = null

    init {
        viewModelScope.launch {
            val existing = repository.getNoteById(noteId)
            if (existing != null) {
                _title.value = existing.title
                _initialContentJson.value = existing.contentJson.ifBlank {
                    NoteUpRepository.EMPTY_TIPTAP_DOC
                }
            }
        }
    }

    fun onTitleChanged(newTitle: String) {
        _title.value = newTitle
        titleSaveJob?.cancel()
        titleSaveJob = viewModelScope.launch {
            delay(400)
            persistLatest()
        }
    }

    fun onDocumentChanged(payload: DocumentUpdatePayload) {
        latestPayload = payload
        viewModelScope.launch {
            repository.saveNoteContent(
                noteId = noteId,
                title = _title.value.trim(),
                contentJson = payload.contentJson,
                plainText = payload.plainText,
                activeImageIds = payload.imageIds,
            )
        }
    }

    fun onSelectionChanged(state: SelectionState) {
        _selectionState.value = state
    }

    fun persistImmediately(
        flushedPayload: DocumentUpdatePayload? = null,
        onSaved: (() -> Unit)? = null,
    ) {
        titleSaveJob?.cancel()
        if (flushedPayload != null) {
            latestPayload = flushedPayload
        }
        viewModelScope.launch {
            withContext(NonCancellable) {
                persistLatest()
            }
            onSaved?.invoke()
        }
    }

    private suspend fun persistLatest() {
        val payload = latestPayload
        if (payload == null) {
            // Only the title changed; update title without touching previewImageId or note_images
            repository.updateNoteTitle(
                noteId = noteId,
                title = _title.value.trim(),
            )
        } else {
            repository.saveNoteContent(
                noteId = noteId,
                title = _title.value.trim(),
                contentJson = payload.contentJson,
                plainText = payload.plainText,
                activeImageIds = payload.imageIds,
            )
        }
    }

    fun importImage(
        uri: Uri,
        onImported: (ImportedImage) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            runCatching {
                repository.importImageForNote(noteId, uri)
            }.onSuccess { imported ->
                onImported(imported)
            }.onFailure { err ->
                onError(err.message ?: "Could not insert image")
            }
        }
    }

    fun resolveImageFile(imageId: String): File = imageStorage.resolveImageFileById(imageId)

    fun toggleFavorite() {
        viewModelScope.launch { repository.toggleFavorite(noteId) }
    }

    fun moveToFolder(folderId: String?) {
        viewModelScope.launch { repository.moveNoteToFolder(noteId, folderId) }
    }

    fun toggleTag(tagId: String, currentlyAttached: Boolean) {
        viewModelScope.launch {
            if (currentlyAttached) {
                repository.removeTagFromNote(noteId, tagId)
            } else {
                repository.addTagToNote(noteId, tagId)
            }
        }
    }

    fun createAndAttachTag(name: String) {
        viewModelScope.launch {
            val cleaned = name.trim().removePrefix("#").trim()
            if (cleaned.isNotEmpty()) {
                val tag = repository.createOrGetTag(cleaned)
                repository.addTagToNote(noteId, tag.id)
            }
        }
    }

    fun moveToTrash(onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.softDeleteNote(noteId)
            onDeleted()
        }
    }

    companion object {
        fun factory(
            noteId: String,
            repository: NoteUpRepository,
            imageStorage: ImageStorageManager,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                NoteEditorViewModel(noteId, repository, imageStorage) as T
        }
    }
}
