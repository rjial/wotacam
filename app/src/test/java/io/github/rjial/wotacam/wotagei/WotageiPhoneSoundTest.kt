/*
 * SPDX-FileCopyrightText: The Wotagei Camera contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.github.rjial.wotacam.wotagei

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

class WotageiPhoneSoundTest {
    @Test
    fun pausesAreLeftOut() {
        val takeParts = WotageiTakeParts(1000).apply {
            // The first frame is at 1200, the status events are late
            onVideoDuration(2250, 1000)
            onVideoDuration(3210, 2000)
            onVideoDuration(4200, 3000)
            onPartEnded(3000)
            onResumed(9000)
            // The first frame after the pause is at 9100
            onVideoDuration(10150, 4000)
            onVideoDuration(11100, 5000)
            onPartEnded(5000)
        }

        assertEquals(
            listOf(WotageiTakeParts.Part(1200, 3000), WotageiTakeParts.Part(9100, 2000)),
            takeParts.parts,
        )
    }

    @Test
    fun stoppingWhilePausedAddsNothing() {
        val takeParts = WotageiTakeParts(1000).apply {
            onVideoDuration(2000, 900)
            onPartEnded(900)
            onPartEnded(900)
        }

        assertEquals(listOf(WotageiTakeParts.Part(1100, 900)), takeParts.parts)
    }

    @Test
    fun withoutVideoDurationsTheStartEventCounts() {
        val takeParts = WotageiTakeParts(1000).apply { onPartEnded(500) }

        assertEquals(listOf(WotageiTakeParts.Part(1000, 500)), takeParts.parts)
    }

    @Test
    fun missingSoundIsSilent() {
        val file = File.createTempFile("sound", null).apply {
            deleteOnExit()
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }

        fun copy(start: Long, size: Long) = ByteArrayOutputStream().also { output ->
            RandomAccessFile(file, "r").use {
                WotageiPhoneSoundRecorder.copy(it, start, size, output)
            }
        }.toByteArray()

        assertArrayEquals(byteArrayOf(2, 3), copy(1, 2))
        assertArrayEquals(byteArrayOf(0, 0, 1, 2, 3, 4, 0), copy(-2, 7))
        assertArrayEquals(byteArrayOf(0, 0), copy(9, 2))
    }
}
