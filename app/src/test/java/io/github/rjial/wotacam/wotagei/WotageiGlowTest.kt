/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WotageiGlowTest {
    private fun output(input: Float, headroom: Float): Float {
        val curve = WotageiGlow.curve(headroom, 64).toList().chunked(2)

        return curve.zipWithNext().first { (_, end) -> input <= end[0] }.let { (start, end) ->
            start[1] + (end[1] - start[1]) * (input - start[0]) / (end[0] - start[0])
        }
    }

    @Test
    fun curveIsValid() {
        for (headroom in listOf(1f, 2.5f, 4f)) {
            val points = WotageiGlow.curve(headroom, 64).toList().chunked(2)

            assertEquals(64, points.size)
            assertEquals(listOf(0f, 0f), points.first())
            assertEquals(1f, points.last()[0], 0f)
            assertEquals(1f, points.last()[1], 0.001f)
            assertTrue(points.zipWithNext().all { (a, b) -> a[0] < b[0] && a[1] < b[1] })
        }
    }

    @Test
    fun pointsAreEvenlySpaced() {
        WotageiGlow.curve(4f, 64).toList().chunked(2).forEachIndexed { index, (input, _) ->
            assertEquals(index / 63f, input, 0.0001f)
        }
    }

    @Test
    fun darkPartsStayAsBright() {
        // What a Galaxy A52s makes out of the same brightness at the full ISO
        for ((brightness, expected) in listOf(0.0635f to 0.303f, 0.127f to 0.5015f)) {
            assertEquals(expected, output(brightness / 4, 4f), 0.1f)
        }
    }

    @Test
    fun brightColorsSurvive() {
        // As bright as the limit without headroom, and four times that
        assertTrue(output(1f, 4f) - output(0.25f, 4f) > 0.15f)
    }

    @Test
    fun sensorIso() {
        assertEquals(200, WotageiGlow.sensorIso(800, 26))
        assertEquals(50, WotageiGlow.sensorIso(100, 50))
        assertEquals(100, WotageiGlow.sensorIso(100, 100))
    }

    @Test
    fun needsManualExposureAndCurves() {
        fun supportsGlow(aeModes: IntArray, curvePoints: Int?) = WotageiCapabilities.create(
            aeModes = aeModes,
            awbModes = null,
            sensorIsoRange = 26..3368,
            sensorExposureTimeRange = 30_488L..450_999_590L,
            fpsRanges = listOf(),
            curvePoints = curvePoints,
        ).supportsGlow

        assertTrue(supportsGlow(intArrayOf(0, 1), 64))
        assertFalse(supportsGlow(intArrayOf(0, 1), null))
        assertFalse(supportsGlow(intArrayOf(1), 64))
    }

    @Test
    fun opticalStabilizationNeedsBothModes() {
        fun supported(vararg modes: Int) = WotageiCapabilities.create(
            aeModes = null,
            awbModes = null,
            sensorIsoRange = null,
            sensorExposureTimeRange = null,
            fpsRanges = listOf(),
            opticalStabilizationModes = modes,
        ).supportsOpticalStabilization

        assertTrue(supported(0, 1))
        assertFalse(supported(0))
    }
}
