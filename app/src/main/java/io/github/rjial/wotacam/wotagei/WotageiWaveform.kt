/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/**
 * Reads how loud a song is over time.
 */
object WotageiWaveform {
    private val LOG_TAG = WotageiWaveform::class.simpleName!!

    private const val TIMEOUT_US = 10_000L

    private const val UPDATES = 10

    // Looking at some of the samples is enough. An odd step, or steady tones could get sampled at
    // their zero crossings only
    private const val FRAME_STEP = 7

    // Decoding takes seconds, don't do it again each time the dialog opens
    @Volatile
    private var cache: Pair<Uri, FloatArray>? = null

    /**
     * Get the peaks of a track, from 0 to 1 with the loudest one at 1. Emits several times while
     * decoding, and nothing if the track can't be decoded.
     */
    fun read(context: Context, track: WotageiTrack, bars: Int) = flow {
        cache?.takeIf { it.first == track.uri && it.second.size == bars }?.let {
            emit(it.second)
            return@flow
        }

        val peaks = FloatArray(bars)
        decode(context, track, peaks) { emit(normalize(peaks)) }
        normalize(peaks).let {
            cache = track.uri to it
            emit(it)
        }
    }
        .catch { Log.w(LOG_TAG, "Can't read the waveform", it) }
        .conflate()
        .flowOn(Dispatchers.IO)

    private fun normalize(peaks: FloatArray): FloatArray {
        val loudest = peaks.max()
        return FloatArray(peaks.size) { if (loudest > 0f) peaks[it] / loudest else 0f }
    }

    private suspend fun decode(
        context: Context,
        track: WotageiTrack,
        peaks: FloatArray,
        onProgress: suspend () -> Unit,
    ) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null

        try {
            extractor.setDataSource(context, track.uri, null)

            val trackIndex = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: throw IOException("No audio")
            extractor.selectTrack(trackIndex)

            val format = extractor.getTrackFormat(trackIndex)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var nextUpdateUs = 0L
            while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
                coroutineContext.ensureActive()

                // Keep the decoder fed, so the only thing to wait for is its output
                while (!inputDone) {
                    val index = codec.dequeueInputBuffer(0)
                    if (index < 0) {
                        break
                    }

                    val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                    if (size < 0) {
                        inputDone = true
                        codec.queueInputBuffer(
                            index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                    } else {
                        codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }

                val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (index >= 0) {
                    codec.getOutputBuffer(index)?.let {
                        addPeaks(it, codec.outputFormat, info, track.durationMs * 1000, peaks)
                    }
                    codec.releaseOutputBuffer(index, false)

                    if (info.presentationTimeUs >= nextUpdateUs) {
                        onProgress()
                        nextUpdateUs = info.presentationTimeUs + track.durationMs * 1000 / UPDATES
                    }
                }
            }
        } finally {
            codec?.release()
            extractor.release()
        }
    }

    private fun addPeaks(
        buffer: ByteBuffer,
        format: MediaFormat,
        info: MediaCodec.BufferInfo,
        durationUs: Long,
        peaks: FloatArray,
    ) {
        val encoding = when (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            true -> format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            false -> AudioFormat.ENCODING_PCM_16BIT
        }
        val sampleSize = when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
            AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 4
            else -> throw IOException("Unsupported PCM encoding $encoding")
        }
        val frameSize = sampleSize * format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)

        buffer.order(ByteOrder.nativeOrder())
        for (frame in 0 until info.size / frameSize step FRAME_STEP) {
            // The first channel will do
            val position = info.offset + frame * frameSize
            val sample = when (encoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> buffer.getFloat(position)
                AudioFormat.ENCODING_PCM_32BIT -> buffer.getInt(position) / 2147483648f
                // Little endian, the lowest byte is inaudible
                AudioFormat.ENCODING_PCM_24BIT_PACKED -> buffer.getShort(position + 1) / 32768f
                else -> buffer.getShort(position) / 32768f
            }

            val timeUs = info.presentationTimeUs + frame * 1_000_000L / sampleRate
            val bar = (timeUs * peaks.size / durationUs).toInt()
            if (bar in peaks.indices) {
                peaks[bar] = maxOf(peaks[bar], abs(sample))
            }
        }
    }
}
