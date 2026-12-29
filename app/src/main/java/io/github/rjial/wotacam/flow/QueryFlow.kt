/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.flow

import android.database.Cursor
import kotlinx.coroutines.flow.Flow

interface QueryFlow<T> {
    /**
     * A flow of the data specified by the query
     */
    fun flowData(): Flow<List<T>>

    /**
     * A flow of the cursor specified by the query
     */
    fun flowCursor(): Flow<Cursor?>
}
