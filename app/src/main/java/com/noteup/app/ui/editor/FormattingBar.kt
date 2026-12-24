package com.noteup.app.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatAlignJustify
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatColorFill
import androidx.compose.material.icons.outlined.FormatColorText
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.FormatListNumbered
import androidx.compose.material.icons.outlined.FormatStrikethrough
import androidx.compose.material.icons.outlined.FormatUnderlined
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.noteup.app.editor.SelectionState

private enum class SubPalette {
    NONE,
    TEXT_COLOR,
    HIGHLIGHT_COLOR,
    FONT_SIZE,
}

private val TextColorSwatches = listOf(
    null to "Default",
    "#1A1C1E" to "Black",
    "#D93025" to "Red",
    "#E37400" to "Orange",
    "#188038" to "Green",
    "#1A73E8" to "Blue",
    "#9334E6" to "Purple",
    "#6B7280" to "Gray",
)

private val HighlightSwatches = listOf(
    null to "None",
    "#FEF08A" to "Yellow",
    "#BBF7D0" to "Green",
    "#BFDBFE" to "Blue",
    "#FBCFE8" to "Pink",
    "#FED7AA" to "Orange",
    "#E9D5FF" to "Purple",
)

private val FontSizeSteps = listOf(12, 14, 16, 18, 20, 24, 28, 32)

@Composable
fun NoteFormattingBottomBar(
    selection: SelectionState,
    isFormattingExpanded: Boolean,
    onToggleFormatting: () -> Unit,
    onInsertImageClick: () -> Unit,
    onCommand: (command: String, arg: Any?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activePalette by remember { mutableStateOf(SubPalette.NONE) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // Optional secondary color / font-size strip
            AnimatedVisibility(visible = isFormattingExpanded && activePalette != SubPalette.NONE) {
                Column {
                    when (activePalette) {
                        SubPalette.TEXT_COLOR -> ColorSwatchStrip(
                            label = "Text",
                            swatches = TextColorSwatches,
                            selectedHex = selection.textColor,
                            onSelect = { hex ->
                                onCommand("textColor", hex)
                                activePalette = SubPalette.NONE
                            },
                        )
                        SubPalette.HIGHLIGHT_COLOR -> ColorSwatchStrip(
                            label = "Highlight",
                            swatches = HighlightSwatches,
                            selectedHex = selection.highlightColor,
                            onSelect = { hex ->
                                onCommand("highlight", hex)
                                activePalette = SubPalette.NONE
                            },
                        )
                        SubPalette.FONT_SIZE -> FontSizeStrip(
                            currentSize = selection.fontSize,
                            onSelectSize = { px -> onCommand("fontSize", px) },
                        )
                        SubPalette.NONE -> Unit
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }

            // Expanded Google Docs formatting controls
            AnimatedVisibility(visible = isFormattingExpanded) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        // Headings H1 - H3
                        TextToggleButton(
                            label = "H1",
                            active = selection.headingLevel == 1,
                            onClick = { onCommand("heading", 1) },
                        )
                        TextToggleButton(
                            label = "H2",
                            active = selection.headingLevel == 2,
                            onClick = { onCommand("heading", 2) },
                        )
                        TextToggleButton(
                            label = "H3",
                            active = selection.headingLevel == 3,
                            onClick = { onCommand("heading", 3) },
                        )

                        VerticalBarDivider()

                        // Text styles
                        FormatIconToggle(
                            icon = Icons.Outlined.FormatBold,
                            contentDescription = "Bold",
                            active = selection.bold,
                            onClick = { onCommand("bold", null) },
                        )
                        FormatIconToggle(
                            icon = Icons.Outlined.FormatItalic,
                            contentDescription = "Italic",
                            active = selection.italic,
                            onClick = { onCommand("italic", null) },
                        )
                        FormatIconToggle(
                            icon = Icons.Outlined.FormatUnderlined,
                            contentDescription = "Underline",
                            active = selection.underline,
                            onClick = { onCommand("underline", null) },
                        )
                        FormatIconToggle(
                            icon = Icons.Outlined.FormatStrikethrough,
                            contentDescription = "Strikethrough",
                            active = selection.strike,
                            onClick = { onCommand("strike", null) },
                        )

                        VerticalBarDivider()

                        // Text color, Highlight, Font size
                        FormatIconToggle(
                            icon = Icons.Outlined.FormatColorText,
                            contentDescription = "Text color",
                            active = activePalette == SubPalette.TEXT_COLOR || selection.textColor != null,
                            onClick = {
                                activePalette = if (activePalette == SubPalette.TEXT_COLOR) {
                                    SubPalette.NONE
                                } else {
                                    SubPalette.TEXT_COLOR
                                }
                            },
                        )
                        FormatIconToggle(
                            icon = Icons.Outlined.FormatColorFill,
                            contentDescription = "Highlight color",
                            active = activePalette == SubPalette.HIGHLIGHT_COLOR || selection.highlightColor != null,
                            onClick = {
                                activePalette = if (activePalette == SubPalette.HIGHLIGHT_COLOR) {
                                    SubPalette.NONE
                                } else {
                                    SubPalette.HIGHLIGHT_COLOR
                                }
                            },
                        )
                        TextToggleButton(
                            label = "${selection.fontSize}px",
                            active = activePalette == SubPalette.FONT_SIZE || selection.fontSize != 16,
                            onClick = {
                                activePalette = if (activePalette == SubPalette.FONT_SIZE) {
                                    SubPalette.NONE
                                } else {
                                    SubPalette.FONT_SIZE
                                }
                            },
                        )

                        VerticalBarDivider()

                        // Lists & Checklist
                        FormatIconToggle(
                            icon = Icons.AutoMirrored.Outlined.FormatListBulleted,
                            contentDescription = "Bullet list",
                            active = selection.bulletList,
                            onClick = { onCommand("bulletList", null) },
                        )
                        FormatIconToggle(
                            icon = Icons.Outlined.FormatListNumbered,
                            contentDescription = "Numbered list",
                            active = selection.orderedList,
                            onClick = { onCommand("orderedList", null) },
                        )
                        FormatIconToggle(
                            icon = Icons.Outlined.CheckBox,
                            contentDescription = "Checklist",
                            active = selection.taskList,
                            onClick = { onCommand("taskList", null) },
                        )

                        VerticalBarDivider()

                        // Alignment
                        FormatIconToggle(
                            icon = Icons.AutoMirrored.Outlined.FormatAlignLeft,
                            contentDescription = "Align left",
                            active = selection.textAlign == "left",
                            onClick = { onCommand("textAlign", "left") },
                        )
                        FormatIconToggle(
                            icon = Icons.Outlined.FormatAlignCenter,
                            contentDescription = "Align center",
                            active = selection.textAlign == "center",
                            onClick = { onCommand("textAlign", "center") },
                        )
                        FormatIconToggle(
                            icon = Icons.AutoMirrored.Outlined.FormatAlignRight,
                            contentDescription = "Align right",
                            active = selection.textAlign == "right",
                            onClick = { onCommand("textAlign", "right") },
                        )
                        FormatIconToggle(
                            icon = Icons.Outlined.FormatAlignJustify,
                            contentDescription = "Justify",
                            active = selection.textAlign == "justify",
                            onClick = { onCommand("textAlign", "justify") },
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                }
            }

            // Minimal always-accessible bar above keyboard: Aa toggle, + Image, Checklist, Undo/Redo
            val historyIconColors = IconButtonDefaults.iconButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
                disabledContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TextToggleButton(
                        label = "Aa",
                        active = isFormattingExpanded,
                        onClick = {
                            if (isFormattingExpanded) activePalette = SubPalette.NONE
                            onToggleFormatting()
                        },
                    )
                    IconButton(onClick = onInsertImageClick) {
                        Icon(
                            Icons.Outlined.AddPhotoAlternate,
                            contentDescription = "Insert image",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    FormatIconToggle(
                        icon = Icons.Outlined.CheckBox,
                        contentDescription = "Toggle checklist",
                        active = selection.taskList,
                        onClick = { onCommand("taskList", null) },
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onCommand("undo", null) },
                        enabled = selection.canUndo,
                        colors = historyIconColors,
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Undo")
                    }
                    IconButton(
                        onClick = { onCommand("redo", null) },
                        enabled = selection.canRedo,
                        colors = historyIconColors,
                    ) {
                        Icon(Icons.AutoMirrored.Outlined.Redo, contentDescription = "Redo")
                    }
                }
            }
        }
    }
}

@Composable
private fun FormatIconToggle(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val fg = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick),
    ) {
        Icon(icon, contentDescription = contentDescription, tint = fg, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun TextToggleButton(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val bg = if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    val fg = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = fg,
        )
    }
}

@Composable
private fun VerticalBarDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 3.dp)
            .width(1.dp)
            .height(20.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

@Composable
private fun ColorSwatchStrip(
    label: String,
    swatches: List<Pair<String?, String>>,
    selectedHex: String?,
    onSelect: (String?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        swatches.forEach { (hex, name) ->
            val isSelected = selectedHex.equals(hex, ignoreCase = true)
            val color = hex?.let { parseHexColor(it) } ?: MaterialTheme.colorScheme.surfaceVariant
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(
                        width = if (isSelected) 2.5.dp else 1.dp,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline
                        },
                        shape = CircleShape,
                    )
                    .clickable { onSelect(hex) },
            ) {
                if (hex == null) {
                    Text(
                        text = "×",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun FontSizeStrip(
    currentSize: Int,
    onSelectSize: (Int) -> Unit,
) {
    val currentIndex = FontSizeSteps.indexOfFirst { it >= currentSize }.let { if (it < 0) 2 else it }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Size",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton(
            onClick = {
                val prev = FontSizeSteps[(currentIndex - 1).coerceAtLeast(0)]
                onSelectSize(prev)
            },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(Icons.Outlined.Remove, contentDescription = "Decrease font size")
        }
        FontSizeSteps.forEach { size ->
            TextToggleButton(
                label = "$size",
                active = currentSize == size,
                onClick = { onSelectSize(size) },
            )
        }
        IconButton(
            onClick = {
                val next = FontSizeSteps[(currentIndex + 1).coerceAtMost(FontSizeSteps.lastIndex)]
                onSelectSize(next)
            },
            modifier = Modifier.size(32.dp),
        ) {
            Icon(Icons.Outlined.Add, contentDescription = "Increase font size")
        }
    }
}

private fun parseHexColor(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Black)
