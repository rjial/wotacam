/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.ui.views

import android.content.Context
import android.net.Uri
import android.util.AttributeSet
import android.widget.ImageButton
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import io.github.rjial.wotacam.R
import io.github.rjial.wotacam.ext.smoothRotate
import io.github.rjial.wotacam.models.Rotation

/**
 * Video preview fragment
 */
class CapturePreviewLayout(context: Context, attrs: AttributeSet?) : ConstraintLayout(
    context, attrs
) {
    private var uri: Uri? = null

    private var exoPlayer: ExoPlayer? = null

    private val cancelButton by lazy { findViewById<ImageButton>(R.id.cancelButton) }
    private val confirmButton by lazy { findViewById<ImageButton>(R.id.confirmButton) }
    private val videoView by lazy { findViewById<PlayerView>(R.id.videoView) }

    /**
     * uri is null == canceled
     * uri is not null == confirmed
     */
    internal var onChoiceCallback: (uri: Uri?) -> Unit = {}

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)

        setOnClickListener {
            // Prevent clicks behind the view
        }

        cancelButton.setOnClickListener {
            stopPreview()
            onChoiceCallback(null)
        }
        confirmButton.setOnClickListener {
            stopPreview()
            onChoiceCallback(uri)
        }
    }

    internal fun updateSource(uri: Uri) {
        this.uri = uri

        startPreview()
    }

    fun setScreenRotation(screenRotation: Rotation) {
        val compensationValue = screenRotation.compensationValue.toFloat()

        cancelButton.smoothRotate(compensationValue)
        confirmButton.smoothRotate(compensationValue)
    }

    private fun startPreview() {
        exoPlayer = ExoPlayer.Builder(context)
            .build()
            .also {
                videoView.player = it

                it.setMediaItem(MediaItem.fromUri(uri!!))

                it.playWhenReady = true
                it.seekTo(0)
                it.prepare()
            }
    }

    private fun stopPreview() {
        exoPlayer?.release()
        exoPlayer = null
    }
}
