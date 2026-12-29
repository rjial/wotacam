/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

/**
 * Lines that show each dancer where to stand.
 */
object WotageiPlayers {
    val COUNT_RANGE = 1..10
    const val DEFAULT_COUNT = 5

    /**
     * Slider steps for the spacing.
     */
    const val SPACING_STEPS = 100

    /**
     * Get the position of each player as a fraction of the frame width.
     *
     * @param count The number of players
     * @param spacing How much of the frame they take up, from 0 to 1
     */
    fun positions(count: Int, spacing: Float) = when (count) {
        1 -> listOf(0.5f)
        else -> (0 until count).map { 0.5f + (it / (count - 1f) - 0.5f) * spacing }
    }
}
