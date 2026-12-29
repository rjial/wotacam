/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.TonemapCurve
import android.util.Rational
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import io.github.rjial.wotacam.ext.setFrameRate
import io.github.rjial.wotacam.models.FrameRate
import kotlin.math.roundToInt

/**
 * 24 fps. With auto exposure off CONTROL_AE_TARGET_FPS_RANGE is ignored by the camera, only the
 * frame duration sets the frame rate.
 */
private const val FRAME_DURATION_NS = 1_000_000_000L / 24

private const val CURVE_POINTS = 64

/**
 * Lock the camera to the wotagei settings.
 *
 * Aperture drives CameraX with a CameraController, which builds the use cases on its own and has
 * no hook for Camera2Interop.Extender. Options set with Camera2CameraControl end up in the
 * repeating request that feeds both Preview and VideoCapture, so the two always match.
 *
 * @param exposure The exposure to apply, null to leave everything on auto
 * @param kelvin The color temperature to use instead of the fluorescent preset
 * @param glow Whether to use [WotageiGlow]
 * @param capabilities What the camera supports, anything unsupported is left on auto
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun CaptureRequestOptions.Builder.setWotageiExposure(
    exposure: WotageiExposure?,
    kelvin: Int?,
    glow: Boolean,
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

    val iso = exposure.iso.coerceIn(isoRange)
    val sensorIso = when (glow && capabilities.supportsGlow) {
        true -> WotageiGlow.sensorIso(iso, capabilities.minimumSensorIso ?: iso)
        false -> iso
    }
    setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, sensorIso)

    if (glow && capabilities.supportsGlow) {
        val curve = WotageiGlow.curve(iso.toFloat() / sensorIso, CURVE_POINTS)

        setCaptureRequestOption(
            CaptureRequest.TONEMAP_MODE,
            CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE,
        )
        setCaptureRequestOption(CaptureRequest.TONEMAP_CURVE, TonemapCurve(curve, curve, curve))
    }
}

/**
 * Keep the automatic exposure and white balance as they are now, or let them adapt again.
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun CaptureRequestOptions.Builder.setWotageiExposureLock(
    isLocked: Boolean,
    capabilities: WotageiCapabilities,
) = apply {
    if (isLocked && capabilities.supportsExposureLock) {
        setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, true)
        setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, true)
    }
}

/**
 * Turn the optical stabilization on or off, for cameras that let us choose.
 */
@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
fun CaptureRequestOptions.Builder.setWotageiOpticalStabilization(
    enabled: Boolean,
    capabilities: WotageiCapabilities,
) = apply {
    if (capabilities.supportsOpticalStabilization) {
        setCaptureRequestOption(
            CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
            when (enabled) {
                true -> CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                false -> CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
            },
        )
    }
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
