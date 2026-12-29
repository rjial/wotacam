/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam

import android.annotation.SuppressLint
import android.app.Application
import androidx.camera.camera2.internal.CameraCompatibilityFilter
import com.google.android.material.color.DynamicColors
import io.github.rjial.wotacam.repositories.CameraRepository
import io.github.rjial.wotacam.repositories.MediaRepository
import io.github.rjial.wotacam.repositories.OverlaysRepository
import io.github.rjial.wotacam.repositories.PreferencesRepository
import io.github.rjial.wotacam.wotagei.WotageiAudioMuxer
import io.github.rjial.wotacam.wotagei.WotageiPhoneSound
import kotlinx.coroutines.MainScope

class ApertureApplication : Application() {
    val coroutineScope = MainScope()

    val cameraRepository by lazy { CameraRepository(this, coroutineScope, overlaysRepository) }
    val mediaRepository by lazy { MediaRepository(this) }
    val overlaysRepository by lazy { OverlaysRepository(this) }
    val preferencesRepository by lazy { PreferencesRepository(this, coroutineScope) }
    val wotageiAudioMuxer by lazy { WotageiAudioMuxer(this, coroutineScope) }
    val wotageiPhoneSound by lazy { WotageiPhoneSound(this) }

    @SuppressLint("RestrictedApi")
    override fun onCreate() {
        super.onCreate()

        // Observe dynamic colors changes
        DynamicColors.applyToActivitiesIfAvailable(this)

        // Set backward compatible camera ids
        CameraCompatibilityFilter.setBackwardCompatibleCameraIds(
            overlaysRepository.backwardCompatibleCameraIds.asList()
        )
    }
}
