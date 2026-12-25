package com.noteup.app.ui.home

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.NoteSummaryWithTags
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.media.BackupSummary
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.media.LocalBackupManager
import com.noteup.app.data.prefs.NoteSortOrder
import com.noteup.app.data.prefs.NotesViewMode
import com.noteup.app.data.prefs.ThemeMode
import com.noteup.app.data.prefs.UserPreferences
import com.noteup.app.data.repository.NoteUpRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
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

@Immutable
data class FolderTreeItem(
    val folder: FolderEntity,
    val depth: Int,
    val hasChildren: Boolean,
)

private data class SearchCriteria(
    val isActive: Boolean,
    val query: String,
    val hasImagesOnly: Boolean,
    val favoritesOnly: Boolean,
    val inCurrentFolderOnly: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class HomeViewModel(
    private val repository: NoteUpRepository,
    private val preferences: UserPreferences,
    private val imageStorage: ImageStorageManager,
    private val backupManager: LocalBackupManager? = null,
) : ViewModel() {

    private val _filter = MutableStateFlow<NoteFilter>(NoteFilter.AllNotes)
    val filter: StateFlow<NoteFilter> = _filter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isSearchActive = MutableStateFlow(false)
    val isSearchActive: StateFlow<Boolean> = _isSearchActive.asStateFlow()

    private val _searchHasImagesOnly = MutableStateFlow(false)
    val searchHasImagesOnly: StateFlow<Boolean> = _searchHasImagesOnly.asStateFlow()

    private val _searchFavoritesOnly = MutableStateFlow(false)
    val searchFavoritesOnly: StateFlow<Boolean> = _searchFavoritesOnly.asStateFlow()

    private val _searchInCurrentFolderOnly = MutableStateFlow(false)
    val searchInCurrentFolderOnly: StateFlow<Boolean> = _searchInCurrentFolderOnly.asStateFlow()

    private val _selectedNoteIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedNoteIds: StateFlow<Set<String>> = _selectedNoteIds.asStateFlow()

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

    val sortOrder: StateFlow<NoteSortOrder> = preferences.sortOrder
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NoteSortOrder.UPDATED_DESC)

    val activeNoteCount: StateFlow<Int> = repository.observeActiveNoteCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val favoriteNoteCount: StateFlow<Int> = repository.observeFavoriteNoteCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val trashedNoteCount: StateFlow<Int> = repository.observeTrashedNoteCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val folderNoteCounts: StateFlow<Map<String, Int>> = repository.observeFolderNoteCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val tagNoteCounts: StateFlow<Map<String, Int>> = repository.observeTagNoteCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val debouncedSearchQuery: Flow<String> = _searchQuery
        .debounce { query -> if (query.isBlank()) 0L else 150L }

    private val searchCriteria: Flow<SearchCriteria> = combine(
        _isSearchActive,
        debouncedSearchQuery,
        _searchHasImagesOnly,
        _searchFavoritesOnly,
        _searchInCurrentFolderOnly,
    ) { searching, query, hasImagesOnly, favoritesOnly, inCurrentFolderOnly ->
        SearchCriteria(
            isActive = searching,
            query = query,
            hasImagesOnly = hasImagesOnly,
            favoritesOnly = favoritesOnly,
            inCurrentFolderOnly = inCurrentFolderOnly,
        )
    }

    val notes: StateFlow<List<NoteSummaryWithTags>> = combine(
        _filter,
        sortOrder,
        searchCriteria,
    ) { currentFilter, currentSort, search ->
        Triple(currentFilter, currentSort, search)
    }.flatMapLatest { (currentFilter, currentSort, search) ->
        val hasActiveSearchFilter = search.query.isNotBlank() ||
            search.hasImagesOnly ||
            search.favoritesOnly ||
            (search.inCurrentFolderOnly && currentFilter is NoteFilter.Folder)
        if (search.isActive && hasActiveSearchFilter) {
            val folderId = if (search.inCurrentFolderOnly) {
                (currentFilter as? NoteFilter.Folder)?.folderId
            } else {
                null
            }
            repository.searchActiveNoteSummaries(
                rawQuery = search.query,
                hasImagesOnly = search.hasImagesOnly,
                favoritesOnly = search.favoritesOnly,
                folderId = folderId,
            )
        } else {
            when (currentFilter) {
                NoteFilter.AllNotes -> repository.observeAllActiveNoteSummaries(currentSort)
                NoteFilter.Favorites -> repository.observeFavoriteNoteSummaries(currentSort)
                is NoteFilter.Folder -> repository.observeNoteSummariesInFolder(currentFilter.folderId, currentSort)
                is NoteFilter.Tag -> repository.observeNoteSummariesByTag(currentFilter.tagId, currentSort)
                NoteFilter.Trash -> repository.observeTrashedNoteSummaries()
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun selectFilter(newFilter: NoteFilter) {
        _filter.value = newFilter
        _isSearchActive.value = false
        _searchQuery.value = ""
        resetSearchQuickFilters()
        _selectedNoteIds.value = emptySet()
    }

    fun setSearchActive(active: Boolean) {
        _isSearchActive.value = active
        if (!active) {
            _searchQuery.value = ""
            resetSearchQuickFilters()
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun toggleSearchHasImagesOnly() {
        _searchHasImagesOnly.value = !_searchHasImagesOnly.value
    }

    fun toggleSearchFavoritesOnly() {
        _searchFavoritesOnly.value = !_searchFavoritesOnly.value
    }

    fun toggleSearchInCurrentFolderOnly() {
        _searchInCurrentFolderOnly.value = !_searchInCurrentFolderOnly.value
    }

    private fun resetSearchQuickFilters() {
        _searchHasImagesOnly.value = false
        _searchFavoritesOnly.value = false
        _searchInCurrentFolderOnly.value = false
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

    fun setSortOrder(order: NoteSortOrder) {
        viewModelScope.launch {
            preferences.setSortOrder(order)
        }
    }

    fun toggleSelection(noteId: String) {
        val current = _selectedNoteIds.value
        _selectedNoteIds.value = if (noteId in current) current - noteId else current + noteId
    }

    fun clearSelection() {
        _selectedNoteIds.value = emptySet()
    }

    fun selectAllVisible() {
        _selectedNoteIds.value = notes.value.map { it.note.id }.toSet()
    }

    fun togglePinned(noteId: String) {
        viewModelScope.launch { repository.togglePinned(noteId) }
    }

    fun bulkSoftDeleteSelected(): List<String> {
        val ids = _selectedNoteIds.value.toList()
        _selectedNoteIds.value = emptySet()
        if (ids.isNotEmpty()) {
            viewModelScope.launch { repository.bulkSoftDeleteNotes(ids) }
        }
        return ids
    }

    fun bulkMoveSelectedToFolder(folderId: String?) {
        val ids = _selectedNoteIds.value.toList()
        _selectedNoteIds.value = emptySet()
        if (ids.isNotEmpty()) {
            viewModelScope.launch { repository.bulkMoveNotesToFolder(ids, folderId) }
        }
    }

    fun bulkFavoriteSelected(favorite: Boolean) {
        val ids = _selectedNoteIds.value.toList()
        _selectedNoteIds.value = emptySet()
        if (ids.isNotEmpty()) {
            viewModelScope.launch { repository.bulkSetFavorite(ids, favorite) }
        }
    }

    fun bulkTagSelected(tagId: String) {
        val ids = _selectedNoteIds.value.toList()
        _selectedNoteIds.value = emptySet()
        if (ids.isNotEmpty()) {
            viewModelScope.launch { repository.bulkAddTagToNotes(ids, tagId) }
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

    fun restoreNotes(noteIds: Collection<String>) {
        if (noteIds.isEmpty()) return
        viewModelScope.launch {
            for (noteId in noteIds) {
                repository.restoreNote(noteId)
            }
        }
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

    fun exportBackup(destUri: Uri, onResult: (Result<BackupSummary>) -> Unit) {
        viewModelScope.launch {
            val manager = backupManager
            val result = if (manager == null) {
                Result.failure(IllegalStateException("Local backup is unavailable"))
            } else {
                manager.exportBackupToUri(destUri)
            }
            onResult(result)
        }
    }

    fun importBackup(srcUri: Uri, onResult: (Result<BackupSummary>) -> Unit) {
        viewModelScope.launch {
            val manager = backupManager
            val result = if (manager == null) {
                Result.failure(IllegalStateException("Local backup is unavailable"))
            } else {
                manager.importBackupFromUri(srcUri)
            }
            onResult(result)
        }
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
            backupManager: LocalBackupManager? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                HomeViewModel(repository, preferences, imageStorage, backupManager) as T
        }
    }
}
