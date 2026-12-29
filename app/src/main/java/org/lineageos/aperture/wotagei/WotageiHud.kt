/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.aperture.wotagei

import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.view.View
import android.widget.Button
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.lineageos.aperture.R
import org.lineageos.aperture.ext.mapToRange
import org.lineageos.aperture.ext.smoothRotate
import org.lineageos.aperture.models.CameraMode
import org.lineageos.aperture.models.CameraState
import org.lineageos.aperture.models.GridMode
import org.lineageos.aperture.models.Rotation
import org.lineageos.aperture.viewmodels.CameraViewModel

/**
 * The wotagei controls on top of the viewfinder. Must be created together with the activity.
 *
 * @param runUnlocked Run something that needs the device to be unlocked
 * @param onVideoReady Called when a video with a backing track has been saved
 */
class WotageiHud(
    private val activity: AppCompatActivity,
    private val getViewModel: () -> CameraViewModel,
    private val runUnlocked: (() -> Unit) -> Unit,
    private val onVideoReady: (Uri) -> Unit,
) {
    private val viewModel by lazy { getViewModel() }
    private val wotagei by lazy { viewModel.wotagei }

    // Views
    private val audioButton by lazy { activity.findViewById<Button>(R.id.micButton) }
    private val exposureLayout by lazy { activity.findViewById<View>(R.id.wotageiExposureLayout) }
    private val exposureSeekBar by lazy { activity.findViewById<SeekBar>(R.id.wotageiExposureSeekBar) }
    private val exposureTextView by lazy { activity.findViewById<TextView>(R.id.wotageiExposureTextView) }
    private val lanesDecreaseButton by lazy { activity.findViewById<Button>(R.id.wotageiLanesDecreaseButton) }
    private val lanesIncreaseButton by lazy { activity.findViewById<Button>(R.id.wotageiLanesIncreaseButton) }
    private val lanesLayout by lazy { activity.findViewById<View>(R.id.wotageiLanesLayout) }
    private val lanesTextView by lazy { activity.findViewById<TextView>(R.id.wotageiLanesTextView) }
    private val modeButton by lazy { activity.findViewById<Button>(R.id.wotageiModeButton) }
    private val muxLayout by lazy { activity.findViewById<View>(R.id.wotageiMuxLayout) }
    private val muxProgressIndicator by lazy { activity.findViewById<LinearProgressIndicator>(R.id.wotageiMuxProgressIndicator) }
    private val presetButton by lazy { activity.findViewById<Button>(R.id.wotageiPresetButton) }
    private val trackButton by lazy { activity.findViewById<Button>(R.id.wotageiTrackButton) }

    private val importTrack = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(::onTrackPicked)
    }

    private var trackDialog: WotageiTrackDialog? = null

    /**
     * What the exposure slider does. Cameras without manual exposure get exposure compensation.
     */
    private sealed interface Slider {
        data class Iso(val range: IntRange, val exposure: WotageiExposure) : Slider
        data class ExposureCompensation(val range: ClosedRange<Int>, val level: Float) : Slider
    }

    private var slider: Slider? = null

    fun setup() {
        modeButton.setOnClickListener { wotagei.enabled.value = !wotagei.enabled.value }
        presetButton.setOnClickListener { showPresets() }
        audioButton.setOnClickListener {
            // While recording the microphone can still be muted
            when (viewModel.cameraState.value) {
                CameraState.IDLE -> cycleAudioMode()
                else -> viewModel.toggleVideoMicrophoneEnabled()
            }
        }
        trackButton.setOnClickListener { showTrackDialog() }
        lanesDecreaseButton.setOnClickListener { viewModel.changeWotageiGridLanes(-1) }
        lanesIncreaseButton.setOnClickListener { viewModel.changeWotageiGridLanes(1) }

        exposureSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) {
                    return
                }

                when (val slider = slider) {
                    is Slider.Iso -> wotagei.setExposure(
                        slider.exposure.copy(iso = WotageiIso.fromStep(progress, slider.range))
                    )

                    is Slider.ExposureCompensation -> viewModel.setExposureCompensationLevel(
                        progress / seekBar.max.toFloat()
                    )

                    null -> {}
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {}

            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })
    }

    /**
     * Keep the controls up to date for as long as the scope is active.
     */
    fun CoroutineScope.observe() {
        launch {
            combine(
                viewModel.camera,
                viewModel.cameraMode,
                wotagei.exposure,
                viewModel.exposureCompensationRangeToLevel,
            ) { camera, cameraMode, exposure, (range, level) ->
                val capabilities = camera.wotageiCapabilities
                val isoRange = capabilities.isoRange

                when {
                    cameraMode != CameraMode.VIDEO || exposure == null -> null
                    capabilities.supportsManualExposure && isoRange != null -> Slider.Iso(
                        isoRange, exposure
                    )

                    else -> Slider.ExposureCompensation(range, level)
                }
            }.distinctUntilChanged().collect(::updateSlider)
        }

        launch {
            combine(viewModel.camera, wotagei.enabled) { camera, enabled ->
                enabled && !camera.wotageiCapabilities.supportsManualExposure
            }.distinctUntilChanged().collect { isUnsupported ->
                if (isUnsupported) {
                    toast(R.string.wotagei_manual_exposure_unsupported)
                }
            }
        }

        launch {
            combine(viewModel.cameraMode, wotagei.exposure) { cameraMode, exposure ->
                cameraMode to exposure
            }.collect { (cameraMode, exposure) ->
                modeButton.isVisible = cameraMode == CameraMode.VIDEO
                modeButton.setText(
                    when (exposure) {
                        null -> R.string.wotagei_mode_off
                        else -> R.string.wotagei_mode_on
                    }
                )
                modeButton.isSelected = exposure != null

                presetButton.isVisible = cameraMode == CameraMode.VIDEO && exposure != null
                presetButton.setText(
                    exposure?.let(WotageiPreset::matching)?.shortLabel
                        ?: R.string.wotagei_preset_custom
                )
            }
        }

        launch {
            combine(
                wotagei.audioMode,
                viewModel.videoMicMode,
                viewModel.inSingleCaptureMode,
                ::effectiveAudioMode,
            ).collect { audioMode ->
                audioButton.setText(
                    when (audioMode) {
                        WotageiAudioMode.MIC -> R.string.wotagei_audio_mic
                        WotageiAudioMode.SILENT -> R.string.wotagei_audio_silent
                        WotageiAudioMode.TRACK -> R.string.wotagei_audio_track
                    }
                )
                audioButton.setCompoundDrawablesWithIntrinsicBounds(
                    0,
                    when (audioMode) {
                        WotageiAudioMode.MIC -> R.drawable.ic_mic_on
                        WotageiAudioMode.SILENT -> R.drawable.ic_mic_off
                        WotageiAudioMode.TRACK -> R.drawable.ic_wotagei_music
                    },
                    0,
                    0,
                )
            }
        }

        launch {
            combine(
                viewModel.cameraMode,
                wotagei.audioMode,
                wotagei.track,
                viewModel.inSingleCaptureMode,
            ) { cameraMode, audioMode, track, inSingleCaptureMode ->
                trackButton.isVisible = cameraMode == CameraMode.VIDEO
                        && audioMode == WotageiAudioMode.TRACK && !inSingleCaptureMode
                trackButton.text = track?.offsetMs?.let {
                    DateUtils.formatElapsedTime(it / 1000)
                }
            }.collect {}
        }

        launch {
            viewModel.cameraState.collect { cameraState ->
                for (button in listOf(modeButton, presetButton, trackButton)) {
                    button.isEnabled = cameraState == CameraState.IDLE
                }
            }
        }

        launch {
            combine(viewModel.gridMode, viewModel.cameraState) { gridMode, cameraState ->
                gridMode == GridMode.CUSTOM_LANES && cameraState == CameraState.IDLE
            }.collect {
                lanesLayout.isVisible = it
            }
        }

        launch {
            viewModel.wotageiGridLanes.collect { lanes ->
                lanesTextView.text = activity.resources.getQuantityString(
                    R.plurals.wotagei_lanes, lanes, lanes,
                )
                lanesDecreaseButton.isEnabled = lanes > WotageiGrid.CUSTOM_LANES_RANGE.first
                lanesIncreaseButton.isEnabled = lanes < WotageiGrid.CUSTOM_LANES_RANGE.last
            }
        }

        launch {
            wotagei.muxer.progress.collect { progress ->
                muxLayout.isVisible = progress != null
                progress?.let { muxProgressIndicator.setProgressCompat(it, true) }
            }
        }

        launch {
            wotagei.muxer.results.collect { result ->
                when (result) {
                    is WotageiAudioMuxer.Result.Success -> onVideoReady(result.uri)
                    is WotageiAudioMuxer.Result.Failure -> toast(R.string.wotagei_mux_failed)
                }
            }
        }
    }

    fun setScreenRotation(screenRotation: Rotation) {
        val compensationValue = screenRotation.compensationValue.toFloat()

        for (view in listOf(
            exposureTextView,
            lanesDecreaseButton,
            lanesTextView,
            lanesIncreaseButton,
        )) {
            view.smoothRotate(compensationValue)
        }
    }

    /**
     * Stop the preview playback when the activity isn't visible anymore.
     */
    fun onStop() {
        trackDialog?.stopPreview()
    }

    private fun updateSlider(slider: Slider?) {
        this.slider = slider

        exposureLayout.isVisible = slider != null

        when (slider) {
            is Slider.Iso -> {
                val iso = slider.exposure.iso.coerceIn(slider.range)
                val isNoisy = iso > WotageiIso.NOISE_WARNING_THRESHOLD

                exposureSeekBar.max = WotageiIso.STEPS
                exposureSeekBar.progress = WotageiIso.toStep(iso, slider.range)
                exposureTextView.text = activity.getString(
                    when (isNoisy) {
                        true -> R.string.wotagei_iso_noisy
                        false -> R.string.wotagei_iso
                    },
                    iso,
                )
                exposureTextView.setTextColor(
                    ContextCompat.getColor(
                        activity,
                        when (isNoisy) {
                            true -> R.color.wotagei_accent
                            false -> R.color.wotagei_text
                        },
                    )
                )
                exposureSeekBar.contentDescription = exposureTextView.text
            }

            is Slider.ExposureCompensation -> {
                val steps = slider.range.endInclusive - slider.range.start
                val ev = Int.mapToRange(slider.range, slider.level)

                exposureSeekBar.max = steps
                exposureSeekBar.progress = ev - slider.range.start
                exposureTextView.text = activity.getString(R.string.wotagei_ev, ev)
                exposureTextView.setTextColor(
                    ContextCompat.getColor(activity, R.color.wotagei_text)
                )
                exposureSeekBar.contentDescription = exposureTextView.text
            }

            null -> {}
        }
    }

    private fun showPresets() {
        PopupMenu(activity, presetButton).apply {
            WotageiPreset.entries.forEachIndexed { index, preset ->
                menu.add(0, index, index, activity.getString(preset.label, preset.iso))
            }
            setOnMenuItemClickListener {
                wotagei.setExposure(WotageiPreset.entries[it.itemId].exposure)
                true
            }
        }.show()
    }

    /**
     * What will be recorded. Other apps asking for a video get it without a backing track.
     */
    private fun effectiveAudioMode(
        audioMode: WotageiAudioMode,
        isMicEnabled: Boolean,
        inSingleCaptureMode: Boolean,
    ) = when {
        audioMode == WotageiAudioMode.TRACK && !inSingleCaptureMode -> WotageiAudioMode.TRACK
        isMicEnabled -> WotageiAudioMode.MIC
        else -> WotageiAudioMode.SILENT
    }

    private fun cycleAudioMode() {
        if (viewModel.inSingleCaptureMode.value) {
            viewModel.toggleVideoMicrophoneEnabled()
            return
        }

        when (wotagei.audioMode.value) {
            WotageiAudioMode.MIC -> viewModel.setVideoMicrophoneEnabled(false)

            WotageiAudioMode.SILENT -> when (wotagei.track.value) {
                // The track gets enabled once it's picked. Mic comes next in the meantime,
                // or there would be no way out of silent without a track
                null -> {
                    viewModel.setVideoMicrophoneEnabled(true)
                    pickTrack()
                }

                else -> wotagei.setTrackEnabled(true)
            }

            WotageiAudioMode.TRACK -> {
                wotagei.setTrackEnabled(false)
                viewModel.setVideoMicrophoneEnabled(true)
            }
        }
    }

    private fun pickTrack() = runUnlocked {
        runCatching {
            importTrack.launch(WotageiTrack.MIME_TYPES)
        }.onFailure {
            toast(R.string.wotagei_track_no_picker)
        }
    }

    private fun onTrackPicked(uri: Uri) {
        activity.lifecycleScope.launch {
            val track = WotageiTrack.read(activity, uri) ?: run {
                toast(R.string.wotagei_track_unsupported)
                return@launch
            }

            // Keep access across reboots, and drop it for the track being replaced
            val contentResolver = activity.contentResolver
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            contentResolver.persistedUriPermissions.filter { it.uri != uri }.forEach {
                contentResolver.releasePersistableUriPermission(
                    it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }

            val newTrack = track.copy(mixWithMic = wotagei.track.value?.mixWithMic ?: false)
            wotagei.setTrack(newTrack)
            wotagei.setTrackEnabled(true)

            showTrackDialog(newTrack)
        }
    }

    private fun showTrackDialog(track: WotageiTrack? = wotagei.track.value) {
        trackDialog?.dismiss()
        trackDialog = track?.let {
            WotageiTrackDialog(
                activity,
                activity.lifecycleScope,
                it,
                wotagei.player,
                onTrackChanged = wotagei::setTrack,
                onReplaceTrack = ::pickTrack,
            ).also(WotageiTrackDialog::show)
        }
    }

    private fun toast(stringId: Int) = Toast.makeText(
        activity, stringId, Toast.LENGTH_LONG
    ).show()
}
