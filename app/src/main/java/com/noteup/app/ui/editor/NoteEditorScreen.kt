package com.noteup.app.ui.editor

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.prefs.ThemeMode
import com.noteup.app.editor.FindMatchState
import com.noteup.app.editor.NoteEditorController
import com.noteup.app.editor.NoteWebEditor
import com.noteup.app.editor.WebViewPool
import com.noteup.app.editor.toEditorThemeTokens
import com.noteup.app.ui.home.FolderPickerDialog
import com.noteup.app.ui.viewer.FullscreenImageDialog
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteEditorScreen(
    viewModel: NoteEditorViewModel,
    themeMode: ThemeMode,
    onNavigateBack: () -> Unit,
    webViewPool: WebViewPool? = null,
) {
    val noteWithTags by viewModel.noteWithTags.collectAsStateWithLifecycle()
    val allFolders by viewModel.allFolders.collectAsStateWithLifecycle()
    val allTags by viewModel.allTags.collectAsStateWithLifecycle()
    val title by viewModel.title.collectAsStateWithLifecycle()
    val initialContentJson by viewModel.initialContentJson.collectAsStateWithLifecycle()
    val selectionState by viewModel.selectionState.collectAsStateWithLifecycle()
    val isImportingImage by viewModel.isImportingImage.collectAsStateWithLifecycle()
    val findMatchState by viewModel.findMatchState.collectAsStateWithLifecycle()
    val imageCount by viewModel.imageCount.collectAsStateWithLifecycle()

    val controller = remember { NoteEditorController() }
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    var isFormattingExpanded by remember { mutableStateOf(false) }
    var overflowExpanded by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }
    var showTagPicker by remember { mutableStateOf(false) }
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showNoteInfoDialog by remember { mutableStateOf(false) }
    var fullscreenImageFile by remember { mutableStateOf<File?>(null) }
    var pendingCameraTarget by remember { mutableStateOf<Pair<Uri, File>?>(null) }

    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = MaterialTheme.colorScheme
    val editorThemeTokens = remember(colorScheme, isDark) {
        colorScheme.toEditorThemeTokens(isDark = isDark)
    }

    // Load initial DB JSON on first boot, or latest in-memory JSON after rotation re-attach.
    LaunchedEffect(initialContentJson) {
        val contentToLoad = viewModel.latestContentForAttach() ?: initialContentJson
        contentToLoad?.let { json ->
            controller.setContent(json)
        }
    }

    // Flush note content whenever leaving background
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

    val closeFindBar = {
        showFindBar = false
        findQuery = ""
        controller.execCommand("clearFind", null)
        viewModel.onFindResults(FindMatchState())
    }

    val saveAndNavigateBack = {
        controller.flushContent { payload ->
            viewModel.persistOrDiscardOnExit(
                flushedPayload = payload,
                onFinished = onNavigateBack,
            )
        }
    }

    BackHandler(enabled = showFindBar, onBack = closeFindBar)
    BackHandler(enabled = !showFindBar, onBack = saveAndNavigateBack)

    // Multi-photo Android Photo Picker (up to 10 images)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10),
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importImages(
                uris = uris,
                onEachImported = { imported ->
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

    // Camera capture launcher
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val target = pendingCameraTarget
        pendingCameraTarget = null
        if (success && target != null) {
            viewModel.importImage(
                uri = target.first,
                onImported = { imported ->
                    target.second.delete()
                    controller.insertImage(
                        imageId = imported.id,
                        assetUrl = imported.webAssetUrl,
                        aspectRatio = imported.aspectRatio,
                    )
                },
                onError = { message ->
                    target.second.delete()
                    scope.launch { snackbarHostState.showSnackbar(message) }
                },
            )
        } else {
            target?.second?.delete()
        }
    }

    val launchCameraCapture: () -> Unit = {
        val target = runCatching { viewModel.createCameraCaptureTarget() }.getOrNull()
        if (target != null) {
            pendingCameraTarget = target
            runCatching { cameraLauncher.launch(target.first) }.onFailure {
                target.second.delete()
                pendingCameraTarget = null
                scope.launch { snackbarHostState.showSnackbar("Camera unavailable") }
            }
        } else {
            scope.launch { snackbarHostState.showSnackbar("Could not prepare camera capture") }
        }
    }

    val openSelectedImagePreview: () -> Unit = {
        val selectedImgId = selectionState.selectedImageId
        if (!selectedImgId.isNullOrBlank()) {
            val file = viewModel.resolveImageFile(selectedImgId)
            if (file.exists()) {
                fullscreenImageFile = file
            } else {
                scope.launch { snackbarHostState.showSnackbar("Image file not found") }
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    title = {
                        if (selectionState.wordCount > 0 || selectionState.charCount > 0) {
                            Text(
                                text = "${selectionState.wordCount}w · ${selectionState.charCount}c",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            )
                        }
                    },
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
                                onClick = openSelectedImagePreview,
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
                            val isPinned = noteWithTags?.note?.isPinned == true
                            DropdownMenu(
                                expanded = overflowExpanded,
                                onDismissRequest = { overflowExpanded = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (isPinned) "Unpin note" else "Pin note") },
                                    onClick = {
                                        overflowExpanded = false
                                        viewModel.togglePinned()
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Find in note") },
                                    onClick = {
                                        overflowExpanded = false
                                        showFindBar = true
                                    },
                                )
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
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Export as PDF") },
                                    onClick = {
                                        overflowExpanded = false
                                        val started = controller.printToPdf(
                                            context = context,
                                            jobName = title.trim().ifBlank { "NoteUp Note" },
                                        )
                                        if (!started) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Unable to start PDF export")
                                            }
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Share as Markdown") },
                                    onClick = {
                                        overflowExpanded = false
                                        controller.exportMarkdown { markdown ->
                                            val trimmedTitle = title.trim()
                                            val fullText = buildString {
                                                if (trimmedTitle.isNotEmpty()) {
                                                    append("# ")
                                                    append(trimmedTitle)
                                                    if (markdown.isNotBlank()) {
                                                        append("\n\n")
                                                    }
                                                }
                                                append(markdown)
                                            }.ifBlank { "Untitled note" }
                                            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                if (trimmedTitle.isNotEmpty()) {
                                                    putExtra(Intent.EXTRA_SUBJECT, trimmedTitle)
                                                }
                                                putExtra(Intent.EXTRA_TEXT, fullText)
                                            }
                                            runCatching {
                                                context.startActivity(
                                                    Intent.createChooser(shareIntent, "Share as Markdown"),
                                                )
                                            }.onFailure {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Unable to share note")
                                                }
                                            }
                                        }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("Note info") },
                                    onClick = {
                                        overflowExpanded = false
                                        showNoteInfoDialog = true
                                    },
                                )
                                HorizontalDivider()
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

                // Subtle progress bar while decoding/encoding imported photos
                AnimatedVisibility(visible = isImportingImage) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                    )
                }

                // Collapsible Find in Note bar
                AnimatedVisibility(visible = showFindBar) {
                    FindInNoteBar(
                        query = findQuery,
                        matchState = findMatchState,
                        onQueryChange = { next ->
                            findQuery = next
                            if (next.isEmpty()) {
                                controller.execCommand("clearFind", null)
                                viewModel.onFindResults(FindMatchState())
                            } else {
                                controller.execCommand("findQuery", next)
                            }
                        },
                        onPrev = { controller.execCommand("findPrev", null) },
                        onNext = { controller.execCommand("findNext", null) },
                        onClose = closeFindBar,
                    )
                }
            }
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
                onCameraClick = launchCameraCapture,
                onInsertLinkClick = { showLinkDialog = true },
                onPreviewSelectedImage = openSelectedImagePreview,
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
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(
                    onNext = { controller.focusEnd() },
                ),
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
                modifier = Modifier.weight(1f),
                webViewPool = webViewPool,
                onDismissKeyboard = {
                    focusManager.clearFocus(force = true)
                    keyboardController?.hide()
                },
                onOpenExternalUrl = { url ->
                    val uri = runCatching { Uri.parse(url) }.getOrNull()
                    val scheme = uri?.scheme?.lowercase()
                    if (uri != null && scheme in setOf("http", "https", "mailto")) {
                        runCatching {
                            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        }.onFailure {
                            scope.launch { snackbarHostState.showSnackbar("Unable to open link") }
                        }
                    }
                },
                onImagePasted = { bytes, _ ->
                    viewModel.importPastedImage(
                        bytes = bytes,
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
                },
                onFindResults = viewModel::onFindResults,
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

    if (showLinkDialog) {
        LinkInsertDialog(
            hasExistingLink = selectionState.link,
            onApply = { rawUrl ->
                showLinkDialog = false
                val trimmed = rawUrl.trim()
                if (trimmed.isEmpty()) {
                    controller.execCommand("setLink", "")
                } else {
                    val lower = trimmed.lowercase()
                    val normalized = if (
                        lower.startsWith("http://") ||
                        lower.startsWith("https://") ||
                        lower.startsWith("mailto:")
                    ) {
                        trimmed
                    } else {
                        "https://$trimmed"
                    }
                    controller.execCommand("setLink", normalized)
                }
            },
            onRemove = {
                showLinkDialog = false
                controller.execCommand("setLink", "")
            },
            onDismiss = { showLinkDialog = false },
        )
    }

    if (showNoteInfoDialog) {
        NoteInfoDialog(
            updatedAtMillis = noteWithTags?.note?.updatedAt,
            wordCount = selectionState.wordCount,
            charCount = selectionState.charCount,
            imageCount = imageCount,
            onDismiss = { showNoteInfoDialog = false },
        )
    }

    fullscreenImageFile?.let { file ->
        FullscreenImageDialog(
            imageFile = file,
            onDismiss = { fullscreenImageFile = null },
            onShare = {
                runCatching {
                    val uri = viewModel.shareUriForImage(file)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/webp"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share image"))
                }.onFailure {
                    scope.launch { snackbarHostState.showSnackbar("Unable to share image") }
                }
            },
            onSaveToGallery = {
                viewModel.saveImageToGallery(file) { result ->
                    scope.launch {
                        result.onSuccess {
                            snackbarHostState.showSnackbar("Saved to Pictures/NoteUp")
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar(err.message ?: "Could not save image")
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun FindInNoteBar(
    query: String,
    matchState: FindMatchState,
    onQueryChange: (String) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text("Find in note…") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onNext() }),
                    modifier = Modifier.weight(1f),
                )
                if (query.isNotEmpty()) {
                    val displayActive = if (matchState.total > 0) matchState.activeIndex + 1 else 0
                    Text(
                        text = "$displayActive/${matchState.total}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                IconButton(
                    onClick = onPrev,
                    enabled = matchState.total > 0,
                ) {
                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Previous match")
                }
                IconButton(
                    onClick = onNext,
                    enabled = matchState.total > 0,
                ) {
                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Next match")
                }
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close find")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }
    }
}

@Composable
private fun LinkInsertDialog(
    hasExistingLink: Boolean,
    onApply: (String) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var urlInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (hasExistingLink) "Edit link" else "Insert link") },
        text = {
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                placeholder = { Text("https://example.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (urlInput.trim().isNotEmpty()) {
                            onApply(urlInput)
                        }
                    },
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onApply(urlInput) },
                enabled = urlInput.trim().isNotEmpty(),
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (hasExistingLink) {
                    TextButton(onClick = onRemove) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
    )
}

@Composable
private fun NoteInfoDialog(
    updatedAtMillis: Long?,
    wordCount: Int,
    charCount: Int,
    imageCount: Int,
    onDismiss: () -> Unit,
) {
    val formattedUpdated = remember(updatedAtMillis) {
        if (updatedAtMillis != null && updatedAtMillis > 0L) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(updatedAtMillis))
        } else {
            "Just now"
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Note info") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NoteInfoRow(label = "Last edited", value = formattedUpdated)
                NoteInfoRow(label = "Words", value = wordCount.toString())
                NoteInfoRow(label = "Characters", value = charCount.toString())
                NoteInfoRow(label = "Images", value = imageCount.toString())
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun NoteInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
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

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                ) {
                    items(allTags, key = { it.id }) { tag ->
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
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}
