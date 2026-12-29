/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package org.lineageos.aperture.ui.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import androidx.camera.view.PreviewView
import androidx.core.view.children
import org.lineageos.aperture.models.GridMode
import org.lineageos.aperture.models.Rotation
import org.lineageos.aperture.wotagei.WotageiGrid
import kotlin.math.roundToInt

/**
 * A simple view that shows a grid
 */
class GridView(context: Context?, attributeSet: AttributeSet?) : View(context, attributeSet) {
    private val paint = Paint().apply {
        isAntiAlias = true
        strokeWidth = resources.displayMetrics.density
        style = Paint.Style.STROKE
        color = 0x59FFFFFF
    }

    var mode: GridMode = GridMode.OFF
        set(value) {
            field = value
            invalidate()
        }

    /**
     * The number of lanes of [GridMode.CUSTOM_LANES].
     */
    var customLanes = WotageiGrid.DEFAULT_CUSTOM_LANES
        set(value) {
            field = value
            invalidate()
        }

    /**
     * The device rotation. The view itself doesn't rotate, this is needed to keep lanes upright.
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

        val wotageiGrid = WotageiGrid.of(mode, customLanes)

        val size = when (mode) {
            GridMode.OFF -> 0
            GridMode.ON_3 -> 3
            GridMode.ON_4 -> 4
            GridMode.ON_GOLDEN_RATIO -> 3
            else -> 0
        }

        if (size <= 0 && wotageiGrid == null) {
            return
        }

        val surface = previewView.children.firstOrNull {
            it is TextureView || it is SurfaceView
        } ?: throw Exception("Unable to get preview image surface!")

        val width = (surface.scaleX * surface.width).roundToInt().coerceIn(0, previewView.width)
        val height = (surface.scaleY * surface.height).roundToInt().coerceIn(0, previewView.height)

        val wOffset = (this.width - width) / 2F
        val hOffset = (this.height - height) / 2F

        wotageiGrid?.let {
            drawWotageiGrid(canvas, it, wOffset, hOffset, width.toFloat(), height.toFloat())
            return
        }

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
    }

    private fun drawWotageiGrid(
        canvas: Canvas,
        grid: WotageiGrid,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
    ) {
        val isSideways = screenRotation == Rotation.ROTATION_90
                || screenRotation == Rotation.ROTATION_270

        // When the device is held sideways, what's vertical for the dancers is horizontal here.
        // All grids are symmetrical, so the direction doesn't matter
        val (xLines, yLines) = when (isSideways) {
            true -> grid.horizontal to grid.vertical
            false -> grid.vertical to grid.horizontal
        }

        for (position in xLines) {
            val x = left + width * position
            canvas.drawLine(x, top, x, top + height, paint)
        }
        for (position in yLines) {
            val y = top + height * position
            canvas.drawLine(left, y, left + width, y, paint)
        }

        if (grid.centerMarker) {
            canvas.drawCircle(
                left + width / 2,
                top + height / 2,
                CENTER_MARKER_RADIUS_DP * resources.displayMetrics.density,
                paint,
            )
        }

        if (grid.safeMargin > 0f) {
            val inset = minOf(width, height) * grid.safeMargin
            canvas.drawRect(
                left + inset,
                top + inset,
                left + width - inset,
                top + height - inset,
                paint,
            )
        }
    }

    companion object {
        private const val CENTER_MARKER_RADIUS_DP = 16f
        private const val GOLDEN_RATIO = 0.618f
        private const val GOLDEN_RATIO_UNIT = 2 + GOLDEN_RATIO
    }
}
