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
import com.noteup.app.editor.FindMatchState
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

    private val _isImportingImage = MutableStateFlow(false)
    val isImportingImage: StateFlow<Boolean> = _isImportingImage.asStateFlow()

    private val _findMatchState = MutableStateFlow(FindMatchState())
    val findMatchState: StateFlow<FindMatchState> = _findMatchState.asStateFlow()

    private val _imageCount = MutableStateFlow(0)
    val imageCount: StateFlow<Int> = _imageCount.asStateFlow()

    private var latestPayload: DocumentUpdatePayload? = null
    private var titleSaveJob: Job? = null
    private var activeImportOps: Int = 0

    init {
        viewModelScope.launch {
            val existing = repository.getNoteById(noteId)
            if (existing != null) {
                _title.value = existing.title
                val content = existing.contentJson.ifBlank {
                    NoteUpRepository.EMPTY_TIPTAP_DOC
                }
                _initialContentJson.value = content
                if (latestPayload == null) {
                    _imageCount.value = countImagesInJson(content)
                }
            }
        }
    }

    /**
     * Returns the freshest editor JSON for WebView attach / re-attach (e.g. across rotation),
     * preventing stale DB snapshots from overwriting recent unsaved edits.
     */
    fun latestContentForAttach(): String? = latestPayload?.contentJson ?: _initialContentJson.value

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
        _imageCount.value = payload.imageIds.size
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

    fun onFindResults(state: FindMatchState) {
        _findMatchState.value = state
    }

    fun persistImmediately(
        flushedPayload: DocumentUpdatePayload? = null,
        onSaved: (() -> Unit)? = null,
    ) {
        titleSaveJob?.cancel()
        if (flushedPayload != null) {
            latestPayload = flushedPayload
            _imageCount.value = flushedPayload.imageIds.size
        }
        viewModelScope.launch {
            withContext(NonCancellable) {
                persistLatest()
            }
            onSaved?.invoke()
        }
    }

    /**
     * Persists edits on exit, or discards an untouched/cleared blank note (blank title,
     * blank plainText, and zero images) so backing out of an accidental '+' note leaves no litter.
     */
    fun persistOrDiscardOnExit(
        flushedPayload: DocumentUpdatePayload? = null,
        onFinished: () -> Unit,
    ) {
        titleSaveJob?.cancel()
        if (flushedPayload != null) {
            latestPayload = flushedPayload
            _imageCount.value = flushedPayload.imageIds.size
        }
        viewModelScope.launch {
            withContext(NonCancellable) {
                val trimmedTitle = _title.value.trim()
                val payload = latestPayload
                val isBlankInMemory = trimmedTitle.isBlank() &&
                    (payload == null || (payload.plainText.isBlank() && payload.imageIds.isEmpty()))
                if (isBlankInMemory) {
                    if (payload != null) {
                        persistLatest()
                    } else {
                        val currentDbTitle = repository.getNoteById(noteId)?.title.orEmpty()
                        if (currentDbTitle.isNotBlank()) {
                            repository.updateNoteTitle(noteId = noteId, title = "")
                        }
                    }
                    repository.deleteNoteIfBlank(noteId)
                } else {
                    persistLatest()
                }
            }
            onFinished()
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

    private fun beginImport() {
        activeImportOps += 1
        _isImportingImage.value = true
    }

    private fun endImport() {
        activeImportOps = (activeImportOps - 1).coerceAtLeast(0)
        _isImportingImage.value = activeImportOps > 0
    }

    fun importImage(
        uri: Uri,
        onImported: (ImportedImage) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            beginImport()
            try {
                runCatching {
                    repository.importImageForNote(noteId, uri)
                }.onSuccess { imported ->
                    onImported(imported)
                }.onFailure { err ->
                    onError(err.message ?: "Could not insert image")
                }
            } finally {
                endImport()
            }
        }
    }

    fun importImages(
        uris: List<Uri>,
        onEachImported: (ImportedImage) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            beginImport()
            try {
                var failureCount = 0
                var firstErrorMessage: String? = null
                for (uri in uris) {
                    runCatching {
                        repository.importImageForNote(noteId, uri)
                    }.onSuccess { imported ->
                        onEachImported(imported)
                    }.onFailure { err ->
                        failureCount += 1
                        if (firstErrorMessage == null) {
                            firstErrorMessage = err.message
                        }
                    }
                }
                if (failureCount > 0) {
                    val msg = if (failureCount == 1) {
                        firstErrorMessage ?: "Could not insert image"
                    } else {
                        "Could not insert $failureCount images"
                    }
                    onError(msg)
                }
            } finally {
                endImport()
            }
        }
    }

    fun importPastedImage(
        bytes: ByteArray,
        onImported: (ImportedImage) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            beginImport()
            try {
                runCatching {
                    imageStorage.importFromBytes(bytes)
                }.onSuccess { imported ->
                    // When controller.insertImage(...) runs, onDocumentChanged -> saveNoteContent
                    // automatically registers the NoteImageEntity with real dimensions.
                    onImported(imported)
                }.onFailure { err ->
                    onError(err.message ?: "Could not paste image")
                }
            } finally {
                endImport()
            }
        }
    }

    fun createCameraCaptureTarget(): Pair<Uri, File> = imageStorage.createCameraCaptureTarget()

    fun shareUriForImage(file: File): Uri = imageStorage.shareUriForImage(file)

    fun saveImageToGallery(
        file: File,
        onResult: (Result<Uri>) -> Unit,
    ) {
        viewModelScope.launch {
            val result = imageStorage.saveImageToGallery(file)
            onResult(result)
        }
    }

    fun resolveImageFile(imageId: String): File = imageStorage.resolveImageFileById(imageId)

    fun toggleFavorite() {
        viewModelScope.launch { repository.toggleFavorite(noteId) }
    }

    fun togglePinned() {
        viewModelScope.launch { repository.togglePinned(noteId) }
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
        private val IMAGE_NODE_REGEX = Regex(""""type"\s*:\s*"wrappableImage"""")

        private fun countImagesInJson(contentJson: String): Int =
            IMAGE_NODE_REGEX.findAll(contentJson).count()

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
