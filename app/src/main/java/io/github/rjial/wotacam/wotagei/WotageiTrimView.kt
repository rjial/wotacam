/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.google.android.material.color.MaterialColors
import androidx.appcompat.R as AppCompatR
import com.google.android.material.R as MaterialR

/**
 * A song's waveform with a Material frame around the chosen part. The sides of the frame are the
 * handles. Dragging in between the handles
 * moves the whole part.
 */
class WotageiTrimView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private enum class Drag { START, END, BOTH }

    /**
     * Called when the user drags, with the new start and end.
     */
    var onRangeChanged: (Long, Long) -> Unit = { _, _ -> }

    /**
     * How loud each part of the song is, from 0 to 1.
     */
    var peaks = FloatArray(BARS)
        set(value) {
            field = value
            invalidate()
        }

    /**
     * What's being played, null when nothing is.
     */
    var positionMs: Long? = null
        set(value) {
            field = value
            invalidate()
        }

    private var lastMs = 1L
    private var minLengthMs = 0L
    private var startMs = 0L
    private var endMs = 1L

    private var drag: Drag? = null
    private var downX = 0f
    private var downStartMs = 0L
    private var downEndMs = 0L

    private val density = resources.displayMetrics.density
    private val handleWidth = 16 * density
    private val cornerRadius = 12 * density
    private val innerCornerRadius = 4 * density
    private val frameThickness = 3 * density
    private val touchSlop = 16 * density

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPath = Path()
    private val framePath = Path().apply {
        fillType = Path.FillType.EVEN_ODD
    }

    // Tints whatever surface the view is on
    private val trackColor = MaterialColors.compositeARGBWithAlpha(
        color(MaterialR.attr.colorOnSurface), 31
    )
    private val barColor = color(AppCompatR.attr.colorPrimary)
    private val unselectedBarColor = color(MaterialR.attr.colorOutline)
    private val selectionColor = color(MaterialR.attr.colorPrimaryContainer)
    private val frameColor = color(AppCompatR.attr.colorPrimary)
    private val gripColor = color(MaterialR.attr.colorOnPrimary)
    private val positionColor = color(MaterialR.attr.colorOnSurface)

    /**
     * @param lastMs The end of the song
     * @param minLengthMs The shortest part that can be chosen
     */
    fun setLimits(lastMs: Long, minLengthMs: Long) {
        this.lastMs = lastMs.coerceAtLeast(1L)
        this.minLengthMs = minLengthMs
        invalidate()
    }

    fun setRange(startMs: Long, endMs: Long) {
        this.startMs = startMs
        this.endMs = endMs
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        trackPath.rewind()
        trackPath.addRoundRect(
            0f, 0f, w.toFloat(), h.toFloat(), cornerRadius, cornerRadius, Path.Direction.CW
        )
    }

    override fun onDraw(canvas: Canvas) {
        val height = height.toFloat()
        val startX = toX(startMs)
        val endX = toX(endMs)

        fillPaint.color = trackColor
        canvas.drawPath(trackPath, fillPaint)
        fillPaint.color = selectionColor
        canvas.drawRect(startX, frameThickness, endX, height - frameThickness, fillPaint)

        val barSpacing = (width - 2 * handleWidth) / peaks.size
        barPaint.strokeWidth = barSpacing * 0.6f
        peaks.forEachIndexed { index, peak ->
            val x = handleWidth + (index + 0.5f) * barSpacing
            val halfHeight = (peak * height * 0.38f).coerceAtLeast(density / 2)
            barPaint.color = if (x in startX..endX) barColor else unselectedBarColor
            canvas.drawLine(x, height / 2 - halfHeight, x, height / 2 + halfHeight, barPaint)
        }

        positionMs?.let {
            val x = toX(it)
            fillPaint.color = positionColor
            canvas.drawRect(x - density, 0f, x + density, height, fillPaint)
        }

        // Unlike rewind(), this keeps the fill type
        framePath.reset()
        framePath.addRoundRect(
            startX - handleWidth, 0f, endX + handleWidth, height,
            cornerRadius, cornerRadius, Path.Direction.CW,
        )
        framePath.addRoundRect(
            startX, frameThickness, endX, height - frameThickness,
            innerCornerRadius, innerCornerRadius, Path.Direction.CW,
        )
        fillPaint.color = frameColor
        canvas.drawPath(framePath, fillPaint)

        drawGrip(canvas, startX - handleWidth / 2, drag == Drag.START)
        drawGrip(canvas, endX + handleWidth / 2, drag == Drag.END)
    }

    private fun drawGrip(canvas: Canvas, centerX: Float, isDragged: Boolean) {
        val halfWidth = 1.5f * density
        val halfHeight = (if (isDragged) 16 else 10) * density

        fillPaint.color = gripColor
        canvas.drawRoundRect(
            centerX - halfWidth, height / 2 - halfHeight,
            centerX + halfWidth, height / 2 + halfHeight,
            halfWidth, halfWidth, fillPaint,
        )
    }

    private fun color(attribute: Int) = MaterialColors.getColor(this, attribute)

    // The times can be typed too, there's no need to emulate clicks
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val startX = toX(startMs)
                val endX = toX(endMs)
                // Leave some room to grab the middle of short parts
                val slop = touchSlop.coerceAtMost((endX - startX) / 3)

                drag = when {
                    event.x < startX + slop -> Drag.START
                    event.x > endX - slop -> Drag.END
                    else -> Drag.BOTH
                }
                downX = event.x
                downStartMs = startMs
                downEndMs = endMs
                invalidate()

                // Don't let the dialog scroll
                parent.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_MOVE -> drag?.let { onDrag(it, event.x - downX) }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                drag = null
                invalidate()
            }
        }

        return true
    }

    private fun onDrag(drag: Drag, distance: Float) {
        val usableWidth = (width - 2 * handleWidth).coerceAtLeast(1f)
        val distanceMs = (distance / usableWidth * lastMs).toLong() /
                WotageiTime.STEP_MS * WotageiTime.STEP_MS

        var newStartMs = downStartMs
        var newEndMs = downEndMs
        when (drag) {
            Drag.START -> newStartMs = (downStartMs + distanceMs).coerceIn(
                0L, downEndMs - minLengthMs
            )

            Drag.END -> newEndMs = (downEndMs + distanceMs).coerceIn(
                downStartMs + minLengthMs, lastMs
            )

            Drag.BOTH -> {
                val shiftMs = distanceMs.coerceIn(-downStartMs, lastMs - downEndMs)
                newStartMs += shiftMs
                newEndMs += shiftMs
            }
        }

        if (newStartMs != startMs || newEndMs != endMs) {
            setRange(newStartMs, newEndMs)
            onRangeChanged(newStartMs, newEndMs)
        }
    }

    private fun toX(timeMs: Long) =
        handleWidth + (width - 2 * handleWidth) * (timeMs.toFloat() / lastMs).coerceIn(0f, 1f)

    companion object {
        /**
         * The number of bars in the waveform.
         */
        const val BARS = 80
    }
}
