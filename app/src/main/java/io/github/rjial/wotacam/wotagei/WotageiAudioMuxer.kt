/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.content.ContentValues
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExoPlayerAssetLoader
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Puts the backing track in recorded videos. The video stream is copied as is, the audio is always
 * encoded to AAC and cut to the length of the video.
 *
 * @param scope A scope that outlives the camera screen, so leaving it doesn't lose the music. Must
 *   run on the main thread
 */
@androidx.annotation.OptIn(UnstableApi::class)
class WotageiAudioMuxer(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    /**
     * A recorded video.
     *
     * @param videoUri The video as recorded, deleted once the version with music is saved
     * @param track The backing track
     * @param trackStartMs The position of the track when the video starts. Before the chosen start
     *   if the music starts after the video, that part is silent
     */
    data class Take(
        val videoUri: Uri,
        val track: WotageiTrack,
        val trackStartMs: Long,
    )

    sealed interface Result {
        data class Success(val uri: Uri) : Result
        data class Failure(val videoUri: Uri) : Result
    }

    private val mutex = Mutex()

    private val _progress = MutableStateFlow<Int?>(null)

    /**
     * The progress of the current take in percent, null when idle.
     */
    val progress = _progress.asStateFlow()

    private val _results = MutableSharedFlow<Result>()
    val results = _results.asSharedFlow()

    /**
     * Add the music to a take in the background. Takes are processed one at a time.
     */
    fun enqueue(take: Take) = scope.launch {
        val result = mutex.withLock {
            _progress.value = 0
            try {
                mux(take)
            } finally {
                _progress.value = null
            }
        }

        _results.emit(result)
    }

    /**
     * Add the music to a take. On failure the recorded video is left untouched.
     */
    suspend fun mux(take: Take): Result {
        val outputDirectory = File(context.cacheDir, "wotagei")
        val outputFile = File(outputDirectory, "take.mp4")

        return try {
            withContext(Dispatchers.IO) {
                // Also drops what's left if the app got killed while muxing
                outputDirectory.deleteRecursively()
                if (!outputDirectory.mkdirs()) {
                    throw IOException("Can't create $outputDirectory")
                }
            }

            val composition = createComposition(take)

            try {
                export(composition, outputFile)
            } catch (e: ExportException) {
                // The system may freeze the app if it's sent to background, which looks like
                // a stuck export
                Log.w(LOG_TAG, "Adding music failed, trying again", e)
                export(composition, outputFile)
            }

            Result.Success(
                withContext(Dispatchers.IO) { publish(outputFile, take.videoUri) }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(LOG_TAG, "Adding music failed, keeping the original video", e)
            Result.Failure(take.videoUri)
        } finally {
            outputFile.delete()
        }
    }

    private suspend fun createComposition(take: Take): Composition {
        val videoDurationMs = withContext(Dispatchers.IO) { videoDurationMs(take.videoUri) }

        val musicStartMs = maxOf(take.trackStartMs, take.track.offsetMs)
        val silenceMs = musicStartMs - take.trackStartMs

        val track = EditedMediaItem.Builder(
            MediaItem.Builder()
                .setUri(take.track.uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(musicStartMs)
                        .setEndPositionMs(
                            (take.trackStartMs + videoDurationMs)
                                .coerceAtMost(take.track.cutMs ?: Long.MAX_VALUE)
                        )
                        .build()
                )
                .build()
        )
            // Cover art
            .setRemoveVideo(true)
            .apply {
                if (take.track.mixWithMic) {
                    setEffects(volume(MIXED_TRACK_VOLUME))
                }
            }
            .build()

        val video = EditedMediaItem.Builder(MediaItem.fromUri(take.videoUri))
            .setRemoveAudio(!take.track.mixWithMic)
            .apply {
                if (take.track.mixWithMic) {
                    setEffects(volume(MIXED_MIC_VOLUME))
                }
            }
            .build()

        return Composition.Builder(
            when (take.track.mixWithMic) {
                true -> EditedMediaItemSequence.withAudioAndVideoFrom(listOf(video))
                false -> EditedMediaItemSequence.withVideoFrom(listOf(video))
            },
            EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
                .apply {
                    if (silenceMs > 0) {
                        addGap(silenceMs * 1000)
                    }
                }
                .addItem(track)
                .build(),
        )
            .setTransmuxVideo(true)
            .build()
    }

    private suspend fun export(composition: Composition, outputFile: File) = coroutineScope {
        val completed = CompletableDeferred<Unit>()

        val transformer = Transformer.Builder(context)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setAssetLoaderFactory(
                ExoPlayerAssetLoader.Factory(
                    context,
                    DefaultDecoderFactory.Builder(context).build(),
                    Clock.DEFAULT,
                    DefaultMediaSourceFactory(context, WotageiTrackPlayer.extractors()),
                )
            )
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    completed.complete(Unit)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    completed.completeExceptionally(exportException)
                }
            })
            .build()

        val progressJob = launch {
            val progressHolder = ProgressHolder()
            while (true) {
                delay(PROGRESS_POLL_MS)
                if (transformer.getProgress(progressHolder) ==
                    Transformer.PROGRESS_STATE_AVAILABLE
                ) {
                    _progress.value = progressHolder.progress
                }
            }
        }

        try {
            transformer.start(composition, outputFile.path)
            completed.await()
        } finally {
            progressJob.cancel()
            // No-op when it's already done
            transformer.cancel()
        }
    }

    private fun videoDurationMs(uri: Uri): Long {
        val extractor = MediaExtractor()

        try {
            extractor.setDataSource(context, uri, null)

            val format = (0 until extractor.trackCount).map(extractor::getTrackFormat).first {
                it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            }

            return format.getLong(MediaFormat.KEY_DURATION) / 1000
        } finally {
            extractor.release()
        }
    }

    /**
     * Save the finished video to the gallery, then delete the original.
     */
    private fun publish(file: File, originalUri: Uri): Uri {
        val contentResolver = context.contentResolver

        val originalName = contentResolver.query(
            originalUri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null,
        )?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "${System.currentTimeMillis()}"

        val uri = contentResolver.insert(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    "${originalName.removeSuffix(".mp4")}-wotagei.mp4",
                )
                put(MediaStore.MediaColumns.MIME_TYPE, MimeTypes.VIDEO_MP4)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.MediaColumns.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DCIM}/Camera",
                    )
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            },
        ) ?: throw IOException("MediaStore refused the video")

        try {
            contentResolver.openOutputStream(uri)?.use { outputStream ->
                file.inputStream().use { it.copyTo(outputStream) }
            } ?: throw IOException("Can't write to $uri")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }

        // The finished video is safe, worst case the user has both
        runCatching {
            contentResolver.delete(originalUri, null, null)
        }.onFailure {
            Log.w(LOG_TAG, "Can't delete the original video", it)
        }

        return uri
    }

    companion object {
        private val LOG_TAG = WotageiAudioMuxer::class.simpleName!!

        private const val PROGRESS_POLL_MS = 200L

        // Leaves headroom so the sum of the two rarely clips
        private const val MIXED_TRACK_VOLUME = 0.8f
        private const val MIXED_MIC_VOLUME = 0.35f

        private fun volume(volume: Float) = Effects(
            listOf<AudioProcessor>(
                ChannelMixingAudioProcessor().apply {
                    for (channelCount in 1..2) {
                        putChannelMixingMatrix(
                            ChannelMixingMatrix.createForConstantGain(channelCount, channelCount)
                                .scaleBy(volume)
                        )
                    }
                }
            ),
            listOf(),
        )
    }
}
