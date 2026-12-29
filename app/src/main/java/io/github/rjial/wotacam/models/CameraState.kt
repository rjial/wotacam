/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.models

enum class CameraState(
    val isRecordingVideo: Boolean = false,
) {
    IDLE,
    COUNTDOWN,
    PRE_RECORDING_VIDEO,
    RECORDING_VIDEO(true),
    RECORDING_VIDEO_PAUSED(true),
}
