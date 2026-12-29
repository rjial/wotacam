/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.hardware.camera2.CameraMetadata
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Manual white balance. The value is the color temperature of the light in kelvin: the higher it
 * is, the warmer the video gets.
 */
object WotageiWhiteBalance {
    const val STEPS = 60

    /**
     * What the slider is at until it's moved, about the same as the fluorescent preset.
     */
    const val DEFAULT = 4000

    // Equal steps in mired (1000000 / kelvin) look equally big
    private const val COLDEST_MIRED = 400f
    private const val WARMEST_MIRED = 100f

    /**
     * White balance presets of Camera2 and their color temperature, for cameras that can't be set
     * to a specific temperature.
     */
    private val PRESETS = mapOf(
        CameraMetadata.CONTROL_AWB_MODE_INCANDESCENT to 2700,
        CameraMetadata.CONTROL_AWB_MODE_WARM_FLUORESCENT to 3000,
        CameraMetadata.CONTROL_AWB_MODE_FLUORESCENT to 4000,
        CameraMetadata.CONTROL_AWB_MODE_DAYLIGHT to 5500,
        CameraMetadata.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT to 6500,
        CameraMetadata.CONTROL_AWB_MODE_SHADE to 7500,
    )

    fun fromStep(step: Int): Int {
        val mired = COLDEST_MIRED + (WARMEST_MIRED - COLDEST_MIRED) * step / STEPS
        return (100_000 / mired).roundToInt() * 10
    }

    fun toStep(kelvin: Int) = ((1_000_000f / kelvin - COLDEST_MIRED) /
            (WARMEST_MIRED - COLDEST_MIRED) * STEPS).roundToInt().coerceIn(0, STEPS)

    /**
     * Get the supported preset closest to a color temperature, null if there are none.
     */
    fun closestPreset(kelvin: Int, supportedModes: Set<Int>) = PRESETS
        .filterKeys { it in supportedModes }
        .minByOrNull { abs(1_000_000f / it.value - 1_000_000f / kelvin) }
        ?.key
}

/**
 * The factory color calibration of a camera sensor, needed to set an exact color temperature. This
 * is the same math as developing a RAW photo, see the documentation of
 * SENSOR_FORWARD_MATRIX1 and SENSOR_COLOR_TRANSFORM1. All matrices are 3x3 in row-major order.
 */
class WotageiColorCalibration(private val illuminants: List<Illuminant>) {
    /**
     * @param kelvin The color temperature of the light the sensor was calibrated with
     * @param xyzToSensor CIE XYZ to raw sensor values
     * @param sensorToXyz White balanced sensor values to CIE XYZ with a D50 white point
     */
    class Illuminant(
        val kelvin: Int,
        val xyzToSensor: FloatArray,
        val sensorToXyz: FloatArray,
    )

    /**
     * What to set on the camera.
     *
     * @param gains Red, green and blue gains, the lowest one is 1
     * @param transform White balanced sensor values to linear sRGB
     */
    class Correction(val gains: FloatArray, val transform: FloatArray)

    init {
        require(illuminants.isNotEmpty())
    }

    fun correctionFor(kelvin: Int): Correction {
        val white = multiply(interpolate(kelvin) { it.xyzToSensor }, whitePoint(kelvin), 1)
        val gains = FloatArray(3) { 1f / white[it].coerceAtLeast(MIN_WHITE) }
        val lowestGain = gains.min()

        return Correction(
            gains = FloatArray(3) { gains[it] / lowestGain },
            transform = multiply(XYZ_D50_TO_SRGB, interpolate(kelvin) { it.sensorToXyz }, 3),
        )
    }

    private fun interpolate(kelvin: Int, matrix: (Illuminant) -> FloatArray): FloatArray {
        val warm = illuminants.minBy { it.kelvin }
        val cold = illuminants.maxBy { it.kelvin }
        if (warm.kelvin == cold.kelvin) {
            return matrix(warm)
        }

        val weight = ((1f / kelvin - 1f / cold.kelvin) / (1f / warm.kelvin - 1f / cold.kelvin))
            .coerceIn(0f, 1f)

        return FloatArray(9) { matrix(warm)[it] * weight + matrix(cold)[it] * (1 - weight) }
    }

    companion object {
        private const val MIN_WHITE = 0.05f

        private val XYZ_D50_TO_SRGB = floatArrayOf(
            3.1338561f, -1.6168667f, -0.4906146f,
            -0.9787684f, 1.9161415f, 0.0334540f,
            0.0719453f, -0.2289914f, 1.4052427f,
        )

        /**
         * Get the CIE XYZ color of a black body, using the cubic approximation by Kim et al.
         */
        private fun whitePoint(kelvin: Int): FloatArray {
            val t = kelvin.toDouble()
            val x = when {
                t <= 4000 -> -0.2661239e9 / (t * t * t) - 0.2343589e6 / (t * t) +
                        0.8776956e3 / t + 0.179910

                else -> -3.0258469e9 / (t * t * t) + 2.1070379e6 / (t * t) +
                        0.2226347e3 / t + 0.240390
            }
            val y = when {
                t <= 2222 -> -1.1063814 * x * x * x - 1.34811020 * x * x +
                        2.18555832 * x - 0.20219683

                t <= 4000 -> -0.9549476 * x * x * x - 1.37418593 * x * x +
                        2.09137015 * x - 0.16748867

                else -> 3.0817580 * x * x * x - 5.87338670 * x * x +
                        3.75112997 * x - 0.37001483
            }

            return floatArrayOf((x / y).toFloat(), 1f, ((1 - x - y) / y).toFloat())
        }

        /**
         * Multiply a 3x3 matrix by a matrix with 3 rows and [columns] columns.
         */
        internal fun multiply(a: FloatArray, b: FloatArray, columns: Int) =
            FloatArray(3 * columns) { index ->
                val row = index / columns
                val column = index % columns
                (0..2).map { a[row * 3 + it] * b[it * columns + column] }.sum()
            }
    }
}
