package com.dino.message.threadfeature.presentation.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dino.message.corefeature.presentation.platform.SharedPlatformImage
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import com.dino.message.threadfeature.domain.model.validateStoryUpload
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.dino.message.corefeature.presentation.icons.AppIcons
import com.dino.message.corefeature.presentation.resource.asComposeString
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.CancellationException
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private const val TARGET_ASPECT = 9f / 16f
private const val MIN_ZOOM = 1f
private const val MAX_ZOOM = 5f
private const val MAX_TEXT_LENGTH = 200

private enum class ColorTarget {
    Draw,
    Text,
    TextBackground,
}

private enum class EditorTool {
    Crop,
    Draw,
}

@OptIn(ExperimentalUuidApi::class)
@Composable
fun StoryEditorOverlay(
    media: CreatePostMedia,
    mentionSuggestions: List<String>,
    onMentionQueryChanged: (String) -> Unit = {},
    onDismiss: () -> Unit,
    onPost: (CreatePostMedia, List<String>) -> Unit,
    onEditorNotice: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    val validationError = validateStoryUpload(media)?.asComposeString()
    val exporter = LocalStoryExporter.current
    val isImage = media.mimeType.startsWith("image/", ignoreCase = true)
    val exportLayer = rememberGraphicsLayer()
    var captureOverlayOnly by remember(media.file.handle.id) { mutableStateOf(false) }
    var capturePreview by remember(media.file.handle.id) { mutableStateOf(false) }
    val mediaKey = media.file.handle.id

    var isPreviewMode by rememberSaveable(mediaKey) { mutableStateOf(false) }
    var isExporting by rememberSaveable(mediaKey) { mutableStateOf(false) }
    var exportProgressPercent by rememberSaveable(mediaKey) { mutableStateOf<Int?>(null) }
    var zoom by rememberSaveable(mediaKey) { mutableFloatStateOf(1f) }
    var panX by rememberSaveable(mediaKey) { mutableFloatStateOf(0f) }
    var panY by rememberSaveable(mediaKey) { mutableFloatStateOf(0f) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    var drawingColor by remember { mutableStateOf(Color.White) }
    var textColor by remember { mutableStateOf(Color.White) }
    var textBackgroundColor by remember { mutableStateOf(Color.Black) }
    var colorTarget by remember { mutableStateOf(ColorTarget.Draw) }
    var showColorDialog by rememberSaveable { mutableStateOf(false) }

    var selectedTool by rememberSaveable { mutableStateOf(EditorTool.Crop) }
    var showMentionDialog by rememberSaveable { mutableStateOf(false) }
    var textBold by rememberSaveable { mutableStateOf(false) }
    var textItalic by rememberSaveable { mutableStateOf(false) }
    var textAlign by remember { mutableStateOf(TextAlignOption.Left) }
    var activeTextInputId by rememberSaveable { mutableStateOf<String?>(null) }

    var activeOverlayId by rememberSaveable { mutableStateOf<String?>(null) }

    val draft = remember(mediaKey) { StoryEditingDraft() }
    val drawHistory = draft.drawStrokes
    val textOverlays = draft.textOverlays
    val mentionOverlays = draft.mentionOverlays
    val editHistory = draft.history

    var activeStroke by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val coroutineScope = rememberCoroutineScope()

    val navBarPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val statusBarPadding = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    fun captureSnapshot(): EditorSnapshot = draft.snapshot(zoom, panX, panY)

    fun restoreSnapshot(snapshot: EditorSnapshot) {
        zoom = snapshot.zoom
        panX = snapshot.panX
        panY = snapshot.panY
        draft.restoreOverlays(snapshot)
    }

    fun pushUndoSnapshot() = editHistory.record(captureSnapshot())

    Surface(
        modifier = modifier
            .fillMaxSize(),
        color = Color.Black.copy(alpha = 0.95f)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = statusBarPadding)
            ) {
                StoryEditorTopBar(
                    isExporting = isExporting,
                    canUndo = editHistory.canUndo,
                    canRedo = editHistory.canRedo,
                    showColorPicker = selectedTool == EditorTool.Draw,
                    showCropHint = selectedTool == EditorTool.Crop,
                    onClose = onDismiss,
                    onUndo = {
                        val snapshot = editHistory.undo(captureSnapshot()) ?: return@StoryEditorTopBar
                        restoreSnapshot(snapshot)
                        activeTextInputId = null
                    },
                    onRedo = {
                        val snapshot = editHistory.redo(captureSnapshot()) ?: return@StoryEditorTopBar
                        restoreSnapshot(snapshot)
                        activeTextInputId = null
                    },
                    onColorPickerClick = {
                        if (selectedTool == EditorTool.Draw) {
                            colorTarget = ColorTarget.Draw
                            showColorDialog = true
                        }
                    },
                    onPost = {
                        if (isExporting) return@StoryEditorTopBar
                        if (validationError != null) {
                            onEditorNotice(validationError)
                            return@StoryEditorTopBar
                        }
                        coroutineScope.launch {
                            isExporting = true
                            exportProgressPercent = if (isImage) null else 0
                            try {
                                val mentionUsernames = storyMentionUsernames(mentionOverlays)
                                val export = exporter.export(
                                    StoryExportRequest(
                                        source = media,
                                        viewportSize = viewportSize,
                                        zoom = zoom,
                                        pan = Offset(panX, panY),
                                        drawStrokes = drawHistory.toList(),
                                        textOverlays = textOverlays.toList(),
                                        mentionOverlays = mentionOverlays.toList(),
                                        onProgress = { exportProgressPercent = it },
                                        capture = { overlayOnly ->
                                            capturePreview = true
                                            captureOverlayOnly = overlayOnly
                                            try {
                                                withFrameNanos { }
                                                withFrameNanos { }
                                                exportLayer.toImageBitmap()
                                            } finally {
                                                capturePreview = false
                                                captureOverlayOnly = false
                                            }
                                        },
                                    )
                                )
                                if (export == null) {
                                    onEditorNotice("Could not render the edited story. Try again.")
                                } else {
                                    StoryUploadIntent(export, mentionUsernames).let { onPost(it.media, it.mentionUsernames) }
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                onEditorNotice("Could not render the edited story. Try again.")
                            } finally {
                                isExporting = false
                                exportProgressPercent = null
                            }
                        }
                    }
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    StoryCanvas(
                        media = media,
                        isImage = isImage,
                        zoom = zoom,
                        pan = Offset(panX, panY),
                        previewMode = isPreviewMode || capturePreview,
                        capturePreview = capturePreview,
                        captureOverlayOnly = captureOverlayOnly,
                        exportLayer = exportLayer,
                        drawStrokes = drawHistory,
                        activeStroke = activeStroke,
                        textOverlays = textOverlays,
                        mentionOverlays = mentionOverlays,
                        activeOverlayId = activeOverlayId,
                        activeTextInputId = activeTextInputId,
                        onActiveOverlayChanged = { activeOverlayId = it },
                        onTextOverlayClick = { id ->
                            activeOverlayId = id
                            activeTextInputId = id
                        },
                        onTextChanged = { id, text ->
                            pushUndoSnapshot()
                            val index = textOverlays.indexOfFirst { it.id == id }
                            if (index >= 0) {
                                textOverlays[index] = textOverlays[index].copy(text = text.take(MAX_TEXT_LENGTH))
                            }
                        },
                        onTextLayoutWidthChanged = { id, widthPx ->
                            val index = textOverlays.indexOfFirst { it.id == id }
                            if (index >= 0) {
                                val maxWidth = (viewportSize.width * 0.86f).coerceAtLeast(120f)
                                val normalized = widthPx.coerceIn(20f, maxWidth)
                                if (kotlin.math.abs(textOverlays[index].boxWidthPx - normalized) > 1f) {
                                    textOverlays[index] = textOverlays[index].copy(boxWidthPx = normalized)
                                }
                            }
                        },
                        onTransform = { deltaPan, zoomFactor ->
                            val nextZoom = (zoom * zoomFactor).coerceIn(MIN_ZOOM, MAX_ZOOM)
                            val maxPanX = ((nextZoom - 1f) * viewportSize.width / 2f).coerceAtLeast(0f)
                            val maxPanY = ((nextZoom - 1f) * viewportSize.height / 2f).coerceAtLeast(0f)
                            zoom = nextZoom
                            panX = (panX + deltaPan.x).coerceIn(-maxPanX, maxPanX)
                            panY = (panY + deltaPan.y).coerceIn(-maxPanY, maxPanY)
                        },
                        onDrawStrokeProgress = { points ->
                            activeStroke = points
                        },
                        onDrawStrokeCommitted = { points ->
                            if (points.size > 1) {
                                pushUndoSnapshot()
                                drawHistory.add(
                                    DrawStroke(
                                        points = points,
                                        color = drawingColor,
                                        widthPx = 6f,
                                    )
                                )
                            }
                            activeStroke = emptyList()
                        },
                        drawingEnabled = !isPreviewMode && selectedTool == EditorTool.Draw,
                        transformEnabled = !isPreviewMode && selectedTool == EditorTool.Crop,
                        onCanvasSizeChanged = { nextViewportSize ->
                            val previousViewportSize = viewportSize
                            if (nextViewportSize.width > 0 && nextViewportSize.height > 0) {
                                if (
                                    previousViewportSize.width > 0 &&
                                    previousViewportSize.height > 0 &&
                                    previousViewportSize != nextViewportSize
                                ) {
                                    val scaleX = nextViewportSize.width.toFloat() / previousViewportSize.width.toFloat()
                                    val scaleY = nextViewportSize.height.toFloat() / previousViewportSize.height.toFloat()

                                    for (index in textOverlays.indices) {
                                        val current = textOverlays[index]
                                        textOverlays[index] = current.copy(
                                            offset = Offset(
                                                x = current.offset.x * scaleX,
                                                y = current.offset.y * scaleY
                                            ),
                                            boxWidthPx = (current.boxWidthPx * scaleX).coerceAtLeast(120f)
                                        )
                                    }

                                    for (index in mentionOverlays.indices) {
                                        val current = mentionOverlays[index]
                                        mentionOverlays[index] = current.copy(
                                            offset = Offset(
                                                x = current.offset.x * scaleX,
                                                y = current.offset.y * scaleY
                                            )
                                        )
                                    }

                                    for (index in drawHistory.indices) {
                                        val stroke = drawHistory[index]
                                        drawHistory[index] = stroke.copy(
                                            points = stroke.points.map { point ->
                                                Offset(
                                                    x = point.x * scaleX,
                                                    y = point.y * scaleY
                                                )
                                            }
                                        )
                                    }

                                    if (activeStroke.isNotEmpty()) {
                                        activeStroke = activeStroke.map { point ->
                                            Offset(
                                                x = point.x * scaleX,
                                                y = point.y * scaleY
                                            )
                                        }
                                    }

                                    panX *= scaleX
                                    panY *= scaleY
                                }
                                viewportSize = nextViewportSize
                            }
                        },
                        onTextMoveStart = { pushUndoSnapshot() },
                        onTextOverlayTransformed = { id, delta, zoomFactor ->
                            val index = textOverlays.indexOfFirst { it.id == id }
                            if (index >= 0) {
                                val current = textOverlays[index]
                                val maxOverlayWidth = (viewportSize.width * 0.95f).coerceAtLeast(180f)
                                val nextFontSize = (current.fontSizeSp * zoomFactor).coerceIn(16f, 120f)
                                val nextBoxWidth = (current.boxWidthPx * zoomFactor).coerceIn(120f, maxOverlayWidth)
                                textOverlays[index] = current.copy(
                                    offset = current.offset + delta,
                                    fontSizeSp = nextFontSize,
                                    boxWidthPx = nextBoxWidth
                                )
                            }
                        },
                        onMentionMoveStart = { pushUndoSnapshot() },
                        onMentionOverlayMoved = { id, delta ->
                            val index = mentionOverlays.indexOfFirst { it.id == id }
                            if (index >= 0) {
                                val current = mentionOverlays[index]
                                mentionOverlays[index] = current.copy(offset = current.offset + delta)
                            }
                        }
                    )

                    if (!isImage) {
                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 64.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            shape = MaterialTheme.shapes.large
                        ) {
                            Text(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                text = "Video export includes your crop and overlays.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                if (!isPreviewMode) {
                    Box(
                        modifier = Modifier
                            .imePadding()
                            .padding(bottom = navBarPadding)
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            shape = MaterialTheme.shapes.extraLarge
                        ) {
                            AnimatedContent(
                                targetState = activeTextInputId != null,
                                transitionSpec = {
                                    (
                                        fadeIn(animationSpec = tween(durationMillis = 220)) +
                                            slideInVertically(animationSpec = tween(220)) { it / 3 }
                                        ).togetherWith(
                                        fadeOut(animationSpec = tween(durationMillis = 180)) +
                                            slideOutVertically(animationSpec = tween(180)) { -it / 3 }
                                    )
                                },
                                label = "story-editor-toolbar-swap"
                            ) { isTextEditing ->
                                if (isTextEditing) {
                                    InlineTextToolbar(
                                        textBold = textBold,
                                        textItalic = textItalic,
                                        textBackgroundColor = textBackgroundColor,
                                        onBoldToggle = {
                                            pushUndoSnapshot()
                                            textBold = !textBold
                                            val index = textOverlays.indexOfFirst { it.id == activeTextInputId }
                                            if (index >= 0) {
                                                textOverlays[index] = textOverlays[index].copy(isBold = textBold)
                                            }
                                        },
                                        onItalicToggle = {
                                            pushUndoSnapshot()
                                            textItalic = !textItalic
                                            val index = textOverlays.indexOfFirst { it.id == activeTextInputId }
                                            if (index >= 0) {
                                                textOverlays[index] = textOverlays[index].copy(isItalic = textItalic)
                                            }
                                        },
                                        onColorClick = {
                                            colorTarget = ColorTarget.Text
                                            showColorDialog = true
                                        },
                                        onBackgroundClick = {
                                            colorTarget = ColorTarget.TextBackground
                                            showColorDialog = true
                                        },
                                        onDone = {
                                            val id = activeTextInputId
                                            activeTextInputId = null
                                            if (id != null) {
                                                val index = textOverlays.indexOfFirst { it.id == id }
                                                if (index >= 0 && textOverlays[index].text.isBlank()) {
                                                    pushUndoSnapshot()
                                                    textOverlays.removeAt(index)
                                                }
                                            }
                                        },
                                    )
                                } else {
                                    StoryEditorToolbar(
                                        selectedTool = selectedTool,
                                        onCropClick = {
                                            selectedTool = EditorTool.Crop
                                            activeTextInputId = null
                                        },
                                        onDrawClick = {
                                            selectedTool = EditorTool.Draw
                                            colorTarget = ColorTarget.Draw
                                            showColorDialog = false
                                        },
                                        onTextClick = {
                                            selectedTool = EditorTool.Crop
                                            pushUndoSnapshot()
                                            val id = Uuid.random().toString()
                                            val created = TextOverlay(
                                                id = id,
                                                text = "",
                                                offset = Offset(
                                                    x = (viewportSize.width / 2f).coerceAtLeast(140f),
                                                    y = (viewportSize.height / 2f).coerceAtLeast(220f),
                                                ),
                                                color = textColor,
                                                backgroundColor = textBackgroundColor,
                                                fontSizeSp = 34f,
                                                isBold = textBold,
                                                isItalic = textItalic,
                                                align = TextAlignOption.Left,
                                                boxWidthPx = (viewportSize.width * 0.68f).coerceIn(220f, 760f),
                                            )
                                            textOverlays.add(created)
                                            activeOverlayId = id
                                            activeTextInputId = id
                                        },
                                        onMentionClick = { showMentionDialog = true },
                                    )
                                }
                            }
                        }
                    }
                }

            if (isExporting) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(color = Color.White)
                        Text(
                            text = exportProgressPercent
                                ?.let { "Rendering video... $it%" }
                                ?: "Preparing story...",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
    }

    if (showColorDialog) {
        UnifiedColorPickerDialog(
            initialColor = when (colorTarget) {
                ColorTarget.Draw -> drawingColor
                ColorTarget.Text -> textColor
                ColorTarget.TextBackground -> textBackgroundColor
            },
            onDismiss = { showColorDialog = false },
            onColorSelected = { color ->
                pushUndoSnapshot()
                when (colorTarget) {
                    ColorTarget.Draw -> drawingColor = color
                    ColorTarget.Text -> {
                        textColor = color
                        val index = textOverlays.indexOfFirst { it.id == activeTextInputId }
                        if (index >= 0) {
                            textOverlays[index] = textOverlays[index].copy(color = color)
                        }
                    }
                    ColorTarget.TextBackground -> {
                        textBackgroundColor = color
                        val index = textOverlays.indexOfFirst { it.id == activeTextInputId }
                        if (index >= 0) {
                            textOverlays[index] = textOverlays[index].copy(backgroundColor = color)
                        }
                    }
                }
                showColorDialog = false
            }
        )
    }

    if (showMentionDialog) {
        MentionPickerDialog(
            suggestions = mentionSuggestions,
            onQueryChange = onMentionQueryChanged,
            onDismiss = { showMentionDialog = false },
            onAddMention = { username ->
                if (username.isBlank()) return@MentionPickerDialog
                pushUndoSnapshot()
                mentionOverlays.add(
                    MentionOverlay(
                        id = Uuid.random().toString(),
                        username = username,
                        offset = Offset(
                            x = (viewportSize.width / 2f).coerceAtLeast(100f),
                            y = (viewportSize.height / 2f).coerceAtLeast(200f),
                        )
                    )
                )
                showMentionDialog = false
            }
        )
    }
    }
}

@Composable
private fun StoryEditorTopBar(
    isExporting: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    showColorPicker: Boolean,
    showCropHint: Boolean,
    onClose: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onColorPickerClick: () -> Unit,
    onPost: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressiveIconButton(onClick = onClose, contentDescription = "Close") {
                Icon(imageVector = AppIcons.Close, contentDescription = null, tint = Color.White)
            }
            if (showColorPicker) {
                ExpressiveIconButton(onClick = onColorPickerClick, contentDescription = "Draw color") {
                    Icon(
                        imageVector = AppIcons.FormatColorFill,
                        contentDescription = null,
                        tint = Color.White
                    )
                }
            }
            if (showCropHint) {
                Text(
                    text = "Pinch to crop",
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            ExpressiveIconButton(onClick = onUndo, enabled = canUndo, contentDescription = "Undo") {
                Icon(
                    imageVector = AppIcons.Undo,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.alpha(if (canUndo) 1f else 0.4f)
                )
            }
            ExpressiveIconButton(onClick = onRedo, enabled = canRedo, contentDescription = "Redo") {
                Icon(
                    imageVector = AppIcons.Redo,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.alpha(if (canRedo) 1f else 0.4f)
                )
            }
            Button(onClick = onPost, enabled = !isExporting) {
                Text(text = "Post")
                Spacer(modifier = Modifier.width(6.dp))
                Icon(imageVector = AppIcons.Send, contentDescription = null)
            }
        }
    }
}

@Composable
private fun StoryCanvas(
    media: CreatePostMedia,
    isImage: Boolean,
    zoom: Float,
    pan: Offset,
    previewMode: Boolean,
    capturePreview: Boolean,
    captureOverlayOnly: Boolean,
    exportLayer: GraphicsLayer,
    drawStrokes: List<DrawStroke>,
    activeStroke: List<Offset>,
    textOverlays: List<TextOverlay>,
    mentionOverlays: List<MentionOverlay>,
    activeOverlayId: String?,
    activeTextInputId: String?,
    onActiveOverlayChanged: (String?) -> Unit,
    onTextOverlayClick: (String) -> Unit,
    onTextChanged: (String, String) -> Unit,
    onTextLayoutWidthChanged: (String, Float) -> Unit,
    onTransform: (pan: Offset, zoomFactor: Float) -> Unit,
    onDrawStrokeProgress: (List<Offset>) -> Unit,
    onDrawStrokeCommitted: (List<Offset>) -> Unit,
    drawingEnabled: Boolean,
    transformEnabled: Boolean,
    onCanvasSizeChanged: (IntSize) -> Unit,
    onTextMoveStart: () -> Unit,
    onTextOverlayTransformed: (String, Offset, Float) -> Unit,
    onMentionMoveStart: () -> Unit,
    onMentionOverlayMoved: (String, Offset) -> Unit,
) {
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val mediaSource = media.file.handle.id
    var isVideoPlaying by remember(media.file.handle.id) { mutableStateOf(true) }
    var videoPlaybackError by remember(media.file.handle.id) { mutableStateOf<String?>(null) }
    val composedStrokes = remember(drawStrokes, activeStroke) {
        if (activeStroke.isEmpty()) drawStrokes else {
            val result = drawStrokes.toMutableList()
            result.add(DrawStroke(activeStroke, Color.White, 6f))
            result
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        val maxWidthByHeight = maxHeight * TARGET_ASPECT
        val canvasWidth = if (maxWidth <= maxWidthByHeight) maxWidth else maxWidthByHeight
        val canvasHeight = canvasWidth / TARGET_ASPECT

        Box(
            modifier = Modifier
                .width(canvasWidth)
                .height(canvasHeight)
                .clip(RoundedCornerShape(24.dp))
                .drawWithContent {
                    exportLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(exportLayer)
                }
                .background(if (captureOverlayOnly) Color.Transparent else Color(0xFF0A0A0A))
                .border(
                    width = if (capturePreview) 0.dp else 1.dp,
                    color = if (capturePreview) Color.Transparent else Color.White.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(24.dp),
                )
                .onSizeChanged(onCanvasSizeChanged)
                .pointerInput(previewMode, transformEnabled) {
                    if (!previewMode && transformEnabled) {
                        detectTransformGestures { _, panChange, zoomChange, _ ->
                            onTransform(panChange, zoomChange)
                        }
                    }
                }
        ) {
        if (isImage) {
            SharedPlatformImage(
                source = mediaSource,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = 1.08f,
                        scaleY = 1.08f
                    )
                    .blur(30.dp)
                    .alpha(0.9f)
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.18f))
            )
            SharedPlatformImage(
                source = mediaSource,
                contentDescription = "Story media",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = zoom,
                        scaleY = zoom,
                        translationX = pan.x,
                        translationY = pan.y
                    )
            )
        } else if (!captureOverlayOnly) {
            StoryEditorVideoPlayer(
                source = mediaSource,
                isPlaying = isVideoPlaying,
                onPlayingChanged = { isVideoPlaying = it },
                onPlaybackError = { videoPlaybackError = it },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = zoom,
                        scaleY = zoom,
                        translationX = pan.x,
                        translationY = pan.y
                    )
            )

            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)
            ) {
                IconButton(
                    onClick = {
                        val nextPlaying = !isVideoPlaying
                        if (nextPlaying) {
                            videoPlaybackError = null
                        }
                        isVideoPlaying = nextPlaying
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = if (isVideoPlaying) AppIcons.Pause else AppIcons.PlayArrow,
                        contentDescription = if (isVideoPlaying) "Pause preview" else "Play preview",
                        tint = Color.White
                    )
                }
            }

            if (!videoPlaybackError.isNullOrBlank()) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 12.dp, start = 12.dp, end = 12.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)
                ) {
                    Text(
                        text = videoPlaybackError.orEmpty(),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }
        }

        if (isImage) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(drawingEnabled, previewMode) {
                        if (!previewMode && drawingEnabled) {
                            val points = mutableListOf<Offset>()
                            detectDragGestures(
                                onDragStart = { offset ->
                                    points.clear()
                                    points.add(offset)
                                    onDrawStrokeProgress(points.toList())
                                },
                                onDrag = { change, _ ->
                                    points.add(change.position)
                                    onDrawStrokeProgress(points.toList())
                                },
                                onDragEnd = {
                                    onDrawStrokeCommitted(points.toList())
                                },
                                onDragCancel = {
                                    onDrawStrokeCommitted(points.toList())
                                }
                            )
                        }
                    }
            ) {
                composedStrokes.forEach { stroke ->
                    if (stroke.points.size < 2) return@forEach
                    val path = Path().apply {
                        moveTo(stroke.points.first().x, stroke.points.first().y)
                        for (i in 1 until stroke.points.size) {
                            val prev = stroke.points[i - 1]
                            val current = stroke.points[i]
                            val midX = (prev.x + current.x) / 2f
                            val midY = (prev.y + current.y) / 2f
                            quadraticBezierTo(prev.x, prev.y, midX, midY)
                        }
                    }
                    drawPath(
                        path = path,
                        color = stroke.color,
                        style = Stroke(
                            width = stroke.widthPx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = PathEffect.cornerPathEffect(8f)
                        )
                    )
                }
            }
        }

        textOverlays.forEach { overlay ->
            val isActive = !capturePreview && overlay.id == activeOverlayId
            val horizontalPaddingPx = with(density) { 8.dp.toPx() }
            val verticalPaddingPx = with(density) { 4.dp.toPx() }
            val cornerRadiusPx = with(density) { 10.dp.toPx() }
            val textStyle = TextStyle(
                color = overlay.color,
                fontSize = overlay.fontSizeSp.sp,
                fontWeight = if (overlay.isBold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (overlay.isItalic) FontStyle.Italic else FontStyle.Normal,
                textAlign = TextAlign.Start,
                textDirection = TextDirection.Content
            )
            val baseModifier = Modifier
                .align(Alignment.TopStart)
                .offsetFromCenter(overlay.offset)
                .clip(RoundedCornerShape(10.dp))
                .border(
                    width = if (isActive) 1.dp else 0.dp,
                    color = if (isActive) Color.White else Color.Transparent,
                    shape = RoundedCornerShape(10.dp)
                )
                .pointerInput(overlay.id, previewMode) {
                    if (!previewMode) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            onActiveOverlayChanged(overlay.id)
                            var hasTransformed = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break

                                val panDelta = if (pressed.size > 1) {
                                    event.calculatePan()
                                } else {
                                    pressed.first().positionChange()
                                }
                                val zoomFactor = if (pressed.size > 1) {
                                    event.calculateZoom()
                                } else {
                                    1f
                                }

                                val hasPan = panDelta != Offset.Zero
                                val hasZoom = kotlin.math.abs(zoomFactor - 1f) > 0.001f
                                if (hasPan || hasZoom) {
                                    if (!hasTransformed) {
                                        onTextMoveStart()
                                        hasTransformed = true
                                    }
                                    onTextOverlayTransformed(overlay.id, panDelta, zoomFactor)
                                }

                                event.changes.forEach { change ->
                                    if (change.positionChanged()) {
                                        change.consume()
                                    }
                                }
                            }
                            onActiveOverlayChanged(null)
                        }
                    }
                }
                .clickable(enabled = !previewMode) { onTextOverlayClick(overlay.id) }

            if (activeTextInputId == overlay.id && !previewMode) {
                val editorContainerWidthPx = overlay.boxWidthPx + (horizontalPaddingPx * 2f)
                BasicTextField(
                    value = overlay.text,
                    onValueChange = { onTextChanged(overlay.id, it) },
                    modifier = baseModifier
                        .width(with(density) { editorContainerWidthPx.toDp() })
                        .background(
                            if (overlay.backgroundColor.alpha > 0f) overlay.backgroundColor else Color.Transparent,
                            RoundedCornerShape(10.dp)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    textStyle = textStyle,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(overlay.color),
                    maxLines = 4,
                    onTextLayout = { layoutResult ->
                        val nextWidth = layoutResult.size.width.toFloat()
                        onTextLayoutWidthChanged(overlay.id, nextWidth)
                    }
                )
            } else {
                val layout = textMeasurer.measure(
                    text = AnnotatedString(overlay.text.ifBlank { " " }),
                    style = textStyle,
                    constraints = Constraints(maxWidth = overlay.boxWidthPx.roundToInt().coerceAtLeast(1)),
                    maxLines = 4,
                )
                val left = (0 until layout.lineCount).minOfOrNull(layout::getLineLeft) ?: 0f
                val right = (0 until layout.lineCount).maxOfOrNull(layout::getLineRight) ?: left
                val previewWidthPx = (right - left).coerceAtLeast(0f) + horizontalPaddingPx * 2f
                val previewHeightPx = layout.size.height + verticalPaddingPx * 2f
                Canvas(
                    modifier = baseModifier
                        .width(with(density) { previewWidthPx.toDp() })
                        .height(with(density) { previewHeightPx.toDp() })
                ) {
                    if (overlay.text.isNotBlank()) {
                        drawRoundRect(overlay.backgroundColor, cornerRadius = CornerRadius(cornerRadiusPx))
                        drawText(layout, topLeft = Offset(horizontalPaddingPx - left, verticalPaddingPx))
                    }
                }
            }
        }

        mentionOverlays.forEach { mention ->
            val isActive = !capturePreview && mention.id == activeOverlayId
            Surface(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offsetFromCenter(mention.offset)
                    .pointerInput(mention.id, previewMode) {
                        if (!previewMode) {
                            detectDragGestures(
                                onDragStart = {
                                    onMentionMoveStart()
                                    onActiveOverlayChanged(mention.id)
                                },
                                onDrag = { _, dragAmount ->
                                    onMentionOverlayMoved(mention.id, dragAmount)
                                },
                                onDragEnd = { onActiveOverlayChanged(null) }
                            )
                        }
                    }
                    .clickable(enabled = !previewMode) { onActiveOverlayChanged(mention.id) },
                shape = RoundedCornerShape(14.dp),
                color = Color.Black.copy(alpha = 0.55f),
                border = if (isActive) {
                    androidx.compose.foundation.BorderStroke(1.dp, Color.White)
                } else {
                    null
                }
            ) {
                Text(
                    text = "@${mention.username}",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
        }
    }
}

@Composable
private fun StoryEditorVideoPlayer(
    source: String,
    isPlaying: Boolean,
    onPlayingChanged: (Boolean) -> Unit,
    onPlaybackError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LocalMobileVideoSurface.current(
        MobileVideoRequest(
            source = source,
            paused = !isPlaying,
            repeat = true,
            zoom = true,
            onStarted = { onPlayingChanged(true) },
            onError = { errorMessage ->
                onPlayingChanged(false)
                onPlaybackError(errorMessage.ifBlank { "Video preview failed. Try again." })
            },
        ),
        modifier,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StoryEditorToolbar(
    selectedTool: EditorTool,
    onCropClick: () -> Unit,
    onDrawClick: () -> Unit,
    onTextClick: () -> Unit,
    onMentionClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolbarIconButton(
            icon = AppIcons.Crop,
            label = "Crop",
            selected = selectedTool == EditorTool.Crop,
            onClick = onCropClick
        )
        ToolbarIconButton(
            icon = AppIcons.Brush,
            label = "Draw",
            selected = selectedTool == EditorTool.Draw,
            onClick = onDrawClick
        )
        ToolbarIconButton(
            icon = AppIcons.TextFields,
            label = "Text",
            selected = false,
            onClick = onTextClick
        )
        ToolbarIconButton(
            icon = AppIcons.AlternateEmail,
            label = "Mention",
            selected = false,
            onClick = onMentionClick
        )
    }
}

@Composable
private fun ToolbarIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.92f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f),
        label = "toolbarButtonScale"
    )
    Surface(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.padding(10.dp).size(20.dp)
        )
    }
}

@Composable
private fun ExpressiveIconButton(
    onClick: () -> Unit,
    enabled: Boolean = true,
    contentDescription: String,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed && enabled) 0.9f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 430f),
        label = "topButtonScale"
    )
    Box(
        modifier = Modifier
            .size(40.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun InlineTextToolbar(
    textBold: Boolean,
    textItalic: Boolean,
    textBackgroundColor: Color,
    onBoldToggle: () -> Unit,
    onItalicToggle: () -> Unit,
    onColorClick: () -> Unit,
    onBackgroundClick: () -> Unit,
    onDone: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(selected = textBold, onClick = onBoldToggle, label = { Text("B") })
            FilterChip(selected = textItalic, onClick = onItalicToggle, label = { Text("I") })
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColorSwatch(color = textBackgroundColor, onClick = onBackgroundClick)
            IconButton(onClick = onColorClick) {
                Icon(imageVector = AppIcons.FormatColorText, contentDescription = "Text color")
            }
            ExpressiveIconButton(onClick = onDone, contentDescription = "Done editing text") {
                Icon(imageVector = AppIcons.Done, contentDescription = null)
            }
        }
    }
}

@Composable
private fun MentionPickerDialog(
    suggestions: List<String>,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onAddMention: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) {
        onQueryChange(query.trim().removePrefix("@"))
    }
    val visibleSuggestions = remember(suggestions) {
        suggestions.distinct().take(6)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add mention") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it.removePrefix("@") },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Username") },
                    singleLine = true
                )
                visibleSuggestions.forEach { username ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { onAddMention(username) },
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "@$username",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                if (visibleSuggestions.isEmpty()) {
                    Text(
                        text = "No users found",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onAddMention(query.trim().removePrefix("@")) }) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnifiedColorPickerDialog(
    initialColor: Color,
    onDismiss: () -> Unit,
    onColorSelected: (Color) -> Unit,
) {
    val palette = remember {
        listOf(
            Color.Transparent,
            Color.White,
            Color.Black,
            Color.Red,
            Color(0xFFFF9800),
            Color.Yellow,
            Color(0xFF8BC34A),
            Color.Green,
            Color(0xFF00BCD4),
            Color.Cyan,
            Color.Blue,
            Color(0xFF3F51B5),
            Color(0xFFE91E63),
            Color.Magenta
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    palette.forEach { color ->
                        ColorSwatch(
                            color = color,
                            selected = color == initialColor,
                            onClick = { onColorSelected(color) }
                        )
                    }
                }
            }
        },
        confirmButton = {}
    )
}

@Composable
private fun ColorSwatch(
    color: Color,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(if (color.alpha == 0f) Color.Black.copy(alpha = 0.08f) else color)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Color.White else Color.White.copy(alpha = 0.45f),
                shape = CircleShape
            )
            .clickable(onClick = onClick)
    ) {
        if (color.alpha == 0f) {
            Icon(
                imageVector = AppIcons.Close,
                contentDescription = "Transparent",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(16.dp)
            )
        }
    }
}

private fun Modifier.offsetFromCenter(centerPoint: Offset): Modifier {
    return this.then(
        Modifier.graphicsLayer {
            translationX = centerPoint.x
            translationY = centerPoint.y
        }
    )
}
