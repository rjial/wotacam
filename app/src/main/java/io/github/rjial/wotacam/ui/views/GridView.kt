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
import android.util.AttributeSet
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.camera.view.PreviewView
import androidx.core.view.children
import io.github.rjial.wotacam.R
import io.github.rjial.wotacam.models.GridMode
import io.github.rjial.wotacam.models.Rotation
import kotlin.math.roundToInt

/**
 * A simple view that shows a grid
 */
class GridView(context: Context?, attributeSet: AttributeSet?) : View(context, attributeSet) {
    private val paint = Paint().apply {
        isAntiAlias = true
        strokeWidth = resources.displayMetrics.density
        style = Paint.Style.STROKE
        color = 0x80FFFFFF.toInt()
    }

    private val playerPaint = Paint(paint).apply {
        color = resources.getColor(R.color.wotagei_accent, null)
    }

    var mode: GridMode = GridMode.OFF
        set(value) {
            field = value
            invalidate()
        }

    /**
     * Where the dancers stand, as fractions of the frame width. Drawn on top of the regular grid.
     */
    var playerPositions = listOf<Float>()
        set(value) {
            field = value
            invalidate()
        }

    /**
     * The device rotation. The view itself doesn't rotate, this is needed to keep the player lines
     * upright.
     */
    var screenRotation = Rotation.ROTATION_0
        set(value) {
            field = value
            invalidate()
        }
    var previewView: PreviewView? = null
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val previewView = previewView ?: return

        val size = when (mode) {
            GridMode.OFF -> 0
            GridMode.ON_3 -> 3
            GridMode.ON_4 -> 4
            GridMode.ON_GOLDEN_RATIO -> 3
            GridMode.ON_DIAGONAL -> 4
        }

        if (size <= 0 && playerPositions.isEmpty()) {
            return
        }

        val surface = previewView.children.firstOrNull {
            it is TextureView || it is SurfaceView
        } ?: throw Exception("Unable to get preview image surface!")

        val width = (surface.scaleX * surface.width).roundToInt().coerceIn(0, previewView.width)
        val height = (surface.scaleY * surface.height).roundToInt().coerceIn(0, previewView.height)

        val wOffset = (this.width - width) / 2F
        val hOffset = (this.height - height) / 2F

        val unitDiv = if (mode == GridMode.ON_GOLDEN_RATIO) GOLDEN_RATIO_UNIT else size.toFloat()

        val widthSection = width / unitDiv
        val heightSection = height / unitDiv

        for (i in size - 1 downTo 1) {
            val position =
                if (mode == GridMode.ON_GOLDEN_RATIO && i == 2) 1 + GOLDEN_RATIO
                else i.toFloat()

            canvas.drawLine(
                (widthSection * position) + wOffset, hOffset,
                (widthSection * position) + wOffset, height + hOffset,
                paint
            )
            canvas.drawLine(
                wOffset, (heightSection * position) + hOffset,
                width + wOffset, (heightSection * position) + hOffset,
                paint
            )
        }

        if (mode == GridMode.ON_DIAGONAL) {
            canvas.drawLine(wOffset, hOffset, width + wOffset, height + hOffset, paint)
            canvas.drawLine(width + wOffset, hOffset, wOffset, height + hOffset, paint)
        }

        // When the device is held sideways, what's vertical for the dancers is horizontal here.
        // The positions are symmetrical, so the direction doesn't matter
        val isSideways = screenRotation == Rotation.ROTATION_90
                || screenRotation == Rotation.ROTATION_270
        for (position in playerPositions) {
            if (isSideways) {
                val y = height * position + hOffset
                canvas.drawLine(wOffset, y, width + wOffset, y, playerPaint)
            } else {
                val x = width * position + wOffset
                canvas.drawLine(x, hOffset, x, height + hOffset, playerPaint)
            }
        }
    }

    companion object {
        private const val GOLDEN_RATIO = 0.618f
        private const val GOLDEN_RATIO_UNIT = 2 + GOLDEN_RATIO
    }
}
