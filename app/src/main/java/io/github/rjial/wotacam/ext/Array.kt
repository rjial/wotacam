/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.ext

/**
 * Get the next element in the array relative to the [current] element.
 *
 * If the element is the last in the array or it's not present in the array
 * it will return the first element.
 * If the array is empty, null will be returned.
 *
 * @param current The element to use as cursor
 *
 * @return [T] Either the next element, the first element or null
 */
fun <T> Array<T>.next(current: T) = getOrElse(indexOf(current) + 1) { firstOrNull() }
