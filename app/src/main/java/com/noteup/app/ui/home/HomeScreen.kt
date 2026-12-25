package com.noteup.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.NoteSummary
import com.noteup.app.data.db.NoteSummaryWithTags
import com.noteup.app.data.db.NoteWithTags
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.prefs.NoteSortOrder
import com.noteup.app.data.prefs.NotesViewMode
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val SAME_YEAR_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d", Locale.US)
private val OTHER_YEAR_DATE_FORMATTER: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenNote: (String) -> Unit,
) {
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val trashedFolders by viewModel.trashedFolders.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val viewMode by viewModel.viewMode.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val sortOrder by viewModel.sortOrder.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isSearchActive by viewModel.isSearchActive.collectAsStateWithLifecycle()
    val searchHasImagesOnly by viewModel.searchHasImagesOnly.collectAsStateWithLifecycle()
    val searchFavoritesOnly by viewModel.searchFavoritesOnly.collectAsStateWithLifecycle()
    val searchInCurrentFolderOnly by viewModel.searchInCurrentFolderOnly.collectAsStateWithLifecycle()
    val selectedNoteIds by viewModel.selectedNoteIds.collectAsStateWithLifecycle()

    val activeNoteCount by viewModel.activeNoteCount.collectAsStateWithLifecycle()
    val favoriteNoteCount by viewModel.favoriteNoteCount.collectAsStateWithLifecycle()
    val trashedNoteCount by viewModel.trashedNoteCount.collectAsStateWithLifecycle()
    val folderNoteCounts by viewModel.folderNoteCounts.collectAsStateWithLifecycle()
    val tagNoteCounts by viewModel.tagNoteCounts.collectAsStateWithLifecycle()

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    val searchFocusRequester = remember { FocusRequester() }

    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var moveFolderTargetNoteId by remember { mutableStateOf<String?>(null) }
    var showBulkMoveFolderDialog by remember { mutableStateOf(false) }
    var showBulkTagDialog by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }

    val isSelectionMode = selectedNoteIds.isNotEmpty()

    fun showUndoSnackbar(message: String, onUndo: () -> Unit) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = "Undo",
                withDismissAction = true,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) {
                onUndo()
            }
        }
    }

    fun showInfoSnackbar(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = message,
                withDismissAction = true,
                duration = SnackbarDuration.Short,
            )
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportBackup(uri) { result ->
                result.onSuccess { summary ->
                    showInfoSnackbar(
                        "Exported ${summary.noteCount} notes and ${summary.imageCount} images",
                    )
                }.onFailure { err ->
                    showInfoSnackbar("Backup failed: ${err.message ?: "Unknown error"}")
                }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importBackup(uri) { result ->
                result.onSuccess { summary ->
                    showInfoSnackbar(
                        "Restored ${summary.noteCount} notes and ${summary.imageCount} images",
                    )
                }.onFailure { err ->
                    showInfoSnackbar("Restore failed: ${err.message ?: "Unknown error"}")
                }
            }
        }
    }

    LaunchedEffect(isSearchActive) {
        if (isSearchActive) {
            runCatching { searchFocusRequester.requestFocus() }
        }
    }

    val currentFolderName = (filter as? NoteFilter.Folder)?.let { folderFilter ->
        folders.firstOrNull { it.id == folderFilter.folderId }?.name
    }

    val screenTitle = when (val f = filter) {
        NoteFilter.AllNotes -> "All Notes"
        NoteFilter.Favorites -> "Favorites"
        NoteFilter.Trash -> "Trash"
        is NoteFilter.Folder -> currentFolderName ?: "Folder"
        is NoteFilter.Tag -> tags.firstOrNull { it.id == f.tagId }?.let { "#${it.name}" } ?: "Tag"
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 840.dp

        BackHandler(
            enabled = isSelectionMode || isSearchActive || (!isWideScreen && drawerState.isOpen),
        ) {
            when {
                isSelectionMode -> viewModel.clearSelection()
                isSearchActive -> viewModel.setSearchActive(false)
                !isWideScreen && drawerState.isOpen -> scope.launch { drawerState.close() }
            }
        }

        val drawerContent: @Composable () -> Unit = {
            NoteUpDrawerContent(
                activeFilter = filter,
                folders = folders,
                tags = tags,
                themeMode = themeMode,
                onSelectFilter = { next ->
                    viewModel.selectFilter(next)
                    if (!isWideScreen) {
                        scope.launch { drawerState.close() }
                    }
                },
                onCreateFolder = viewModel::createFolder,
                onRenameFolder = viewModel::renameFolder,
                onDeleteFolder = { folderId ->
                    viewModel.softDeleteFolder(folderId)
                    showUndoSnackbar("Folder moved to Trash") {
                        viewModel.restoreFolder(folderId)
                    }
                },
                onCreateTag = viewModel::createTag,
                onDeleteTag = viewModel::deleteTag,
                onThemeModeChange = viewModel::setThemeMode,
                activeNoteCount = activeNoteCount,
                favoriteNoteCount = favoriteNoteCount,
                trashedNoteCount = trashedNoteCount,
                folderNoteCounts = folderNoteCounts,
                tagNoteCounts = tagNoteCounts,
                onExportBackup = {
                    if (!isWideScreen) {
                        scope.launch { drawerState.close() }
                    }
                    exportBackupLauncher.launch("noteup-backup-${LocalDate.now()}.zip")
                },
                onImportBackup = {
                    if (!isWideScreen) {
                        scope.launch { drawerState.close() }
                    }
                    importBackupLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
                },
                isPermanent = isWideScreen,
            )
        }

        val scaffoldContent: @Composable () -> Unit = {
            val topBarColors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            )
            Scaffold(
                modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                containerColor = MaterialTheme.colorScheme.surface,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                topBar = {
                    when {
                        isSelectionMode -> {
                            val selectedVisible = notes.filter { it.note.id in selectedNoteIds }
                            val allSelectedFavorite = selectedVisible.isNotEmpty() &&
                                selectedVisible.all { it.note.isFavorite }
                            TopAppBar(
                                scrollBehavior = scrollBehavior,
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    scrolledContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    titleContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    navigationIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    actionIconContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                ),
                                title = {
                                    Text(
                                        text = "${selectedNoteIds.size} selected",
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                navigationIcon = {
                                    IconButton(onClick = viewModel::clearSelection) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Clear selection")
                                    }
                                },
                                actions = {
                                    IconButton(onClick = viewModel::selectAllVisible) {
                                        Icon(Icons.Outlined.SelectAll, contentDescription = "Select all")
                                    }
                                    IconButton(
                                        onClick = { viewModel.bulkFavoriteSelected(!allSelectedFavorite) },
                                    ) {
                                        Icon(
                                            imageVector = if (allSelectedFavorite) {
                                                Icons.Filled.Star
                                            } else {
                                                Icons.Outlined.StarOutline
                                            },
                                            contentDescription = if (allSelectedFavorite) {
                                                "Remove selected from favorites"
                                            } else {
                                                "Favorite selected"
                                            },
                                        )
                                    }
                                    IconButton(onClick = { showBulkMoveFolderDialog = true }) {
                                        Icon(Icons.Outlined.Folder, contentDescription = "Move selected to folder")
                                    }
                                    IconButton(onClick = { showBulkTagDialog = true }) {
                                        Icon(
                                            Icons.AutoMirrored.Outlined.Label,
                                            contentDescription = "Add tag to selected",
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            val deletedIds = viewModel.bulkSoftDeleteSelected()
                                            if (deletedIds.isNotEmpty()) {
                                                val msg = if (deletedIds.size == 1) {
                                                    "1 note moved to Trash"
                                                } else {
                                                    "${deletedIds.size} notes moved to Trash"
                                                }
                                                showUndoSnackbar(msg) {
                                                    viewModel.restoreNotes(deletedIds)
                                                }
                                            }
                                        },
                                    ) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Move selected to Trash")
                                    }
                                },
                            )
                        }

                        isSearchActive -> {
                            TopAppBar(
                                scrollBehavior = scrollBehavior,
                                colors = topBarColors,
                                title = {
                                    OutlinedTextField(
                                        value = searchQuery,
                                        onValueChange = viewModel::updateSearchQuery,
                                        placeholder = { Text("Search notes, text, or tags…") },
                                        singleLine = true,
                                        trailingIcon = if (searchQuery.isNotEmpty()) {
                                            {
                                                IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                                    Icon(
                                                        Icons.Outlined.Close,
                                                        contentDescription = "Clear search",
                                                    )
                                                }
                                            }
                                        } else {
                                            null
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(searchFocusRequester),
                                    )
                                },
                                navigationIcon = {
                                    IconButton(onClick = { viewModel.setSearchActive(false) }) {
                                        Icon(Icons.Outlined.Close, contentDescription = "Close search")
                                    }
                                },
                            )
                        }

                        else -> {
                            TopAppBar(
                                scrollBehavior = scrollBehavior,
                                colors = topBarColors,
                                title = {
                                    Text(
                                        text = screenTitle,
                                        style = MaterialTheme.typography.titleLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                navigationIcon = {
                                    if (!isWideScreen) {
                                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                            Icon(
                                                Icons.Outlined.Menu,
                                                contentDescription = "Open navigation",
                                                tint = MaterialTheme.colorScheme.onSurface,
                                            )
                                        }
                                    }
                                },
                                actions = {
                                    if (filter is NoteFilter.Trash) {
                                        if (notes.isNotEmpty() || trashedFolders.isNotEmpty()) {
                                            TextButton(onClick = { showEmptyTrashConfirm = true }) {
                                                Text("Empty")
                                            }
                                        }
                                    } else {
                                        IconButton(onClick = { viewModel.setSearchActive(true) }) {
                                            Icon(
                                                Icons.Outlined.Search,
                                                contentDescription = "Search notes",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Box {
                                            IconButton(onClick = { sortMenuExpanded = true }) {
                                                Icon(
                                                    Icons.AutoMirrored.Outlined.Sort,
                                                    contentDescription = "Sort notes",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            DropdownMenu(
                                                expanded = sortMenuExpanded,
                                                onDismissRequest = { sortMenuExpanded = false },
                                            ) {
                                                val sortOptions = listOf(
                                                    NoteSortOrder.UPDATED_DESC to "Last edited",
                                                    NoteSortOrder.CREATED_DESC to "Date created",
                                                    NoteSortOrder.TITLE_ASC to "Title A–Z",
                                                )
                                                sortOptions.forEach { (order, label) ->
                                                    DropdownMenuItem(
                                                        text = { Text(label) },
                                                        trailingIcon = if (sortOrder == order) {
                                                            {
                                                                Icon(
                                                                    Icons.Outlined.Check,
                                                                    contentDescription = "Selected",
                                                                    modifier = Modifier.size(18.dp),
                                                                )
                                                            }
                                                        } else {
                                                            null
                                                        },
                                                        onClick = {
                                                            sortMenuExpanded = false
                                                            viewModel.setSortOrder(order)
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                        IconButton(onClick = viewModel::toggleViewMode) {
                                            Icon(
                                                imageVector = if (viewMode == NotesViewMode.LIST) {
                                                    Icons.Outlined.GridView
                                                } else {
                                                    Icons.Outlined.ViewAgenda
                                                },
                                                contentDescription = "Toggle list or grid view",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                },
                            )
                        }
                    }
                },
                floatingActionButton = {
                    if (filter !is NoteFilter.Trash && !isSelectionMode) {
                        FloatingActionButton(
                            onClick = { viewModel.createNote(onOpenNote) },
                            shape = RoundedCornerShape(16.dp),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ) {
                            Icon(Icons.Outlined.Add, contentDescription = "New note")
                        }
                    }
                },
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (isSearchActive && !isSelectionMode) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = searchHasImagesOnly,
                                onClick = viewModel::toggleSearchHasImagesOnly,
                                label = { Text("Has images") },
                                leadingIcon = if (searchHasImagesOnly) {
                                    {
                                        Icon(
                                            Icons.Outlined.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.testTag("search_chip_has_images"),
                            )
                            FilterChip(
                                selected = searchFavoritesOnly,
                                onClick = viewModel::toggleSearchFavoritesOnly,
                                label = { Text("Favorites") },
                                leadingIcon = if (searchFavoritesOnly) {
                                    {
                                        Icon(
                                            Icons.Outlined.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                modifier = Modifier.testTag("search_chip_favorites"),
                            )
                            if (filter is NoteFilter.Folder && currentFolderName != null) {
                                FilterChip(
                                    selected = searchInCurrentFolderOnly,
                                    onClick = viewModel::toggleSearchInCurrentFolderOnly,
                                    label = { Text("In $currentFolderName") },
                                    leadingIcon = if (searchInCurrentFolderOnly) {
                                        {
                                            Icon(
                                                Icons.Outlined.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                    modifier = Modifier.testTag("search_chip_in_folder"),
                                )
                            }
                        }
                    }

                    val isTrashFilter = filter is NoteFilter.Trash
                    val highlightQuery = if (isSearchActive) searchQuery else ""

                    if (notes.isEmpty() && (!isTrashFilter || trashedFolders.isEmpty())) {
                        val emptyIcon = when {
                            isSearchActive -> Icons.Outlined.Search
                            isTrashFilter -> Icons.Outlined.Delete
                            filter is NoteFilter.Favorites -> Icons.Outlined.StarOutline
                            else -> Icons.Outlined.Description
                        }
                        EmptyStateView(
                            icon = emptyIcon,
                            title = when {
                                isSearchActive -> "No matching notes"
                                isTrashFilter -> "Trash is empty"
                                filter is NoteFilter.Favorites -> "No favorite notes"
                                else -> "No notes yet"
                            },
                            subtitle = when {
                                isSearchActive -> "Try a different keyword, tag name, or search filter."
                                isTrashFilter -> "Deleted notes and folders appear here for 30 days."
                                else -> "Tap + to create a note with rich formatting and wrappable images."
                            },
                            onCreateNote = if (!isTrashFilter && !isSearchActive) {
                                { viewModel.createNote(onOpenNote) }
                            } else {
                                null
                            },
                        )
                    } else if (viewMode == NotesViewMode.GRID && !isTrashFilter) {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Adaptive(minSize = 172.dp),
                            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 88.dp),
                            verticalItemSpacing = 10.dp,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(
                                items = notes,
                                key = { it.note.id },
                                contentType = { if (it.note.previewImageId != null) "media" else "text" },
                            ) { item ->
                                val selected = item.note.id in selectedNoteIds
                                NoteCard(
                                    item = item,
                                    isGrid = true,
                                    isTrash = false,
                                    isSelected = selected,
                                    highlightQuery = highlightQuery,
                                    resolveThumbnail = viewModel::resolveThumbnailFile,
                                    onClick = {
                                        if (isSelectionMode) {
                                            viewModel.toggleSelection(item.note.id)
                                        } else {
                                            onOpenNote(item.note.id)
                                        }
                                    },
                                    onLongClick = { viewModel.toggleSelection(item.note.id) },
                                    onToggleFavorite = { viewModel.toggleFavorite(item.note.id) },
                                    onTogglePinned = { viewModel.togglePinned(item.note.id) },
                                    onMoveToFolder = { moveFolderTargetNoteId = item.note.id },
                                    onTagClick = { tagId -> viewModel.selectFilter(NoteFilter.Tag(tagId)) },
                                    onTrash = {
                                        viewModel.softDeleteNote(item.note.id)
                                        showUndoSnackbar("Note moved to Trash") {
                                            viewModel.restoreNote(item.note.id)
                                        }
                                    },
                                    onRestore = {},
                                    onDeleteForever = {},
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (isTrashFilter) {
                                item(key = "trash_retention_banner", contentType = "banner") {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp)),
                                    ) {
                                        Text(
                                            text = "Items in Trash are permanently deleted after 30 days.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(12.dp),
                                        )
                                    }
                                }
                                if (trashedFolders.isNotEmpty()) {
                                    item(key = "trashed_folders_header", contentType = "header") {
                                        Text(
                                            text = "Trashed Folders",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                    items(
                                        items = trashedFolders,
                                        key = { "trashed_folder_${it.id}" },
                                        contentType = { "trashed_folder" },
                                    ) { folder ->
                                        TrashedFolderCard(
                                            folder = folder,
                                            onRestore = { viewModel.restoreFolder(folder.id) },
                                            onDeleteForever = { viewModel.hardDeleteFolder(folder.id) },
                                            modifier = Modifier.animateItem(),
                                        )
                                    }
                                }
                            }

                            items(
                                items = notes,
                                key = { it.note.id },
                                contentType = { if (it.note.previewImageId != null) "media" else "text" },
                            ) { item ->
                                val selected = !isTrashFilter && item.note.id in selectedNoteIds
                                NoteCard(
                                    item = item,
                                    isGrid = false,
                                    isTrash = isTrashFilter,
                                    isSelected = selected,
                                    highlightQuery = highlightQuery,
                                    resolveThumbnail = viewModel::resolveThumbnailFile,
                                    onClick = {
                                        if (!isTrashFilter) {
                                            if (isSelectionMode) {
                                                viewModel.toggleSelection(item.note.id)
                                            } else {
                                                onOpenNote(item.note.id)
                                            }
                                        }
                                    },
                                    onLongClick = if (!isTrashFilter) {
                                        { viewModel.toggleSelection(item.note.id) }
                                    } else {
                                        null
                                    },
                                    onToggleFavorite = { viewModel.toggleFavorite(item.note.id) },
                                    onTogglePinned = { viewModel.togglePinned(item.note.id) },
                                    onMoveToFolder = { moveFolderTargetNoteId = item.note.id },
                                    onTagClick = { tagId -> viewModel.selectFilter(NoteFilter.Tag(tagId)) },
                                    onTrash = {
                                        viewModel.softDeleteNote(item.note.id)
                                        showUndoSnackbar("Note moved to Trash") {
                                            viewModel.restoreNote(item.note.id)
                                        }
                                    },
                                    onRestore = { viewModel.restoreNote(item.note.id) },
                                    onDeleteForever = { viewModel.hardDeleteNote(item.note.id) },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isWideScreen) {
            PermanentNavigationDrawer(
                drawerContent = drawerContent,
                content = scaffoldContent,
            )
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = drawerContent,
                content = scaffoldContent,
            )
        }
    }

    if (showEmptyTrashConfirm) {
        AlertDialog(
            onDismissRequest = { showEmptyTrashConfirm = false },
            title = { Text("Empty Trash?") },
            text = { Text("All trashed notes and folders will be permanently deleted along with their images.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showEmptyTrashConfirm = false
                        viewModel.emptyTrash()
                    },
                ) {
                    Text("Delete all", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEmptyTrashConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    moveFolderTargetNoteId?.let { noteId ->
        FolderPickerDialog(
            folders = folders,
            onDismiss = { moveFolderTargetNoteId = null },
            onSelectFolder = { folderId ->
                moveFolderTargetNoteId = null
                viewModel.moveNoteToFolder(noteId, folderId)
            },
        )
    }

    if (showBulkMoveFolderDialog) {
        FolderPickerDialog(
            folders = folders,
            onDismiss = { showBulkMoveFolderDialog = false },
            onSelectFolder = { folderId ->
                showBulkMoveFolderDialog = false
                viewModel.bulkMoveSelectedToFolder(folderId)
            },
        )
    }

    if (showBulkTagDialog) {
        TagPickerDialog(
            tags = tags,
            onDismiss = { showBulkTagDialog = false },
            onSelectTag = { tagId ->
                showBulkTagDialog = false
                viewModel.bulkTagSelected(tagId)
            },
        )
    }
}

@Composable
private fun TrashedFolderCard(
    folder: FolderEntity,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Folder, contentDescription = null)
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = folder.name,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(
                onClick = onRestore,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Icon(Icons.Outlined.RestoreFromTrash, contentDescription = "Restore folder")
            }
            IconButton(
                onClick = onDeleteForever,
                modifier = Modifier.minimumInteractiveComponentSize(),
            ) {
                Icon(
                    Icons.Outlined.DeleteForever,
                    contentDescription = "Delete folder forever",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
internal fun NoteCard(
    item: NoteWithTags,
    isGrid: Boolean,
    isTrash: Boolean,
    resolveThumbnail: (String) -> File,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onMoveToFolder: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
) {
    val summary = remember(item) {
        NoteSummaryWithTags(
            note = NoteSummary(
                id = item.note.id,
                folderId = item.note.folderId,
                title = item.note.title,
                snippet = item.note.plainText.take(260),
                previewImageId = item.note.previewImageId,
                imageCount = if (item.note.previewImageId != null) 1 else 0,
                isFavorite = item.note.isFavorite,
                isPinned = item.note.isPinned,
                createdAt = item.note.createdAt,
                updatedAt = item.note.updatedAt,
                deletedAt = item.note.deletedAt,
            ),
            tags = item.tags,
        )
    }
    NoteCard(
        item = summary,
        isGrid = isGrid,
        isTrash = isTrash,
        resolveThumbnail = resolveThumbnail,
        onClick = onClick,
        onToggleFavorite = onToggleFavorite,
        onMoveToFolder = onMoveToFolder,
        onTrash = onTrash,
        onRestore = onRestore,
        onDeleteForever = onDeleteForever,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun NoteCard(
    item: NoteSummaryWithTags,
    isGrid: Boolean,
    isTrash: Boolean,
    resolveThumbnail: (String) -> File,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onMoveToFolder: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDeleteForever: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    highlightQuery: String = "",
    onLongClick: (() -> Unit)? = null,
    onTogglePinned: () -> Unit = {},
    onTagClick: (String) -> Unit = {},
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val note = item.note
    val context = LocalContext.current
    val imageRequest = remember(note.previewImageId, isGrid) {
        note.previewImageId?.let { imgId ->
            ImageRequest.Builder(context)
                .data(resolveThumbnail(imgId))
                .size(if (isGrid) 480 else 192)
                .crossfade(true)
                .build()
        }
    }

    val highlightBg = MaterialTheme.colorScheme.tertiaryContainer
    val highlightFg = MaterialTheme.colorScheme.onTertiaryContainer
    val titleText = note.title.ifBlank { "Untitled note" }
    val annotatedTitle = remember(titleText, highlightQuery, highlightBg, highlightFg) {
        highlightQueryText(titleText, highlightQuery, highlightBg, highlightFg)
    }
    val annotatedSnippet = remember(note.snippet, highlightQuery, highlightBg, highlightFg) {
        highlightQueryText(note.snippet, highlightQuery, highlightBg, highlightFg)
    }

    val cardShape = RoundedCornerShape(16.dp)
    val cardBorder = if (isSelected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    }
    val cardContainerColor = if (isSelected) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }

    Card(
        shape = cardShape,
        border = cardBorder,
        colors = CardDefaults.cardColors(containerColor = cardContainerColor),
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
    ) {
        Column(modifier = Modifier.padding(if (isGrid) 12.dp else 14.dp)) {
            if (isGrid && imageRequest != null) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = "Note thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.5f)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    if (note.imageCount > 1) {
                        ImageCountPill(
                            count = note.imageCount,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        if (note.isPinned) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = "Pinned",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Text(
                            text = annotatedTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = if (isGrid) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (note.snippet.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = annotatedSnippet,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (isGrid) 4 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (!isGrid && imageRequest != null) {
                    Spacer(modifier = Modifier.width(12.dp))
                    Box {
                        AsyncImage(
                            model = imageRequest,
                            contentDescription = "Note thumbnail",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        if (note.imageCount > 1) {
                            ImageCountPill(
                                count = note.imageCount,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp),
                            )
                        }
                    }
                }
            }

            if (item.tags.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val visibleTags = item.tags.take(3)
                    val overflowCount = (item.tags.size - visibleTags.size).coerceAtLeast(0)
                    visibleTags.forEach { tag ->
                        AssistChip(
                            onClick = { onTagClick(tag.id) },
                            shape = RoundedCornerShape(8.dp),
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            border = AssistChipDefaults.assistChipBorder(
                                enabled = true,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                            ),
                            label = {
                                Text(
                                    text = "#${tag.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            modifier = Modifier.height(26.dp),
                        )
                    }
                    if (overflowCount > 0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.height(26.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            ) {
                                Text(
                                    text = "+$overflowCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatRelativeTimestamp(note.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (isTrash) {
                    Row {
                        IconButton(
                            onClick = onRestore,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                Icons.Outlined.RestoreFromTrash,
                                contentDescription = "Restore",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = onDeleteForever,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                Icons.Outlined.DeleteForever,
                                contentDescription = "Delete forever",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                imageVector = if (note.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                contentDescription = "Toggle favorite",
                                tint = if (note.isFavorite) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(
                                    Icons.Outlined.MoreVert,
                                    contentDescription = "Note actions",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (note.isPinned) "Unpin" else "Pin") },
                                    onClick = {
                                        menuExpanded = false
                                        onTogglePinned()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Move to folder") },
                                    onClick = {
                                        menuExpanded = false
                                        onMoveToFolder()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Move to Trash") },
                                    onClick = {
                                        menuExpanded = false
                                        onTrash()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImageCountPill(
    count: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Image,
            contentDescription = "$count images",
            tint = Color.White,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
        )
    }
}

@Composable
fun FolderPickerDialog(
    folders: List<FolderEntity>,
    onDismiss: () -> Unit,
    onSelectFolder: (String?) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to folder") },
        text = {
            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectFolder(null) }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("No folder (All Notes)", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                items(folders, key = { it.id }) { folder ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectFolder(folder.id) }
                            .padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Folder, contentDescription = null)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(folder.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun TagPickerDialog(
    tags: List<TagEntity>,
    onDismiss: () -> Unit,
    onSelectTag: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add tag") },
        text = {
            if (tags.isEmpty()) {
                Text(
                    text = "No tags yet. Create a tag from the navigation drawer first.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    items(tags, key = { it.id }) { tag ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectTag(tag.id) }
                                .padding(vertical = 12.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = null)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text("#${tag.name}", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun EmptyStateView(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onCreateNote: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (onCreateNote != null) {
                Spacer(modifier = Modifier.height(18.dp))
                FilledTonalButton(onClick = onCreateNote) {
                    Icon(
                        imageVector = Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New note")
                }
            }
        }
    }
}

private fun highlightQueryText(
    text: String,
    query: String,
    highlightBg: Color,
    highlightFg: Color,
): AnnotatedString {
    val tokens = query
        .trim()
        .removePrefix("#")
        .split(Regex("\\s+"))
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    if (tokens.isEmpty() || text.isEmpty()) {
        return AnnotatedString(text)
    }
    return buildAnnotatedString {
        append(text)
        val lowerText = text.lowercase(Locale.getDefault())
        val highlightStyle = SpanStyle(
            background = highlightBg,
            color = highlightFg,
            fontWeight = FontWeight.SemiBold,
        )
        for (token in tokens) {
            val lowerToken = token.lowercase(Locale.getDefault())
            var startIndex = lowerText.indexOf(lowerToken, startIndex = 0)
            while (startIndex >= 0) {
                addStyle(highlightStyle, startIndex, startIndex + lowerToken.length)
                startIndex = lowerText.indexOf(lowerToken, startIndex = startIndex + lowerToken.length)
            }
        }
    }
}

private fun formatRelativeTimestamp(
    millis: Long,
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val diff = nowMillis - millis
    val instant = Instant.ofEpochMilli(millis)
    val dateTime = instant.atZone(zoneId)
    val nowDateTime = Instant.ofEpochMilli(nowMillis).atZone(zoneId)

    return when {
        diff < 60_000L -> "Just now"
        diff < 3_600_000L -> "${diff / 60_000L}m ago"
        diff < 86_400_000L && dateTime.toLocalDate() == nowDateTime.toLocalDate() ->
            "${diff / 3_600_000L}h ago"
        dateTime.toLocalDate() == nowDateTime.toLocalDate().minusDays(1) -> "Yesterday"
        dateTime.year == nowDateTime.year ->
            SAME_YEAR_DATE_FORMATTER.withLocale(Locale.getDefault()).format(dateTime)
        else ->
            OTHER_YEAR_DATE_FORMATTER.withLocale(Locale.getDefault()).format(dateTime)
    }
}
