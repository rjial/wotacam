/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.annotation.MainThread
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Plays the backing track out loud, on the speaker or whatever headphones are connected.
 */
@MainThread
@androidx.annotation.OptIn(UnstableApi::class)
class WotageiTrackPlayer(private val context: Context) {
    private var player: ExoPlayer? = null

    /**
     * Completed with whether the track can be played.
     */
    private var ready = CompletableDeferred(false)

    val isPlaying
        get() = player?.isPlaying == true

    /**
     * Whether the music is over.
     */
    val hasEnded
        get() = player?.playbackState == Player.STATE_ENDED

    val positionMs
        get() = player?.currentPosition ?: 0L

    /**
     * Start playing the chosen part of a track, replacing whatever is playing.
     *
     * @param playWhenReady False to only get ready, until [play] is called
     * @param onFinished Called when the music is over or can't be played, but not on [stop]
     */
    fun start(
        track: WotageiTrack,
        playWhenReady: Boolean = true,
        onFinished: () -> Unit = {},
    ) {
        stop()

        val ready = CompletableDeferred<Boolean>().also { this.ready = it }

        player = ExoPlayer.Builder(context, DefaultMediaSourceFactory(context, extractors()))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true,
            )
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        when (playbackState) {
                            Player.STATE_READY -> ready.complete(true)
                            Player.STATE_ENDED -> {
                                ready.complete(true)
                                onFinished()
                            }
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        Log.e(LOG_TAG, "Backing track playback failed", error)
                        ready.complete(false)
                        onFinished()
                    }
                })
                // Only the end is clipped, so positions stay relative to the whole track
                setMediaItem(
                    MediaItem.Builder()
                        .setUri(track.uri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setEndPositionMs(track.cutMs ?: C.TIME_END_OF_SOURCE)
                                .build()
                        )
                        .build(),
                    track.offsetMs,
                )
                prepare()
                this.playWhenReady = playWhenReady
            }
    }

    /**
     * Wait until the track can start without delay.
     *
     * @return False if it can't be played
     */
    suspend fun awaitReady() = withTimeoutOrNull(START_TIMEOUT_MS) { ready.await() } == true

    fun play() {
        player?.play()
    }

    /**
     * Get the position that was playing at the given [SystemClock.elapsedRealtime].
     */
    fun positionAt(elapsedRealtimeMs: Long) =
        (positionMs - (SystemClock.elapsedRealtime() - elapsedRealtimeMs)).coerceAtLeast(0L)

    fun pause() {
        player?.pause()
    }

    /**
     * Resume shortly before [positionMs] and return when playback gets there.
     */
    suspend fun resumeInto(positionMs: Long) {
        val player = player ?: return

        // The recording was paused after the music
        if (hasEnded) {
            return
        }

        player.seekTo((positionMs - RESUME_PRE_ROLL_MS).coerceAtLeast(0L))
        player.play()

        // Give up waiting if the track is over or something else took audio focus
        withTimeoutOrNull(RESUME_PRE_ROLL_MS + START_TIMEOUT_MS) {
            while (player.currentPosition < positionMs
                && player.playbackState != Player.STATE_ENDED
            ) {
                delay(POSITION_POLL_MS)
            }
        }
    }

    fun stop() {
        ready.complete(false)
        player?.release()
        player = null
    }

    companion object {
        private val LOG_TAG = WotageiTrackPlayer::class.simpleName!!

        private const val START_TIMEOUT_MS = 5000L
        private const val RESUME_PRE_ROLL_MS = 1000L
        private const val POSITION_POLL_MS = 5L

        /**
         * Extractors that can seek accurately in every supported format. The player and the muxer
         * must use the same ones, or the music in the video drifts from what was heard.
         */
        fun extractors() = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setMp3ExtractorFlags(Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING)
    }
}
