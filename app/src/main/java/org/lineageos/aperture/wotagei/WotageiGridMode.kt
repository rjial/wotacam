/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.aperture.wotagei

import org.lineageos.aperture.models.GridMode

/**
 * Guides to draw, as fractions of the frame seen upright.
 *
 * @param vertical X positions of the vertical lines
 * @param horizontal Y positions of the horizontal lines
 * @param centerMarker Whether to mark the center dancer's spot
 * @param safeMargin Inset of the safe zone frame, 0 for none
 */
data class WotageiGrid(
    val vertical: List<Float>,
    val horizontal: List<Float> = listOf(),
    val centerMarker: Boolean = false,
    val safeMargin: Float = 0f,
) {
    companion object {
        val CUSTOM_LANES_RANGE = 2..6
        const val DEFAULT_CUSTOM_LANES = 5

        private const val SAFE_MARGIN = 0.05f

        /**
         * Get the guides of a wotagei grid mode, null if [gridMode] is one of Aperture's own.
         *
         * @param customLanes The number of lanes for [GridMode.CUSTOM_LANES]
         */
        fun of(gridMode: GridMode, customLanes: Int) = when (gridMode) {
            GridMode.OFF,
            GridMode.ON_3,
            GridMode.ON_4,
            GridMode.ON_GOLDEN_RATIO -> null

            GridMode.DUO -> WotageiGrid(vertical = laneDividers(2), horizontal = listOf(0.5f))
            GridMode.TRIO -> WotageiGrid(vertical = laneDividers(3), centerMarker = true)
            GridMode.GROUP -> WotageiGrid(vertical = laneDividers(4), safeMargin = SAFE_MARGIN)
            GridMode.CUSTOM_LANES -> WotageiGrid(
                vertical = laneDividers(customLanes.coerceIn(CUSTOM_LANES_RANGE)),
            )
        }

        private fun laneDividers(lanes: Int) = (1 until lanes).map { it / lanes.toFloat() }
    }
}
