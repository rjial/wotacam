/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 *
 * Modified for Wotagei Camera, a fork of LineageOS Aperture. See README.md for the list of changes.
 */

package io.github.rjial.wotacam.models

/**
 * Island item.
 */
sealed interface IslandItem : UniqueItem<IslandItem> {
    /**
     * The device is in thermal throttling.
     *
     * @param isCritical Whether the device is in critical thermal throttling
     */
    data class ThermalThrottling(
        val isCritical: Boolean,
    ) : IslandItem

    /**
     * The device is low on battery.
     *
     * @param isCharging Whether the device is currently charging
     */
    data class LowBattery(
        val isCharging: Boolean,
    ) : IslandItem

    /**
     * The video mic is muted.
     */
    data object VideoMicMuted : IslandItem

    override fun areItemsTheSame(other: IslandItem) = this::class.isInstance(other)
    override fun areContentsTheSame(other: IslandItem) = this == other
}
