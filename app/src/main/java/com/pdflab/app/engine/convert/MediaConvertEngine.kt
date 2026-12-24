package com.pdflab.app.engine.convert

import android.content.Context
import android.media.MediaCodecList
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class MediaOutputPreset(
    val id: String,
    val label: String,
    val extension: String,
    val outputMimeType: String,
    val videoMimeType: String?,
    val audioMimeType: String
)

/**
 * Offline Audio/Video converter and audio extractor powered by Jetpack Media3 Transformer.
 * Dynamically inspects MediaCodecList so only formats supported by the device's encoders are offered.
 */
object MediaConvertEngine {

    val allPresets: List<MediaOutputPreset> = listOf(
        MediaOutputPreset(
            id = "mp4_h264",
            label = "MP4 (H.264 + AAC)",
            extension = "mp4",
            outputMimeType = "video/mp4",
            videoMimeType = MimeTypes.VIDEO_H264,
            audioMimeType = MimeTypes.AUDIO_AAC
        ),
        MediaOutputPreset(
            id = "mp4_hevc",
            label = "MP4 (H.265/HEVC + AAC)",
            extension = "mp4",
            outputMimeType = "video/mp4",
            videoMimeType = MimeTypes.VIDEO_H265,
            audioMimeType = MimeTypes.AUDIO_AAC
        ),
        MediaOutputPreset(
            id = "m4a_aac",
            label = "M4A (AAC audio)",
            extension = "m4a",
            outputMimeType = "audio/mp4",
            videoMimeType = null,
            audioMimeType = MimeTypes.AUDIO_AAC
        ),
        MediaOutputPreset(
            id = "m4a_opus",
            label = "M4A (Opus audio)",
            extension = "m4a",
            outputMimeType = "audio/mp4",
            videoMimeType = null,
            audioMimeType = MimeTypes.AUDIO_OPUS
        )
    )

    fun querySupportedEncoders(): Set<String> {
        return runCatching {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            codecList.codecInfos
                .filter { it.isEncoder }
                .flatMap { it.supportedTypes.asList() }
                .map { it.lowercase() }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun supportedPresets(
        audioOnly: Boolean,
        availableEncoderMimes: Set<String> = querySupportedEncoders()
    ): List<MediaOutputPreset> {
        return allPresets.filter { preset ->
            val matchesKind = if (audioOnly) preset.videoMimeType == null else true
            val hasAudio = preset.audioMimeType.lowercase() in availableEncoderMimes
            val hasVideo = preset.videoMimeType == null || preset.videoMimeType.lowercase() in availableEncoderMimes
            matchesKind && hasAudio && hasVideo
        }
    }

    @OptIn(UnstableApi::class)
    suspend fun transcode(
        context: Context,
        inputUri: Uri,
        preset: MediaOutputPreset,
        removeVideo: Boolean,
        outputFile: File,
        onProgress: (Float) -> Unit = {}
    ): File = suspendCancellableCoroutine { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        mainHandler.post {
            val builder = Transformer.Builder(context)
                .setAudioMimeType(preset.audioMimeType)
            if (!removeVideo && preset.videoMimeType != null) {
                builder.setVideoMimeType(preset.videoMimeType)
            }

            val holder = ProgressHolder()
            var finished = false
            lateinit var transformer: Transformer

            val pollProgress = object : Runnable {
                override fun run() {
                    if (finished) return
                    val state = transformer.getProgress(holder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress((holder.progress / 100f).coerceIn(0f, 0.99f))
                    }
                    mainHandler.postDelayed(this, 200L)
                }
            }

            transformer = builder.addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished = true
                    mainHandler.removeCallbacks(pollProgress)
                    onProgress(1f)
                    if (cont.isActive) cont.resume(outputFile)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    finished = true
                    mainHandler.removeCallbacks(pollProgress)
                    if (cont.isActive) cont.resumeWithException(exportException)
                }
            }).build()

            val editedItem = EditedMediaItem.Builder(MediaItem.fromUri(inputUri))
                .setRemoveVideo(removeVideo || preset.videoMimeType == null)
                .build()

            cont.invokeOnCancellation {
                mainHandler.post {
                    finished = true
                    mainHandler.removeCallbacks(pollProgress)
                    runCatching { transformer.cancel() }
                    runCatching { outputFile.delete() }
                }
            }

            transformer.start(editedItem, outputFile.absolutePath)
            mainHandler.postDelayed(pollProgress, 200L)
        }
    }
}
