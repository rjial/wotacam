/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * ISO limits and the mapping between ISO and slider positions.
 */
object WotageiIso {
    const val DEFAULT = 800

    /**
     * Above this value sensor noise becomes noticeable on most phones.
     */
    const val NOISE_WARNING_THRESHOLD = 1600

    val RANGE = 100..3200

    /**
     * Slider steps, a third of a stop each.
     */
    const val STEPS = 15

    /**
     * Get the ISO of a slider step. Steps are evenly spaced in stops, like on a camera dial,
     * because doubling the ISO always doubles the brightness.
     */
    fun fromStep(step: Int, range: IntRange = RANGE): Int {
        val iso = range.first * (range.last.toDouble() / range.first).pow(step / STEPS.toDouble())

        return when (step) {
            0 -> range.first
            STEPS -> range.last
            else -> (iso / 10).roundToInt() * 10
        }.coerceIn(range)
    }

    /**
     * Get the slider step closest to the given ISO.
     */
    fun toStep(iso: Int, range: IntRange = RANGE): Int {
        if (range.first == range.last) {
            return 0
        }

        val position = ln(iso.coerceIn(range).toDouble() / range.first) /
                ln(range.last.toDouble() / range.first)

        return (position * STEPS).roundToInt()
    }
}
