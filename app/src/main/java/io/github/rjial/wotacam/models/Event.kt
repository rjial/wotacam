/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.models

/**
 * A generic event, emitted by the VM, handled by the activity.
 * Consider those as one-shot events, so they shouldn't be handled more than once per emission.
 */
sealed interface Event {
    /**
     * No camera is available on the device, the app should close.
     */
    data object NoCamera : Event

    /**
     * Start the flip camera button animation.
     */
    data object FlipCameraAnimation : Event

    /**
     * The backing track can't be played, the recording didn't start.
     */
    data object WotageiTrackPlaybackFailed : Event

    /**
     * The phone's sound can't be recorded, the recording didn't start.
     */
    data object WotageiPhoneSoundFailed : Event
}
