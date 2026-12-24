package com.noteup.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.NoteWithTags
import com.noteup.app.data.prefs.NotesViewMode
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenNote: (String) -> Unit,
) {
    val filter by viewModel.filter.collectAsState()
    val notes by viewModel.notes.collectAsState()
    val folders by viewModel.folders.collectAsState()
    val trashedFolders by viewModel.trashedFolders.collectAsState()
    val tags by viewModel.tags.collectAsState()
    val viewMode by viewModel.viewMode.collectAsState()
    val themeMode by viewModel.themeMode.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val isSearchActive by viewModel.isSearchActive.collectAsState()

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var showEmptyTrashConfirm by remember { mutableStateOf(false) }
    var moveFolderTargetNoteId by remember { mutableStateOf<String?>(null) }

    val screenTitle = when (val f = filter) {
        NoteFilter.AllNotes -> "All Notes"
        NoteFilter.Favorites -> "Favorites"
        NoteFilter.Trash -> "Trash"
        is NoteFilter.Folder -> folders.firstOrNull { it.id == f.folderId }?.name ?: "Folder"
        is NoteFilter.Tag -> tags.firstOrNull { it.id == f.tagId }?.let { "#${it.name}" } ?: "Tag"
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            NoteUpDrawerContent(
                activeFilter = filter,
                folders = folders,
                tags = tags,
                themeMode = themeMode,
                onSelectFilter = { next ->
                    viewModel.selectFilter(next)
                    scope.launch { drawerState.close() }
                },
                onCreateFolder = viewModel::createFolder,
                onRenameFolder = viewModel::renameFolder,
                onDeleteFolder = viewModel::softDeleteFolder,
                onCreateTag = viewModel::createTag,
                onDeleteTag = viewModel::deleteTag,
                onThemeModeChange = viewModel::setThemeMode,
            )
        },
    ) {
        val topBarColors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        )
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                if (isSearchActive) {
                    TopAppBar(
                        colors = topBarColors,
                        title = {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = viewModel::updateSearchQuery,
                                placeholder = { Text("Search notes, text, or tags…") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = { viewModel.setSearchActive(false) }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Close search")
                            }
                        },
                    )
                } else {
                    TopAppBar(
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
                            IconButton(onClick = { scope.launch { drawerState.open() } }) {
                                Icon(
                                    Icons.Outlined.Menu,
                                    contentDescription = "Open navigation",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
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
            },
            floatingActionButton = {
                if (filter !is NoteFilter.Trash) {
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
                if (filter is NoteFilter.Trash) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    ) {
                        Text(
                            text = "Items in Trash are permanently deleted after 30 days.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                    if (trashedFolders.isNotEmpty()) {
                        TrashedFoldersSection(
                            folders = trashedFolders,
                            onRestore = viewModel::restoreFolder,
                            onDeleteForever = viewModel::hardDeleteFolder,
                        )
                    }
                }

                if (notes.isEmpty() && (filter !is NoteFilter.Trash || trashedFolders.isEmpty())) {
                    EmptyStateView(
                        title = when {
                            isSearchActive -> "No matching notes"
                            filter is NoteFilter.Trash -> "Trash is empty"
                            filter is NoteFilter.Favorites -> "No favorite notes"
                            else -> "No notes yet"
                        },
                        subtitle = when {
                            isSearchActive -> "Try a different keyword or tag name."
                            filter is NoteFilter.Trash -> "Deleted notes and folders appear here for 30 days."
                            else -> "Tap + to create a note with rich formatting and wrappable images."
                        },
                    )
                } else if (viewMode == NotesViewMode.GRID && filter !is NoteFilter.Trash) {
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 88.dp),
                        verticalItemSpacing = 10.dp,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(notes, key = { it.note.id }) { item ->
                            NoteCard(
                                item = item,
                                isGrid = true,
                                isTrash = false,
                                resolveThumbnail = viewModel::resolveThumbnailFile,
                                onClick = { onOpenNote(item.note.id) },
                                onToggleFavorite = { viewModel.toggleFavorite(item.note.id) },
                                onMoveToFolder = { moveFolderTargetNoteId = item.note.id },
                                onTrash = { viewModel.softDeleteNote(item.note.id) },
                                onRestore = {},
                                onDeleteForever = {},
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(notes, key = { it.note.id }) { item ->
                            val isTrash = filter is NoteFilter.Trash
                            NoteCard(
                                item = item,
                                isGrid = false,
                                isTrash = isTrash,
                                resolveThumbnail = viewModel::resolveThumbnailFile,
                                onClick = { if (!isTrash) onOpenNote(item.note.id) },
                                onToggleFavorite = { viewModel.toggleFavorite(item.note.id) },
                                onMoveToFolder = { moveFolderTargetNoteId = item.note.id },
                                onTrash = { viewModel.softDeleteNote(item.note.id) },
                                onRestore = { viewModel.restoreNote(item.note.id) },
                                onDeleteForever = { viewModel.hardDeleteNote(item.note.id) },
                            )
                        }
                    }
                }
            }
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
}

@Composable
private fun TrashedFoldersSection(
    folders: List<FolderEntity>,
    onRestore: (String) -> Unit,
    onDeleteForever: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "Trashed Folders",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        folders.forEach { folder ->
            Card(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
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
                    IconButton(onClick = { onRestore(folder.id) }) {
                        Icon(Icons.Outlined.RestoreFromTrash, contentDescription = "Restore folder")
                    }
                    IconButton(onClick = { onDeleteForever(folder.id) }) {
                        Icon(
                            Icons.Outlined.DeleteForever,
                            contentDescription = "Delete folder forever",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    var menuExpanded by remember { mutableStateOf(false) }
    val note = item.note
    val thumbFile = remember(note.previewImageId) {
        note.previewImageId?.let { resolveThumbnail(it) }?.takeIf { it.exists() }
    }

    Card(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(if (isGrid) 12.dp else 14.dp)) {
            if (isGrid && thumbFile != null) {
                AsyncImage(
                    model = thumbFile,
                    contentDescription = "Note thumbnail",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1.5f)
                        .clip(RoundedCornerShape(10.dp)),
                )
                Spacer(modifier = Modifier.height(10.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = note.title.ifBlank { "Untitled note" },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (isGrid) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (note.plainText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = note.plainText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (isGrid) 4 else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (!isGrid && thumbFile != null) {
                    Spacer(modifier = Modifier.width(12.dp))
                    AsyncImage(
                        model = thumbFile,
                        contentDescription = "Note thumbnail",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                }
            }

            if (item.tags.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    item.tags.take(3).forEach { tag ->
                        AssistChip(
                            onClick = {},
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
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = formatTimestamp(note.updatedAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (isTrash) {
                    Row {
                        IconButton(onClick = onRestore, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Outlined.RestoreFromTrash,
                                contentDescription = "Restore",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(onClick = onDeleteForever, modifier = Modifier.size(32.dp)) {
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
                        IconButton(onClick = onToggleFavorite, modifier = Modifier.size(32.dp)) {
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
                                modifier = Modifier.size(32.dp),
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
private fun EmptyStateView(title: String, subtitle: String) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatTimestamp(millis: Long): String {
    val formatter = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
    return formatter.format(Date(millis))
}
