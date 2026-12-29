/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.ui.dialogs

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Window
import android.widget.Button
import io.github.rjial.wotacam.R

class LocationPermissionsDialog(activity: Activity) : Dialog(activity) {
    private val turnOnButton by lazy {
        findViewById<Button>(R.id.locationPermissionsDialogTurnOnButton)
    }
    private val laterButton by lazy {
        findViewById<Button>(R.id.locationPermissionsDialogLaterButton)
    }

    var onResultCallback: (Boolean) -> Unit = {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(R.layout.location_permissions_dialog)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        setOnCancelListener {
            onResultCallback(false)
        }

        turnOnButton.setOnClickListener {
            dismiss()
            onResultCallback(true)
        }
        laterButton.setOnClickListener {
            dismiss()
            onResultCallback(false)
        }
    }
}
