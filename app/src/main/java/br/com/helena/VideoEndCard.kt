package br.com.helena

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val TargetDurationMs = 10_000L

@OptIn(UnstableApi::class)
internal suspend fun completeWanClip(context: Context, clip: File, image: File, output: File) {
    val card = File(clip.parentFile, "tela-final.jpg")
    val partial = File(output.parentFile, "montagem.partial.mp4")
    try {
        val missing = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(clip.absolutePath)
                val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()?.takeIf { it > 0 } ?: error("Invalid duration")
                if (duration >= TargetDurationMs) {
                    clip.copyTo(partial, overwrite = true)
                    return@withContext 0L
                }
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull()?.takeIf { it in 16..1920 } ?: error("Invalid width")
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull()?.takeIf { it in 16..1920 } ?: error("Invalid height")
                createCard(image, card, width, height)
                TargetDurationMs - duration
            } finally {
                retriever.release()
            }
        }
        if (missing > 0) {
            val original = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(clip)))
                .setRemoveAudio(true).build()
            val zoom = endCardZoom(missing)
            val endCard = EditedMediaItem.Builder(
                MediaItem.Builder().setUri(Uri.fromFile(card)).setImageDurationMs(missing).build()
            ).setFrameRate(24).setEffects(Effects(emptyList(), listOf(zoom))).build()
            val sequence = EditedMediaItemSequence.Builder(listOf(original, endCard)).build()
            val composition = Composition.Builder(sequence).build()
            withContext(Dispatchers.Main.immediate) {
                suspendCancellableCoroutine { continuation ->
                    val transformer = Transformer.Builder(context)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (continuation.isActive) continuation.resume(Unit)
                            }

                            override fun onError(
                                composition: Composition, exportResult: ExportResult, exportException: ExportException
                            ) {
                                if (continuation.isActive) continuation.resumeWithException(exportException)
                            }
                        }).build()
                    transformer.start(composition, partial.absolutePath)
                    // This continuation is cancelled from the workflow's main-thread scope.
                    continuation.invokeOnCancellation { transformer.cancel() }
                }
            }
        }
        withContext(Dispatchers.IO) { check(partial.length() > 0 && partial.renameTo(output)) }
    } finally {
        card.delete()
        partial.delete()
    }
}

@OptIn(UnstableApi::class)
private fun endCardZoom(durationMs: Long): MatrixTransformation {
    var startUs: Long? = null
    return MatrixTransformation { timeUs ->
        val first = startUs ?: timeUs.also { startUs = it }
        val progress = ((timeUs - first).toFloat() / (durationMs * 1000)).coerceIn(0f, 1f)
        val scale = 1f + 0.06f * progress * progress * (3f - 2f * progress)
        Matrix().apply { setScale(scale, scale) }
    }
}

private fun createCard(image: File, card: File, width: Int, height: Int) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(image.absolutePath, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
    val product = BitmapFactory.decodeFile(image.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: error("Image unavailable")
    try {
        val frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(frame)
            canvas.drawColor(Color.rgb(28, 22, 37))
            val scale = minOf(width * .94f / product.width, height * .94f / product.height)
            val w = product.width * scale
            val h = product.height * scale
            val x = (width - w) / 2
            val y = (height - h) / 2
            canvas.drawBitmap(product, null, RectF(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG))
            card.outputStream().use { check(frame.compress(Bitmap.CompressFormat.JPEG, 93, it)) }
        } finally {
            frame.recycle()
        }
    } finally {
        product.recycle()
    }
}
