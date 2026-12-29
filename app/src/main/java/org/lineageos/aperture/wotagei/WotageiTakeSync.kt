/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.aperture.wotagei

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
 *
 * @param startEventAtMs When the recording started according to CameraX
 * @param trackPositionMs What the track was playing at that time
 */
class WotageiTakeSync(
    private val startEventAtMs: Long,
    private val trackPositionMs: Long,
) {
    private var firstFrameAtMs = Long.MAX_VALUE

    /**
     * The position of the track at the first frame.
     */
    val trackStartMs
        get() = trackPositionMs + when (firstFrameAtMs) {
            Long.MAX_VALUE -> 0L
            else -> (firstFrameAtMs - startEventAtMs).coerceAtLeast(0L)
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
