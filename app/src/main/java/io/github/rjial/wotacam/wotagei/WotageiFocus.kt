/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Mapping between manual focus distances and slider positions. Cameras use diopters, which are
 * 1 / meters with 0 being infinity.
 */
object WotageiFocus {
    const val STEPS = 100

    /**
     * Anything further away than 50 meters is as good as infinity.
     */
    const val INFINITY_THRESHOLD = 0.02f

    /**
     * Get the focus distance of a slider step, from the closest one to infinity. The steps get
     * finer the further away it is, a stage is never close to the camera.
     *
     * @param minimumDistance The closest distance the camera can focus at, in diopters
     */
    fun fromStep(step: Int, minimumDistance: Float): Float {
        val position = 1f - step / STEPS.toFloat()
        return minimumDistance * position * position
    }

    fun toStep(distance: Float, minimumDistance: Float) =
        ((1f - sqrt(distance.coerceIn(0f, minimumDistance) / minimumDistance)) * STEPS).roundToInt()
}
