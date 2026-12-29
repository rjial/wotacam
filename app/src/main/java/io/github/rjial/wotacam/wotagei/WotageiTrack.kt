/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * An imported backing track.
 *
 * @param uri The document [Uri]
 * @param title The name to show to the user
 * @param durationMs The duration of the whole track
 * @param offsetMs Where playback starts
 * @param endMs Where playback ends, [durationMs] to play until the end of the track
 * @param mixWithMic Whether the microphone is kept underneath the music
 */
data class WotageiTrack(
    val uri: Uri,
    val title: String,
    val durationMs: Long,
    val offsetMs: Long,
    val endMs: Long,
    val mixWithMic: Boolean,
) {
    /**
     * Where to cut the music, null to play until the end of the track. The duration comes from the
     * file's metadata and may be slightly off, so it's not a reliable place to cut at.
     */
    val cutMs
        get() = endMs.takeIf { it < durationMs }

    companion object {
        private val LOG_TAG = WotageiTrack::class.simpleName!!

        /**
         * The MIME types offered when importing a track.
         */
        val MIME_TYPES = arrayOf(
            "audio/mpeg",
            "audio/mp4",
            "audio/aac",
            "audio/aac-adts",
            "audio/x-m4a",
            "audio/wav",
            "audio/x-wav",
            "audio/flac",
            "audio/x-flac",
            "audio/ogg",
            "audio/opus",
            "application/ogg",
        )

        /**
         * Read a document's details.
         *
         * @return The track or null if the document has no readable audio
         */
        suspend fun read(context: Context, uri: Uri) = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()

            runCatching {
                retriever.setDataSource(context, uri)

                val hasAudio = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO
                ) != null
                val durationMs = retriever.extractMetadata(
                    MediaMetadataRetriever.METADATA_KEY_DURATION
                )?.toLongOrNull() ?: 0L

                if (!hasAudio || durationMs <= 0L) {
                    return@runCatching null
                }

                WotageiTrack(
                    uri = uri,
                    title = displayName(context, uri) ?: uri.lastPathSegment.orEmpty(),
                    durationMs = durationMs,
                    offsetMs = 0L,
                    endMs = durationMs,
                    mixWithMic = false,
                )
            }.onFailure {
                Log.e(LOG_TAG, "Can't read backing track", it)
            }.getOrNull().also {
                retriever.release()
            }
        }

        private fun displayName(context: Context, uri: Uri) = context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null,
        )?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }
}

/**
 * What the recorded video will sound like.
 *
 * @param hasMusic Whether music plays while recording, and gets added to the video afterwards
 */
enum class WotageiAudioMode(val hasMusic: Boolean) {
    MIC(false),
    SILENT(false),

    /**
     * The backing track.
     */
    TRACK(true),

    /**
     * What other apps play.
     */
    PHONE(true),
}
