package com.dino.message.threadfeature.presentation.component

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.util.TypedValue
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import androidx.core.content.res.ResourcesCompat
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Crop
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Effects
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.dino.message.R
import com.dino.message.corefeature.data.upload.AndroidUploadContentProvider
import com.dino.message.threadfeature.domain.model.CreatePostMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private const val TARGET_ASPECT = 9f / 16f
private const val DEFAULT_EXPORT_WIDTH = 1080
private const val DEFAULT_EXPORT_HEIGHT = 1920

internal suspend fun exportEditedStoryImage(
    context: Context,
    source: CreatePostMedia,
    viewportSize: IntSize,
    zoom: Float,
    pan: Offset,
    drawStrokes: List<DrawStroke>,
    textOverlays: List<TextOverlay>,
    mentionOverlays: List<MentionOverlay>,
): CreatePostMedia? = withContext(Dispatchers.Default) {
    val bitmap = decodeBitmap(context, source.androidUri())?.let(::ensureSoftwareBitmap) ?: return@withContext null
    val targetWidth = DEFAULT_EXPORT_WIDTH
    val targetHeight = DEFAULT_EXPORT_HEIGHT
    val previewWidthPx = viewportSize.width.takeIf { it > 0 } ?: targetWidth
    val previewHeightPx = viewportSize.height.takeIf { it > 0 } ?: targetHeight
    val previewWidth = previewWidthPx.toFloat()
    val previewHeight = previewHeightPx.toFloat()

    // Render exactly what the editor shows at viewport resolution first.
    val previewComposite = Bitmap.createBitmap(previewWidthPx, previewHeightPx, Bitmap.Config.ARGB_8888)
    val previewCanvas = android.graphics.Canvas(previewComposite)
    drawBaseImageLikeEditor(
        canvas = previewCanvas,
        bitmap = bitmap,
        viewportWidth = previewWidth,
        viewportHeight = previewHeight,
        zoom = zoom,
        pan = pan
    )

    val strokePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    drawStrokes.forEach { stroke ->
        if (stroke.points.size < 2) return@forEach
        strokePaint.color = stroke.color.toArgb()
        strokePaint.strokeWidth = stroke.widthPx
        val path = android.graphics.Path()
        val first = stroke.points.first()
        path.moveTo(first.x, first.y)
        for (i in 1 until stroke.points.size) {
            val prev = stroke.points[i - 1]
            val current = stroke.points[i]
            val midX = (prev.x + current.x) / 2f
            val midY = (prev.y + current.y) / 2f
            path.quadTo(
                prev.x,
                prev.y,
                midX,
                midY
            )
        }
        previewCanvas.drawPath(path, strokePaint)
    }

    val textPaint = Paint().apply {
        isAntiAlias = true
    }
    val textBgPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
    }

    textOverlays.forEach { overlay ->
        textPaint.color = overlay.color.toArgb()
        val fontPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            overlay.fontSizeSp,
            context.resources.displayMetrics
        )
        textPaint.textSize = fontPx
        textPaint.typeface = resolveStoryTextTypeface(
            context = context,
            isBold = overlay.isBold,
            isItalic = overlay.isItalic
        )
        val x = overlay.offset.x
        val y = overlay.offset.y
        drawWrappedTextOverlayToCanvas(
            canvas = previewCanvas,
            anchorX = x,
            anchorY = y,
            text = overlay.text,
            textPaint = textPaint,
            backgroundColor = overlay.backgroundColor,
            backgroundPaint = textBgPaint,
            boxWidthPx = overlay.boxWidthPx,
            horizontalPaddingPx = 8f,
            verticalPaddingPx = 4f,
            cornerRadiusPx = 10f
        )
    }

    val mentionPaint = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.WHITE
        textSize = 34f
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.BOLD)
    }
    val mentionBgPaint = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.parseColor("#77000000")
    }

    mentionOverlays.forEach { mention ->
        val x = mention.offset.x
        val y = mention.offset.y
        drawMentionOverlayToCanvas(
            canvas = previewCanvas,
            anchorX = x,
            anchorY = y,
            username = mention.username,
            textPaint = mentionPaint,
            backgroundPaint = mentionBgPaint,
            horizontalPaddingPx = 10f,
            verticalPaddingPx = 6f,
            cornerRadiusPx = 14f
        )
    }

    val export = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(export)
    val dstRect = RectF(0f, 0f, targetWidth.toFloat(), targetHeight.toFloat())
    canvas.drawBitmap(previewComposite, null, dstRect, null)

    val outFile = File(
        context.cacheDir,
        "story_editor_${UUID.randomUUID()}.jpg"
    )
    FileOutputStream(outFile).use { stream ->
        export.compress(Bitmap.CompressFormat.JPEG, 92, stream)
    }

    bitmap.recycle()
    previewComposite.recycle()
    export.recycle()

    CreatePostMedia(
        file = AndroidUploadContentProvider(context.contentResolver).readableMediaFile(
            uri = Uri.fromFile(outFile),
            displayName = outFile.name,
            mimeType = "image/jpeg",
            sizeBytes = outFile.length(),
        ).copy(release = { outFile.delete() }),
    )
}

@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun exportEditedStoryVideo(
    context: Context,
    source: CreatePostMedia,
    viewportSize: IntSize,
    zoom: Float,
    pan: Offset,
    drawStrokes: List<DrawStroke>,
    textOverlays: List<TextOverlay>,
    mentionOverlays: List<MentionOverlay>,
    onProgress: (Int) -> Unit = {},
): CreatePostMedia? {
    val overlayBitmap = withContext(Dispatchers.Default) {
        renderOverlayBitmap(
            context = context,
            viewportSize = viewportSize,
            drawStrokes = drawStrokes,
            textOverlays = textOverlays,
            mentionOverlays = mentionOverlays
        )
    }

    val outFile = File(
        context.cacheDir,
        "story_editor_${UUID.randomUUID()}.mp4"
    )
    if (outFile.exists()) {
        outFile.delete()
    }

    val effects = mutableListOf<Effect>()
    buildCropEffect(
        viewportSize = viewportSize,
        zoom = zoom,
        pan = pan
    )?.let(effects::add)
    effects.add(
        Presentation.createForWidthAndHeight(
            DEFAULT_EXPORT_WIDTH,
            DEFAULT_EXPORT_HEIGHT,
            Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        )
    )
    effects.add(
        OverlayEffect(
            listOf(
                BitmapOverlay.createStaticBitmapOverlay(overlayBitmap)
            )
        )
    )

    val editedItem = EditedMediaItem.Builder(
        MediaItem.fromUri(source.androidUri())
    ).setEffects(
        Effects(
            emptyList(),
            effects
        )
    ).build()

    val exported = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<Boolean> { continuation ->
            var progressJob: Job? = null
            val transformer = Transformer.Builder(context)
                .addListener(
                    object : Transformer.Listener {
                        override fun onCompleted(
                            composition: androidx.media3.transformer.Composition,
                            exportResult: ExportResult
                        ) {
                            onProgress(100)
                            progressJob?.cancel()
                            if (continuation.isActive) {
                                continuation.resume(true)
                            }
                        }

                        override fun onError(
                            composition: androidx.media3.transformer.Composition,
                            exportResult: ExportResult,
                            exportException: ExportException
                        ) {
                            progressJob?.cancel()
                            if (continuation.isActive) {
                                continuation.resume(false)
                            }
                        }
                    }
                )
                .build()

            val progressHolder = androidx.media3.transformer.ProgressHolder()
            progressJob = launch {
                while (isActive) {
                    when (transformer.getProgress(progressHolder)) {
                        Transformer.PROGRESS_STATE_AVAILABLE -> {
                            onProgress(progressHolder.progress.coerceIn(0, 99))
                        }
                        Transformer.PROGRESS_STATE_WAITING_FOR_AVAILABILITY -> {
                            onProgress(0)
                        }
                    }
                    delay(120)
                }
            }

            continuation.invokeOnCancellation {
                progressJob?.cancel()
                transformer.cancel()
            }

            transformer.start(editedItem, outFile.absolutePath)
        }
    }

    if (!exported || !outFile.exists() || outFile.length() <= 0L) {
        if (outFile.exists()) {
            outFile.delete()
        }
        return null
    }

    return CreatePostMedia(
        file = AndroidUploadContentProvider(context.contentResolver).readableMediaFile(
            uri = Uri.fromFile(outFile),
            displayName = outFile.name,
            mimeType = MimeTypes.VIDEO_MP4,
            sizeBytes = outFile.length(),
        ).copy(release = { outFile.delete() }),
    )
}

private fun CreatePostMedia.androidUri(): Uri = Uri.parse(file.handle.id)

private fun buildCropEffect(
    viewportSize: IntSize,
    zoom: Float,
    pan: Offset,
): Crop? {
    if (zoom <= 1.01f && kotlin.math.abs(pan.x) < 1f && kotlin.math.abs(pan.y) < 1f) {
        return null
    }
    val width = viewportSize.width.takeIf { it > 0 }?.toFloat() ?: DEFAULT_EXPORT_WIDTH.toFloat()
    val height = viewportSize.height.takeIf { it > 0 }?.toFloat() ?: DEFAULT_EXPORT_HEIGHT.toFloat()
    val tx = (2f * pan.x / width).coerceIn(-1f, 1f)
    val ty = (-2f * pan.y / height).coerceIn(-1f, 1f)
    val left = ((-1f - tx) / zoom).coerceIn(-1f, 0.9f)
    val right = ((1f - tx) / zoom).coerceIn(-0.9f, 1f)
    val top = ((1f - ty) / zoom).coerceIn(-0.9f, 1f)
    val bottom = ((-1f - ty) / zoom).coerceIn(-1f, 0.9f)
    if (right - left <= 0.1f || top - bottom <= 0.1f) {
        return null
    }
    return Crop(left, right, bottom, top)
}

private fun renderOverlayBitmap(
    context: Context,
    viewportSize: IntSize,
    drawStrokes: List<DrawStroke>,
    textOverlays: List<TextOverlay>,
    mentionOverlays: List<MentionOverlay>,
): Bitmap {
    val previewWidthPx = viewportSize.width.takeIf { it > 0 } ?: DEFAULT_EXPORT_WIDTH
    val previewHeightPx = viewportSize.height.takeIf { it > 0 } ?: DEFAULT_EXPORT_HEIGHT
    val previewOverlay = Bitmap.createBitmap(previewWidthPx, previewHeightPx, Bitmap.Config.ARGB_8888)
    val previewCanvas = android.graphics.Canvas(previewOverlay)

    val strokePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    drawStrokes.forEach { stroke ->
        if (stroke.points.size < 2) return@forEach
        strokePaint.color = stroke.color.toArgb()
        strokePaint.strokeWidth = stroke.widthPx
        val path = android.graphics.Path()
        val first = stroke.points.first()
        path.moveTo(first.x, first.y)
        for (i in 1 until stroke.points.size) {
            val prev = stroke.points[i - 1]
            val current = stroke.points[i]
            val midX = (prev.x + current.x) / 2f
            val midY = (prev.y + current.y) / 2f
            path.quadTo(
                prev.x,
                prev.y,
                midX,
                midY
            )
        }
        previewCanvas.drawPath(path, strokePaint)
    }

    val textPaint = Paint().apply {
        isAntiAlias = true
    }
    val textBgPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
    }

    textOverlays.forEach { overlay ->
        textPaint.color = overlay.color.toArgb()
        val fontPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            overlay.fontSizeSp,
            context.resources.displayMetrics
        )
        textPaint.textSize = fontPx
        textPaint.typeface = resolveStoryTextTypeface(
            context = context,
            isBold = overlay.isBold,
            isItalic = overlay.isItalic
        )
        val x = overlay.offset.x
        val y = overlay.offset.y
        drawWrappedTextOverlayToCanvas(
            canvas = previewCanvas,
            anchorX = x,
            anchorY = y,
            text = overlay.text,
            textPaint = textPaint,
            backgroundColor = overlay.backgroundColor,
            backgroundPaint = textBgPaint,
            boxWidthPx = overlay.boxWidthPx,
            horizontalPaddingPx = 8f,
            verticalPaddingPx = 4f,
            cornerRadiusPx = 10f
        )
    }

    val mentionPaint = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.WHITE
        textSize = 34f
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.BOLD)
    }
    val mentionBgPaint = Paint().apply {
        isAntiAlias = true
        color = android.graphics.Color.parseColor("#77000000")
    }

    mentionOverlays.forEach { mention ->
        val x = mention.offset.x
        val y = mention.offset.y
        drawMentionOverlayToCanvas(
            canvas = previewCanvas,
            anchorX = x,
            anchorY = y,
            username = mention.username,
            textPaint = mentionPaint,
            backgroundPaint = mentionBgPaint,
            horizontalPaddingPx = 10f,
            verticalPaddingPx = 6f,
            cornerRadiusPx = 14f
        )
    }

    val export = Bitmap.createBitmap(DEFAULT_EXPORT_WIDTH, DEFAULT_EXPORT_HEIGHT, Bitmap.Config.ARGB_8888)
    val exportCanvas = android.graphics.Canvas(export)
    val dstRect = RectF(0f, 0f, DEFAULT_EXPORT_WIDTH.toFloat(), DEFAULT_EXPORT_HEIGHT.toFloat())
    exportCanvas.drawBitmap(previewOverlay, null, dstRect, null)
    previewOverlay.recycle()

    return export
}

private fun drawWrappedTextOverlayToCanvas(
    canvas: android.graphics.Canvas,
    anchorX: Float,
    anchorY: Float,
    text: String,
    textPaint: Paint,
    backgroundColor: Color,
    backgroundPaint: Paint,
    boxWidthPx: Float,
    horizontalPaddingPx: Float,
    verticalPaddingPx: Float,
    cornerRadiusPx: Float,
    maxLines: Int = 4,
) {
    if (text.isBlank()) return
    val metrics = buildWrappedTextLayoutMetrics(
        text = text,
        textPaint = textPaint,
        boxWidthPx = boxWidthPx,
        maxLines = maxLines
    )
    if (backgroundColor.alpha > 0f) {
        backgroundPaint.color = backgroundColor.toArgb()
        val rect = RectF(
            anchorX,
            anchorY,
            anchorX + metrics.contentWidth + (horizontalPaddingPx * 2f),
            anchorY + metrics.layout.height + (verticalPaddingPx * 2f)
        )
        canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, backgroundPaint)
    }
    canvas.save()
    canvas.translate(
        anchorX + horizontalPaddingPx - metrics.minLineLeft,
        anchorY + verticalPaddingPx
    )
    metrics.layout.draw(canvas)
    canvas.restore()
}

private data class WrappedTextLayoutMetrics(
    val layout: StaticLayout,
    val minLineLeft: Float,
    val contentWidth: Float,
)

private fun buildWrappedTextLayoutMetrics(
    text: String,
    textPaint: Paint,
    boxWidthPx: Float,
    maxLines: Int,
): WrappedTextLayoutMetrics {
    val safeText = text.ifBlank { " " }
    val layoutWidth = boxWidthPx.roundToInt().coerceAtLeast(1)
    val layout = StaticLayout.Builder
        .obtain(safeText, 0, safeText.length, TextPaint(textPaint), layoutWidth)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(false)
        .setMaxLines(maxLines.coerceAtLeast(1))
        .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
        .build()
    val minLineLeft = (0 until layout.lineCount)
        .minOfOrNull { line -> layout.getLineLeft(line) } ?: 0f
    val maxLineRight = (0 until layout.lineCount)
        .maxOfOrNull { line -> layout.getLineRight(line) } ?: 0f
    return WrappedTextLayoutMetrics(
        layout = layout,
        minLineLeft = minLineLeft,
        contentWidth = (maxLineRight - minLineLeft).coerceAtLeast(0f)
    )
}

private fun resolveStoryTextTypeface(
    context: Context,
    isBold: Boolean,
    isItalic: Boolean,
): android.graphics.Typeface {
    val configuration = context.resources.configuration
    val language = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        configuration.locales[0]?.language
    } else {
        @Suppress("DEPRECATION")
        configuration.locale?.language
    }.orEmpty()

    val isFarsi = language.equals("fa", ignoreCase = true)
    val normalTypeface = if (isFarsi) {
        ResourcesCompat.getFont(context, R.font.shabnam) ?: android.graphics.Typeface.DEFAULT
    } else {
        android.graphics.Typeface.DEFAULT
    }
    val boldTypeface = if (isFarsi) {
        ResourcesCompat.getFont(context, R.font.shabnam_bold) ?: normalTypeface
    } else {
        android.graphics.Typeface.DEFAULT_BOLD
    }

    val baseTypeface = if (isBold) boldTypeface else normalTypeface
    return when {
        isBold && isItalic -> android.graphics.Typeface.create(baseTypeface, android.graphics.Typeface.BOLD_ITALIC)
        isItalic -> android.graphics.Typeface.create(baseTypeface, android.graphics.Typeface.ITALIC)
        isBold -> boldTypeface
        else -> baseTypeface
    }
}

private fun drawBaseImageLikeEditor(
    canvas: android.graphics.Canvas,
    bitmap: Bitmap,
    viewportWidth: Float,
    viewportHeight: Float,
    zoom: Float,
    pan: Offset,
) {
    val blurredBackground = createApproxBlurBitmap(bitmap)
    drawBitmapWithEditorTransform(
        canvas = canvas,
        bitmap = blurredBackground,
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        zoom = 1f,
        pan = Offset.Zero,
        scaleToFill = true
    )
    canvas.drawRect(
        0f,
        0f,
        viewportWidth,
        viewportHeight,
        Paint().apply { color = android.graphics.Color.argb(46, 0, 0, 0) }
    )
    drawBitmapWithEditorTransform(
        canvas = canvas,
        bitmap = bitmap,
        viewportWidth = viewportWidth,
        viewportHeight = viewportHeight,
        zoom = zoom,
        pan = pan,
        scaleToFill = false
    )
    if (blurredBackground !== bitmap && !blurredBackground.isRecycled) {
        blurredBackground.recycle()
    }
}

private fun drawBitmapWithEditorTransform(
    canvas: android.graphics.Canvas,
    bitmap: Bitmap,
    viewportWidth: Float,
    viewportHeight: Float,
    zoom: Float,
    pan: Offset,
    scaleToFill: Boolean,
) {
    val baseScale = if (scaleToFill) {
        max(viewportWidth / bitmap.width, viewportHeight / bitmap.height)
    } else {
        min(viewportWidth / bitmap.width, viewportHeight / bitmap.height)
    }
    val baseTx = (viewportWidth - bitmap.width * baseScale) / 2f
    val baseTy = (viewportHeight - bitmap.height * baseScale) / 2f
    val centerX = viewportWidth / 2f
    val centerY = viewportHeight / 2f

    val matrix = android.graphics.Matrix().apply {
        postScale(baseScale, baseScale)
        postTranslate(baseTx, baseTy)
        postTranslate(-centerX, -centerY)
        postScale(zoom, zoom)
        postTranslate(centerX, centerY)
        postTranslate(pan.x, pan.y)
    }
    canvas.drawBitmap(bitmap, matrix, null)
}

private fun createApproxBlurBitmap(bitmap: Bitmap): Bitmap {
    val longEdge = max(bitmap.width, bitmap.height)
    val targetLongEdge = 540
    val scale = if (longEdge > targetLongEdge) {
        targetLongEdge.toFloat() / longEdge.toFloat()
    } else {
        1f
    }
    val sampleWidth = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
    val sampleHeight = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
    val sampled = Bitmap.createScaledBitmap(bitmap, sampleWidth, sampleHeight, true)
    val radius = (max(sampleWidth, sampleHeight) / 40).coerceIn(6, 14)
    val blurredSample = boxBlurBitmap(sampled, radius = radius, passes = 3)
    if (sampled !== bitmap && sampled !== blurredSample && !sampled.isRecycled) {
        sampled.recycle()
    }
    val blurredFull = Bitmap.createScaledBitmap(
        blurredSample,
        bitmap.width,
        bitmap.height,
        true
    )
    if (blurredFull !== blurredSample && !blurredSample.isRecycled) {
        blurredSample.recycle()
    }
    return blurredFull
}

private fun boxBlurBitmap(
    source: Bitmap,
    radius: Int,
    passes: Int,
): Bitmap {
    if (radius <= 0 || passes <= 0) return source.copy(Bitmap.Config.ARGB_8888, false)
    val width = source.width
    val height = source.height
    val count = width * height
    val src = IntArray(count)
    val tmp = IntArray(count)
    source.getPixels(src, 0, width, 0, 0, width, height)

    repeat(passes) {
        boxBlurHorizontal(src, tmp, width, height, radius)
        boxBlurVertical(tmp, src, width, height, radius)
    }

    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { result ->
        result.setPixels(src, 0, width, 0, 0, width, height)
    }
}

private fun boxBlurHorizontal(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val kernelSize = radius * 2 + 1
    for (y in 0 until height) {
        val rowStart = y * width
        var sumA = 0
        var sumR = 0
        var sumG = 0
        var sumB = 0

        for (i in -radius..radius) {
            val x = i.coerceIn(0, width - 1)
            val color = src[rowStart + x]
            sumA += (color ushr 24) and 0xFF
            sumR += (color ushr 16) and 0xFF
            sumG += (color ushr 8) and 0xFF
            sumB += color and 0xFF
        }

        for (x in 0 until width) {
            dst[rowStart + x] = ((sumA / kernelSize) shl 24) or
                ((sumR / kernelSize) shl 16) or
                ((sumG / kernelSize) shl 8) or
                (sumB / kernelSize)

            val removeX = (x - radius).coerceIn(0, width - 1)
            val addX = (x + radius + 1).coerceIn(0, width - 1)
            val removeColor = src[rowStart + removeX]
            val addColor = src[rowStart + addX]

            sumA += ((addColor ushr 24) and 0xFF) - ((removeColor ushr 24) and 0xFF)
            sumR += ((addColor ushr 16) and 0xFF) - ((removeColor ushr 16) and 0xFF)
            sumG += ((addColor ushr 8) and 0xFF) - ((removeColor ushr 8) and 0xFF)
            sumB += (addColor and 0xFF) - (removeColor and 0xFF)
        }
    }
}

private fun boxBlurVertical(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val kernelSize = radius * 2 + 1
    for (x in 0 until width) {
        var sumA = 0
        var sumR = 0
        var sumG = 0
        var sumB = 0

        for (i in -radius..radius) {
            val y = i.coerceIn(0, height - 1)
            val color = src[y * width + x]
            sumA += (color ushr 24) and 0xFF
            sumR += (color ushr 16) and 0xFF
            sumG += (color ushr 8) and 0xFF
            sumB += color and 0xFF
        }

        for (y in 0 until height) {
            dst[y * width + x] = ((sumA / kernelSize) shl 24) or
                ((sumR / kernelSize) shl 16) or
                ((sumG / kernelSize) shl 8) or
                (sumB / kernelSize)

            val removeY = (y - radius).coerceIn(0, height - 1)
            val addY = (y + radius + 1).coerceIn(0, height - 1)
            val removeColor = src[removeY * width + x]
            val addColor = src[addY * width + x]

            sumA += ((addColor ushr 24) and 0xFF) - ((removeColor ushr 24) and 0xFF)
            sumR += ((addColor ushr 16) and 0xFF) - ((removeColor ushr 16) and 0xFF)
            sumG += ((addColor ushr 8) and 0xFF) - ((removeColor ushr 8) and 0xFF)
            sumB += (addColor and 0xFF) - (removeColor and 0xFF)
        }
    }
}

private fun drawMentionOverlayToCanvas(
    canvas: android.graphics.Canvas,
    anchorX: Float,
    anchorY: Float,
    username: String,
    textPaint: Paint,
    backgroundPaint: Paint,
    horizontalPaddingPx: Float,
    verticalPaddingPx: Float,
    cornerRadiusPx: Float,
) {
    val text = "@$username"
    val textWidth = textPaint.measureText(text)
    val metrics = textPaint.fontMetrics
    val textHeight = metrics.descent - metrics.ascent
    val rect = RectF(
        anchorX,
        anchorY,
        anchorX + textWidth + (horizontalPaddingPx * 2f),
        anchorY + textHeight + (verticalPaddingPx * 2f)
    )
    canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, backgroundPaint)
    val baseline = anchorY + verticalPaddingPx - metrics.ascent
    canvas.drawText(text, anchorX + horizontalPaddingPx, baseline, textPaint)
}

private fun decodeBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
            }
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }
    } catch (_: Exception) {
        null
    }
}

private fun ensureSoftwareBitmap(bitmap: Bitmap): Bitmap {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
        return bitmap.copy(Bitmap.Config.ARGB_8888, false)
    }
    return bitmap
}


internal class AndroidStoryExporter(private val context: Context) : StoryExporter {
    override suspend fun export(request: StoryExportRequest): CreatePostMedia? = with(request) {
        if (source.mimeType.startsWith("image/", ignoreCase = true)) {
            exportEditedStoryImage(context, source, viewportSize, zoom, pan, drawStrokes, textOverlays, mentionOverlays)
        } else {
            exportEditedStoryVideo(context, source, viewportSize, zoom, pan, drawStrokes, textOverlays, mentionOverlays, onProgress)
        }
    }
}
