/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

/**
 * Works out which moment of the backing track matches the first frame of a video.
 *
 * CameraX doesn't tell when the first frame was captured. Its start event comes before that, by as
 * much as the encoder takes to start. What it does tell is how long the video is, every time a
 * frame is written and once the recording is over. A video that's N ms long at a given time
 * can't have started later than N ms before, so the earliest of those is the best guess:
 * - While recording it's late by the encoding delay
 * - At the end it's late by less than a frame, since frames are kept up to the stop request
 *
 * Time spent paused only makes a guess later, so it never wins.
 *
 * All times are [android.os.SystemClock.elapsedRealtime].
 */
class WotageiTakeSync {
    private var firstFrameAtMs = Long.MAX_VALUE

    /**
     * When the track was, or would have been, at its beginning.
     */
    private var trackZeroAtMs: Long? = null

    /**
     * The position of the track at the first frame. The music starts after the video, so this is
     * slightly before the chosen start, and may be negative. Null if the music never played.
     */
    val trackStartMs
        get() = trackZeroAtMs?.takeIf { firstFrameAtMs != Long.MAX_VALUE }?.let {
            firstFrameAtMs - it
        }

    /**
     * Take note of what the track is playing at the given time. The last one counts, as players
     * only know their exact position after a moment. Must not be called after a pause.
     */
    fun onTrackPosition(atMs: Long, positionMs: Long) {
        trackZeroAtMs = atMs - positionMs
    }

    /**
     * Take note of how long the video is at the given time.
     */
    fun onVideoDuration(atMs: Long, durationMs: Long) {
        if (durationMs > 0) {
            firstFrameAtMs = minOf(firstFrameAtMs, atMs - durationMs)
        }
    }
}
