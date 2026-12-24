package com.noteup.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.activity.ComponentActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.compose.foundation.Image
import coil.Coil
import coil.ImageLoader
import com.noteup.app.data.db.FolderEntity
import com.noteup.app.data.db.NoteEntity
import com.noteup.app.data.db.NoteWithTags
import com.noteup.app.data.db.TagEntity
import com.noteup.app.data.prefs.ThemeMode
import com.noteup.app.editor.SelectionState
import com.noteup.app.ui.editor.NoteFormattingBottomBar
import com.noteup.app.ui.home.NoteCard
import com.noteup.app.ui.home.NoteFilter
import com.noteup.app.ui.home.NoteUpDrawerContent
import com.noteup.app.ui.theme.NoteUpTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xhdpi", application = android.app.Application::class)
class NoteUpDesignScreensTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var thumbMap: Map<String, File>

    @Before
    fun setUpThumbnails() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Coil.setImageLoader(
            ImageLoader.Builder(context)
                .allowHardware(false)
                .build(),
        )
        thumbMap = mapOf(
            "img_kyoto" to createArtworkFile(context, "thumb_kyoto.png", "#991B1B", "#F59E0B", "#451A03", true),
            "img_coffee" to createArtworkFile(context, "thumb_coffee.png", "#78350F", "#FDE68A", "#92400E", false),
            "img_room" to createArtworkFile(context, "thumb_room.png", "#365314", "#ECFCCB", "#A16207", false),
        )
    }

    @Test
    fun rendersHomeListScreenWithThumbnailsAndTagChips() {
        val notes = sampleNotes()
        composeRule.setContent {
            NoteUpTheme(themeMode = ThemeMode.LIGHT, dynamicColor = false) {
                SampleHomeScaffold(
                    notes = notes,
                    isGrid = false,
                    resolveThumb = { id -> thumbMap[id] ?: File("/nonexistent") },
                )
            }
        }

        composeRule.onNodeWithText("All Notes").assertIsDisplayed()
        composeRule.onNodeWithText("Kyoto Autumn Itinerary").assertIsDisplayed()
        composeRule.onNodeWithText("#travel").assertIsDisplayed()
        composeRule.onNodeWithText("#photography").assertIsDisplayed()
        composeRule.onNodeWithText("Q1 Product Roadmap Notes").assertIsDisplayed()
        waitBrieflyForImages()
        captureIfRequested("01_home_list.png")
    }

    @Test
    fun rendersHomeGridScreenWithStaggeredCards() {
        val notes = sampleNotes()
        composeRule.setContent {
            NoteUpTheme(themeMode = ThemeMode.LIGHT, dynamicColor = false) {
                SampleHomeScaffold(
                    notes = notes,
                    isGrid = true,
                    resolveThumb = { id -> thumbMap[id] ?: File("/nonexistent") },
                )
            }
        }

        composeRule.onNodeWithText("All Notes").assertIsDisplayed()
        composeRule.onNodeWithText("Kyoto Autumn Itinerary").assertIsDisplayed()
        composeRule.onNodeWithText("Pour-Over Coffee Ratio Guide").assertIsDisplayed()
        waitBrieflyForImages()
        captureIfRequested("02_home_grid.png")
    }

    @Test
    fun rendersNavigationDrawerOverHomeWithNestedFoldersTagsAndAppearanceToggle() {
        val now = 1_766_536_920_000L
        val folders = listOf(
            FolderEntity(id = "f1", parentId = null, name = "Work", createdAt = now, updatedAt = now),
            FolderEntity(id = "f2", parentId = "f1", name = "Product Specs", createdAt = now, updatedAt = now),
            FolderEntity(id = "f3", parentId = "f1", name = "Meeting Notes", createdAt = now, updatedAt = now),
            FolderEntity(id = "f4", parentId = null, name = "Travel", createdAt = now, updatedAt = now),
            FolderEntity(id = "f5", parentId = "f4", name = "Kyoto 2026", createdAt = now, updatedAt = now),
            FolderEntity(id = "f6", parentId = null, name = "Personal", createdAt = now, updatedAt = now),
        )
        val tags = listOf(
            TagEntity(id = "t1", name = "travel", updatedAt = now),
            TagEntity(id = "t2", name = "coffee", updatedAt = now),
            TagEntity(id = "t3", name = "design", updatedAt = now),
        )
        val notes = sampleNotes()
        var selectedMode = ThemeMode.LIGHT

        composeRule.setContent {
            var mode by remember { mutableStateOf(ThemeMode.LIGHT) }
            val drawerState = rememberDrawerState(initialValue = DrawerValue.Open)
            NoteUpTheme(themeMode = mode, dynamicColor = false) {
                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        NoteUpDrawerContent(
                            activeFilter = NoteFilter.AllNotes,
                            folders = folders,
                            tags = tags,
                            themeMode = mode,
                            onSelectFilter = {},
                            onCreateFolder = { _, _ -> },
                            onRenameFolder = { _, _ -> },
                            onDeleteFolder = {},
                            onCreateTag = {},
                            onDeleteTag = {},
                            onThemeModeChange = {
                                mode = it
                                selectedMode = it
                            },
                        )
                    },
                ) {
                    SampleHomeScaffold(
                        notes = notes,
                        isGrid = false,
                        resolveThumb = { id -> thumbMap[id] ?: File("/nonexistent") },
                    )
                }
            }
        }

        composeRule.onNodeWithText("NoteUp").assertIsDisplayed()
        composeRule.onNodeWithText("Trash").assertIsDisplayed()
        composeRule.onNodeWithText("Work").assertIsDisplayed()
        composeRule.onNodeWithText("Tags").assertIsDisplayed()
        composeRule.onAllNodesWithText("#travel")[0].assertIsDisplayed()
        composeRule.onNodeWithText("Appearance").assertIsDisplayed()

        // Expand nested folders (Travel & Work)
        composeRule.onAllNodesWithContentDescription("Expand")[0].performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription("Expand")[0].performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Product Specs").assertIsDisplayed()
        composeRule.onNodeWithText("Kyoto 2026").assertIsDisplayed()
        waitBrieflyForImages()
        captureIfRequested("03_navigation_drawer.png")

        composeRule.onNodeWithContentDescription("DARK").performClick()
        assertEquals(ThemeMode.DARK, selectedMode)
    }

    @Test
    fun rendersNoteEditorAndTogglesFormattingBar() {
        var boldClicked = false
        val kyotoBmp = android.graphics.BitmapFactory.decodeFile(thumbMap.getValue("img_kyoto").absolutePath)
            .asImageBitmap()

        composeRule.setContent {
            var expanded by remember { mutableStateOf(false) }
            NoteUpTheme(themeMode = ThemeMode.LIGHT, dynamicColor = false) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.surface,
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                            ),
                            title = {},
                            navigationIcon = {
                                IconButton(onClick = {}) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.ArrowBack,
                                        contentDescription = "Back",
                                        tint = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = {},
                                    colors = IconButtonDefaults.iconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                        contentColor = MaterialTheme.colorScheme.primary,
                                    ),
                                ) {
                                    Icon(Icons.Outlined.OpenInFull, contentDescription = "Preview selected image")
                                }
                                IconButton(onClick = {}) {
                                    Icon(
                                        Icons.Filled.Star,
                                        contentDescription = "Toggle favorite",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(onClick = {}) {
                                    Icon(
                                        Icons.Outlined.MoreVert,
                                        contentDescription = "More options",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                        )
                    },
                    bottomBar = {
                        NoteFormattingBottomBar(
                            selection = SelectionState(bold = true, canUndo = true, canRedo = false),
                            isFormattingExpanded = expanded,
                            onToggleFormatting = { expanded = !expanded },
                            onInsertImageClick = {},
                            onCommand = { cmd, _ -> if (cmd == "bold") boldClicked = true },
                        )
                    },
                ) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(horizontal = 18.dp),
                    ) {
                        Text(
                            text = "Kyoto Autumn Itinerary",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(bottom = 12.dp),
                        ) {
                            listOf("#travel", "#photography").forEach { tag ->
                                InputChip(
                                    selected = false,
                                    onClick = {},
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
                                    label = { Text(tag, style = MaterialTheme.typography.labelSmall) },
                                    modifier = Modifier.height(26.dp),
                                )
                            }
                        }

                        // Representative rich-text + left-wrapped selected image preview matching styles.css
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Box(modifier = Modifier.size(width = 160.dp, height = 196.dp)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .border(
                                            width = 2.5.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                            shape = RoundedCornerShape(14.dp),
                                        )
                                        .padding(3.dp)
                                        .clip(RoundedCornerShape(12.dp)),
                                ) {
                                    Image(
                                        bitmap = kyotoBmp,
                                        contentDescription = "Selected wrappable image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp)
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.90f)),
                                    ) {
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = "Delete image",
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                listOf(
                                    Alignment.TopStart to (-5).dp to (-5).dp,
                                    Alignment.TopEnd to 5.dp to (-5).dp,
                                    Alignment.BottomStart to (-5).dp to 5.dp,
                                    Alignment.BottomEnd to 5.dp to 5.dp,
                                ).forEach { (alignAndX, oy) ->
                                    Box(
                                        modifier = Modifier
                                            .align(alignAndX.first)
                                            .offset(x = alignAndX.second, y = oy)
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                            .border(2.5.dp, MaterialTheme.colorScheme.surface, CircleShape),
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = buildAnnotatedString {
                                        append("Arrive at Arashiyama by ")
                                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("7:15 AM") }
                                        append(" before tour buses reach the bamboo path.")
                                    },
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 23.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = buildAnnotatedString {
                                        append("Walk south toward ")
                                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)) {
                                            append("Eikando Temple")
                                        }
                                        append(" for the ")
                                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("maple courtyard") }
                                        append(" views.")
                                    },
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 23.sp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = buildAnnotatedString {
                                append("Reserve late lunch along ")
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Philosopher's Path") }
                                append(", then catch ")
                                withStyle(SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.SemiBold)) {
                                    append("golden hour")
                                }
                                append(" at Kiyomizu-dera's wooden terrace before dusk.")
                            },
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 23.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "Packing & Prep",
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        listOf(
                            "Book JR Haruka airport express ticket" to true,
                            "Pack 35mm prime lens & spare battery" to true,
                            "Confirm ryokan kaiseki dinner time" to false,
                        ).forEach { (label, checked) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(vertical = 3.dp),
                            ) {
                                Icon(
                                    imageVector = if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontSize = 15.sp,
                                        textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (checked) 0.6f else 1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        composeRule.onNodeWithText("Aa").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("H1").assertIsDisplayed()
        composeRule.onNodeWithText("16px").assertIsDisplayed()
        captureIfRequested("04_note_editor.png")

        composeRule.onNodeWithContentDescription("Bold").performClick()
        assertTrue(boldClicked)
    }

    @Composable
    private fun SampleHomeScaffold(
        notes: List<NoteWithTags>,
        isGrid: Boolean,
        resolveThumb: (String) -> File,
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                    title = {
                        Text(text = "All Notes", style = MaterialTheme.typography.titleLarge)
                    },
                    navigationIcon = {
                        IconButton(onClick = {}) {
                            Icon(
                                Icons.Outlined.Menu,
                                contentDescription = "Open navigation",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = {}) {
                            Icon(
                                Icons.Outlined.Search,
                                contentDescription = "Search notes",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = {}) {
                            Icon(
                                imageVector = if (isGrid) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                                contentDescription = "Toggle view",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                )
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = {},
                    shape = RoundedCornerShape(16.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "New note")
                }
            },
        ) { innerPadding ->
            if (isGrid) {
                LazyVerticalStaggeredGrid(
                    columns = StaggeredGridCells.Fixed(2),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 88.dp),
                    verticalItemSpacing = 10.dp,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    items(notes, key = { it.note.id }) { item ->
                        NoteCard(
                            item = item,
                            isGrid = true,
                            isTrash = false,
                            resolveThumbnail = resolveThumb,
                            onClick = {},
                            onToggleFavorite = {},
                            onMoveToFolder = {},
                            onTrash = {},
                            onRestore = {},
                            onDeleteForever = {},
                        )
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    items(notes, key = { it.note.id }) { item ->
                        NoteCard(
                            item = item,
                            isGrid = false,
                            isTrash = false,
                            resolveThumbnail = resolveThumb,
                            onClick = {},
                            onToggleFavorite = {},
                            onMoveToFolder = {},
                            onTrash = {},
                            onRestore = {},
                            onDeleteForever = {},
                        )
                    }
                }
            }
        }
    }

    private fun sampleNotes(): List<NoteWithTags> {
        val now = 1_766_536_920_000L
        return listOf(
            NoteWithTags(
                note = NoteEntity(
                    id = "n1",
                    title = "Kyoto Autumn Itinerary",
                    plainText = "Early train to Arashiyama bamboo grove, then Eikando Temple maple pathway before sunset.",
                    previewImageId = "img_kyoto",
                    isFavorite = true,
                    createdAt = now,
                    updatedAt = now,
                ),
                tags = listOf(
                    TagEntity(id = "t1", name = "travel", updatedAt = now),
                    TagEntity(id = "t2", name = "photography", updatedAt = now),
                ),
            ),
            NoteWithTags(
                note = NoteEntity(
                    id = "n2",
                    title = "Pour-Over Coffee Ratio Guide",
                    plainText = "15g light-roast Ethiopian beans to 250g water at 93°C. 45s bloom with gentle swirl.",
                    previewImageId = "img_coffee",
                    isFavorite = false,
                    createdAt = now - 36_000_000L,
                    updatedAt = now - 36_000_000L,
                ),
                tags = listOf(
                    TagEntity(id = "t3", name = "coffee", updatedAt = now),
                    TagEntity(id = "t4", name = "recipes", updatedAt = now),
                ),
            ),
            NoteWithTags(
                note = NoteEntity(
                    id = "n3",
                    title = "Q1 Product Roadmap Notes",
                    plainText = "Finalize offline WebView editor bridge, Room FTS search latency under 15ms, dynamic color sync.",
                    previewImageId = null,
                    isFavorite = true,
                    createdAt = now - 110_000_000L,
                    updatedAt = now - 110_000_000L,
                ),
                tags = listOf(
                    TagEntity(id = "t5", name = "work", updatedAt = now),
                    TagEntity(id = "t6", name = "specs", updatedAt = now),
                ),
            ),
            NoteWithTags(
                note = NoteEntity(
                    id = "n4",
                    title = "Living Room Refresh Ideas",
                    plainText = "Light oak credenza along the east wall, linen armchair, warm alabaster paint swatch.",
                    previewImageId = "img_room",
                    isFavorite = false,
                    createdAt = now - 280_000_000L,
                    updatedAt = now - 280_000_000L,
                ),
                tags = listOf(
                    TagEntity(id = "t7", name = "design", updatedAt = now),
                    TagEntity(id = "t8", name = "home", updatedAt = now),
                ),
            ),
        )
    }

    private fun waitBrieflyForImages() {
        composeRule.waitForIdle()
        Thread.sleep(350)
        composeRule.waitForIdle()
    }

    private fun createArtworkFile(
        context: Context,
        name: String,
        topHex: String,
        bottomHex: String,
        accentHex: String,
        portrait: Boolean,
    ): File {
        val w = if (portrait) 480 else 600
        val h = if (portrait) 600 else 400
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                AndroidColor.parseColor(topHex),
                AndroidColor.parseColor(bottomHex),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bg)
        val sun = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.parseColor("#FEF3C7") }
        canvas.drawCircle(w * 0.72f, h * 0.28f, w * 0.12f, sun)
        val hill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.parseColor(accentHex) }
        val p = Path().apply {
            moveTo(0f, h.toFloat())
            lineTo(w * 0.36f, h * 0.52f)
            lineTo(w * 0.68f, h * 0.72f)
            lineTo(w.toFloat(), h * 0.45f)
            lineTo(w.toFloat(), h.toFloat())
            close()
        }
        canvas.drawPath(p, hill)

        val file = File(context.cacheDir, name)
        FileOutputStream(file).use { fos ->
            bmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        bmp.recycle()
        return file
    }

    private fun captureIfRequested(filename: String) {
        val dirPath = System.getProperty("noteup.screenshot.dir")
        if (dirPath.isNullOrBlank()) return
        composeRule.waitForIdle()
        composeRule.runOnUiThread {
            val rootView = composeRule.activity.window.decorView
            val bmp = Bitmap.createBitmap(
                rootView.width.coerceAtLeast(1),
                rootView.height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            val canvas = Canvas(bmp)
            rootView.draw(canvas)
            val outFile = File(dirPath, filename)
            outFile.parentFile?.mkdirs()
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            bmp.recycle()
        }
    }
}
