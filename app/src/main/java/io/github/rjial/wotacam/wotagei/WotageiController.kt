/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.camera.video.Recording
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.video.AudioConfig
import io.github.rjial.wotacam.R
import io.github.rjial.wotacam.repositories.PreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Wotagei state of a camera session.
 *
 * @param viewModelScope The scope of the camera session
 * @param applicationScope A main thread scope that outlives the session. A recording gets finalized
 *   after the session is gone if the user closes the app while recording
 * @param onTrackEnded Called when the music is over during a take
 */
class WotageiController(
    context: Context,
    viewModelScope: CoroutineScope,
    private val applicationScope: CoroutineScope,
    private val preferencesRepository: PreferencesRepository,
    val muxer: WotageiAudioMuxer,
    val phoneSound: WotageiPhoneSound,
    private val onTrackEnded: () -> Unit,
) {
    val player = WotageiTrackPlayer(context)

    /**
     * Whether video mode uses the wotagei camera settings. Deliberately not persisted, every
     * launch starts ready to shoot wotagei.
     */
    val enabled = MutableStateFlow(true)

    /**
     * The exposure to use in video mode, null for Aperture's automatic one.
     */
    val exposure = combine(
        enabled,
        preferencesRepository.wotageiIso,
        preferencesRepository.wotageiShutterSpeed,
    ) { enabled, iso, shutterSpeed ->
        WotageiExposure(iso, shutterSpeed).takeIf { enabled }
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = WotageiExposure(
                preferencesRepository.wotageiIso.value,
                preferencesRepository.wotageiShutterSpeed.value,
            ),
        )

    /**
     * The color temperature to use in wotagei mode, null for the default.
     */
    val whiteBalance = preferencesRepository.wotageiWhiteBalance.stateIn(
        viewModelScope, SharingStarted.Eagerly, preferencesRepository.wotageiWhiteBalance.value
    )

    /**
     * Whether to keep the color of glowsticks, see [WotageiGlow].
     */
    val glow = preferencesRepository.wotageiGlow.stateIn(
        viewModelScope, SharingStarted.Eagerly, preferencesRepository.wotageiGlow.value
    )

    /**
     * Whether to use optical stabilization. Helps in the hand, a tripod doesn't need it.
     */
    val opticalStabilization = preferencesRepository.wotageiOpticalStabilization.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        preferencesRepository.wotageiOpticalStabilization.value,
    )

    /**
     * Whether the automatic exposure and white balance are locked. Only of use without the manual
     * [exposure], which never changes on its own. Deliberately not persisted, a camera that just
     * started has nothing worth locking yet.
     */
    val isExposureLocked = MutableStateFlow(false)

    /**
     * The manual focus distance in diopters, null for autofocus. Deliberately not persisted, the
     * next place is at a different distance.
     */
    val focusDistance = MutableStateFlow<Float?>(null)

    /**
     * The tool with its slider on the viewfinder. The player lines are shown together with theirs.
     */
    val tool = preferencesRepository.wotageiTool.stateIn(
        viewModelScope, SharingStarted.Eagerly, preferencesRepository.wotageiTool.value
    )

    val playerCount = preferencesRepository.wotageiPlayerCount.stateIn(
        viewModelScope, SharingStarted.Eagerly, preferencesRepository.wotageiPlayerCount.value
    )

    /**
     * How much of the frame the players take up, from 0 to 1.
     */
    val playerSpacing = preferencesRepository.wotageiPlayerSpacing.stateIn(
        viewModelScope, SharingStarted.Eagerly, preferencesRepository.wotageiPlayerSpacing.value
    )

    /**
     * Where to draw the player lines, as fractions of the frame width.
     */
    val playerPositions = combine(
        tool,
        playerCount,
        playerSpacing,
    ) { tool, count, spacing ->
        when (tool) {
            WotageiTool.PLAYERS -> WotageiPlayers.positions(count, spacing)
            else -> listOf()
        }
    }

    /**
     * The imported backing track, whether or not it's in use.
     */
    val track = combine(
        preferencesRepository.wotageiTrackUri,
        preferencesRepository.wotageiTrackTitle,
        preferencesRepository.wotageiTrackDuration,
        combine(
            preferencesRepository.wotageiTrackOffset,
            preferencesRepository.wotageiTrackEnd,
        ) { offsetMs, endMs -> offsetMs to endMs },
        preferencesRepository.wotageiTrackMixWithMic,
    ) { _, _, _, _, _ -> readTrack() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = readTrack(),
        )

    val audioMode = combine(
        preferencesRepository.wotageiTrackEnabled,
        track,
        preferencesRepository.videoMicMode,
        phoneSound.isReady,
        ::audioModeOf,
    )
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = audioModeOf(
                preferencesRepository.wotageiTrackEnabled.value,
                track.value,
                preferencesRepository.videoMicMode.value,
                phoneSound.isReady.value,
            ),
        )

    // The take being recorded
    private var takeTrack: WotageiTrack? = null
    private var takeSync: WotageiTakeSync? = null
    private var stopRequestedAtMs: Long? = null
    private var isMusicStarted = false
    private var wasPaused = false
    private var pausedAtMs = 0L
    private var resumeJob: Job? = null
    private var phoneRecorder: WotageiPhoneSoundRecorder? = null
    private var takeParts: WotageiTakeParts? = null
    private var pauseRequestedAtMs: Long? = null

    /**
     * Messages to show when a video doesn't get its sound.
     */
    val audioProblems = MutableSharedFlow<Int>()

    fun setExposure(exposure: WotageiExposure) {
        preferencesRepository.wotageiIso.value = exposure.iso
        preferencesRepository.wotageiShutterSpeed.value = exposure.shutterSpeed
    }

    fun setWhiteBalance(kelvin: Int?) {
        preferencesRepository.wotageiWhiteBalance.value = kelvin
    }

    fun toggleOpticalStabilization() {
        preferencesRepository.wotageiOpticalStabilization.value = !opticalStabilization.value
    }

    fun toggleGlow() {
        preferencesRepository.wotageiGlow.value = !glow.value
    }

    /**
     * Open the slider of a tool, or close it if it's the open one.
     */
    fun toggleTool(tool: WotageiTool) {
        preferencesRepository.wotageiTool.value = tool.takeUnless { it == this.tool.value }
    }

    fun changePlayerCount(delta: Int) {
        preferencesRepository.wotageiPlayerCount.value =
            (playerCount.value + delta).coerceIn(WotageiPlayers.COUNT_RANGE)
    }

    fun setPlayerSpacing(spacing: Float) {
        preferencesRepository.wotageiPlayerSpacing.value = spacing
    }

    fun setTrack(track: WotageiTrack) {
        preferencesRepository.wotageiTrackTitle.value = track.title
        preferencesRepository.wotageiTrackDuration.value = track.durationMs
        preferencesRepository.wotageiTrackOffset.value = track.offsetMs
        preferencesRepository.wotageiTrackEnd.value = track.endMs
        preferencesRepository.wotageiTrackMixWithMic.value = track.mixWithMic
        preferencesRepository.wotageiTrackUri.value = track.uri.toString()
    }

    /**
     * Choose between the backing track and the microphone or silence. Either way it's no longer
     * the phone's sound.
     */
    fun setTrackEnabled(enabled: Boolean) {
        phoneSound.release()
        preferencesRepository.wotageiTrackEnabled.value = enabled
    }

    /**
     * The song starts with the recording, so another app has to wait for the countdown too.
     */
    fun onCountdownStarted() {
        if (audioMode.value == WotageiAudioMode.PHONE) {
            phoneSound.pauseOtherApp()
        }
    }

    /**
     * Get ready for a take. If a track is in use this returns once it can start without delay.
     *
     * @return False if the track can't be played or the phone's sound can't be recorded
     */
    suspend fun prepareTake(): Boolean {
        discardPhoneRecorder()
        if (audioMode.value == WotageiAudioMode.PHONE) {
            takeTrack = null
            phoneRecorder = phoneSound.startRecorder()

            return phoneRecorder != null
        }

        takeTrack = track.value?.takeIf { audioMode.value == WotageiAudioMode.TRACK }

        val track = takeTrack ?: return true

        player.start(track, playWhenReady = false, ::onPlayerFinished)

        return player.awaitReady().also {
            if (!it) {
                player.stop()
                takeTrack = null
            }
        }
    }

    /**
     * Get the audio to record for the current take.
     *
     * @param default What to use without a backing track
     */
    @Suppress("MissingPermission")
    fun takeAudioConfig(default: AudioConfig): AudioConfig = when {
        phoneRecorder != null -> AudioConfig.AUDIO_DISABLED
        else -> when (takeTrack?.mixWithMic) {
            null -> default
            true -> AudioConfig.create(true)
            false -> AudioConfig.AUDIO_DISABLED
        }
    }

    /**
     * Follow the recording with the music. Can be called from any thread.
     *
     * @param elapsedRealtimeMs When the event was received
     */
    fun onVideoRecordEvent(event: VideoRecordEvent, elapsedRealtimeMs: Long) =
        applicationScope.launch {
            phoneRecorder?.let {
                onPhoneSoundEvent(it, event, elapsedRealtimeMs)
                return@launch
            }

            val track = takeTrack ?: return@launch

            when (event) {
                is VideoRecordEvent.Start -> {
                    stopRequestedAtMs = null
                    takeSync = WotageiTakeSync()
                    isMusicStarted = false
                    wasPaused = false
                }

                is VideoRecordEvent.Status -> {
                    takeSync?.onVideoDuration(elapsedRealtimeMs, event.durationMs)

                    // The camera needs a moment to get going, don't lose the start of the song
                    if (!isMusicStarted && event.durationMs > 0) {
                        isMusicStarted = true
                        player.play()
                    }

                    if (player.isPlaying && !wasPaused
                        && player.positionMs - track.offsetMs < SYNC_WINDOW_MS
                    ) {
                        takeSync?.onTrackPosition(
                            SystemClock.elapsedRealtime(), player.positionMs
                        )
                    }
                }

                is VideoRecordEvent.Pause -> {
                    wasPaused = true
                    if (!isMusicStarted) {
                        // Paused right away, the song starts when resuming
                        isMusicStarted = true
                        takeSync?.onTrackPosition(elapsedRealtimeMs, track.offsetMs)
                    }
                    pausedAtMs = player.positionAt(elapsedRealtimeMs)
                    player.pause()
                }

                is VideoRecordEvent.Finalize -> {
                    resumeJob?.cancel()
                    player.stop()
                    takeTrack = null

                    val takeSync = takeSync ?: return@launch
                    this@WotageiController.takeSync = null
                    stopRequestedAtMs?.let { takeSync.onVideoDuration(it, event.durationMs) }
                    val trackStartMs = takeSync.trackStartMs
                    Log.d(LOG_TAG, "Video starts at $trackStartMs ms in the track")

                    val uri = event.outputResults.outputUri
                    if (event.error == VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA
                        || uri == Uri.EMPTY
                    ) {
                        return@launch
                    }

                    when (trackStartMs) {
                        null -> audioProblems.emit(R.string.wotagei_mux_failed)
                        else -> muxer.enqueue(WotageiAudioMuxer.Take(uri, track, trackStartMs))
                    }
                }
            }
        }

    private fun onPhoneSoundEvent(
        recorder: WotageiPhoneSoundRecorder,
        event: VideoRecordEvent,
        elapsedRealtimeMs: Long,
    ) {
        when (event) {
            is VideoRecordEvent.Start -> {
                stopRequestedAtMs = null
                pauseRequestedAtMs = null
                takeParts = WotageiTakeParts(elapsedRealtimeMs)
                isMusicStarted = false
            }

            // While paused, the last frames before the pause still trickle in
            is VideoRecordEvent.Status, is VideoRecordEvent.Pause -> {
                takeParts?.onVideoDuration(
                    pauseRequestedAtMs ?: elapsedRealtimeMs, event.durationMs
                )

                if (!isMusicStarted && event.durationMs > 0) {
                    isMusicStarted = true
                    phoneSound.playOtherApp()
                }
            }

            is VideoRecordEvent.Resume -> {
                pauseRequestedAtMs?.let { takeParts?.onVideoDuration(it, event.durationMs) }
                pauseRequestedAtMs = null
                takeParts?.onPartEnded(event.durationMs)
                takeParts?.onResumed(elapsedRealtimeMs)
            }

            is VideoRecordEvent.Finalize -> {
                phoneRecorder = null

                val parts = takeParts?.also {
                    (pauseRequestedAtMs ?: stopRequestedAtMs)?.let { atMs ->
                        it.onVideoDuration(atMs, event.durationMs)
                    }
                    it.onPartEnded(event.durationMs)
                }?.parts.orEmpty()
                takeParts = null

                val uri = event.outputResults.outputUri.takeUnless {
                    event.error == VideoRecordEvent.Finalize.ERROR_NO_VALID_DATA || it == Uri.EMPTY
                }

                applicationScope.launch { addPhoneSound(recorder, uri, parts) }
            }
        }
    }

    private suspend fun addPhoneSound(
        recorder: WotageiPhoneSoundRecorder,
        videoUri: Uri?,
        parts: List<WotageiTakeParts.Part>,
    ) {
        val soundFile = try {
            withContext(Dispatchers.IO) {
                recorder.stop()

                when (videoUri != null && parts.isNotEmpty() && recorder.hasSound) {
                    true -> phoneSound.createFile("wav").also { recorder.writeWav(parts, it) }
                    false -> null
                }
            }
        } catch (e: IOException) {
            Log.e(LOG_TAG, "Can't save the phone's sound", e)
            audioProblems.emit(R.string.wotagei_mux_failed)
            return
        } finally {
            recorder.delete()
        }

        if (videoUri == null || parts.isEmpty()) {
            return
        }

        if (soundFile == null) {
            audioProblems.emit(R.string.wotagei_phone_sound_silent)
            return
        }

        val durationMs = parts.sumOf { it.durationMs }
        val track = WotageiTrack(
            uri = Uri.fromFile(soundFile),
            title = "",
            durationMs = durationMs,
            offsetMs = 0L,
            endMs = durationMs,
            mixWithMic = false,
        )
        muxer.enqueue(WotageiAudioMuxer.Take(videoUri, track, 0L)).invokeOnCompletion {
            soundFile.delete()
        }
    }

    private fun discardPhoneRecorder() {
        phoneRecorder?.let {
            it.stop()
            it.delete()
        }
        phoneRecorder = null
        takeParts = null
    }

    /**
     * Resume a paused recording. With a backing track the music starts slightly earlier, and the
     * recording picks up exactly where it was in the song.
     */
    fun resume(recording: Recording) {
        if (takeTrack == null) {
            recording.resume()
            return
        }

        if (resumeJob?.isActive == true) {
            return
        }

        resumeJob = applicationScope.launch {
            player.resumeInto(pausedAtMs)
            recording.resume()
        }
    }

    /**
     * Must be called right before pausing a recording.
     */
    fun onPauseRequested() {
        pauseRequestedAtMs = SystemClock.elapsedRealtime()
    }

    /**
     * Must be called right before stopping a recording.
     */
    fun onStopRequested() {
        // A stopped recording can't be resumed
        resumeJob?.cancel()
        // The user may tap stop just as the music ends, the first one counts
        stopRequestedAtMs = stopRequestedAtMs ?: SystemClock.elapsedRealtime()
    }

    fun release() {
        resumeJob?.cancel()
        player.stop()
        phoneSound.release()
    }

    private fun onPlayerFinished() {
        // Keep recording if playback failed, the music is still added to the video
        if (takeSync != null && player.hasEnded) {
            onTrackEnded()
        }
    }

    private fun readTrack() = preferencesRepository.wotageiTrackUri.value?.let {
        val durationMs = preferencesRepository.wotageiTrackDuration.value
        val offsetMs = preferencesRepository.wotageiTrackOffset.value

        WotageiTrack(
            uri = Uri.parse(it),
            title = preferencesRepository.wotageiTrackTitle.value,
            durationMs = durationMs,
            offsetMs = offsetMs,
            // Not set, or halfway through switching to another track
            endMs = preferencesRepository.wotageiTrackEnd.value
                .takeIf { endMs -> endMs in offsetMs + 1..durationMs } ?: durationMs,
            mixWithMic = preferencesRepository.wotageiTrackMixWithMic.value,
        )
    }

    private fun audioModeOf(
        trackEnabled: Boolean,
        track: WotageiTrack?,
        micEnabled: Boolean,
        phoneSoundReady: Boolean,
    ) = when {
        phoneSoundReady -> WotageiAudioMode.PHONE
        trackEnabled && track != null -> WotageiAudioMode.TRACK
        micEnabled -> WotageiAudioMode.MIC
        else -> WotageiAudioMode.SILENT
    }

    companion object {
        private val LOG_TAG = WotageiController::class.simpleName!!

        // Long enough for the player to know its exact position
        private const val SYNC_WINDOW_MS = 3000L

        private val VideoRecordEvent.durationMs
            get() = recordingStats.recordedDurationNanos / 1_000_000
    }
}
