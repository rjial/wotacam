/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.ColorSpaceTransform
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop

/**
 * What a camera supports out of the wotagei settings.
 *
 * @param isoRange The usable ISO range, null if the camera can't do manual exposure
 * @param exposureTimeRange The supported exposure times in nanoseconds
 * @param supports24Fps Whether a fixed 24 fps auto exposure range is advertised
 * @param whiteBalanceModes The supported `CONTROL_AWB_MODE_*`
 * @param colorCalibration Needed to set an exact white balance, null if the camera can't do it
 * @param minimumFocusDistance The closest manual focus distance in diopters, null if the camera
 *   can't do manual focus
 * @param minimumSensorIso The lowest ISO of the sensor, may be below [isoRange]
 * @param supportsOpticalStabilization Whether optical stabilization can be turned on and off
 * @param supportsExposureLock Whether the automatic exposure and white balance can be locked
 * @param curvePoints How many points a brightness curve can have, 0 if the camera can't use one
 */
data class WotageiCapabilities(
    val isoRange: IntRange?,
    val exposureTimeRange: LongRange?,
    val supports24Fps: Boolean,
    val whiteBalanceModes: Set<Int>,
    val colorCalibration: WotageiColorCalibration? = null,
    val minimumFocusDistance: Float? = null,
    val minimumSensorIso: Int? = null,
    val curvePoints: Int = 0,
    val supportsOpticalStabilization: Boolean = false,
    val supportsExposureLock: Boolean = false,
) {
    /**
     * Whether auto exposure can be replaced with a manual ISO and shutter speed. Always false on
     * LEGACY devices.
     */
    val supportsManualExposure = isoRange != null && exposureTimeRange != null &&
            WotageiShutterSpeed.DEFAULT.exposureTimeNs in exposureTimeRange

    /**
     * Whether [WotageiGlow] can be used.
     */
    val supportsGlow = supportsManualExposure && minimumSensorIso != null &&
            curvePoints >= MINIMUM_CURVE_POINTS

    val supportsFluorescentWhiteBalance =
        CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT in whiteBalanceModes

    val supportsWhiteBalance = colorCalibration != null || WotageiWhiteBalance.closestPreset(
        WotageiWhiteBalance.DEFAULT, whiteBalanceModes
    ) != null

    companion object {
        /**
         * What Android guarantees for cameras with custom curves.
         */
        private const val MINIMUM_CURVE_POINTS = 64

        fun create(
            aeModes: IntArray?,
            awbModes: IntArray?,
            sensorIsoRange: IntRange?,
            sensorExposureTimeRange: LongRange?,
            fpsRanges: List<IntRange>,
            colorCalibration: WotageiColorCalibration? = null,
            afModes: IntArray? = null,
            minimumFocusDistance: Float? = null,
            curvePoints: Int? = null,
            opticalStabilizationModes: IntArray? = null,
            supportsExposureLock: Boolean = false,
        ): WotageiCapabilities {
            val supportsAeOff = aeModes?.contains(CameraMetadata.CONTROL_AE_MODE_OFF) == true

            return WotageiCapabilities(
                isoRange = sensorIsoRange?.takeIf { supportsAeOff }?.let {
                    maxOf(it.first, WotageiIso.RANGE.first)..minOf(it.last, WotageiIso.RANGE.last)
                }?.takeUnless { it.isEmpty() },
                exposureTimeRange = sensorExposureTimeRange?.takeIf { supportsAeOff },
                supports24Fps = 24..24 in fpsRanges,
                whiteBalanceModes = awbModes?.toSet().orEmpty(),
                colorCalibration = colorCalibration?.takeIf {
                    awbModes?.contains(CameraMetadata.CONTROL_AWB_MODE_OFF) == true
                },
                // 0 means that the focus is fixed
                minimumFocusDistance = minimumFocusDistance?.takeIf {
                    it > 0f && afModes?.contains(CameraMetadata.CONTROL_AF_MODE_OFF) == true
                },
                minimumSensorIso = sensorIsoRange?.first,
                curvePoints = curvePoints ?: 0,
                supportsOpticalStabilization = opticalStabilizationModes?.toSet().orEmpty()
                    .containsAll(
                        listOf(
                            CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF,
                            CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON,
                        )
                    ),
                supportsExposureLock = supportsExposureLock,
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
            colorCalibration = readColorCalibration(cameraInfo),
            afModes = cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES
            ),
            minimumFocusDistance = cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE
            ),
            curvePoints = cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.TONEMAP_MAX_CURVE_POINTS
            )?.takeIf {
                cameraInfo.getCameraCharacteristic(
                    CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES
                )?.contains(CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE) == true
            },
            opticalStabilizationModes = cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION
            ),
            supportsExposureLock = cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE
            ) == true && cameraInfo.getCameraCharacteristic(
                CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE
            ) == true,
        )

        @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
        private fun readColorCalibration(cameraInfo: Camera2CameraInfo): WotageiColorCalibration? {
            if (cameraInfo.getCameraCharacteristic(
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES
                )?.contains(
                    CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING
                ) != true
            ) {
                return null
            }

            fun matrix(key: CameraCharacteristics.Key<ColorSpaceTransform>) =
                cameraInfo.getCameraCharacteristic(key)?.let { transform ->
                    FloatArray(9) { transform.getElement(it % 3, it / 3).toFloat() }
                }

            fun illuminant(
                kelvin: Int?,
                calibration: CameraCharacteristics.Key<ColorSpaceTransform>,
                color: CameraCharacteristics.Key<ColorSpaceTransform>,
                forward: CameraCharacteristics.Key<ColorSpaceTransform>,
            ): WotageiColorCalibration.Illuminant? {
                return WotageiColorCalibration.Illuminant(
                    kelvin = kelvin ?: return null,
                    xyzToSensor = WotageiColorCalibration.multiply(
                        matrix(calibration) ?: return null, matrix(color) ?: return null, 3,
                    ),
                    sensorToXyz = matrix(forward) ?: return null,
                )
            }

            fun first() = illuminant(
                illuminantKelvin(
                    cameraInfo.getCameraCharacteristic(
                        CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1
                    )
                ),
                CameraCharacteristics.SENSOR_CALIBRATION_TRANSFORM1,
                CameraCharacteristics.SENSOR_COLOR_TRANSFORM1,
                CameraCharacteristics.SENSOR_FORWARD_MATRIX1,
            )

            fun second() = illuminant(
                illuminantKelvin(
                    cameraInfo.getCameraCharacteristic(
                        CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2
                    )?.toInt()
                ),
                CameraCharacteristics.SENSOR_CALIBRATION_TRANSFORM2,
                CameraCharacteristics.SENSOR_COLOR_TRANSFORM2,
                CameraCharacteristics.SENSOR_FORWARD_MATRIX2,
            )

            return listOfNotNull(first(), second())
                .takeIf { it.isNotEmpty() }
                ?.let(::WotageiColorCalibration)
        }

        /**
         * Get the color temperature of a `SENSOR_REFERENCE_ILLUMINANT1_*`.
         */
        private fun illuminantKelvin(illuminant: Int?) = when (illuminant) {
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_STANDARD_A,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_TUNGSTEN -> 2856

            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_ISO_STUDIO_TUNGSTEN -> 3200
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_WHITE_FLUORESCENT -> 3450
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_FLUORESCENT,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_COOL_WHITE_FLUORESCENT -> 4200

            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_STANDARD_B -> 4874
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D50,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_DAY_WHITE_FLUORESCENT -> 5000

            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_DAYLIGHT,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_FLASH,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_FINE_WEATHER,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D55 -> 5500

            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_DAYLIGHT_FLUORESCENT,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_CLOUDY_WEATHER,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D65 -> 6500

            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_STANDARD_C -> 6774
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_SHADE,
            CameraMetadata.SENSOR_REFERENCE_ILLUMINANT1_D75 -> 7500

            else -> null
        }
    }
}
