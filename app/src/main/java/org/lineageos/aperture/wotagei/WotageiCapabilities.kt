/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.aperture.wotagei

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop

/**
 * What a camera supports out of the wotagei settings.
 *
 * @param isoRange The usable ISO range, null if the camera can't do manual exposure
 * @param exposureTimeRange The supported exposure times in nanoseconds
 * @param supports24Fps Whether a fixed 24 fps auto exposure range is advertised
 * @param supportsFluorescentWhiteBalance Whether the fluorescent white balance is supported
 */
data class WotageiCapabilities(
    val isoRange: IntRange?,
    val exposureTimeRange: LongRange?,
    val supports24Fps: Boolean,
    val supportsFluorescentWhiteBalance: Boolean,
) {
    /**
     * Whether auto exposure can be replaced with a manual ISO and shutter speed. Always false on
     * LEGACY devices.
     */
    val supportsManualExposure = isoRange != null && exposureTimeRange != null &&
            WotageiShutterSpeed.DEFAULT.exposureTimeNs in exposureTimeRange

    companion object {
        fun create(
            aeModes: IntArray?,
            awbModes: IntArray?,
            sensorIsoRange: IntRange?,
            sensorExposureTimeRange: LongRange?,
            fpsRanges: List<IntRange>,
        ): WotageiCapabilities {
            val supportsAeOff = aeModes?.contains(CameraMetadata.CONTROL_AE_MODE_OFF) == true

            return WotageiCapabilities(
                isoRange = sensorIsoRange?.takeIf { supportsAeOff }?.let {
                    maxOf(it.first, WotageiIso.RANGE.first)..minOf(it.last, WotageiIso.RANGE.last)
                }?.takeUnless { it.isEmpty() },
                exposureTimeRange = sensorExposureTimeRange?.takeIf { supportsAeOff },
                supports24Fps = 24..24 in fpsRanges,
                supportsFluorescentWhiteBalance = awbModes?.contains(
                    CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT
                ) == true,
            )
        }

        @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
        fun from(cameraInfo: Camera2CameraInfo) = create(
            aeModes = cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES
            ),
            awbModes = cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES
            ),
            sensorIsoRange = cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE
            )?.let { it.lower..it.upper },
            sensorExposureTimeRange = cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE
            )?.let { it.lower..it.upper },
            fpsRanges = cameraInfo.getCameraCharacteristic<Array<Range<Int>>>(
                CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES
            ).orEmpty().map { it.lower..it.upper },
        )
    }
}
