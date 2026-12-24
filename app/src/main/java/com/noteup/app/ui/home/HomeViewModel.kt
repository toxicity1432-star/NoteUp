package com.noteup.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.NoteWithTags
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.prefs.NotesViewMode
import com.noteup.app.data.prefs.ThemeMode
import com.noteup.app.data.prefs.UserPreferences
import com.noteup.app.data.repository.NoteUpRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

sealed interface NoteFilter {
    data object AllNotes : NoteFilter
    data object Favorites : NoteFilter
    data class Folder(val folderId: String) : NoteFilter
    data class Tag(val tagId: String) : NoteFilter
    data object Trash : NoteFilter
}

data class FolderTreeItem(
    val folder: FolderEntity,
    val depth: Int,
    val hasChildren: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val repository: NoteUpRepository,
    private val preferences: UserPreferences,
    private val imageStorage: ImageStorageManager,
) : ViewModel() {

    private val _filter = MutableStateFlow<NoteFilter>(NoteFilter.AllNotes)
    val filter: StateFlow<NoteFilter> = _filter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isSearchActive = MutableStateFlow(false)
    val isSearchActive: StateFlow<Boolean> = _isSearchActive.asStateFlow()

    val folders: StateFlow<List<FolderEntity>> = repository.observeActiveFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val trashedFolders: StateFlow<List<FolderEntity>> = repository.observeTrashedFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val tags: StateFlow<List<TagEntity>> = repository.observeActiveTags()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val viewMode: StateFlow<NotesViewMode> = preferences.viewMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NotesViewMode.LIST)

    val themeMode: StateFlow<ThemeMode> = preferences.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.SYSTEM)

    val notes: StateFlow<List<NoteWithTags>> = combine(_filter, _searchQuery, _isSearchActive) { f, q, searching ->
        Triple(f, q, searching)
    }.flatMapLatest { (currentFilter, query, searching) ->
        if (searching && query.isNotBlank()) {
            repository.searchActiveNotes(query)
        } else {
            when (currentFilter) {
                NoteFilter.AllNotes -> repository.observeAllActiveNotes()
                NoteFilter.Favorites -> repository.observeFavoriteNotes()
                is NoteFilter.Folder -> repository.observeNotesInFolder(currentFilter.folderId)
                is NoteFilter.Tag -> repository.observeNotesByTag(currentFilter.tagId)
                NoteFilter.Trash -> repository.observeTrashedNotes()
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectFilter(newFilter: NoteFilter) {
        _filter.value = newFilter
        _isSearchActive.value = false
        _searchQuery.value = ""
    }

    fun setSearchActive(active: Boolean) {
        _isSearchActive.value = active
        if (!active) _searchQuery.value = ""
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleViewMode() {
        viewModelScope.launch {
            val next = if (viewMode.value == NotesViewMode.LIST) NotesViewMode.GRID else NotesViewMode.LIST
            preferences.setViewMode(next)
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            preferences.setThemeMode(mode)
        }
    }

    fun createNote(onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val activeFolderId = (_filter.value as? NoteFilter.Folder)?.folderId
            val note = repository.createNote(folderId = activeFolderId)
            val activeTagId = (_filter.value as? NoteFilter.Tag)?.tagId
            if (activeTagId != null) {
                repository.addTagToNote(note.id, activeTagId)
            }
            onCreated(note.id)
        }
    }

    fun toggleFavorite(noteId: String) {
        viewModelScope.launch { repository.toggleFavorite(noteId) }
    }

    fun moveNoteToFolder(noteId: String, folderId: String?) {
        viewModelScope.launch { repository.moveNoteToFolder(noteId, folderId) }
    }

    fun softDeleteNote(noteId: String) {
        viewModelScope.launch { repository.softDeleteNote(noteId) }
    }

    fun restoreNote(noteId: String) {
        viewModelScope.launch { repository.restoreNote(noteId) }
    }

    fun hardDeleteNote(noteId: String) {
        viewModelScope.launch { repository.hardDeleteNote(noteId) }
    }

    fun createFolder(name: String, parentId: String?) {
        viewModelScope.launch { repository.createFolder(name = name, parentId = parentId) }
    }

    fun renameFolder(folderId: String, newName: String) {
        viewModelScope.launch { repository.renameFolder(folderId, newName) }
    }

    fun softDeleteFolder(folderId: String) {
        viewModelScope.launch {
            if ((_filter.value as? NoteFilter.Folder)?.folderId == folderId) {
                _filter.value = NoteFilter.AllNotes
            }
            repository.softDeleteFolder(folderId)
        }
    }

    fun restoreFolder(folderId: String) {
        viewModelScope.launch { repository.restoreFolder(folderId) }
    }

    fun hardDeleteFolder(folderId: String) {
        viewModelScope.launch { repository.hardDeleteFolder(folderId) }
    }

    fun createTag(name: String) {
        viewModelScope.launch {
            if (name.trim().removePrefix("#").isNotEmpty()) {
                repository.createOrGetTag(name)
            }
        }
    }

    fun deleteTag(tagId: String) {
        viewModelScope.launch {
            if ((_filter.value as? NoteFilter.Tag)?.tagId == tagId) {
                _filter.value = NoteFilter.AllNotes
            }
            repository.deleteTag(tagId)
        }
    }

    fun emptyTrash() {
        viewModelScope.launch { repository.emptyTrash() }
    }

    fun resolveThumbnailFile(imageId: String): File = imageStorage.resolveImageFileById(imageId)

    companion object {
        fun buildFolderTree(
            allFolders: List<FolderEntity>,
            expandedFolderIds: Set<String>,
        ): List<FolderTreeItem> {
            val byParent = allFolders.groupBy { it.parentId }
            val result = mutableListOf<FolderTreeItem>()
            fun visit(parentId: String?, depth: Int) {
                val children = byParent[parentId].orEmpty().sortedBy { it.name.lowercase() }
                for (folder in children) {
                    val hasChildren = !byParent[folder.id].isNullOrEmpty()
                    result.add(FolderTreeItem(folder = folder, depth = depth, hasChildren = hasChildren))
                    if (hasChildren && folder.id in expandedFolderIds) {
                        visit(folder.id, depth + 1)
                    }
                }
            }
            visit(null, 0)
            return result
        }

        fun factory(
            repository: NoteUpRepository,
            preferences: UserPreferences,
            imageStorage: ImageStorageManager,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                HomeViewModel(repository, preferences, imageStorage) as T
        }
    }
}
