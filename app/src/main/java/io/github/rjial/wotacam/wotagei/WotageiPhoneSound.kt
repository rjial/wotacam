/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.KeyEvent
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException

/**
 * Records what other apps play. Android treats that like recording the screen: the user has to
 * allow it every time, and it needs a foreground service for as long as it's allowed.
 *
 * Must only be used from the main thread.
 */
class WotageiPhoneSound(private val context: Context) {
    private val directory = File(context.cacheDir, "wotagei-sound")

    private val audioManager = context.getSystemService(AudioManager::class.java)

    private var projection: MediaProjection? = null

    private val _isReady = MutableStateFlow(false)

    /**
     * Whether the user allowed it and hasn't turned it off since.
     */
    val isReady = _isReady.asStateFlow()

    /**
     * Get the intent that asks the user.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun createRequestIntent(): Intent = context.getSystemService(
        MediaProjectionManager::class.java
    ).run {
        when {
            // Choosing a single app would launch it, and only record that one
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())

            else -> createScreenCaptureIntent()
        }
    }

    /**
     * The user allowed it, [isReady] changes once everything is set up.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun onAllowed(resultCode: Int, data: Intent) = ContextCompat.startForegroundService(
        context, WotageiPhoneSoundService.createIntent(context, resultCode, data)
    )

    /**
     * Called by the service.
     */
    fun onProjectionReady(projection: MediaProjection) {
        this.projection?.stop()
        this.projection = projection

        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                // It may have been replaced already
                if (this@WotageiPhoneSound.projection === projection) {
                    release()
                }
            }
        }, Handler(Looper.getMainLooper()))

        _isReady.value = true
    }

    fun release() {
        _isReady.value = false

        val projection = projection ?: return
        this.projection = null
        projection.stop()
        context.stopService(Intent(context, WotageiPhoneSoundService::class.java))
    }

    /**
     * Start recording.
     *
     * @return The recorder, null if that's not possible right now
     */
    @SuppressLint("MissingPermission")
    fun startRecorder(): WotageiPhoneSoundRecorder? {
        val projection = projection ?: return null
        if (!isSupported) {
            return null
        }

        return runCatching {
            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
                .build()

            val audioRecord = AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                // A second, to not lose anything when the phone is busy
                .setBufferSizeInBytes(SAMPLE_RATE * 4)
                .setAudioPlaybackCaptureConfig(
                    AudioPlaybackCaptureConfiguration.Builder(projection)
                        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                        .addMatchingUsage(AudioAttributes.USAGE_GAME)
                        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                        .excludeUid(Process.myUid())
                        .build()
                )
                .build()

            WotageiPhoneSoundRecorder(audioRecord, createFile("pcm"))
        }.onFailure {
            Log.e(LOG_TAG, "Can't record the phone's sound", it)
        }.getOrNull()
    }

    /**
     * Pause the other app until the recording starts. Does nothing if it isn't playing.
     */
    fun pauseOtherApp() = pressMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)

    /**
     * Let the other app play. Does nothing if it already is. Whether there's sound right now can't
     * tell, some apps keep their audio output open for a while after pausing.
     */
    fun playOtherApp() = pressMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)

    /**
     * The system sends it to the app that played last, like the button of a headset.
     */
    private fun pressMediaKey(keyCode: Int) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    /**
     * Create a file for a take. The caller deletes it, what's left from the app being killed gets
     * deleted here.
     */
    fun createFile(extension: String): File {
        if (!directory.isDirectory && !directory.mkdirs()) {
            throw IOException("Can't create $directory")
        }

        val now = System.currentTimeMillis()
        directory.listFiles()?.filter { now - it.lastModified() > MAX_FILE_AGE_MS }?.forEach {
            it.delete()
        }

        return File.createTempFile("take", ".$extension", directory)
    }

    companion object {
        private val LOG_TAG = WotageiPhoneSound::class.simpleName!!

        private const val SAMPLE_RATE = 48_000
        private const val MAX_FILE_AGE_MS = 24 * 60 * 60 * 1000L

        @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
        val isSupported
            get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    }
}
