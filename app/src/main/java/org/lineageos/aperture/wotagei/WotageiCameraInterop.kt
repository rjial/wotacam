/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.aperture.wotagei

import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import android.util.Rational
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import org.lineageos.aperture.ext.setFrameRate
import org.lineageos.aperture.models.FrameRate
import kotlin.math.roundToInt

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
 * @param kelvin The color temperature to use instead of the fluorescent preset
 * @param capabilities What the camera supports, anything unsupported is left on auto
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun CaptureRequestOptions.Builder.setWotageiExposure(
    exposure: WotageiExposure?,
    kelvin: Int?,
    capabilities: WotageiCapabilities,
) = apply {
    if (exposure == null) {
        return@apply
    }

    if (capabilities.supports24Fps) {
        setFrameRate(FrameRate.FPS_24)
    }

    setWotageiWhiteBalance(kelvin, capabilities)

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

/**
 * Set a manual focus distance.
 *
 * @param distance The focus distance in diopters, null for autofocus
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun CaptureRequestOptions.Builder.setWotageiFocus(
    distance: Float?,
    capabilities: WotageiCapabilities,
) = apply {
    val minimumDistance = capabilities.minimumFocusDistance
    if (distance == null || minimumDistance == null) {
        return@apply
    }

    setCaptureRequestOption(
        CaptureRequest.CONTROL_AF_MODE,
        CameraMetadata.CONTROL_AF_MODE_OFF,
    )
    setCaptureRequestOption(
        CaptureRequest.LENS_FOCUS_DISTANCE,
        distance.coerceIn(0f, minimumDistance),
    )
}

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
private fun CaptureRequestOptions.Builder.setWotageiWhiteBalance(
    kelvin: Int?,
    capabilities: WotageiCapabilities,
) {
    val calibration = capabilities.colorCalibration

    if (kelvin == null || calibration == null) {
        WotageiWhiteBalance.closestPreset(
            kelvin ?: WotageiWhiteBalance.DEFAULT, capabilities.whiteBalanceModes
        )?.takeIf {
            // Without the right preset the camera's own choice is the better default
            kelvin != null || capabilities.supportsFluorescentWhiteBalance
        }?.let {
            setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE, it)
        }
        return
    }

    val correction = calibration.correctionFor(kelvin)
    val (red, green, blue) = correction.gains

    setCaptureRequestOption(
        CaptureRequest.CONTROL_AWB_MODE,
        CameraMetadata.CONTROL_AWB_MODE_OFF,
    )
    setCaptureRequestOption(
        CaptureRequest.COLOR_CORRECTION_MODE,
        CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX,
    )
    setCaptureRequestOption(
        CaptureRequest.COLOR_CORRECTION_GAINS,
        RggbChannelVector(red, green, green, blue),
    )
    setCaptureRequestOption(
        CaptureRequest.COLOR_CORRECTION_TRANSFORM,
        ColorSpaceTransform(
            Array(9) { Rational((correction.transform[it] * 10_000).roundToInt(), 10_000) }
        ),
    )
}
