/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

/**
 * Works out when each part of a video was recorded. Pausing a recording splits it into parts, what
 * happened in between isn't in the video.
 *
 * Uses the same reasoning as [WotageiTakeSync] to find the first frame of each part.
 *
 * All times are [android.os.SystemClock.elapsedRealtime].
 *
 * @param startEventAtMs When the recording started according to CameraX
 */
class WotageiTakeParts(startEventAtMs: Long) {
    /**
     * @param startedAtMs When the first frame was captured
     */
    data class Part(val startedAtMs: Long, val durationMs: Long)

    private val _parts = mutableListOf<Part>()
    val parts: List<Part> = _parts

    private var partEventAtMs = startEventAtMs
    private var partStartMs = 0L
    private var firstFrameAtMs = Long.MAX_VALUE

    fun onResumed(atMs: Long) {
        partEventAtMs = atMs
    }

    /**
     * Take note of how long the video is at the given time.
     */
    fun onVideoDuration(atMs: Long, durationMs: Long) {
        if (durationMs > partStartMs) {
            firstFrameAtMs = minOf(firstFrameAtMs, atMs - (durationMs - partStartMs))
        }
    }

    /**
     * The recording is over, or continues after a pause.
     */
    fun onPartEnded(durationMs: Long) {
        if (durationMs <= partStartMs) {
            return
        }

        _parts += Part(
            startedAtMs = firstFrameAtMs.takeIf { it != Long.MAX_VALUE } ?: partEventAtMs,
            durationMs = durationMs - partStartMs,
        )
        partStartMs = durationMs
        firstFrameAtMs = Long.MAX_VALUE
    }
}
