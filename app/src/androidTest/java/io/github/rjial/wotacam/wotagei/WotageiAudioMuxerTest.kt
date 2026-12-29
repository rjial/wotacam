/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The test tracks are silent for 3 seconds, then play a 1 kHz tone until 8 seconds. The test video
 * lasts 4 seconds and has a 300 Hz tone as microphone audio.
 */
@RunWith(AndroidJUnit4::class)
class WotageiAudioMuxerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val testContext = InstrumentationRegistry.getInstrumentation().context
    private val contentResolver = context.contentResolver
    private val muxer = WotageiAudioMuxer(context, MainScope())
    private val createdVideos = mutableListOf<Uri>()

    private class Audio(val samples: FloatArray, val sampleRate: Int) {
        val durationMs = samples.size * 1000L / sampleRate

        /**
         * Get the amplitude of a frequency around the given time.
         */
        fun amplitude(frequency: Double, timeMs: Long, windowMs: Int = 20): Double {
            val start = (timeMs * sampleRate / 1000).toInt()
            val size = windowMs * sampleRate / 1000
            var re = 0.0
            var im = 0.0
            for (i in 0 until size) {
                val sample = samples.getOrElse(start + i) { 0f }
                re += sample * cos(2 * PI * frequency * i / sampleRate)
                im += sample * sin(2 * PI * frequency * i / sampleRate)
            }
            return 2 * sqrt(re * re + im * im) / size
        }
    }

    @After
    fun tearDown() {
        // MediaStore throws when the video is already gone
        createdVideos.forEach { runCatching { contentResolver.delete(it, null, null) } }
    }

    @Test
    fun mp3() = checkFormat("track.mp3")

    @Test
    fun vbrMp3WithoutHeader() = checkFormat("track-vbr.mp3")

    @Test
    fun m4a() = checkFormat("track.m4a")

    @Test
    fun aac() = checkFormat("track.aac")

    @Test
    fun wav() = checkFormat("track.wav")

    @Test
    fun wav24Bit() = checkFormat("track-24bit.wav")

    @Test
    fun flac() = checkFormat("track.flac")

    @Test
    fun ogg() = checkFormat("track.ogg")

    @Test
    fun opus() = checkFormat("track.opus")

    @Test
    fun mixKeepsMicUnderneath() {
        val audio = decodeAudio(muxSuccessfully("track.m4a", mixWithMic = true))

        val mic = audio.amplitude(300.0, 500)
        val music = audio.amplitude(1000.0, 2000)
        assertTrue("mic $mic", mic in 0.1..0.25)
        assertTrue("music $music", music in 0.3..0.5)
    }

    @Test
    fun trackShorterThanVideoKeepsWholeVideo() {
        // Only 2 seconds of music left for 4 seconds of video
        val uri = muxSuccessfully("track.m4a", trackStartMs = 6000)

        assertEquals(96, countVideoFrames(uri))
    }

    @Test
    fun musicStartsAfterTheVideo() {
        // The chosen part starts at 500 ms in the video, with 500 ms of silence before the tone
        for (asset in listOf("track.m4a", "track.mp3")) {
            val uri = muxSuccessfully(asset, trackStartMs = 2000, offsetMs = 2500)
            val audio = decodeAudio(uri)

            assertEquals(96, countVideoFrames(uri))
            val onsetMs = (0L..3900L step 5).first { audio.amplitude(1000.0, it) > 0.25 }
            assertTrue("onset $onsetMs", abs(onsetMs - 1000) <= 40)
            assertTrue(audio.amplitude(1000.0, 3500) > 0.4)
        }
    }

    @Test
    fun musicStopsAtTheChosenEnd() {
        // The tone starts at 3 s and gets cut at 5 s, so it's at 1 s to 3 s in the video
        for (mixWithMic in listOf(false, true)) {
            val uri = muxSuccessfully("track.mp3", mixWithMic = mixWithMic, endMs = 5000)
            val audio = decodeAudio(uri)

            assertEquals(96, countVideoFrames(uri))
            assertTrue(audio.amplitude(1000.0, 2800) > 0.25)
            assertTrue(audio.amplitude(1000.0, 3200) < 0.01)
            assertEquals(mixWithMic, audio.amplitude(300.0, 3500) > 0.1)
        }
    }

    @Test
    fun failureKeepsOriginalVideo() {
        val video = insertVideo()
        val broken = File(context.cacheDir, "broken.mp3").apply { writeText("not audio") }

        val result = mux(video, broken, trackStartMs = 0, mixWithMic = false)

        assertEquals(WotageiAudioMuxer.Result.Failure(video), result)
        assertEquals(96, countVideoFrames(video))
    }

    private fun checkFormat(asset: String) {
        val uri = muxSuccessfully(asset, trackStartMs = 2000)

        // The video is untouched
        assertEquals(96, countVideoFrames(uri))
        assertEquals(270, trackFormat(uri, "video/").getInteger(MediaFormat.KEY_ROTATION))

        // The audio is AAC, as long as the video, without microphone
        assertEquals(
            MediaFormat.MIMETYPE_AUDIO_AAC,
            trackFormat(uri, "audio/").getString(MediaFormat.KEY_MIME),
        )
        val audio = decodeAudio(uri)
        // The encoder may drop a couple of AAC frames, 1024 samples each
        val missingMs = 3 * 1024 * 1000L / audio.sampleRate
        // Hardware encoders pad the end
        assertTrue("duration ${audio.durationMs}", audio.durationMs in 4000 - missingMs..4150)
        assertTrue(audio.amplitude(300.0, 500) < 0.01)

        // The tone starts at 3 s in the track, so at 1 s in the video
        val onsetMs = (0L..3900L step 5).first { audio.amplitude(1000.0, it) > 0.25 }
        assertTrue("onset $onsetMs", abs(onsetMs - 1000) <= 40)
        assertTrue(audio.amplitude(1000.0, 3500) > 0.4)
    }

    private fun muxSuccessfully(
        asset: String,
        trackStartMs: Long = 2000,
        mixWithMic: Boolean = false,
        endMs: Long = 8000,
        offsetMs: Long = 0,
    ): Uri {
        val video = insertVideo()
        val track = File(context.cacheDir, asset)
        testContext.assets.open(asset).use { input ->
            track.outputStream().use { input.copyTo(it) }
        }

        val details = runBlocking { WotageiTrack.read(context, Uri.fromFile(track)) }
        assertNotNull("$asset is not readable", details)
        assertTrue("${details!!.durationMs}", abs(details.durationMs - 8000) <= 300)

        checkWaveform(details)

        val result = mux(video, track, trackStartMs, mixWithMic, endMs, offsetMs)
        assertTrue("$result", result is WotageiAudioMuxer.Result.Success)
        assertFalse("The original video should be gone", exists(video))

        return (result as WotageiAudioMuxer.Result.Success).uri.also(createdVideos::add)
    }

    /**
     * One bar per 100 ms, silent up to 3 s and loud from there.
     */
    private fun checkWaveform(track: WotageiTrack) {
        val peaks = runBlocking { WotageiWaveform.read(context, track, 80).last() }

        assertEquals(80, peaks.size)
        val message = peaks.joinToString()
        assertTrue(message, peaks.take(28).all { it < 0.05f })
        assertTrue(message, peaks.slice(32..75).all { it > 0.8f })
    }

    private fun mux(
        video: Uri,
        track: File,
        trackStartMs: Long,
        mixWithMic: Boolean,
        endMs: Long = 8000,
        offsetMs: Long = 0,
    ) =
        runBlocking {
            withContext(Dispatchers.Main) {
                muxer.mux(
                    WotageiAudioMuxer.Take(
                        videoUri = video,
                        track = WotageiTrack(
                            uri = Uri.fromFile(track),
                            title = track.name,
                            durationMs = 8000,
                            offsetMs = offsetMs,
                            endMs = endMs,
                            mixWithMic = mixWithMic,
                        ),
                        trackStartMs = trackStartMs,
                    )
                )
            }
        }

    private fun insertVideo(): Uri {
        val uri = contentResolver.insert(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "test-${System.nanoTime()}.mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            },
        )!!.also(createdVideos::add)
        contentResolver.openOutputStream(uri)!!.use { output ->
            testContext.assets.open("video.mp4").use { it.copyTo(output) }
        }
        return uri
    }

    private fun exists(uri: Uri) = contentResolver.query(
        uri, null, null, null, null
    )!!.use { it.count > 0 }

    private fun <T> extract(uri: Uri, mimePrefix: String, block: (MediaExtractor) -> T): T {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context as Context, uri, null)
            extractor.selectTrack((0 until extractor.trackCount).first {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!
                    .startsWith(mimePrefix)
            })
            return block(extractor)
        } finally {
            extractor.release()
        }
    }

    private fun trackFormat(uri: Uri, mimePrefix: String) = extract(uri, mimePrefix) {
        it.getTrackFormat(it.sampleTrackIndex)
    }

    private fun countVideoFrames(uri: Uri) = extract(uri, "video/") {
        var frames = 0
        do {
            frames++
        } while (it.advance())
        frames
    }

    private fun decodeAudio(uri: Uri) = extract(uri, "audio/") { extractor ->
        val format = extractor.getTrackFormat(extractor.sampleTrackIndex)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        val samples = ArrayList<Float>()
        val info = MediaCodec.BufferInfo()

        codec.configure(format, null, null, 0)
        codec.start()
        try {
            while (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0) {
                codec.dequeueInputBuffer(0).takeIf { it >= 0 }?.let {
                    val size = extractor.readSampleData(codec.getInputBuffer(it)!!, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(
                            it, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                    } else {
                        codec.queueInputBuffer(it, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
                codec.dequeueOutputBuffer(info, 10_000).takeIf { it >= 0 }?.let {
                    val channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    val buffer = codec.getOutputBuffer(it)!!.order(ByteOrder.nativeOrder())
                        .asShortBuffer()
                    for (i in 0 until buffer.remaining() step channels) {
                        samples.add(buffer.get(i) / 32768f)
                    }
                    codec.releaseOutputBuffer(it, false)
                }
            }
        } finally {
            codec.release()
        }

        Audio(samples.toFloatArray(), format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
    }
}
