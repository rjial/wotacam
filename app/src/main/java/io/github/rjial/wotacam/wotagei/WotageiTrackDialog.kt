/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.content.Context
import android.content.DialogInterface
import android.view.LayoutInflater
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputLayout
import io.github.rjial.wotacam.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Lets the user choose which part of the backing track to use and how it's combined with the mic.
 *
 * @param scope A main thread scope that ends with the activity
 */
class WotageiTrackDialog(
    private val context: Context,
    private val scope: CoroutineScope,
    private var track: WotageiTrack,
    private val player: WotageiTrackPlayer,
    private val onTrackChanged: (WotageiTrack) -> Unit,
    private val onReplaceTrack: () -> Unit,
) {
    private val view = LayoutInflater.from(context).inflate(R.layout.wotagei_track_dialog, null)

    // Views
    private val endEditText by lazy { view.findViewById<EditText>(R.id.wotageiEndEditText) }
    private val endInputLayout by lazy { view.findViewById<TextInputLayout>(R.id.wotageiEndInputLayout) }
    private val mixSwitch by lazy { view.findViewById<MaterialSwitch>(R.id.wotageiMixSwitch) }
    private val previewButton by lazy { view.findViewById<Button>(R.id.wotageiPreviewButton) }
    private val selectionTextView by lazy { view.findViewById<TextView>(R.id.wotageiSelectionTextView) }
    private val startEditText by lazy { view.findViewById<EditText>(R.id.wotageiStartEditText) }
    private val startInputLayout by lazy { view.findViewById<TextInputLayout>(R.id.wotageiStartInputLayout) }
    private val trimView by lazy { view.findViewById<WotageiTrimView>(R.id.wotageiTrimView) }

    // Follows the preview, null when there's none
    private var previewJob: Job? = null

    private var isUpdatingTimes = false

    // The latest time that can be typed
    private val lastMs = track.durationMs / WotageiTime.STEP_MS * WotageiTime.STEP_MS

    private val minLengthMs = MIN_LENGTH_MS.coerceAtMost(lastMs)

    private val waveformJob = scope.launch {
        WotageiWaveform.read(context, track, WotageiTrimView.BARS).collect { trimView.peaks = it }
    }

    private val dialog = MaterialAlertDialogBuilder(context)
        .setTitle(track.title)
        .setView(view)
        .setPositiveButton(android.R.string.ok, null)
        .setNeutralButton(R.string.wotagei_track_replace) { _, _ -> onReplaceTrack() }
        .setOnDismissListener {
            waveformJob.cancel()
            stopPreview()
        }
        .create()

    init {
        startEditText.setText(WotageiTime.format(track.offsetMs))
        endEditText.setText(WotageiTime.format(track.endMs))

        trimView.setLimits(lastMs, minLengthMs)
        trimView.onRangeChanged = { startMs, endMs ->
            // Both at once, a new start may only make sense with the new end
            isUpdatingTimes = true
            setTime(startEditText, startMs)
            setTime(endEditText, endMs)
            isUpdatingTimes = false
            onTimesChanged()
        }

        for (editText in listOf(startEditText, endEditText)) {
            editText.doAfterTextChanged { onTimesChanged() }
            editText.setOnFocusChangeListener { _, hasFocus ->
                // Tidy up what was typed, "83" becomes "1:23.0"
                if (!hasFocus) {
                    WotageiTime.parse(editText.text.toString())?.let { setTime(editText, it) }
                }
            }
        }

        previewButton.setOnClickListener {
            when (previewJob) {
                null -> startPreview()
                else -> stopPreview()
            }
        }

        mixSwitch.isChecked = track.mixWithMic
        mixSwitch.setOnCheckedChangeListener { _, isChecked ->
            track = track.copy(mixWithMic = isChecked)
            onTrackChanged(track)
        }

        updateSelection()
    }

    fun show() = dialog.show()

    fun dismiss() = dialog.dismiss()

    private fun startPreview() {
        player.start(track, onFinished = ::stopPreview)
        previewButton.setText(R.string.wotagei_track_preview_stop)
        previewJob = scope.launch {
            while (true) {
                trimView.positionMs = player.positionMs
                delay(POSITION_POLL_MS)
            }
        }
    }

    fun stopPreview() {
        // The same player is used while recording
        val previewJob = previewJob ?: return

        previewJob.cancel()
        this.previewJob = null
        trimView.positionMs = null
        player.stop()
        previewButton.setText(R.string.wotagei_track_preview)
    }

    private fun setTime(editText: EditText, timeMs: Long) {
        val text = WotageiTime.format(timeMs)
        if (editText.text.toString() != text) {
            editText.setText(text)
            editText.setSelection(text.length)
        }
    }

    /**
     * Use the times if they make sense, tell the user what's wrong otherwise.
     */
    private fun onTimesChanged() {
        if (isUpdatingTimes) {
            return
        }

        val startMs = WotageiTime.parse(startEditText.text.toString())
        val endMs = WotageiTime.parse(endEditText.text.toString())

        val startError = timeError(startMs)
        val endError = timeError(endMs) ?: when {
            startMs == null || endMs == null || startError != null -> null
            endMs - startMs < minLengthMs -> context.getString(
                R.string.wotagei_track_time_too_short
            )

            else -> null
        }
        startInputLayout.error = startError
        endInputLayout.error = endError
        // Gives the space of the message back
        startInputLayout.isErrorEnabled = startError != null
        endInputLayout.isErrorEnabled = endError != null

        val isValid = startError == null && endError == null
        previewButton.isEnabled = isValid
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.isEnabled = isValid

        if (!isValid || startMs == null || endMs == null) {
            stopPreview()
            return
        }

        val newTrack = track.copy(
            offsetMs = startMs,
            // Don't cut off the last few milliseconds that can't be typed
            endMs = if (endMs == lastMs) track.durationMs else endMs,
        )
        if (newTrack != track) {
            stopPreview()
            track = newTrack
            onTrackChanged(track)
            updateSelection()
        }
    }

    private fun timeError(timeMs: Long?) = when {
        timeMs == null -> context.getString(R.string.wotagei_track_time_invalid)
        timeMs > lastMs -> context.getString(
            R.string.wotagei_track_time_too_late, WotageiTime.format(lastMs)
        )

        else -> null
    }

    private fun updateSelection() {
        trimView.setRange(track.offsetMs, track.endMs.coerceAtMost(lastMs))
        selectionTextView.text = context.getString(
            R.string.wotagei_track_selection,
            WotageiTime.format(track.endMs - track.offsetMs),
            WotageiTime.format(track.durationMs),
        )
    }

    companion object {
        private const val MIN_LENGTH_MS = 1000L
        private const val POSITION_POLL_MS = 40L
    }
}
