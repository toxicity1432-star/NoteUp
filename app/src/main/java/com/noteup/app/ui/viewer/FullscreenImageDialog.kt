package com.noteup.app.ui.viewer

import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

private val ObsidianBackdrop = Color(0xFF0A0B0D)

@Composable
fun FullscreenImageDialog(
    imageFile: File,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        FullscreenImageContent(
            imageFile = imageFile,
            onDismiss = onDismiss,
        )
    }
}

@Composable
internal fun FullscreenImageContent(
    imageFile: File,
    onDismiss: () -> Unit,
) {
    val openedAt = remember { SystemClock.elapsedRealtime() }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var dismissDragY by remember { mutableFloatStateOf(0f) }

    val imageBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = imageFile.absolutePath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                BitmapFactory.decodeFile(imageFile.absolutePath)?.asImageBitmap()
            }.getOrNull()
        }
    }

    val dismissThresholdPx = with(LocalDensity.current) { 120.dp.toPx() }
    val backdropAlpha = (0.96f * (1f - (abs(dismissDragY) / (dismissThresholdPx * 2.5f)).coerceIn(0f, 0.7f)))

    val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
        val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
        scale = nextScale
        if (nextScale <= 1.01f) {
            offset = Offset.Zero
        } else {
            dismissDragY = 0f
            offset += panChange
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBackdrop.copy(alpha = backdropAlpha))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        if (scale <= 1.01f && SystemClock.elapsedRealtime() - openedAt > 500L) {
                            onDismiss()
                        }
                    },
                    onDoubleTap = {
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            dismissDragY = 0f
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(scale <= 1.01f) {
                if (scale <= 1.01f) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { _, dragAmount ->
                            dismissDragY = (dismissDragY + dragAmount).coerceAtLeast(0f)
                        },
                        onDragEnd = {
                            if (dismissDragY >= dismissThresholdPx) {
                                onDismiss()
                            } else {
                                dismissDragY = 0f
                            }
                        },
                        onDragCancel = {
                            dismissDragY = 0f
                        },
                    )
                }
            },
    ) {
        val bitmap = imageBitmap
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Fullscreen image preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y + dismissDragY,
                    )
                    .transformable(state = transformableState),
            )
        } else {
            CircularProgressIndicator(color = Color.White)
        }

        IconButton(
            onClick = onDismiss,
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = Color.Black.copy(alpha = 0.58f),
                contentColor = Color.White,
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(16.dp)
                .size(44.dp)
                .border(
                    width = 1.dp,
                    color = Color.White.copy(alpha = 0.18f),
                    shape = CircleShape,
                ),
        ) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "Close fullscreen preview",
                modifier = Modifier.size(22.dp),
            )
        }

        AnimatedVisibility(
            visible = scale <= 1.05f && dismissDragY < 8f,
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
