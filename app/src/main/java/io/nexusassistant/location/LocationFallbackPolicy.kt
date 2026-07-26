/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.location

sealed interface FamilyLocationEstimate {
    data class Current(
        val snapshot: DeviceLocationSnapshot,
        val gnssAvailable: Boolean,
    ) : FamilyLocationEstimate

    data class LastConfirmedArea(
        val snapshot: DeviceLocationSnapshot,
        val ageMillis: Long,
        val anonymousRadioEnvironmentAppearsStable: Boolean,
    ) : FamilyLocationEstimate

    data object Unavailable : FamilyLocationEstimate
}

/**
 * Selects an honest family-location result when GNSS is absent. Wi-Fi/cell,
 * known beacons and trusted relays can provide a coordinate. Anonymous
 * Bluetooth evidence can only annotate the last confirmed area.
 */
class LocationFallbackPolicy {
    fun estimate(
        candidates: List<DeviceLocationSnapshot>,
        lastConfirmed: DeviceLocationSnapshot?,
        anonymousBluetooth: AnonymousBluetoothMotionEvidence?,
        nowMillis: Long,
    ): FamilyLocationEstimate {
        val best = candidates
            .filter { candidate ->
                nowMillis - candidate.observedAtMillis in 0L..FRESH_COORDINATE_MILLIS &&
                    candidate.possibleSignals.any { it in COORDINATE_SIGNALS }
            }
            .minWithOrNull(
                compareBy<DeviceLocationSnapshot> { it.accuracyMeters }
                    .thenByDescending { it.observedAtMillis },
            )
        if (best != null) {
            return FamilyLocationEstimate.Current(
                snapshot = best,
                gnssAvailable = PositioningSignal.GNSS in best.possibleSignals,
            )
        }

        val previous = lastConfirmed ?: return FamilyLocationEstimate.Unavailable
        val ageMillis = nowMillis - previous.observedAtMillis
        if (ageMillis !in 0L..MAX_LAST_CONFIRMED_AGE_MILLIS) {
            return FamilyLocationEstimate.Unavailable
        }
        return FamilyLocationEstimate.LastConfirmedArea(
            snapshot = previous,
            ageMillis = ageMillis,
            anonymousRadioEnvironmentAppearsStable =
                anonymousBluetooth?.likelyStationary == true &&
                    anonymousBluetooth.validUntilMillis >= nowMillis,
        )
    }

    companion object {
        const val FRESH_COORDINATE_MILLIS = 5L * 60L * 1_000L
        const val MAX_LAST_CONFIRMED_AGE_MILLIS = 24L * 60L * 60L * 1_000L
        private val COORDINATE_SIGNALS = setOf(
            PositioningSignal.GNSS,
            PositioningSignal.WIFI,
            PositioningSignal.CELL_TOWER,
            PositioningSignal.BLUETOOTH_BEACON,
            PositioningSignal.TRUSTED_BLUETOOTH_RELAY,
            PositioningSignal.PASSIVE_SYSTEM,
        )
    }
}
