/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.ext

import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow

@RequiresApi(Build.VERSION_CODES.Q)
fun PowerManager.thermalStatusFlow() = callbackFlow {
    val listener = PowerManager.OnThermalStatusChangedListener {
        trySend(it)
    }

    addThermalStatusListener(listener)

    awaitClose {
        removeThermalStatusListener(listener)
    }
}
