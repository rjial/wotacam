/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam

// Use a different activity for secure camera only. So it can have a different
// task affinity from others. This makes sure non-secure camera activity is not
// started in secure lock screen.
class SecureCameraActivity : CameraActivity()
