/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.aperture.wotagei

import android.content.Context
import android.view.LayoutInflater
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import org.lineageos.aperture.R
import java.util.Locale

/**
 * Lets the user choose where the backing track starts and how it's combined with the mic.
 */
class WotageiTrackDialog(
    context: Context,
    private var track: WotageiTrack,
    private val player: WotageiTrackPlayer,
    private val onTrackChanged: (WotageiTrack) -> Unit,
    private val onReplaceTrack: () -> Unit,
) {
    private val view = LayoutInflater.from(context).inflate(R.layout.wotagei_track_dialog, null)

    // Views
    private val earlierButton by lazy { view.findViewById<Button>(R.id.wotageiOffsetEarlierButton) }
    private val laterButton by lazy { view.findViewById<Button>(R.id.wotageiOffsetLaterButton) }
    private val mixSwitch by lazy { view.findViewById<MaterialSwitch>(R.id.wotageiMixSwitch) }
    private val offsetSeekBar by lazy { view.findViewById<SeekBar>(R.id.wotageiOffsetSeekBar) }
    private val offsetTextView by lazy { view.findViewById<TextView>(R.id.wotageiOffsetTextView) }
    private val previewButton by lazy { view.findViewById<Button>(R.id.wotageiPreviewButton) }

    private var isPreviewing = false

    private val maxOffsetMs = (track.durationMs - MIN_REMAINING_MS).coerceAtLeast(0L)

    private val dialog = MaterialAlertDialogBuilder(context)
        .setTitle(track.title)
        .setView(view)
        .setPositiveButton(android.R.string.ok, null)
        .setNeutralButton(R.string.wotagei_track_replace) { _, _ -> onReplaceTrack() }
        .setOnDismissListener { stopPreview() }
        .create()

    init {
        offsetSeekBar.max = (maxOffsetMs / STEP_MS).toInt()
        offsetSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    setOffset(progress * STEP_MS)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = stopPreview()

            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })

        earlierButton.setOnClickListener { setOffset(track.offsetMs - STEP_MS) }
        laterButton.setOnClickListener { setOffset(track.offsetMs + STEP_MS) }

        previewButton.setOnClickListener {
            if (isPreviewing) {
                stopPreview()
            } else {
                isPreviewing = true
                player.start(track)
                previewButton.setText(R.string.wotagei_track_preview_stop)
            }
        }

        mixSwitch.isChecked = track.mixWithMic
        mixSwitch.setOnCheckedChangeListener { _, isChecked ->
            track = track.copy(mixWithMic = isChecked)
            onTrackChanged(track)
        }

        updateOffset()
    }

    fun show() = dialog.show()

    fun dismiss() = dialog.dismiss()

    fun stopPreview() {
        // The same player is used while recording
        if (!isPreviewing) {
            return
        }

        isPreviewing = false
        player.stop()
        previewButton.setText(R.string.wotagei_track_preview)
    }

    private fun setOffset(offsetMs: Long) {
        stopPreview()
        track = track.copy(offsetMs = offsetMs.coerceIn(0L, maxOffsetMs))
        onTrackChanged(track)
        updateOffset()
    }

    private fun updateOffset() {
        offsetSeekBar.progress = (track.offsetMs / STEP_MS).toInt()
        offsetTextView.text = formatOffset(track.offsetMs)
        offsetSeekBar.contentDescription = offsetTextView.text
    }

    companion object {
        private const val STEP_MS = 100L

        // Don't let the track start so late that there's nothing left to play
        private const val MIN_REMAINING_MS = 1000L

        fun formatOffset(offsetMs: Long) = String.format(
            Locale.getDefault(),
            "%d:%02d.%d",
            offsetMs / 60_000,
            offsetMs / 1000 % 60,
            offsetMs / 100 % 10,
        )
    }
}
