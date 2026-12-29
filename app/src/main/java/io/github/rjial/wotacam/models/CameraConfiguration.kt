/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.models

import androidx.camera.video.Quality

/**
 * Camera configuration. Should only contain information about the session that can only be
 * configured at binding time.
 *
 * @param camera The [Camera] to use
 * @param camera2Options The [Camera2Options] to use
 * @param videoQuality The [Quality] to use
 * @param videoFrameRate The [FrameRate] to use
 * @param videoDynamicRange The [VideoDynamicRange] to use
 * @param videoMirrorMode The [VideoMirrorMode] to use
 * @param enableVideoStabilization Whether to enable video stabilization or not
 */
data class CameraConfiguration(
    val camera: Camera,
    val camera2Options: Camera2Options,
    val videoQuality: Quality,
    val videoFrameRate: FrameRate?,
    val videoDynamicRange: VideoDynamicRange,
    val videoMirrorMode: VideoMirrorMode,
    val enableVideoStabilization: Boolean,
) {
    /**
     * Camera2 interop options.
     *
     * @param edgeMode The [EdgeMode] to use
     * @param noiseReductionMode The [NoiseReductionMode] to use
     * @param shadingMode The [ShadingMode] to use
     * @param colorCorrectionAberrationMode The [ColorCorrectionAberrationMode] to use
     * @param distortionCorrectionMode The [DistortionCorrectionMode] to use
     * @param hotPixelMode The [HotPixelMode] to use
     */
    data class Camera2Options(
        val edgeMode: EdgeMode?,
        val noiseReductionMode: NoiseReductionMode?,
        val shadingMode: ShadingMode?,
        val colorCorrectionAberrationMode: ColorCorrectionAberrationMode?,
        val distortionCorrectionMode: DistortionCorrectionMode?,
        val hotPixelMode: HotPixelMode?,
    )

    /**
     * The [VideoQualityInfo] of the selected [videoQuality].
     */
    val videoQualityInfo
        get() = camera.supportedVideoQualities[videoQuality]
            ?: error("Video quality not supported by the camera")
}
