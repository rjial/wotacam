/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.IntentCompat
import io.github.rjial.wotacam.ApertureApplication
import io.github.rjial.wotacam.CameraActivity
import io.github.rjial.wotacam.R

/**
 * Android only lets apps record the sound of other apps while a service like this one is running.
 * [WotageiPhoneSound] does the actual work.
 */
@RequiresApi(Build.VERSION_CODES.Q)
class WotageiPhoneSoundService : Service() {
    private val phoneSound by lazy { (application as ApertureApplication).wotageiPhoneSound }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        startForeground(
            NOTIFICATION_ID,
            createNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
        )

        val projection = runCatching {
            getSystemService(MediaProjectionManager::class.java).getMediaProjection(
                intent.getIntExtra(EXTRA_RESULT_CODE, 0),
                IntentCompat.getParcelableExtra(intent, EXTRA_DATA, Intent::class.java)!!,
            )
        }.onFailure {
            Log.e(LOG_TAG, "Can't get access to the phone's sound", it)
        }.getOrNull()

        when (projection) {
            null -> stopSelf()
            else -> phoneSound.onProjectionReady(projection)
        }

        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) = phoneSound.release()

    override fun onDestroy() {
        phoneSound.release()

        super.onDestroy()
    }

    private fun createNotification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.wotagei_audio_menu_phone),
                NotificationManager.IMPORTANCE_LOW,
            )
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_wotagei_phone_sound)
            .setContentTitle(getString(R.string.wotagei_phone_sound_notification))
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, CameraActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .setOngoing(true)
            .build()
    }

    companion object {
        private val LOG_TAG = WotageiPhoneSoundService::class.simpleName!!

        private const val CHANNEL_ID = "wotagei_phone_sound"
        private const val NOTIFICATION_ID = 1

        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_DATA = "data"

        fun createIntent(context: Context, resultCode: Int, data: Intent) =
            Intent(context, WotageiPhoneSoundService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
    }
}
