/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.ext

import android.content.res.Resources.getSystem
import kotlin.math.roundToInt

val Int.px
    get() = (this * getSystem().displayMetrics.density).roundToInt()

val Int.dp
    get() = (this / getSystem().displayMetrics.density).roundToInt()

internal fun Int.Companion.mapToRange(range: ClosedRange<Int>, percentage: Float): Int {
    return (((range.endInclusive - range.start) * percentage) + range.start).roundToInt()
}
