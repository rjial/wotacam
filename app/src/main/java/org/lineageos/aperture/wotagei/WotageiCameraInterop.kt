/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.aperture.wotagei

import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import org.lineageos.aperture.ext.setFrameRate
import org.lineageos.aperture.models.FrameRate

/**
 * 24 fps. With auto exposure off CONTROL_AE_TARGET_FPS_RANGE is ignored by the camera, only the
 * frame duration sets the frame rate.
 */
private const val FRAME_DURATION_NS = 1_000_000_000L / 24

/**
 * Lock the camera to the wotagei settings.
 *
 * Aperture drives CameraX with a CameraController, which builds the use cases on its own and has
 * no hook for Camera2Interop.Extender. Options set with Camera2CameraControl end up in the
 * repeating request that feeds both Preview and VideoCapture, so the two always match.
 *
 * @param exposure The exposure to apply, null to leave everything on auto
 * @param capabilities What the camera supports, anything unsupported is left on auto
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun CaptureRequestOptions.Builder.setWotageiExposure(
    exposure: WotageiExposure?,
    capabilities: WotageiCapabilities,
) = apply {
    if (exposure == null) {
        return@apply
    }

    if (capabilities.supports24Fps) {
        setFrameRate(FrameRate.FPS_24)
    }

    if (capabilities.supportsFluorescentWhiteBalance) {
        setCaptureRequestOption(
            CaptureRequest.CONTROL_AWB_MODE,
            CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT,
        )
    }

    val isoRange = capabilities.isoRange
    val exposureTimeRange = capabilities.exposureTimeRange
    if (!capabilities.supportsManualExposure || isoRange == null || exposureTimeRange == null) {
        return@apply
    }

    setCaptureRequestOption(
        CaptureRequest.CONTROL_AE_MODE,
        CameraMetadata.CONTROL_AE_MODE_OFF,
    )
    setCaptureRequestOption(
        CaptureRequest.SENSOR_EXPOSURE_TIME,
        exposure.shutterSpeed.exposureTimeNs.coerceIn(exposureTimeRange),
    )
    setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, FRAME_DURATION_NS)
    setCaptureRequestOption(
        CaptureRequest.SENSOR_SENSITIVITY,
        exposure.iso.coerceIn(isoRange),
    )
}
