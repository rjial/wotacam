/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.repositories

import android.content.Context
import androidx.camera.video.Quality
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.github.rjial.wotacam.ext.preferenceFlow
import io.github.rjial.wotacam.models.CameraFacing
import io.github.rjial.wotacam.models.ColorCorrectionAberrationMode
import io.github.rjial.wotacam.models.DistortionCorrectionMode
import io.github.rjial.wotacam.models.EdgeMode
import io.github.rjial.wotacam.models.FlashMode
import io.github.rjial.wotacam.models.FrameRate
import io.github.rjial.wotacam.models.GestureAction
import io.github.rjial.wotacam.models.GridMode
import io.github.rjial.wotacam.models.HardwareKey
import io.github.rjial.wotacam.models.HotPixelMode
import io.github.rjial.wotacam.models.NoiseReductionMode
import io.github.rjial.wotacam.models.Preference
import io.github.rjial.wotacam.models.Preference.Companion.enumPreference
import io.github.rjial.wotacam.models.Preference.Companion.primitivePreference
import io.github.rjial.wotacam.models.ShadingMode
import io.github.rjial.wotacam.models.TimerMode
import io.github.rjial.wotacam.models.VideoDynamicRange
import io.github.rjial.wotacam.models.VideoMirrorMode
import io.github.rjial.wotacam.wotagei.WotageiIso
import io.github.rjial.wotacam.wotagei.WotageiPlayers
import io.github.rjial.wotacam.wotagei.WotageiShutterSpeed
import io.github.rjial.wotacam.wotagei.WotageiTool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.shareIn

/**
 * User preferences repository.
 */
class PreferencesRepository(
    context: Context,
    private val coroutineScope: CoroutineScope,
) {
    /**
     * [Preference] holder.
     */
    inner class PreferenceHolder<T>(
        private val preference: Preference<T>,
    ) : Flow<T> by preference.preferenceFlow() {
        /**
         * The value.
         */
        var value: T
            get() = preference.getValue(sharedPreferences)
            set(value) = sharedPreferences.edit {
                preference.setValue(this, value)
            }
    }

    private val sharedPreferences = PreferenceManager.getDefaultSharedPreferences(context)

    /**
     * The last [CameraFacing] used.
     */
    val lastCameraFacing = enumPreference(
        key = "last_camera_facing",
        defaultValue = CameraFacing.BACK,
        enumMapper = {
            when (it) {
                CameraFacing.UNKNOWN -> "unknown"
                CameraFacing.FRONT -> "front"
                CameraFacing.BACK -> "back"
                CameraFacing.EXTERNAL -> "external"
            }
        },
    ).asPreferenceHolder()

    /**
     * The last [GridMode] used.
     */
    val lastGridMode = enumPreference(
        key = "last_grid_mode",
        defaultValue = GridMode.OFF,
        enumMapper = {
            when (it) {
                GridMode.OFF -> "off"
                GridMode.ON_3 -> "on_3"
                GridMode.ON_4 -> "on_4"
                GridMode.ON_GOLDEN_RATIO -> "on_goldenratio"
                GridMode.ON_DIAGONAL -> "on_diagonal"
            }
        },
    ).asPreferenceHolder()

    /**
     * The last mic mode used.
     */
    val videoMicMode = primitivePreference(
        key = "last_mic_mode",
        defaultValue = true,
    ).asPreferenceHolder()

    /**
     * Desired [FlashMode] for videos.
     */
    val videoFlashMode = enumPreference(
        key = "video_flash_mode",
        defaultValue = FlashMode.OFF,
        enumMapper = {
            when (it) {
                FlashMode.OFF -> "off"
                FlashMode.TORCH -> "torch"
            }
        },
    ).asPreferenceHolder()

    /**
     * Desired [FrameRate] for videos.
     */
    val videoFrameRate = enumPreference(
        key = "video_framerate",
        defaultValue = null,
        enumMapper = { it: FrameRate? -> it?.value },
    ).asPreferenceHolder()

    /**
     * Desired [Quality] for videos.
     */
    val videoQuality = enumPreference<Quality, String>(
        key = "video_quality",
        defaultValue = Quality.FHD,
        enumToPreferenceValue = mapOf(
            Quality.SD to "sd",
            Quality.HD to "hd",
            Quality.FHD to "fhd",
            Quality.QHD to "qhd",
            Quality.UHD to "uhd",
        ),
    ).asPreferenceHolder()

    /**
     * Desired [TimerMode].
     */
    val timerMode = enumPreference(
        key = "timer_mode",
        defaultValue = TimerMode.OFF,
        enumMapper = { it.seconds },
    ).asPreferenceHolder()

    /**
     * Whether bright screen should be enabled.
     */
    val brightScreen = primitivePreference(
        key = "bright_screen",
        defaultValue = false,
    ).asPreferenceHolder()

    /**
     * Whether location should be saved.
     */
    val saveLocation = primitivePreference<Boolean?>(
        key = "save_location",
        defaultValue = null,
    ).asPreferenceHolder()

    /**
     * Whether shutter sound should be played.
     */
    val shutterSound = primitivePreference(
        key = "shutter_sound",
        defaultValue = true,
    ).asPreferenceHolder()

    /**
     * Whether leveler should be visible.
     */
    val leveler = primitivePreference(
        key = "leveler",
        defaultValue = false,
    ).asPreferenceHolder()

    /**
     * Whether video stabilization should be enabled.
     */
    val videoStabilization = primitivePreference(
        key = "video_stabilization",
        defaultValue = true,
    ).asPreferenceHolder()

    /**
     * Desired [EdgeMode].
     */
    val edgeMode = enumPreference(
        key = "edge_mode",
        defaultValue = null,
        enumMapper = { it: EdgeMode? ->
            when (it) {
                null -> "default"
                EdgeMode.OFF -> "off"
                EdgeMode.FAST -> "fast"
                EdgeMode.HIGH_QUALITY -> "high_quality"
                EdgeMode.ZERO_SHUTTER_LAG -> "zero_shutter_lag"
            }
        },
    ).asPreferenceHolder()

    /**
     * Desired [NoiseReductionMode].
     */
    val noiseReductionMode = enumPreference(
        key = "noise_reduction_mode",
        defaultValue = null,
        enumMapper = { it: NoiseReductionMode? ->
            when (it) {
                null -> "default"
                NoiseReductionMode.OFF -> "off"
                NoiseReductionMode.FAST -> "fast"
                NoiseReductionMode.HIGH_QUALITY -> "high_quality"
                NoiseReductionMode.MINIMAL -> "minimal"
                NoiseReductionMode.ZERO_SHUTTER_LAG -> "zero_shutter_lag"
            }
        },
    ).asPreferenceHolder()

    /**
     * Desired [ShadingMode].
     */
    val shadingMode = enumPreference(
        key = "shading_mode",
        defaultValue = null,
        enumMapper = { it: ShadingMode? ->
            when (it) {
                null -> "default"
                ShadingMode.OFF -> "off"
                ShadingMode.FAST -> "fast"
                ShadingMode.HIGH_QUALITY -> "high_quality"
            }
        },
    ).asPreferenceHolder()

    /**
     * Desired [ColorCorrectionAberrationMode].
     */
    val colorCorrectionAberrationMode = enumPreference(
        key = "color_correction_aberration_mode",
        defaultValue = null,
        enumMapper = { it: ColorCorrectionAberrationMode? ->
            when (it) {
                null -> "default"
                ColorCorrectionAberrationMode.OFF -> "off"
                ColorCorrectionAberrationMode.FAST -> "fast"
                ColorCorrectionAberrationMode.HIGH_QUALITY -> "high_quality"
            }
        },
    ).asPreferenceHolder()

    /**
     * Desired [DistortionCorrectionMode].
     */
    val distortionCorrectionMode = enumPreference(
        key = "distortion_correction_mode",
        defaultValue = null,
        enumMapper = { it: DistortionCorrectionMode? ->
            when (it) {
                null -> "default"
                DistortionCorrectionMode.OFF -> "off"
                DistortionCorrectionMode.FAST -> "fast"
                DistortionCorrectionMode.HIGH_QUALITY -> "high_quality"
            }
        },
    ).asPreferenceHolder()

    /**
     * Desired [HotPixelMode].
     */
    val hotPixelMode = enumPreference(
        key = "hot_pixel_mode",
        defaultValue = null,
        enumMapper = { it: HotPixelMode? ->
            when (it) {
                null -> "default"
                HotPixelMode.OFF -> "off"
                HotPixelMode.FAST -> "fast"
                HotPixelMode.HIGH_QUALITY -> "high_quality"
            }
        },
    ).asPreferenceHolder()

    /**
     * Desired [VideoDynamicRange] for videos.
     */
    val videoDynamicRange = enumPreference(
        key = "video_dynamic_range",
        defaultValue = VideoDynamicRange.SDR,
        enumMapper = {
            when (it) {
                VideoDynamicRange.SDR -> "sdr"
                VideoDynamicRange.HLG_10_BIT -> "hlg_10_bit"
                VideoDynamicRange.HDR10_10_BIT -> "hdr10_10_bit"
                VideoDynamicRange.HDR10_PLUS_10_BIT -> "hdr10_plus_10_bit"
                VideoDynamicRange.DOLBY_VISION_10_BIT -> "dolby_vision_10_bit"
                VideoDynamicRange.DOLBY_VISION_8_BIT -> "dolby_vision_8_bit"
            }
        },
    ).asPreferenceHolder()

    /**
     * Video mirror mode.
     */
    val videoMirrorMode = enumPreference(
        key = "video_mirror_mode",
        defaultValue = VideoMirrorMode.OFF,
        enumMapper = {
            when (it) {
                VideoMirrorMode.OFF -> "off"
                VideoMirrorMode.ON -> "on"
                VideoMirrorMode.ON_FFC_ONLY -> "on_ffc_only"
            }
        },
    ).asPreferenceHolder()

    /**
     * The hardware key action preferences for all [HardwareKey]s.
     */
    val hardwareKeyActionPreferences = HardwareKey.entries.associateWith { hardwareKey ->
        enumPreference(
            key = "${hardwareKey.sharedPreferencesKeyPrefix}_action",
            defaultValue = hardwareKey.defaultAction,
            enumMapper = { it.toPreferenceString() },
        ).asPreferenceHolder()
    }

    /**
     * The hardware key invert preferences for all [HardwareKey]s.
     */
    val hardwareKeyInvertPreferences = HardwareKey.entries.associateWith {
        primitivePreference(
            key = "${it.sharedPreferencesKeyPrefix}_invert",
            defaultValue = it.isTwoWayKey,
        ).asPreferenceHolder()
    }

    /**
     * The ISO used by the wotagei mode.
     */
    val wotageiIso = primitivePreference(
        key = "wotagei_iso",
        defaultValue = WotageiIso.DEFAULT,
    ).asPreferenceHolder()

    /**
     * The [WotageiShutterSpeed] used by the wotagei mode.
     */
    val wotageiShutterSpeed = enumPreference(
        key = "wotagei_shutter_speed",
        defaultValue = WotageiShutterSpeed.DEFAULT,
        enumMapper = { it.denominator.toString() },
    ).asPreferenceHolder()

    /**
     * The color temperature used by the wotagei mode, null for the default.
     */
    val wotageiWhiteBalance = primitivePreference<Int?>(
        key = "wotagei_white_balance",
        defaultValue = null,
    ).asPreferenceHolder()

    /**
     * Whether glowsticks keep their color instead of burning out.
     */
    val wotageiGlow = primitivePreference(
        key = "wotagei_glow",
        defaultValue = false,
    ).asPreferenceHolder()

    /**
     * Whether to use optical stabilization on cameras that have it.
     */
    val wotageiOpticalStabilization = primitivePreference(
        key = "wotagei_optical_stabilization",
        defaultValue = true,
    ).asPreferenceHolder()

    /**
     * The [WotageiTool] with its slider on the viewfinder, null if none.
     */
    val wotageiTool = enumPreference(
        key = "wotagei_tool",
        defaultValue = null,
        enumMapper = { it: WotageiTool? ->
            when (it) {
                null -> "none"
                WotageiTool.EXPOSURE -> "exposure"
                WotageiTool.COLOR -> "color"
                WotageiTool.FOCUS -> "focus"
                WotageiTool.PLAYERS -> "players"
            }
        },
    ).asPreferenceHolder()

    /**
     * Whether the grid is shown.
     */
    val wotageiGridVisible = primitivePreference(
        key = "wotagei_grid_visible",
        defaultValue = false,
    ).asPreferenceHolder()

    /**
     * The number of player lines.
     */
    val wotageiPlayerCount = primitivePreference(
        key = "wotagei_player_count",
        defaultValue = WotageiPlayers.DEFAULT_COUNT,
    ).asPreferenceHolder()

    /**
     * How much of the frame the players take up, from 0 to 1.
     */
    val wotageiPlayerSpacing = primitivePreference(
        key = "wotagei_player_spacing",
        defaultValue = 0.5f,
    ).asPreferenceHolder()

    /**
     * Whether videos get the backing track.
     */
    val wotageiTrackEnabled = primitivePreference(
        key = "wotagei_track_enabled",
        defaultValue = false,
    ).asPreferenceHolder()

    /**
     * The URI of the backing track.
     */
    val wotageiTrackUri = primitivePreference<String?>(
        key = "wotagei_track_uri",
        defaultValue = null,
    ).asPreferenceHolder()

    /**
     * The name of the backing track.
     */
    val wotageiTrackTitle = primitivePreference(
        key = "wotagei_track_title",
        defaultValue = "",
    ).asPreferenceHolder()

    /**
     * The duration of the backing track in milliseconds.
     */
    val wotageiTrackDuration = primitivePreference(
        key = "wotagei_track_duration",
        defaultValue = 0L,
    ).asPreferenceHolder()

    /**
     * Where the backing track starts in milliseconds.
     */
    val wotageiTrackOffset = primitivePreference(
        key = "wotagei_track_offset",
        defaultValue = 0L,
    ).asPreferenceHolder()

    /**
     * Where the backing track ends in milliseconds, 0 to play all of it.
     */
    val wotageiTrackEnd = primitivePreference(
        key = "wotagei_track_end",
        defaultValue = 0L,
    ).asPreferenceHolder()

    /**
     * Whether the microphone is mixed with the backing track.
     */
    val wotageiTrackMixWithMic = primitivePreference(
        key = "wotagei_track_mix_with_mic",
        defaultValue = false,
    ).asPreferenceHolder()

    private fun <T> Preference<T>.preferenceFlow() = sharedPreferences.preferenceFlow(
        key, getter = { getValue(sharedPreferences) }
    )
        .flowOn(Dispatchers.IO)
        .shareIn(
            scope = coroutineScope,
            started = SharingStarted.WhileSubscribed(),
            replay = 1,
        )

    private fun <T> Preference<T>.asPreferenceHolder() = PreferenceHolder(
        preference = this,
    )

    companion object {
        val HardwareKey.sharedPreferencesKeyPrefix: String
            get() = when (this) {
                HardwareKey.CAMERA -> "camera_button"
                HardwareKey.FOCUS -> "focus_button"
                HardwareKey.MUTE -> "mute_button"
                HardwareKey.VOLUME -> "volume_buttons"
                HardwareKey.ZOOM -> "zoom_buttons"
            }

        fun GestureAction.toPreferenceString() = when (this) {
            GestureAction.SHUTTER -> "shutter"
            GestureAction.FOCUS -> "focus"
            GestureAction.MIC_MUTE -> "mic_mute"
            GestureAction.ZOOM -> "zoom"
            GestureAction.DEFAULT -> "default"
            GestureAction.NOTHING -> "nothing"
        }

        fun preferenceStringToGestureAction(string: String?) = when (string) {
            "shutter" -> GestureAction.SHUTTER
            "focus" -> GestureAction.FOCUS
            "mic_mute" -> GestureAction.MIC_MUTE
            "zoom" -> GestureAction.ZOOM
            "volume", "default" -> GestureAction.DEFAULT // volume for compat
            "nothing" -> GestureAction.NOTHING
            else -> null
        }
    }
}
