/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.models

/**
 * [Camera] type.
 */
enum class CameraType {
    /**
     * Camera bundled with the device.
     */
    INTERNAL,

    /**
     * Camera connected to the device with hot-swap support.
     */
    EXTERNAL,
}
