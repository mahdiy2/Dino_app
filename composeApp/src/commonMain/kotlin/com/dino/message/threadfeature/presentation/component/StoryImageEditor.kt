package com.dino.message.threadfeature.presentation.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.dino.message.corefeature.domain.upload.MediaFileHandle
import com.dino.message.corefeature.domain.upload.ReadableMediaFile
import com.dino.message.corefeature.domain.upload.UploadInputProvider
import kotlinx.io.readByteArray
import kotlinx.coroutines.CancellationException
import kotlinx.io.Buffer

internal class StoryImageCodec(
    val decode: (ByteArray) -> ImageBitmap,
    val encodeJpeg: (ImageBitmap) -> ByteArray,
)

internal val LocalStoryImageCodec = staticCompositionLocalOf<StoryImageCodec?> { null }

internal class StoryImageEdits(original: ReadableMediaFile) {
    private val file = original
    var export: (suspend () -> ReadableMediaFile)? = null
    private var cachedKey: Any? = null
    private var cachedFile: ReadableMediaFile? = null

    suspend fun editedFile(key: Any, encode: suspend () -> ByteArray): ReadableMediaFile {
        if (key == cachedKey) cachedFile?.let { return it }
        var bytes: ByteArray? = encode()
        val result = ReadableMediaFile(
            handle = MediaFileHandle(file.handle.id, file.handle.displayName.substringBeforeLast('.') + ".jpg",
                "image/jpeg", checkNotNull(bytes).size.toLong()),
            openInput = UploadInputProvider { Buffer().apply { write(checkNotNull(bytes)) } },
            release = { bytes = null },
        )
        cachedFile?.release()
        cachedKey = key
        cachedFile = result
        return result
    }

    fun clear() {
        export = null
        cachedFile?.release()
        cachedFile = null
        cachedKey = null
    }
}

@Composable
internal fun StoryImageEditor(file: ReadableMediaFile, edits: StoryImageEdits, enabled: Boolean) {
    val codec = LocalStoryImageCodec.current ?: return
    var image by remember(file) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(file) { mutableStateOf(false) }
    LaunchedEffect(file, codec) {
        try {
            image = codec.decode(file.openInput.open().use { it.readByteArray() })
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val bitmap = image
    if (bitmap == null) {
        if (failed) Text("Preview unavailable. You can still publish the original image.")
        return
    }

    val layer = rememberGraphicsLayer()
    val draft = remember(file) { StoryEditingDraft() }
    var zoom by remember(file) { mutableStateOf(1f) }
    var pan by remember(file) { mutableStateOf(Offset.Zero) }
    var caption by remember(file) { mutableStateOf("") }
    var drawMode by remember(file) { mutableStateOf(false) }
    var stroke by remember(file) { mutableStateOf(emptyList<Offset>()) }
    val snapshot = draft.snapshot(zoom, pan.x, pan.y)
    val changed = zoom != 1f || pan != Offset.Zero || caption.isNotBlank() || snapshot.drawStrokes.isNotEmpty()
    DisposableEffect(edits, snapshot, caption, changed) {
        edits.export = if (!changed) null else suspend {
            edits.editedFile(snapshot to caption) { codec.encodeJpeg(layer.toImageBitmap()) }
        }
        onDispose { edits.export = null }
    }

    Column {
        Box(
            Modifier.widthIn(max = 300.dp).aspectRatio(9f / 16f).clipToBounds()
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                }
                .pointerInput(enabled, drawMode, file) {
                    if (!enabled) return@pointerInput
                    var beforeDrag = Offset.Zero
                    detectDragGestures(
                        onDragStart = { start ->
                            beforeDrag = pan
                            draft.history.record(draft.snapshot(zoom, pan.x, pan.y))
                            if (drawMode) stroke = listOf(start)
                        },
                        onDragEnd = {
                            if (stroke.size > 1) draft.drawStrokes.add(DrawStroke(stroke, Color.White, 5f))
                            stroke = emptyList()
                        },
                        onDragCancel = {
                            pan = beforeDrag
                            stroke = emptyList()
                        },
                    ) { change, amount ->
                        change.consume()
                        if (drawMode) stroke = stroke + change.position
                        else pan += amount
                    }
                },
        ) {
            Image(
                bitmap, "Story preview",
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = pan.x
                    translationY = pan.y
                },
                contentScale = ContentScale.Crop,
            )
            Canvas(Modifier.fillMaxSize()) {
                draft.drawStrokes.forEach { item ->
                    item.points.zipWithNext().forEach { (from, to) ->
                        drawLine(item.color, from, to, item.widthPx, StrokeCap.Round)
                    }
                }
                stroke.zipWithNext().forEach { (from, to) -> drawLine(Color.White, from, to, 5f, StrokeCap.Round) }
            }
            if (caption.isNotBlank()) Text(
                caption,
                modifier = Modifier.align(Alignment.BottomCenter),
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
            )
        }
        Text("Crop zoom")
        Slider(
            value = zoom, valueRange = 1f..3f, enabled = enabled,
            onValueChange = { zoom = it },
            onValueChangeFinished = { if (zoom == 1f) pan = Offset.Zero },
        )
        OutlinedTextField(
            caption, { caption = it }, enabled = enabled,
            label = { Text("Text overlay") },
        )
        Row {
            TextButton(onClick = { drawMode = !drawMode }, enabled = enabled) {
                Text(if (drawMode) "Move image" else "Draw")
            }
            TextButton(
                enabled = enabled && draft.history.canUndo,
                onClick = {
                    draft.history.undo(snapshot)?.let {
                        zoom = it.zoom
                        pan = Offset(it.panX, it.panY)
                        draft.restoreOverlays(it)
                    }
                },
            ) { Text("Undo gesture") }
        }
    }
}
