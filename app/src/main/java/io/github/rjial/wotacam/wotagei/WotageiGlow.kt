/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import kotlin.math.pow

/**
 * Keeps the color of glowsticks, which otherwise burn out to white.
 *
 * The sensor records at a lower ISO, so bright colors don't get cut off. A brightness curve then
 * makes up for it: dark parts end up as bright as without it, bright ones get compressed.
 */
object WotageiGlow {
    /**
     * How much brighter than normal something can be before it's cut off, 4 is two stops.
     */
    const val HEADROOM = 4

    /**
     * Cameras brighten the dark parts more than a plain sRGB curve does. Measured on a Galaxy A52s.
     */
    private const val SHADOW_GAIN = 1.75f

    /**
     * Get the ISO for the sensor.
     *
     * @param minimumIso The lowest one the sensor can do
     */
    fun sensorIso(iso: Int, minimumIso: Int) = (iso / HEADROOM).coerceAtLeast(minimumIso)
        .coerceAtMost(iso)

    /**
     * Get the brightness curve, as alternating input and output levels from 0 to 1. The points are
     * evenly spaced, because some cameras ignore the input levels and assume that they are.
     *
     * @param headroom By how much the ISO was lowered
     * @param points The number of points, at least 2
     */
    fun curve(headroom: Float, points: Int) = FloatArray(points * 2).also {
        for (i in 0 until points) {
            val input = i / (points - 1f)
            val gain = headroom * SHADOW_GAIN

            it[i * 2] = input
            it[i * 2 + 1] = toSrgb(compress(input * gain, gain)).coerceIn(0f, 1f)
        }
    }

    /**
     * Reinhard's tone mapping. Close to a straight line in the dark, and [white] becomes 1.
     */
    private fun compress(level: Float, white: Float) =
        level * (1 + level / (white * white)) / (1 + level)

    private fun toSrgb(level: Float) = when {
        level <= 0.0031308f -> level * 12.92f
        else -> 1.055f * level.pow(1 / 2.4f) - 0.055f
    }
}
