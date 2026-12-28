package com.example.data.media

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class LocalVideoMeta(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
) {
    val displayWidth: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) height else width

    val displayHeight: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) width else height

    val durationSeconds: Int
        get() = (durationMs / 1000L).toInt().coerceAtLeast(1)
}

class VideoClipExporter(private val context: Context) {

    suspend fun readVideoMeta(uri: Uri): LocalVideoMeta? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (durationMs <= 0L) null else LocalVideoMeta(durationMs, width, height, rotation)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun exportVerticalClip(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        onProgress: (Int) -> Unit,
    ): Uri {
        val safeStartMs = startMs.coerceAtLeast(0L)
        val safeEndMs = endMs.coerceAtLeast(safeStartMs + 1000L)

        val tempDir = File(context.cacheDir, "clips").apply { mkdirs() }
        val tempFile = File(tempDir, "clipperkit_${System.currentTimeMillis()}.mp4")

        try {
            transformToTempMp4(
                sourceUri = sourceUri,
                startMs = safeStartMs,
                endMs = safeEndMs,
                outputFile = tempFile,
                onProgress = onProgress,
            )
            onProgress(98)
            val galleryUri = saveMp4ToGallery(tempFile)
            onProgress(100)
            return galleryUri
        } finally {
            runCatching {
                if (tempFile.exists()) tempFile.delete()
            }
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun transformToTempMp4(
        sourceUri: Uri,
        startMs: Long,
        endMs: Long,
        outputFile: File,
        onProgress: (Int) -> Unit,
    ) = withContext(Dispatchers.Main.immediate) {
        suspendCancellableCoroutine<Unit> { continuation ->
            val clippingConfig = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs)
                .setEndPositionMs(endMs)
                .build()

            val mediaItem = MediaItem.Builder()
                .setUri(sourceUri)
                .setClippingConfiguration(clippingConfig)
                .build()

            val cropTo916 = Presentation.createForAspectRatio(
                9f / 16f,
                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP,
            )

            val editedItem = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(emptyList(), listOf(cropTo916)))
                .build()

            val mainHandler = Handler(Looper.getMainLooper())
            val progressHolder = ProgressHolder()
            var finished = false
            lateinit var transformer: Transformer

            val pollRunnable = object : Runnable {
                override fun run() {
                    if (finished || !continuation.isActive) return
                    val state = transformer.getProgress(progressHolder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(progressHolder.progress.coerceIn(0, 95))
                    }
                    mainHandler.postDelayed(this, 180L)
                }
            }

            transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (finished) return
                        finished = true
                        mainHandler.removeCallbacks(pollRunnable)
                        if (continuation.isActive) {
                            continuation.resume(Unit)
                        }
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        if (finished) return
                        finished = true
                        mainHandler.removeCallbacks(pollRunnable)
                        if (continuation.isActive) {
                            val readable = exportException.message?.takeIf { it.isNotBlank() }
                                ?: "Gagal memproses video di perangkat ini."
                            continuation.resumeWithException(IllegalStateException(readable, exportException))
                        }
                    }
                })
                .build()

            continuation.invokeOnCancellation {
                finished = true
                mainHandler.post {
                    mainHandler.removeCallbacks(pollRunnable)
                    runCatching { transformer.cancel() }
                }
            }

            try {
                transformer.start(editedItem, outputFile.absolutePath)
                mainHandler.post(pollRunnable)
            } catch (e: Exception) {
                finished = true
                mainHandler.removeCallbacks(pollRunnable)
                if (continuation.isActive) {
                    continuation.resumeWithException(
                        IllegalStateException(e.message ?: "Tidak dapat memulai pemotongan video.", e)
                    )
                }
            }
        }
    }

    private suspend fun saveMp4ToGallery(tempFile: File): Uri = withContext(Dispatchers.IO) {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val displayName = "ClipperKit_$timestamp.mp4"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ClipperKit")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Tidak dapat membuat file di Galeri.")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(tempFile).use { input ->
                        input.copyTo(out)
                    }
                } ?: throw IllegalStateException("Tidak dapat menulis file ke Galeri.")

                val publish = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, publish, null, null)
                uri
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val moviesDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                "ClipperKit",
            ).apply { mkdirs() }
            val destFile = File(moviesDir, displayName)
            FileInputStream(tempFile).use { input ->
                FileOutputStream(destFile).use { out ->
                    input.copyTo(out)
                }
            }
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                @Suppress("DEPRECATION")
                put(MediaStore.Video.Media.DATA, destFile.absolutePath)
            }
            context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: Uri.fromFile(destFile)
        }
    }
}
