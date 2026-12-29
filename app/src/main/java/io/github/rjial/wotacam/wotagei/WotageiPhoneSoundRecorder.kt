/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.media.AudioRecord
import android.os.SystemClock
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Writes 16 bit stereo audio to a file until it's stopped.
 *
 * @param audioRecord A new recorder, released once done
 * @param file Where to put the raw samples
 */
class WotageiPhoneSoundRecorder(
    private val audioRecord: AudioRecord,
    private val file: File,
) {
    private val sampleRate = audioRecord.sampleRate

    @Volatile
    private var isStopped = false

    /**
     * When the first sample was recorded. N ms of audio can't have started later than N ms ago, so
     * the earliest guess is the best one.
     */
    @Volatile
    private var startedAtMs = Long.MAX_VALUE

    /**
     * Whether there was anything but silence. Apps that don't allow recording are silent.
     */
    @Volatile
    var hasSound = false
        private set

    private val thread: Thread

    init {
        audioRecord.startRecording()
        thread = thread(name = "WotageiPhoneSound") {
            try {
                file.outputStream().use(::record)
            } finally {
                audioRecord.release()
            }
        }
    }

    /**
     * Stop recording, blocks until the file is complete.
     */
    fun stop() {
        isStopped = true
        thread.join()
    }

    fun delete() = file.delete()

    private fun record(outputStream: OutputStream) {
        val buffer = ByteBuffer.allocate(sampleRate / 50 * FRAME_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        var bytes = 0L

        while (!isStopped) {
            val size = audioRecord.read(buffer.array(), 0, buffer.capacity())
            if (size <= 0) {
                // The user ended it from the system's notification, or the screen got locked
                break
            }

            outputStream.write(buffer.array(), 0, size)
            bytes += size
            startedAtMs = minOf(
                startedAtMs,
                SystemClock.elapsedRealtime() - bytes / FRAME_BYTES * 1000 / sampleRate,
            )

            if (!hasSound) {
                hasSound = (0 until size - 1 step 2).any {
                    abs(buffer.getShort(it).toInt()) > SILENCE_THRESHOLD
                }
            }
        }
    }

    /**
     * Save the sound of a video as WAV. Must be stopped first.
     */
    fun writeWav(parts: List<WotageiTakeParts.Part>, outputFile: File) {
        BufferedOutputStream(outputFile.outputStream()).use { outputStream ->
            val ranges = parts.map {
                framesAt(it.startedAtMs - startedAtMs) to framesAt(it.durationMs)
            }

            outputStream.write(wavHeader(ranges.sumOf { it.second } * FRAME_BYTES, sampleRate))

            RandomAccessFile(file, "r").use { input ->
                for ((start, frames) in ranges) {
                    copy(input, start * FRAME_BYTES, frames * FRAME_BYTES, outputStream)
                }
            }
        }
    }

    private fun framesAt(timeMs: Long) = timeMs * sampleRate / 1000

    companion object {
        private const val FRAME_BYTES = 4
        private const val SILENCE_THRESHOLD = 8

        /**
         * Copy a part of a file, with silence for whatever is outside of it.
         */
        internal fun copy(
            input: RandomAccessFile,
            start: Long,
            size: Long,
            outputStream: OutputStream,
        ) {
            val buffer = ByteArray(64 * 1024)
            var position = start
            val end = start + size

            while (position < end) {
                val chunk = minOf(
                    buffer.size.toLong(),
                    (if (position < 0) minOf(end, 0) else end) - position,
                ).toInt()

                val read = if (position in 0 until input.length()) {
                    input.seek(position)
                    input.read(buffer, 0, chunk)
                } else {
                    buffer.fill(0, 0, chunk)
                    chunk
                }

                outputStream.write(buffer, 0, read)
                position += read
            }
        }

        internal fun wavHeader(dataSize: Long, sampleRate: Int): ByteArray =
            ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".toByteArray())
                .putInt((dataSize + 36).toInt())
                .put("WAVEfmt ".toByteArray())
                .putInt(16)
                .putShort(1) // PCM
                .putShort(2) // Channels
                .putInt(sampleRate)
                .putInt(sampleRate * FRAME_BYTES)
                .putShort(FRAME_BYTES.toShort())
                .putShort(16) // Bits per sample
                .put("data".toByteArray())
                .putInt(dataSize.toInt())
                .array()
    }
}
