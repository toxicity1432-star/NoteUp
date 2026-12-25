package com.noteup.app.editor

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlinx.serialization.Serializable

@Immutable
@Serializable
data class SelectionState(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val textColor: String? = null,
    val highlightColor: String? = null,
    val headingLevel: Int = 0,
    val bulletList: Boolean = false,
    val orderedList: Boolean = false,
    val taskList: Boolean = false,
    val textAlign: String = "left",
    val fontSize: Int = 16,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val selectedImageId: String? = null,
    val blockquote: Boolean = false,
    val codeBlock: Boolean = false,
    val link: Boolean = false,
    val canIndent: Boolean = false,
    val canOutdent: Boolean = false,
    val selectedImageWrap: String? = null,
    val selectedImageWidth: Int? = null,
    val wordCount: Int = 0,
    val charCount: Int = 0,
)

@Immutable
data class FindMatchState(
    val activeIndex: Int = 0,
    val total: Int = 0,
)

@Immutable
@Serializable
data class DocumentUpdatePayload(
    val contentJson: String = "",
    val plainText: String = "",
    val imageIds: List<String> = emptyList(),
)

@Immutable
@Serializable
data class EditorThemeTokens(
    val isDark: Boolean,
    val surface: String,
    val surfaceVariant: String,
    val onSurface: String,
    val onSurfaceVariant: String,
    val primary: String,
    val onPrimary: String,
    val primaryContainer: String,
    val onPrimaryContainer: String,
    val outline: String,
    val error: String,
    val onError: String,
)

fun Color.toCssHex(): String = String.format("#%06X", 0xFFFFFF and toArgb())

fun ColorScheme.toEditorThemeTokens(isDark: Boolean): EditorThemeTokens =
    EditorThemeTokens(
        isDark = isDark,
        surface = surface.toCssHex(),
        surfaceVariant = surfaceVariant.toCssHex(),
        onSurface = onSurface.toCssHex(),
        onSurfaceVariant = onSurfaceVariant.toCssHex(),
        primary = primary.toCssHex(),
        onPrimary = onPrimary.toCssHex(),
        primaryContainer = primaryContainer.toCssHex(),
        onPrimaryContainer = onPrimaryContainer.toCssHex(),
        outline = outline.toCssHex(),
        error = error.toCssHex(),
        onError = onError.toCssHex(),
    )
