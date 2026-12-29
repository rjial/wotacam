/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.hardware.camera2.CameraMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WotageiSettingsTest {
    private val fullCamera = WotageiCapabilities.create(
        aeModes = intArrayOf(
            CameraMetadata.CONTROL_AE_MODE_OFF,
            CameraMetadata.CONTROL_AE_MODE_ON,
        ),
        awbModes = intArrayOf(
            CameraMetadata.CONTROL_AWB_MODE_AUTO,
            CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT,
        ),
        sensorIsoRange = 50..12800,
        sensorExposureTimeRange = 10_000L..1_000_000_000L,
        fpsRanges = listOf(15..30, 24..24, 30..30),
    )

    @Test
    fun shutterSpeedIsExact() {
        assertEquals(40_000_000L, WotageiShutterSpeed.DEFAULT.exposureTimeNs)
    }

    @Test
    fun isoStepsRoundTripAndHitTheLimits() {
        assertEquals(100, WotageiIso.fromStep(0))
        assertEquals(3200, WotageiIso.fromStep(WotageiIso.STEPS))

        for (range in listOf(WotageiIso.RANGE, 125..1600)) {
            for (step in 0..WotageiIso.STEPS) {
                assertEquals(step, WotageiIso.toStep(WotageiIso.fromStep(step, range), range))
            }
        }
    }

    @Test
    fun defaultAndPresetIsosAreReachableWithTheSlider() {
        for (iso in listOf(WotageiIso.DEFAULT) + WotageiPreset.entries.map { it.iso }) {
            assertEquals(iso, WotageiIso.fromStep(WotageiIso.toStep(iso)))
        }
    }

    @Test
    fun capabilitiesClampIso() {
        assertTrue(fullCamera.supportsManualExposure)
        assertTrue(fullCamera.supports24Fps)
        assertTrue(fullCamera.supportsFluorescentWhiteBalance)
        assertEquals(100..3200, fullCamera.isoRange)
    }

    @Test
    fun legacyCameraHasNoManualExposure() {
        val camera = WotageiCapabilities.create(
            aeModes = intArrayOf(CameraMetadata.CONTROL_AE_MODE_ON),
            awbModes = null,
            sensorIsoRange = null,
            sensorExposureTimeRange = null,
            fpsRanges = listOf(15..30),
        )

        assertFalse(camera.supportsManualExposure)
        assertFalse(camera.supports24Fps)
    }

    @Test
    fun shortExposureCameraHasNoManualExposure() {
        val camera = WotageiCapabilities.create(
            aeModes = intArrayOf(CameraMetadata.CONTROL_AE_MODE_OFF),
            awbModes = null,
            sensorIsoRange = 100..1600,
            sensorExposureTimeRange = 10_000L..33_000_000L,
            fpsRanges = listOf(),
        )

        assertFalse(camera.supportsManualExposure)
    }

    @Test
    fun playersAreSpreadAroundTheCenter() {
        assertEquals(listOf(0.5f), WotageiPlayers.positions(1, 0.5f))
        assertEquals(
            listOf(0.25f, 0.375f, 0.5f, 0.625f, 0.75f),
            WotageiPlayers.positions(5, 0.5f),
        )
        assertEquals(listOf(0f, 1f), WotageiPlayers.positions(2, 1f))
    }

    @Test
    fun focusStepsRoundTrip() {
        for (step in 0..WotageiFocus.STEPS) {
            assertEquals(step, WotageiFocus.toStep(WotageiFocus.fromStep(step, 10f), 10f))
        }
        assertEquals(10f, WotageiFocus.fromStep(0, 10f))
        assertEquals(0f, WotageiFocus.fromStep(WotageiFocus.STEPS, 10f))
    }

    @Test
    fun whiteBalanceStepsRoundTrip() {
        for (step in 0..WotageiWhiteBalance.STEPS) {
            assertEquals(
                step, WotageiWhiteBalance.toStep(WotageiWhiteBalance.fromStep(step))
            )
        }
        assertEquals(2500, WotageiWhiteBalance.fromStep(0))
        assertEquals(10000, WotageiWhiteBalance.fromStep(WotageiWhiteBalance.STEPS))
        assertEquals(
            WotageiWhiteBalance.STEPS / 2, WotageiWhiteBalance.toStep(WotageiWhiteBalance.DEFAULT)
        )
    }

    @Test
    fun whiteBalanceFallsBackToTheClosestPreset() {
        val modes = setOf(
            CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT,
            CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT,
        )

        assertEquals(
            CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT,
            WotageiWhiteBalance.closestPreset(2500, modes),
        )
        assertEquals(
            CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT,
            WotageiWhiteBalance.closestPreset(10000, modes),
        )
        assertNull(WotageiWhiteBalance.closestPreset(4000, setOf()))
    }

    @Test
    fun colorCorrectionKeepsWhiteWhiteAndWarmsUp() {
        // The back camera of a Samsung Galaxy A52s
        fun matrix(vararg values: Int) = FloatArray(9) { values[it] / 1024f }
        val calibration = WotageiColorCalibration(
            listOf(
                WotageiColorCalibration.Illuminant(
                    kelvin = 6500,
                    xyzToSensor = matrix(687, -59, -59, -667, 1492, 153, -255, 457, 437),
                    sensorToXyz = matrix(872, 56, 59, 379, 792, -147, 79, -607, 1373),
                ),
                WotageiColorCalibration.Illuminant(
                    kelvin = 2856,
                    xyzToSensor = matrix(1137, -323, 157, -463, 1371, 453, -42, 154, 726),
                    sensorToXyz = matrix(828, 121, 39, 256, 959, -191, -15, -492, 1352),
                ),
            )
        )

        for (kelvin in listOf(2500, 4000, 6500, 10000)) {
            val correction = calibration.correctionFor(kelvin)
            assertEquals(1f, correction.gains.min(), 0.001f)
            assertTrue(correction.gains.all { it in 1f..5f })

            // White balanced white has to stay white
            for (row in 0..2) {
                val sum = (0..2).map { correction.transform[row * 3 + it] }.sum()
                assertEquals(1f, sum, 0.05f)
            }
        }

        val redToBlue = listOf(2500, 4000, 6500, 10000).map {
            val (red, _, blue) = calibration.correctionFor(it).gains
            red / blue
        }
        assertEquals(redToBlue.sorted(), redToBlue)
    }

    @Test
    fun manualFocusNeedsAMovableLens() {
        fun focusOf(minimumFocusDistance: Float) = WotageiCapabilities.create(
            aeModes = null,
            awbModes = null,
            sensorIsoRange = null,
            sensorExposureTimeRange = null,
            fpsRanges = listOf(),
            afModes = intArrayOf(CameraMetadata.CONTROL_AF_MODE_OFF),
            minimumFocusDistance = minimumFocusDistance,
        ).minimumFocusDistance

        assertEquals(10f, focusOf(10f))
        assertNull(focusOf(0f))
    }

    @Test
    fun songTimesCanBeTypedInDifferentWays() {
        assertEquals(83_400L, WotageiTime.parse("1:23.4"))
        assertEquals(83_400L, WotageiTime.parse("83,4"))
        assertEquals(83_400L, WotageiTime.parse(" 1:23.49 "))
        assertEquals(60_000L, WotageiTime.parse("1:"))
        assertEquals(5_000L, WotageiTime.parse("5"))
        assertEquals(500L, WotageiTime.parse(".5"))

        for (text in listOf("", ":", ".", "1:60", "1:234", "1:2:3", "1.2.3", "abc", "-5")) {
            assertNull(text, WotageiTime.parse(text))
        }

        for (timeMs in listOf(0L, 900L, 59_900L, 60_000L, 754_300L)) {
            assertEquals(timeMs, WotageiTime.parse(WotageiTime.format(timeMs)))
        }
    }

    @Test
    fun syncIgnoresEncoderDelays() {
        // Start event at 1000, first frame captured at 1500, frames written 80 ms late
        val sync = WotageiTakeSync()
        sync.onVideoDuration(atMs = 1580, durationMs = 0)
        assertNull(sync.trackStartMs)

        // The first frame is at 1580 at the latest, the song starts at 20 s 120 ms later
        sync.onVideoDuration(atMs = 1700, durationMs = 100)
        sync.onVideoDuration(atMs = 1780, durationMs = 200)
        assertNull(sync.trackStartMs)
        sync.onTrackPosition(atMs = 1750, positionMs = 20_000)
        sync.onTrackPosition(atMs = 2700, positionMs = 21_000)
        assertEquals(19_880L, sync.trackStartMs)

        // Paused for 5 seconds
        sync.onVideoDuration(atMs = 6880, durationMs = 300)
        assertEquals(19_880L, sync.trackStartMs)

        // Stop requested 10 ms after the last frame
        sync.onVideoDuration(atMs = 3510, durationMs = 2000)
        assertEquals(19_810L, sync.trackStartMs)
    }
}
