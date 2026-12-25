package com.noteup.app.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemColors
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.noteup.app.R
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.prefs.ThemeMode

@Composable
fun NoteUpDrawerContent(
    activeFilter: NoteFilter,
    folders: List<FolderEntity>,
    tags: List<TagEntity>,
    themeMode: ThemeMode,
    onSelectFilter: (NoteFilter) -> Unit,
    onCreateFolder: (name: String, parentId: String?) -> Unit,
    onRenameFolder: (folderId: String, newName: String) -> Unit,
    onDeleteFolder: (folderId: String) -> Unit,
    onCreateTag: (name: String) -> Unit,
    onDeleteTag: (tagId: String) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    activeNoteCount: Int = 0,
    favoriteNoteCount: Int = 0,
    trashedNoteCount: Int = 0,
    folderNoteCounts: Map<String, Int> = emptyMap(),
    tagNoteCounts: Map<String, Int> = emptyMap(),
    onExportBackup: (() -> Unit)? = null,
    onImportBackup: (() -> Unit)? = null,
    isPermanent: Boolean = false,
) {
    var expandedFolderIds by remember { mutableStateOf(setOf<String>()) }
    var createFolderParentId by remember { mutableStateOf<String?>(null) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FolderEntity?>(null) }
    var showCreateTagDialog by remember { mutableStateOf(false) }
    var deleteTagTarget by remember { mutableStateOf<TagEntity?>(null) }

    val folderTree = remember(folders, expandedFolderIds) {
        HomeViewModel.buildFolderTree(folders, expandedFolderIds)
    }

    val primaryNavColors = NavigationDrawerItemDefaults.colors(
        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val itemNavColors = NavigationDrawerItemDefaults.colors(
        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurface,
    )
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)

    val sheetContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(vertical = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_noteup_badge),
                    contentDescription = "NoteUp logo",
                    modifier = Modifier.size(30.dp),
                )
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "NoteUp",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "v1.1.0",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp),
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
            ) {
                item {
                    val allSelected = activeFilter is NoteFilter.AllNotes
                    val favSelected = activeFilter is NoteFilter.Favorites
                    val trashSelected = activeFilter is NoteFilter.Trash

                    NavigationDrawerItem(
                        label = {
                            Text(
                                text = "All Notes",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (allSelected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        },
                        icon = { Icon(Icons.Outlined.Description, contentDescription = null) },
                        badge = if (activeNoteCount > 0) {
                            { DrawerCountBadge(count = activeNoteCount, selected = allSelected) }
                        } else {
                            null
                        },
                        selected = allSelected,
                        onClick = { onSelectFilter(NoteFilter.AllNotes) },
                        colors = primaryNavColors,
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .height(48.dp),
                    )
                    NavigationDrawerItem(
                        label = {
                            Text(
                                text = "Favorites",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (favSelected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        },
                        icon = { Icon(Icons.Outlined.StarOutline, contentDescription = null) },
                        badge = if (favoriteNoteCount > 0) {
                            { DrawerCountBadge(count = favoriteNoteCount, selected = favSelected) }
                        } else {
                            null
                        },
                        selected = favSelected,
                        onClick = { onSelectFilter(NoteFilter.Favorites) },
                        colors = primaryNavColors,
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .height(48.dp),
                    )
                    NavigationDrawerItem(
                        label = {
                            Text(
                                text = "Trash",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (trashSelected) FontWeight.SemiBold else FontWeight.Medium,
                            )
                        },
                        icon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                        badge = if (trashedNoteCount > 0) {
                            { DrawerCountBadge(count = trashedNoteCount, selected = trashSelected) }
                        } else {
                            null
                        },
                        selected = trashSelected,
                        onClick = { onSelectFilter(NoteFilter.Trash) },
                        colors = primaryNavColors,
                        modifier = Modifier
                            .padding(NavigationDrawerItemDefaults.ItemPadding)
                            .height(48.dp),
                    )
                    HorizontalDivider(
                        color = dividerColor,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 16.dp),
                    )
                }

                // Folders section header
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Folders",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(
                            onClick = {
                                createFolderParentId = null
                                showCreateFolderDialog = true
                            },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                Icons.Outlined.CreateNewFolder,
                                contentDescription = "New folder",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                if (folderTree.isEmpty()) {
                    item {
                        Text(
                            text = "No folders yet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    items(folderTree, key = { it.folder.id }) { item ->
                        FolderTreeRow(
                            item = item,
                            noteCount = folderNoteCounts[item.folder.id] ?: 0,
                            isSelected = (activeFilter as? NoteFilter.Folder)?.folderId == item.folder.id,
                            isExpanded = item.folder.id in expandedFolderIds,
                            colors = itemNavColors,
                            onSelect = { onSelectFilter(NoteFilter.Folder(item.folder.id)) },
                            onToggleExpand = {
                                expandedFolderIds = if (item.folder.id in expandedFolderIds) {
                                    expandedFolderIds - item.folder.id
                                } else {
                                    expandedFolderIds + item.folder.id
                                }
                            },
                            onCreateSubfolder = {
                                expandedFolderIds = expandedFolderIds + item.folder.id
                                createFolderParentId = item.folder.id
                                showCreateFolderDialog = true
                            },
                            onRename = { renameTarget = item.folder },
                            onDelete = { onDeleteFolder(item.folder.id) },
                        )
                    }
                }

                item {
                    HorizontalDivider(
                        color = dividerColor,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 16.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Tags",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        IconButton(
                            onClick = { showCreateTagDialog = true },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = "New tag",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                if (tags.isEmpty()) {
                    item {
                        Text(
                            text = "No tags yet",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                        )
                    }
                } else {
                    items(tags, key = { it.id }) { tag ->
                        var tagMenuExpanded by remember { mutableStateOf(false) }
                        val tagSelected = (activeFilter as? NoteFilter.Tag)?.tagId == tag.id
                        val tagCount = tagNoteCounts[tag.id] ?: 0
                        NavigationDrawerItem(
                            label = {
                                Text(
                                    text = "#${tag.name}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (tagSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            icon = { Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = null) },
                            badge = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (tagCount > 0) {
                                        DrawerCountBadge(count = tagCount, selected = tagSelected)
                                    }
                                    Box {
                                        IconButton(
                                            onClick = { tagMenuExpanded = true },
                                            modifier = Modifier.minimumInteractiveComponentSize(),
                                        ) {
                                            Icon(
                                                Icons.Outlined.MoreVert,
                                                contentDescription = "Tag options for #${tag.name}",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = tagMenuExpanded,
                                            onDismissRequest = { tagMenuExpanded = false },
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Delete tag") },
                                                onClick = {
                                                    tagMenuExpanded = false
                                                    deleteTagTarget = tag
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                            selected = tagSelected,
                            onClick = { onSelectFilter(NoteFilter.Tag(tag.id)) },
                            colors = itemNavColors,
                            modifier = Modifier
                                .padding(NavigationDrawerItemDefaults.ItemPadding)
                                .height(48.dp),
                        )
                    }
                }
            }

            if (onExportBackup != null || onImportBackup != null) {
                HorizontalDivider(
                    color = dividerColor,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = "Backup & Restore",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (onExportBackup != null) {
                            OutlinedButton(
                                onClick = onExportBackup,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    Icons.Outlined.FileUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Export", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        if (onImportBackup != null) {
                            OutlinedButton(
                                onClick = onImportBackup,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    Icons.Outlined.FileDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Import", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            HorizontalDivider(
                color = dividerColor,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            // Theme selector (Material You System / Light / Dark)
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = "Appearance",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                val modes = listOf(
                    Triple(ThemeMode.SYSTEM, Icons.Outlined.BrightnessAuto, "Follow system theme"),
                    Triple(ThemeMode.LIGHT, Icons.Outlined.LightMode, "Light theme"),
                    Triple(ThemeMode.DARK, Icons.Outlined.DarkMode, "Dark theme"),
                )
                val segColors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    activeBorderColor = MaterialTheme.colorScheme.outline,
                    inactiveBorderColor = MaterialTheme.colorScheme.outline,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { index, (mode, icon, accessibleLabel) ->
                        SegmentedButton(
                            selected = themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                            colors = segColors,
                            icon = {},
                            modifier = Modifier.semantics {
                                contentDescription = accessibleLabel
                            },
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = mode.name,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (isPermanent) {
        PermanentDrawerSheet(
            modifier = Modifier.width(308.dp),
            drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            sheetContent()
        }
    } else {
        ModalDrawerSheet(
            modifier = Modifier.width(308.dp),
            drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
            drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            sheetContent()
        }
    }

    if (showCreateFolderDialog) {
        TextInputDialog(
            title = if (createFolderParentId == null) "New Folder" else "New Subfolder",
            placeholder = "Folder name",
            confirmText = "Create",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                showCreateFolderDialog = false
                onCreateFolder(name, createFolderParentId)
            },
        )
    }

    renameTarget?.let { target ->
        TextInputDialog(
            title = "Rename Folder",
            initialValue = target.name,
            placeholder = "Folder name",
            confirmText = "Save",
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                renameTarget = null
                onRenameFolder(target.id, name)
            },
        )
    }

    if (showCreateTagDialog) {
        TextInputDialog(
            title = "New Tag",
            placeholder = "e.g. recipes, work",
            confirmText = "Create",
            onDismiss = { showCreateTagDialog = false },
            onConfirm = { name ->
                showCreateTagDialog = false
                onCreateTag(name)
            },
        )
    }

    deleteTagTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTagTarget = null },
            title = { Text("Delete #${target.name}?") },
            text = {
                Text(
                    "This permanently deletes #${target.name} and removes it from all notes. " +
                        "Your notes will not be deleted.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = target.id
                        deleteTagTarget = null
                        onDeleteTag(id)
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTagTarget = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun DrawerCountBadge(
    count: Int,
    selected: Boolean,
) {
    Text(
        text = count.toString(),
        style = MaterialTheme.typography.labelMedium,
        color = if (selected) {
            MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier.padding(end = 4.dp),
    )
}

@Composable
private fun FolderTreeRow(
    item: FolderTreeItem,
    noteCount: Int,
    isSelected: Boolean,
    isExpanded: Boolean,
    colors: NavigationDrawerItemColors,
    onSelect: () -> Unit,
    onToggleExpand: () -> Unit,
    onCreateSubfolder: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val indent = (item.depth * 14).dp

    NavigationDrawerItem(
        label = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = indent),
            ) {
                if (item.hasChildren) {
                    IconButton(
                        onClick = onToggleExpand,
                        modifier = Modifier
                            .size(40.dp)
                            .minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            imageVector = if (isExpanded) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                            contentDescription = if (isExpanded) "Collapse" else "Expand",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(40.dp))
                }
                Icon(
                    imageVector = Icons.Outlined.Folder,
                    contentDescription = null,
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = item.folder.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        badge = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (noteCount > 0) {
                    DrawerCountBadge(count = noteCount, selected = isSelected)
                }
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.minimumInteractiveComponentSize(),
                    ) {
                        Icon(
                            Icons.Outlined.MoreVert,
                            contentDescription = "Folder actions for ${item.folder.name}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("New subfolder") },
                            onClick = {
                                menuExpanded = false
                                onCreateSubfolder()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Move to Trash") },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        },
        selected = isSelected,
        onClick = onSelect,
        colors = colors,
        modifier = Modifier
            .padding(NavigationDrawerItemDefaults.ItemPadding)
            .height(48.dp),
    )
}

@Composable
fun TextInputDialog(
    title: String,
    initialValue: String = "",
    placeholder: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember(initialValue) { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                placeholder = { Text(placeholder) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value) },
                enabled = value.trim().isNotEmpty(),
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
