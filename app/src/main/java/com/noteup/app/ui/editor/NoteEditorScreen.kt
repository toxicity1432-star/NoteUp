package com.noteup.app.ui.editor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.prefs.ThemeMode
import com.noteup.app.editor.NoteEditorController
import com.noteup.app.editor.NoteWebEditor
import com.noteup.app.editor.toEditorThemeTokens
import com.noteup.app.ui.home.FolderPickerDialog
import com.noteup.app.ui.viewer.FullscreenImageDialog
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteEditorScreen(
    viewModel: NoteEditorViewModel,
    themeMode: ThemeMode,
    onNavigateBack: () -> Unit,
) {
    val noteWithTags by viewModel.noteWithTags.collectAsState()
    val allFolders by viewModel.allFolders.collectAsState()
    val allTags by viewModel.allTags.collectAsState()
    val title by viewModel.title.collectAsState()
    val initialContentJson by viewModel.initialContentJson.collectAsState()
    val selectionState by viewModel.selectionState.collectAsState()

    val controller = remember { NoteEditorController() }
    val snackbarHostState = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    var isFormattingExpanded by remember { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var showTagPicker by remember { mutableStateOf(false) }
    var fullscreenImageFile by remember { mutableStateOf<File?>(null) }

    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = MaterialTheme.colorScheme
    val editorThemeTokens = remember(colorScheme, isDark) {
        colorScheme.toEditorThemeTokens(isDark = isDark)
    }

    LaunchedEffect(initialContentJson) {
        initialContentJson?.let { json ->
            controller.setContent(json)
        }
    }

    // Flush note content whenever leaving background or navigating back
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                controller.flushContent { payload ->
                    viewModel.persistImmediately(payload)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val saveAndNavigateBack = {
        controller.flushContent { payload ->
            viewModel.persistImmediately(
                flushedPayload = payload,
                onSaved = onNavigateBack,
            )
        }
    }

    BackHandler(onBack = saveAndNavigateBack)

    // Android Photo Picker for inserting images from Gallery
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.importImage(
                uri = uri,
                onImported = { imported ->
                    controller.insertImage(
                        imageId = imported.id,
                        assetUrl = imported.webAssetUrl,
                        aspectRatio = imported.aspectRatio,
                    )
                },
                onError = { message ->
                    scope.launch { snackbarHostState.showSnackbar(message) }
                },
            )
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
                title = {},
                navigationIcon = {
                    IconButton(onClick = saveAndNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                },
                actions = {
                    val selectedImgId = selectionState.selectedImageId
                    if (!selectedImgId.isNullOrBlank()) {
                        IconButton(
                            onClick = {
                                val file = viewModel.resolveImageFile(selectedImgId)
                                if (file.exists()) {
                                    fullscreenImageFile = file
                                } else {
                                    scope.launch { snackbarHostState.showSnackbar("Image file not found") }
                                }
                            },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                contentColor = MaterialTheme.colorScheme.primary,
                            ),
                        ) {
                            Icon(
                                Icons.Outlined.OpenInFull,
                                contentDescription = "Preview selected image",
                            )
                        }
                    }
                    val isFav = noteWithTags?.note?.isFavorite == true
                    IconButton(onClick = viewModel::toggleFavorite) {
                        Icon(
                            imageVector = if (isFav) Icons.Filled.Star else Icons.Outlined.StarOutline,
                            contentDescription = "Toggle favorite",
                            tint = if (isFav) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    Box {
                        IconButton(onClick = { overflowExpanded = true }) {
                            Icon(
                                Icons.Outlined.MoreVert,
                                contentDescription = "More options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        DropdownMenu(
                            expanded = overflowExpanded,
                            onDismissRequest = { overflowExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Manage tags") },
                                onClick = {
                                    overflowExpanded = false
                                    showTagPicker = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Move to folder") },
                                onClick = {
                                    overflowExpanded = false
                                    showFolderPicker = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Move to Trash", color = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    overflowExpanded = false
                                    viewModel.moveToTrash(onNavigateBack)
                                },
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            NoteFormattingBottomBar(
                selection = selectionState,
                isFormattingExpanded = isFormattingExpanded,
                onToggleFormatting = { isFormattingExpanded = !isFormattingExpanded },
                onInsertImageClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onCommand = { cmd, arg -> controller.execCommand(cmd, arg) },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Minimalist title input directly above the rich-text canvas
            BasicTextField(
                value = title,
                onValueChange = viewModel::onTitleChanged,
                textStyle = MaterialTheme.typography.headlineSmall.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 6.dp),
                    ) {
                        if (title.isEmpty()) {
                            Text(
                                text = "Title",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                        }
                        innerTextField()
                    }
                },
            )

            // Attached tag chips (only shown if note has tags)
            val attachedTags = noteWithTags?.tags.orEmpty()
            if (attachedTags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 2.dp),
                ) {
                    attachedTags.forEach { tag ->
                        InputChip(
                            selected = false,
                            onClick = { showTagPicker = true },
                            shape = RoundedCornerShape(8.dp),
                            colors = InputChipDefaults.inputChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            border = InputChipDefaults.inputChipBorder(
                                enabled = true,
                                selected = false,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                            ),
                            label = { Text("#${tag.name}", style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.height(26.dp),
                        )
                    }
                }
            }

            // Offline ProseMirror / TipTap rich-text + wrappable-image canvas
            NoteWebEditor(
                controller = controller,
                imageStorage = viewModel.imageStorage,
                themeTokens = editorThemeTokens,
                onDocumentChanged = viewModel::onDocumentChanged,
                onSelectionChanged = viewModel::onSelectionChanged,
                onImagePreviewRequested = { imageId, src ->
                    val byId = imageId.takeIf { it.isNotBlank() }?.let { viewModel.resolveImageFile(it) }
                    val bySrc = src.substringAfterLast('/').takeIf { it.isNotBlank() }
                        ?.let { viewModel.imageStorage.resolveImageFile(it) }
                    val resolved = listOfNotNull(byId, bySrc).firstOrNull { it.exists() }
                    if (resolved != null) {
                        fullscreenImageFile = resolved
                    } else {
                        scope.launch { snackbarHostState.showSnackbar("Unable to open image preview") }
                    }
                },
                onImageDeleted = { /* Document update syncs image references automatically */ },
                onDismissKeyboard = {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (showFolderPicker) {
        FolderPickerDialog(
            folders = allFolders,
            onDismiss = { showFolderPicker = false },
            onSelectFolder = { folderId ->
                showFolderPicker = false
                viewModel.moveToFolder(folderId)
            },
        )
    }

    if (showTagPicker) {
        NoteTagPickerDialog(
            allTags = allTags,
            attachedTagIds = noteWithTags?.tags?.map { it.id }?.toSet().orEmpty(),
            onToggleTag = viewModel::toggleTag,
            onCreateTag = viewModel::createAndAttachTag,
            onDismiss = { showTagPicker = false },
        )
    }

    fullscreenImageFile?.let { file ->
        FullscreenImageDialog(
            imageFile = file,
            onDismiss = { fullscreenImageFile = null },
        )
    }
}

@Composable
private fun NoteTagPickerDialog(
    allTags: List<TagEntity>,
    attachedTagIds: Set<String>,
    onToggleTag: (tagId: String, currentlyAttached: Boolean) -> Unit,
    onCreateTag: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var newTagName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage tags") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newTagName,
                        onValueChange = { newTagName = it },
                        placeholder = { Text("New tag…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            onCreateTag(newTagName)
                            newTagName = ""
                        },
                        enabled = newTagName.trim().isNotEmpty(),
                    ) {
                        Text("Add")
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                allTags.forEach { tag ->
                    val checked = tag.id in attachedTagIds
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleTag(tag.id, checked) }
                            .padding(vertical = 4.dp),
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { onToggleTag(tag.id, checked) },
                        )
                        Text("#${tag.name}", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}
