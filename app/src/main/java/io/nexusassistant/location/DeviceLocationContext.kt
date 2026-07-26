/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import kotlin.math.round

enum class PositioningSignal {
    GNSS,
    WIFI,
    BLUETOOTH_BEACON,
    ANONYMOUS_BLUETOOTH_EVIDENCE,
    TRUSTED_BLUETOOTH_RELAY,
    CELL_TOWER,
    PASSIVE_SYSTEM,
    UNKNOWN,
}

/**
 * The operating system normally returns one fused coordinate rather than the
 * Wi-Fi access points or cell towers used to calculate it. Raw SSIDs, BSSIDs,
 * Bluetooth addresses and cell IDs must never leave the platform location
 * provider or be persisted by Nexus Assistant.
 */
data class HybridPositioningCapabilities(
    val acceptedSignals: Set<PositioningSignal> = setOf(
        PositioningSignal.GNSS,
        PositioningSignal.WIFI,
        PositioningSignal.BLUETOOTH_BEACON,
        PositioningSignal.ANONYMOUS_BLUETOOTH_EVIDENCE,
        PositioningSignal.TRUSTED_BLUETOOTH_RELAY,
        PositioningSignal.CELL_TOWER,
        PositioningSignal.PASSIVE_SYSTEM,
    ),
    val storesRawRadioIdentifiers: Boolean = false,
)

data class DeviceLocationSnapshot(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val observedAtMillis: Long,
    val provider: String,
    val possibleSignals: Set<PositioningSignal>,
) {
    /**
     * Weather rarely needs a house-level coordinate. A 0.1-degree grid is
     * roughly city/district scale and is the only form exposed to a future
     * network weather adapter.
     */
    fun coarseWeatherPoint(): CoarseWeatherPoint = CoarseWeatherPoint(
        latitude = round(latitude * 10.0) / 10.0,
        longitude = round(longitude * 10.0) / 10.0,
    )
}

data class CoarseWeatherPoint(
    val latitude: Double,
    val longitude: Double,
)

class AndroidDeviceLocationContext(private val context: Context) {
    fun snapshot(): DeviceLocationSnapshot? {
        if (
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val manager = context.getSystemService(LocationManager::class.java)
        val candidates = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
            LocationManager.GPS_PROVIDER,
        ).mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        val best = candidates.maxWithOrNull(
            compareBy<Location> { it.time }.thenBy { -it.accuracy },
        ) ?: return null
        return DeviceLocationSnapshot(
            latitude = best.latitude,
            longitude = best.longitude,
            accuracyMeters = best.accuracy,
            observedAtMillis = best.time,
            provider = best.provider.orEmpty(),
            possibleSignals = signalsFor(best.provider),
        )
    }

    private fun signalsFor(provider: String?): Set<PositioningSignal> = when (provider) {
        LocationManager.GPS_PROVIDER -> setOf(PositioningSignal.GNSS)
        LocationManager.NETWORK_PROVIDER -> setOf(
            PositioningSignal.WIFI,
            PositioningSignal.CELL_TOWER,
        )
        LocationManager.PASSIVE_PROVIDER -> setOf(PositioningSignal.PASSIVE_SYSTEM)
        else -> setOf(PositioningSignal.UNKNOWN)
    }

    /**
     * Used only by the future visible "walk discovery" mode. Weather and
     * ordinary context must continue using the coarse snapshot.
     */
    fun preciseSnapshotForDiscovery(): DeviceLocationSnapshot? {
        if (
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        return snapshot()
    }
}

data class LocalWeather(
    val temperatureCelsius: Float,
    val summary: String,
    val observedAtMillis: Long,
)

interface WeatherProvider {
    val isReady: Boolean
    suspend fun current(point: CoarseWeatherPoint): LocalWeather?
}

class NotInstalledWeatherProvider : WeatherProvider {
    override val isReady: Boolean = false
    override suspend fun current(point: CoarseWeatherPoint): LocalWeather? = null
}
