/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import java.util.Locale

/**
 * Positions in a song as the user reads and types them, with a precision of [STEP_MS].
 */
object WotageiTime {
    const val STEP_MS = 100L

    // Unfinished input like "1:" is fine, it would be flagged as wrong while typing otherwise
    private val REGEX = Regex("""(?:(\d{1,3}):)?(\d{0,5})(?:[.,](\d{0,3}))?""")

    /**
     * Format as minutes, seconds and tenths, like 1:23.4.
     */
    fun format(timeMs: Long) = String.format(
        Locale.ROOT,
        "%d:%02d.%d",
        timeMs / 60_000,
        timeMs / 1000 % 60,
        timeMs / STEP_MS % 10,
    )

    /**
     * Parse minutes and seconds like 1:23.4, or just seconds like 83.4.
     *
     * @return The time in milliseconds, null if it's not a time
     */
    fun parse(text: String): Long? {
        val trimmed = text.trim()
        val (minutes, seconds, fraction) = REGEX.matchEntire(trimmed)?.destructured ?: return null

        if (trimmed.none(Char::isDigit) || (minutes.isNotEmpty() && seconds.length > 2)) {
            return null
        }

        val wholeSeconds = seconds.ifEmpty { "0" }.toLong()
        if (minutes.isNotEmpty() && wholeSeconds >= 60) {
            return null
        }

        val tenths = fraction.take(1).ifEmpty { "0" }.toLong()

        return minutes.ifEmpty { "0" }.toLong() * 60_000 + wholeSeconds * 1000 + tenths * STEP_MS
    }
}
