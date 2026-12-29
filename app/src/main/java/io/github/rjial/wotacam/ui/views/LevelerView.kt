/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.hardware.SensorManager
import android.util.AttributeSet
import android.view.OrientationEventListener
import android.view.OrientationEventListener.ORIENTATION_UNKNOWN
import android.view.View
import io.github.rjial.wotacam.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class LevelerView(context: Context, attributeSet: AttributeSet?) : View(context, attributeSet) {
    private var currentOrientation = ORIENTATION_UNKNOWN
    private val orientationEventListener = runCatching {
        object : OrientationEventListener(context, SensorManager.SENSOR_DELAY_UI) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) {
                    return
                }

                currentOrientation = orientation
                postInvalidate()
            }
        }
    }.getOrNull()

    private val paint = Paint().apply {
        isAntiAlias = true
        strokeWidth = 1.5f * resources.displayMetrics.density
        style = Paint.Style.STROKE
        color = context.getColor(R.color.wotagei_accent)
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)

        if (visibility == VISIBLE) {
            orientationEventListener?.enable()
        } else {
            orientationEventListener?.disable()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        currentOrientation.takeUnless { it == ORIENTATION_UNKNOWN }?.let {
            drawLevelLine(canvas, -((it.toFloat() / 180F) * PI.toFloat()))
        }
    }

    private fun drawLevelLine(canvas: Canvas, radians: Float) {
        val length = (min(width, height) * RELATIVE_LINE_LENGTH).roundToInt()

        val wCenter = width / 2f
        val hCenter = height / 2f
        val wOffset = cos(radians) * length
        val hOffset = sin(radians) * length

        val wStart = wCenter - wOffset
        val hStart = hCenter - hOffset
        val wEnd = wCenter + wOffset
        val hEnd = hCenter + hOffset

        canvas.drawLine(wStart, hStart, wEnd, hEnd, paint)
    }

    companion object {
        private const val RELATIVE_LINE_LENGTH = 0.175
    }
}
