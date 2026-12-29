/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.Menu
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.google.android.material.progressindicator.LinearProgressIndicator
import io.github.rjial.wotacam.R
import io.github.rjial.wotacam.ext.mapToRange
import io.github.rjial.wotacam.ext.px
import io.github.rjial.wotacam.ext.smoothRotate
import io.github.rjial.wotacam.models.CameraState
import io.github.rjial.wotacam.models.GridMode
import io.github.rjial.wotacam.models.Rotation
import io.github.rjial.wotacam.viewmodels.CameraViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
    private val audioButton by lazy { activity.findViewById<ImageButton>(R.id.micButton) }
    private val glowButton by lazy { activity.findViewById<Button>(R.id.wotageiGlowButton) }
    private val gridButton by lazy { activity.findViewById<ImageButton>(R.id.wotageiGridButton) }
    private val lockButton by lazy { activity.findViewById<ImageButton>(R.id.wotageiLockButton) }
    private val lockLayout by lazy { activity.findViewById<View>(R.id.wotageiLockLayout) }
    private val modeButton by lazy { activity.findViewById<Button>(R.id.wotageiModeButton) }
    private val stabilizationButton by lazy { activity.findViewById<Button>(R.id.wotageiStabilizationButton) }
    private val muxLayout by lazy { activity.findViewById<View>(R.id.wotageiMuxLayout) }
    private val muxProgressIndicator by lazy { activity.findViewById<LinearProgressIndicator>(R.id.wotageiMuxProgressIndicator) }
    private val presetButton by lazy { activity.findViewById<Button>(R.id.wotageiPresetButton) }
    private val playersDecreaseButton by lazy { activity.findViewById<ImageButton>(R.id.wotageiPlayersDecreaseButton) }
    private val playersIncreaseButton by lazy { activity.findViewById<ImageButton>(R.id.wotageiPlayersIncreaseButton) }
    private val toolButtons by lazy {
        mapOf(
            WotageiTool.EXPOSURE to R.id.wotageiExposureButton,
            WotageiTool.COLOR to R.id.wotageiColorButton,
            WotageiTool.FOCUS to R.id.wotageiFocusButton,
            WotageiTool.PLAYERS to R.id.wotageiPlayersButton,
        ).mapValues { activity.findViewById<ImageButton>(it.value) }
    }
    private val toolEndImageView by lazy { activity.findViewById<ImageView>(R.id.wotageiToolEndImageView) }
    private val toolLayout by lazy { activity.findViewById<View>(R.id.wotageiToolLayout) }
    private val toolResetButton by lazy { activity.findViewById<Button>(R.id.wotageiToolResetButton) }
    private val toolSeekBar by lazy { activity.findViewById<SeekBar>(R.id.wotageiToolSeekBar) }
    private val toolStartImageView by lazy { activity.findViewById<ImageView>(R.id.wotageiToolStartImageView) }
    private val toolTextView by lazy { activity.findViewById<TextView>(R.id.wotageiToolTextView) }
    private val toolValueLayout by lazy { activity.findViewById<View>(R.id.wotageiToolValueLayout) }

    private val importTrack = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let(::onTrackPicked)
    }

    private val requestPhoneSound = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null
            && WotageiPhoneSound.isSupported
        ) {
            wotagei.phoneSound.onAllowed(result.resultCode, data)
            toast(R.string.wotagei_phone_sound_on)
        }
    }

    private var trackDialog: WotageiTrackDialog? = null

    /**
     * What's shown for the open tool.
     *
     * @param onReset Go back to automatic, null if it already is or if there's no such thing
     */
    private class Slider(
        @DrawableRes val startIcon: Int,
        @DrawableRes val endIcon: Int,
        val description: String,
        val text: String,
        val steps: Int,
        val step: Int,
        val isWarning: Boolean = false,
        val onReset: (() -> Unit)? = null,
        val onStepChanged: (Int) -> Unit,
    )

    private var slider: Slider? = null
    private var isDragging = false

    fun setup() {
        modeButton.setOnClickListener { wotagei.enabled.value = !wotagei.enabled.value }
        presetButton.setOnClickListener { showPresets() }
        glowButton.setOnClickListener { wotagei.toggleGlow() }
        stabilizationButton.setOnClickListener { wotagei.toggleOpticalStabilization() }
        lockButton.setOnClickListener {
            wotagei.isExposureLocked.value = !wotagei.isExposureLocked.value
        }
        for ((tool, button) in toolButtons) {
            button.setOnClickListener { wotagei.toggleTool(tool) }
        }
        toolResetButton.setOnClickListener { slider?.onReset?.invoke() }
        playersDecreaseButton.setOnClickListener { wotagei.changePlayerCount(-1) }
        playersIncreaseButton.setOnClickListener { wotagei.changePlayerCount(1) }
        gridButton.setOnClickListener { viewModel.toggleGrid() }
        audioButton.setOnClickListener {
            // While recording the microphone can still be muted
            when (viewModel.cameraState.value) {
                CameraState.IDLE -> showAudioMenu()
                else -> viewModel.toggleVideoMicrophoneEnabled()
            }
        }

        toolSeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    slider?.onStepChanged?.invoke(progress)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) {
                isDragging = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                isDragging = false
            }
        })
    }

    /**
     * Keep the controls up to date for as long as the scope is active.
     */
    fun CoroutineScope.observe() {
        launch {
            combine(
                viewModel.camera,
                viewModel.exposureCompensationRangeToLevel,
                combine(wotagei.tool, wotagei.exposure, ::Pair),
                combine(wotagei.whiteBalance, wotagei.focusDistance, ::Pair),
                combine(wotagei.playerCount, wotagei.playerSpacing, ::Pair),
            ) { camera, (range, level), (tool, exposure), (kelvin, distance), (count, spacing) ->
                val capabilities = camera.wotageiCapabilities

                toolButtons.getValue(WotageiTool.COLOR).isEnabled =
                    exposure != null && capabilities.supportsWhiteBalance
                toolButtons.getValue(WotageiTool.FOCUS).isEnabled =
                    capabilities.minimumFocusDistance != null

                val slider = when (tool) {
                    WotageiTool.EXPOSURE -> exposureSlider(capabilities, exposure, range, level)
                    WotageiTool.COLOR -> colorSlider(kelvin)
                    WotageiTool.FOCUS -> focusSlider(capabilities, distance)
                    WotageiTool.PLAYERS -> playersSlider(count, spacing)
                    null -> null
                }.takeIf { tool != null && toolButtons.getValue(tool).isEnabled }

                for ((key, button) in toolButtons) {
                    button.isSelected = key == tool && slider != null
                }

                val hasStepper = tool == WotageiTool.PLAYERS
                playersDecreaseButton.isVisible = hasStepper
                playersIncreaseButton.isVisible = hasStepper
                playersDecreaseButton.isEnabled = count > WotageiPlayers.COUNT_RANGE.first
                playersIncreaseButton.isEnabled = count < WotageiPlayers.COUNT_RANGE.last

                slider
            }.collect(::updateSlider)
        }

        launch {
            viewModel.gridMode.collect { gridMode ->
                gridButton.isSelected = gridMode != GridMode.OFF
            }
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
            wotagei.exposure.collect { exposure ->
                modeButton.setText(
                    when (exposure) {
                        null -> R.string.wotagei_mode_off
                        else -> R.string.wotagei_mode_on
                    }
                )
                modeButton.isSelected = exposure != null

                presetButton.isVisible = exposure != null
                presetButton.setText(
                    exposure?.let(WotageiPreset::matching)?.shortLabel
                        ?: R.string.wotagei_preset_custom
                )
            }
        }

        launch {
            combine(
                viewModel.camera,
                wotagei.opticalStabilization,
            ) { camera, enabled ->
                stabilizationButton.isVisible =
                    camera.wotageiCapabilities.supportsOpticalStabilization
                stabilizationButton.isSelected = enabled
                stabilizationButton.setText(
                    when (enabled) {
                        true -> R.string.wotagei_stabilization_on
                        false -> R.string.wotagei_stabilization_off
                    }
                )
            }.collect {}
        }

        launch {
            combine(
                viewModel.camera,
                wotagei.exposure,
                wotagei.isExposureLocked,
            ) { camera, exposure, isLocked ->
                val capabilities = camera.wotageiCapabilities

                // A manual exposure doesn't change on its own
                lockLayout.isVisible = capabilities.supportsExposureLock &&
                        (exposure == null || !capabilities.supportsManualExposure)
                lockButton.isSelected = isLocked
            }.collect {}
        }

        launch {
            combine(
                viewModel.camera,
                wotagei.exposure,
                wotagei.glow,
            ) { camera, exposure, glow ->
                glowButton.isVisible = exposure != null && camera.wotageiCapabilities.supportsGlow
                glowButton.isSelected = glow
                glowButton.setText(
                    when (glow) {
                        true -> R.string.wotagei_glow_on
                        false -> R.string.wotagei_glow_off
                    }
                )
            }.collect {}
        }

        launch {
            combine(
                wotagei.audioMode,
                viewModel.videoMicMode,
                viewModel.inSingleCaptureMode,
                ::effectiveAudioMode,
            ).collect { audioMode ->
                audioButton.contentDescription = activity.getString(
                    when (audioMode) {
                        WotageiAudioMode.MIC -> R.string.wotagei_audio_mic
                        WotageiAudioMode.SILENT -> R.string.wotagei_audio_silent
                        WotageiAudioMode.TRACK -> R.string.wotagei_audio_track
                        WotageiAudioMode.PHONE -> R.string.wotagei_audio_phone
                    }
                )
                audioButton.setImageResource(
                    when (audioMode) {
                        WotageiAudioMode.MIC -> R.drawable.ic_mic_on
                        WotageiAudioMode.SILENT -> R.drawable.ic_mic_off
                        WotageiAudioMode.TRACK -> R.drawable.ic_wotagei_music
                        WotageiAudioMode.PHONE -> R.drawable.ic_wotagei_phone_sound
                    }
                )
                audioButton.isSelected = audioMode.hasMusic
            }
        }

        launch {
            viewModel.cameraState.collect { cameraState ->
                for (button in listOf(modeButton, presetButton, glowButton, stabilizationButton)) {
                    button.isEnabled = cameraState == CameraState.IDLE
                }
            }
        }

        launch {
            wotagei.muxer.progress.collect { progress ->
                muxLayout.isVisible = progress != null
                progress?.let { muxProgressIndicator.setProgressCompat(it, true) }
            }
        }

        launch {
            wotagei.audioProblems.collect(::toast)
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

        for (view in toolButtons.values + listOf(
            audioButton,
            gridButton,
            lockButton,
            playersDecreaseButton,
            playersIncreaseButton,
            toolEndImageView,
            toolResetButton,
            toolStartImageView,
            toolTextView,
        )) {
            view.smoothRotate(compensationValue)
        }

        // The text is wider than tall
        toolValueLayout.minimumHeight = when (screenRotation) {
            Rotation.ROTATION_90, Rotation.ROTATION_270 -> 120.px
            else -> 48.px
        }
    }

    /**
     * Stop the preview playback when the activity isn't visible anymore.
     */
    fun onStop() {
        // The camera starts over when coming back
        wotagei.isExposureLocked.value = false
        trackDialog?.stopPreview()
    }

    private fun updateSlider(slider: Slider?) {
        this.slider = slider

        toolLayout.isVisible = slider != null

        if (slider == null) {
            return
        }

        toolStartImageView.setImageResource(slider.startIcon)
        toolEndImageView.setImageResource(slider.endIcon)
        toolTextView.text = slider.text
        toolTextView.setTextColor(
            ContextCompat.getColor(
                activity,
                when (slider.isWarning) {
                    true -> R.color.wotagei_accent
                    false -> R.color.wotagei_text
                },
            )
        )
        toolResetButton.isVisible = slider.onReset != null

        toolSeekBar.contentDescription = slider.description
        // The finger is ahead of the settings, don't move the thumb back
        if (!isDragging) {
            toolSeekBar.max = slider.steps
            toolSeekBar.progress = slider.step
        }
    }

    /**
     * Cameras without manual exposure, and the automatic mode, get exposure compensation.
     */
    private fun exposureSlider(
        capabilities: WotageiCapabilities,
        exposure: WotageiExposure?,
        compensationRange: ClosedRange<Int>,
        compensationLevel: Float,
    ): Slider {
        val isoRange = capabilities.isoRange

        if (exposure == null || isoRange == null || !capabilities.supportsManualExposure) {
            val steps = compensationRange.endInclusive - compensationRange.start
            val ev = Int.mapToRange(compensationRange, compensationLevel)

            return Slider(
                startIcon = R.drawable.ic_wotagei_exposure_low,
                endIcon = R.drawable.ic_wotagei_exposure,
                description = activity.getString(R.string.wotagei_tool_exposure),
                text = activity.getString(R.string.wotagei_ev, ev),
                steps = steps,
                step = ev - compensationRange.start,
            ) {
                viewModel.setExposureCompensationLevel(it / steps.coerceAtLeast(1).toFloat())
            }
        }

        val iso = exposure.iso.coerceIn(isoRange)
        val isNoisy = iso > WotageiIso.NOISE_WARNING_THRESHOLD

        return Slider(
            startIcon = R.drawable.ic_wotagei_exposure_low,
            endIcon = R.drawable.ic_wotagei_exposure,
            description = activity.getString(R.string.wotagei_tool_exposure),
            text = activity.getString(
                when (isNoisy) {
                    true -> R.string.wotagei_iso_noisy
                    false -> R.string.wotagei_iso
                },
                iso,
            ),
            steps = WotageiIso.STEPS,
            step = WotageiIso.toStep(iso, isoRange),
            isWarning = isNoisy,
        ) {
            wotagei.setExposure(exposure.copy(iso = WotageiIso.fromStep(it, isoRange)))
        }
    }

    private fun colorSlider(kelvin: Int?) = Slider(
        startIcon = R.drawable.ic_wotagei_cold,
        endIcon = R.drawable.ic_wotagei_warm,
        description = activity.getString(R.string.wotagei_tool_color),
        text = activity.getString(R.string.wotagei_kelvin, kelvin ?: WotageiWhiteBalance.DEFAULT),
        steps = WotageiWhiteBalance.STEPS,
        step = WotageiWhiteBalance.toStep(kelvin ?: WotageiWhiteBalance.DEFAULT),
        onReset = kelvin?.let { { wotagei.setWhiteBalance(null) } },
    ) {
        wotagei.setWhiteBalance(WotageiWhiteBalance.fromStep(it))
    }

    private fun focusSlider(capabilities: WotageiCapabilities, distance: Float?): Slider? {
        val minimumDistance = capabilities.minimumFocusDistance ?: return null

        return Slider(
            startIcon = R.drawable.ic_wotagei_focus_near,
            endIcon = R.drawable.ic_wotagei_focus_far,
            description = activity.getString(R.string.wotagei_tool_focus),
            text = when {
                distance == null -> activity.getString(R.string.wotagei_focus_auto)
                distance < WotageiFocus.INFINITY_THRESHOLD -> "∞"
                else -> activity.getString(
                    R.string.wotagei_focus_distance, "%.1f".format(1 / distance)
                )
            },
            steps = WotageiFocus.STEPS,
            step = WotageiFocus.toStep(distance ?: 0f, minimumDistance),
            onReset = distance?.let { { wotagei.focusDistance.value = null } },
        ) {
            wotagei.focusDistance.value = WotageiFocus.fromStep(it, minimumDistance)
        }
    }

    private fun playersSlider(count: Int, spacing: Float) = Slider(
        startIcon = R.drawable.ic_wotagei_spacing_narrow,
        endIcon = R.drawable.ic_wotagei_spacing_wide,
        description = activity.getString(R.string.wotagei_spacing),
        text = count.toString(),
        steps = WotageiPlayers.SPACING_STEPS,
        step = (spacing * WotageiPlayers.SPACING_STEPS).roundToInt(),
    ) {
        wotagei.setPlayerSpacing(it / WotageiPlayers.SPACING_STEPS.toFloat())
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
        audioMode.hasMusic && !inSingleCaptureMode -> audioMode
        isMicEnabled -> WotageiAudioMode.MIC
        else -> WotageiAudioMode.SILENT
    }

    private fun showAudioMenu() {
        // Other apps get their video without a backing track
        if (viewModel.inSingleCaptureMode.value) {
            viewModel.toggleVideoMicrophoneEnabled()
            return
        }

        val audioMode = wotagei.audioMode.value
        val track = wotagei.track.value

        PopupMenu(activity, audioButton).apply {
            fun addMode(mode: WotageiAudioMode, title: String, onSelected: () -> Unit) {
                menu.add(AUDIO_MODES_GROUP, Menu.NONE, Menu.NONE, title).apply {
                    isCheckable = true
                    isChecked = mode == audioMode
                    setOnMenuItemClickListener {
                        onSelected()
                        true
                    }
                }
            }

            fun addAction(@StringRes title: Int, onSelected: () -> Unit) {
                menu.add(title).setOnMenuItemClickListener {
                    onSelected()
                    true
                }
            }

            addMode(
                WotageiAudioMode.MIC, activity.getString(R.string.wotagei_audio_menu_mic)
            ) {
                wotagei.setTrackEnabled(false)
                viewModel.setVideoMicrophoneEnabled(true)
            }
            addMode(
                WotageiAudioMode.SILENT, activity.getString(R.string.wotagei_audio_menu_silent)
            ) {
                wotagei.setTrackEnabled(false)
                viewModel.setVideoMicrophoneEnabled(false)
            }

            if (WotageiPhoneSound.isSupported) {
                addMode(
                    WotageiAudioMode.PHONE, activity.getString(R.string.wotagei_audio_menu_phone)
                ) {
                    if (audioMode != WotageiAudioMode.PHONE) {
                        requestPhoneSound()
                    }
                }
            }

            if (track == null) {
                // It gets enabled once it's picked
                addAction(R.string.wotagei_track_choose, ::pickTrack)
            } else {
                addMode(
                    WotageiAudioMode.TRACK,
                    activity.getString(R.string.wotagei_audio_menu_track, track.title),
                ) {
                    wotagei.setTrackEnabled(true)
                }
                addAction(R.string.wotagei_track_trim) {
                    wotagei.setTrackEnabled(true)
                    showTrackDialog()
                }
                addAction(R.string.wotagei_track_replace, ::pickTrack)
            }

            menu.setGroupCheckable(AUDIO_MODES_GROUP, true, true)
        }.show()
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun requestPhoneSound() = runUnlocked {
        runCatching {
            requestPhoneSound.launch(wotagei.phoneSound.createRequestIntent())
        }.onFailure {
            toast(R.string.wotagei_phone_sound_failed)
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

    companion object {
        private const val AUDIO_MODES_GROUP = 1
    }
}
