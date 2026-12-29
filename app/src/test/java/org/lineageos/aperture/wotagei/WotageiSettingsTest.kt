/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.aperture.wotagei

import android.hardware.camera2.CameraMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.lineageos.aperture.models.GridMode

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
    fun gridsHaveTheRightLanes() {
        assertNull(WotageiGrid.of(GridMode.ON_3, 5))
        assertEquals(listOf(0.5f), WotageiGrid.of(GridMode.DUO, 5)!!.vertical)
        assertEquals(listOf(0.5f), WotageiGrid.of(GridMode.DUO, 5)!!.horizontal)
        assertEquals(listOf(1 / 3f, 2 / 3f), WotageiGrid.of(GridMode.TRIO, 5)!!.vertical)
        assertTrue(WotageiGrid.of(GridMode.TRIO, 5)!!.centerMarker)
        assertEquals(listOf(0.25f, 0.5f, 0.75f), WotageiGrid.of(GridMode.GROUP, 5)!!.vertical)
        assertTrue(WotageiGrid.of(GridMode.GROUP, 5)!!.safeMargin > 0f)
        assertEquals(5, WotageiGrid.of(GridMode.CUSTOM_LANES, 6)!!.vertical.size)
        assertEquals(1, WotageiGrid.of(GridMode.CUSTOM_LANES, 0)!!.vertical.size)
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
        val sync = WotageiTakeSync(startEventAtMs = 1000, trackPositionMs = 20_000)
        assertEquals(20_000, sync.trackStartMs)

        sync.onVideoDuration(atMs = 1580, durationMs = 0)
        assertEquals(20_000, sync.trackStartMs)

        sync.onVideoDuration(atMs = 1700, durationMs = 100)
        sync.onVideoDuration(atMs = 1780, durationMs = 200)
        assertEquals(20_580, sync.trackStartMs)

        // Paused for 5 seconds
        sync.onVideoDuration(atMs = 6880, durationMs = 300)
        assertEquals(20_580, sync.trackStartMs)

        // Stop requested 10 ms after the last frame
        sync.onVideoDuration(atMs = 3510, durationMs = 2000)
        assertEquals(20_510, sync.trackStartMs)
    }
}
