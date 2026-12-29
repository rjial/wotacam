/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.flow

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.os.bundleOf
import io.github.rjial.wotacam.ext.mapEachRow
import io.github.rjial.wotacam.ext.queryFlow
import io.github.rjial.wotacam.query.Query
import io.github.rjial.wotacam.query.and
import io.github.rjial.wotacam.query.eq
import io.github.rjial.wotacam.query.`in`
import io.github.rjial.wotacam.query.join

class CapturedMediaFlow(private val context: Context) : QueryFlow<Uri> {
    override fun flowCursor() = context.contentResolver.queryFlow(
        MediaStore.Files.getContentUri(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.VOLUME_EXTERNAL
            } else {
                // ¯\_(ツ)_/¯
                "external"
            }
        ),
        arrayOf(
            MediaStore.Files.FileColumns._ID,
        ),
        bundleOf(
            ContentResolver.QUERY_ARG_SQL_SELECTION to listOfNotNull(
                MediaStore.Files.FileColumns.MEDIA_TYPE `in` listOf(
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO,
                ),
                MediaStore.Files.FileColumns.OWNER_PACKAGE_NAME eq Query.ARG,
            ).join(Query::and)?.build(),
            ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS to arrayOf(
                context.packageName,
            ),
            ContentResolver.QUERY_ARG_SQL_SORT_ORDER to
                    "${MediaStore.Files.FileColumns.DATE_ADDED} DESC",
        )
    )

    override fun flowData() = flowCursor().mapEachRow(
        arrayOf(
            MediaStore.Files.FileColumns._ID,
        )
    ) { it, indexCache ->
        ContentUris.withAppendedId(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, it.getLong(indexCache[0])
        )
    }
}
