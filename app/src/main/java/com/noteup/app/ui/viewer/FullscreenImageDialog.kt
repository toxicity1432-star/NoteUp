package com.noteup.app.ui.viewer

import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

private val ObsidianBackdrop = Color(0xFF0A0B0D)

private sealed interface ImageLoadState {
    data object Loading : ImageLoadState
    data class Loaded(val bitmap: ImageBitmap) : ImageLoadState
    data object Failed : ImageLoadState
}

@Composable
fun FullscreenImageDialog(
    imageFile: File,
    onDismiss: () -> Unit,
    onShare: (() -> Unit)? = null,
    onSaveToGallery: (() -> Unit)? = null,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        FullscreenImageContent(
            imageFile = imageFile,
            onDismiss = onDismiss,
            onShare = onShare,
            onSaveToGallery = onSaveToGallery,
        )
    }
}

@Composable
internal fun FullscreenImageContent(
    imageFile: File,
    onDismiss: () -> Unit,
    onShare: (() -> Unit)? = null,
    onSaveToGallery: (() -> Unit)? = null,
) {
    val openedAt = remember { SystemClock.elapsedRealtime() }
    val coroutineScope = rememberCoroutineScope()
    val scaleAnim = remember { Animatable(1f) }
    val offsetXAnim = remember { Animatable(0f) }
    val offsetYAnim = remember { Animatable(0f) }
    val dismissDragYAnim = remember { Animatable(0f) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }

    var loadState by remember(imageFile.absolutePath) {
        mutableStateOf<ImageLoadState>(ImageLoadState.Loading)
    }

    LaunchedEffect(imageFile.absolutePath) {
        loadState = ImageLoadState.Loading
        scaleAnim.snapTo(1f)
        offsetXAnim.snapTo(0f)
        offsetYAnim.snapTo(0f)
        dismissDragYAnim.snapTo(0f)

        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                if (!imageFile.exists() || !imageFile.isFile) return@runCatching null
                BitmapFactory.decodeFile(imageFile.absolutePath)?.asImageBitmap()
            }.getOrNull()
        }
        loadState = if (decoded != null) {
            ImageLoadState.Loaded(decoded)
        } else {
            ImageLoadState.Failed
        }
    }

    val scale = scaleAnim.value
    val offsetX = offsetXAnim.value
    val offsetY = offsetYAnim.value
    val dismissDragY = dismissDragYAnim.value
    val isZoomedOut = scale <= 1.01f

    val dismissThresholdPx = with(LocalDensity.current) { 120.dp.toPx() }
    val backdropAlpha = (0.96f * (1f - (abs(dismissDragY) / (dismissThresholdPx * 2.5f)).coerceIn(0f, 0.7f)))

    val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scaleAnim.value * zoomChange).coerceIn(1f, 5f)
        val clamped = clampPanOffset(
            offset = Offset(offsetXAnim.value + panChange.x, offsetYAnim.value + panChange.y),
            scale = nextScale,
            containerSize = containerSize,
        )
        coroutineScope.launch {
            scaleAnim.snapTo(nextScale)
            offsetXAnim.snapTo(clamped.x)
            offsetYAnim.snapTo(clamped.y)
            if (nextScale > 1.01f) {
                dismissDragYAnim.snapTo(0f)
            }
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { newSize ->
                containerSize = newSize
                if (scaleAnim.value > 1.01f) {
                    val clamped = clampPanOffset(
                        offset = Offset(offsetXAnim.value, offsetYAnim.value),
                        scale = scaleAnim.value,
                        containerSize = newSize,
                    )
                    coroutineScope.launch {
                        offsetXAnim.snapTo(clamped.x)
                        offsetYAnim.snapTo(clamped.y)
                    }
                }
            }
            .background(ObsidianBackdrop.copy(alpha = backdropAlpha))
            .pointerInput(loadState) {
                detectTapGestures(
                    onTap = {
                        if (scaleAnim.value <= 1.01f && SystemClock.elapsedRealtime() - openedAt > 500L) {
                            onDismiss()
                        }
                    },
                    onDoubleTap = { tapOffset ->
                        if (loadState !is ImageLoadState.Loaded) return@detectTapGestures
                        val zoomSpring = spring<Float>(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        )
                        if (scaleAnim.value > 1.01f) {
                            coroutineScope.launch {
                                launch { scaleAnim.animateTo(1f, zoomSpring) }
                                launch { offsetXAnim.animateTo(0f, zoomSpring) }
                                launch { offsetYAnim.animateTo(0f, zoomSpring) }
                            }
                        } else {
                            val targetScale = 2.5f
                            val centerX = containerSize.width / 2f
                            val centerY = containerSize.height / 2f
                            val rawTargetOffset = if (containerSize.width > 0 && containerSize.height > 0) {
                                Offset(
                                    x = (centerX - tapOffset.x) * (targetScale - 1f),
                                    y = (centerY - tapOffset.y) * (targetScale - 1f),
                                )
                            } else {
                                Offset.Zero
                            }
                            val targetOffset = clampPanOffset(
                                offset = rawTargetOffset,
                                scale = targetScale,
                                containerSize = containerSize,
                            )
                            coroutineScope.launch {
                                launch { dismissDragYAnim.snapTo(0f) }
                                launch { scaleAnim.animateTo(targetScale, zoomSpring) }
                                launch { offsetXAnim.animateTo(targetOffset.x, zoomSpring) }
                                launch { offsetYAnim.animateTo(targetOffset.y, zoomSpring) }
                            }
                        }
                    },
                )
            }
            .pointerInput(isZoomedOut) {
                if (isZoomedOut) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { _, dragAmount ->
                            val nextDrag = (dismissDragYAnim.value + dragAmount).coerceAtLeast(0f)
                            coroutineScope.launch {
                                dismissDragYAnim.snapTo(nextDrag)
                            }
                        },
                        onDragEnd = {
                            if (dismissDragYAnim.value >= dismissThresholdPx) {
                                onDismiss()
                            } else {
                                coroutineScope.launch {
                                    dismissDragYAnim.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessMedium,
                                        ),
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            coroutineScope.launch {
                                dismissDragYAnim.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioMediumBouncy,
                                        stiffness = Spring.StiffnessMedium,
                                    ),
                                )
                            }
                        },
                    )
                }
            },
    ) {
        when (val state = loadState) {
            ImageLoadState.Loading -> {
                CircularProgressIndicator(color = Color.White)
            }

            is ImageLoadState.Loaded -> {
                Image(
                    bitmap = state.bitmap,
                    contentDescription = "Fullscreen image preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY + dismissDragY,
                        )
                        .transformable(state = transformableState),
                )
            }

            ImageLoadState.Failed -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Couldn't load image",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    FilledTonalButton(
                        onClick = onDismiss,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color.White.copy(alpha = 0.14f),
                            contentColor = Color.White,
                        ),
                    ) {
                        Text(text = "Close")
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp),
        ) {
            if (onShare != null) {
                OverlayActionButton(
                    onClick = onShare,
                    icon = Icons.Outlined.Share,
                    contentDescription = "Share image",
                )
            }
            if (onSaveToGallery != null) {
                OverlayActionButton(
                    onClick = onSaveToGallery,
                    icon = Icons.Outlined.Download,
                    contentDescription = "Save image to gallery",
                )
            }
            OverlayActionButton(
                onClick = onDismiss,
                icon = Icons.Outlined.Close,
                contentDescription = "Close fullscreen preview",
            )
        }

        AnimatedVisibility(
            visible = loadState is ImageLoadState.Loaded && scale <= 1.05f && dismissDragY < 8f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.10f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = "Pinch or double-tap to zoom  ·  Swipe down to close",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                )
            }
        }
    }
}

@Composable
private fun OverlayActionButton(
    onClick: () -> Unit,
    icon: ImageVector,
    contentDescription: String,
) {
    IconButton(
        onClick = onClick,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = Color.Black.copy(alpha = 0.58f),
            contentColor = Color.White,
        ),
        modifier = Modifier
            .size(48.dp)
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.18f),
                shape = CircleShape,
            ),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(22.dp),
        )
    }
}

private fun clampPanOffset(
    offset: Offset,
    scale: Float,
    containerSize: IntSize,
): Offset {
    if (scale <= 1.01f || containerSize.width <= 0 || containerSize.height <= 0) {
        return Offset.Zero
    }
    val maxX = (containerSize.width * (scale - 1f)) / 2f
    val maxY = (containerSize.height * (scale - 1f)) / 2f
    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY),
    )
}
