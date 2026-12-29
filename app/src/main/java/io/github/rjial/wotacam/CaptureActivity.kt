/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam

// Use a different activity for capture intents, so it can have a different
// task affinity from others. This makes sure the regular camera activity is not
// reused for VIDEO_CAPTURE intents from other activities.
class CaptureActivity : CameraActivity()
