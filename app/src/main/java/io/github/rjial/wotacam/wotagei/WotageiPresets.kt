/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import androidx.annotation.StringRes
import io.github.rjial.wotacam.R

/**
 * Manual exposure applied on top of the fixed wotagei settings (24 fps, fluorescent WB).
 */
data class WotageiExposure(
    val iso: Int,
    val shutterSpeed: WotageiShutterSpeed,
)

/**
 * The selectable shutter speeds, as fractions of a second.
 */
enum class WotageiShutterSpeed(val denominator: Int) {
    SPEED_24(24),
    SPEED_25(25),
    SPEED_30(30),
    SPEED_50(50);

    val exposureTimeNs = 1_000_000_000L / denominator

    companion object {
        val DEFAULT = SPEED_25
    }
}

/**
 * Quick presets. They all use [WotageiShutterSpeed.DEFAULT], only the ISO changes.
 */
enum class WotageiPreset(val iso: Int, @StringRes val shortLabel: Int, @StringRes val label: Int) {
    OUTDOOR_NIGHT(800, R.string.wotagei_preset_night_short, R.string.wotagei_preset_night),
    VERY_DARK_ROOM(1600, R.string.wotagei_preset_dark_short, R.string.wotagei_preset_dark),
    DIM_STUDIO(320, R.string.wotagei_preset_studio_short, R.string.wotagei_preset_studio);

    val exposure = WotageiExposure(iso, WotageiShutterSpeed.DEFAULT)

    companion object {
        fun matching(exposure: WotageiExposure) = entries.firstOrNull { it.exposure == exposure }
    }
}
