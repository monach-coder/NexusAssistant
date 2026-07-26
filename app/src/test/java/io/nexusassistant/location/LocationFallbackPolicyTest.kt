/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.location

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LocationFallbackPolicyTest {
    private val policy = LocationFallbackPolicy()

    @Test
    fun wifiAndCellProvideCurrentLocationWithoutGnss() {
        val result = assertIs<FamilyLocationEstimate.Current>(
            policy.estimate(
                candidates = listOf(
                    snapshot(
                        accuracy = 70f,
                        observedAt = 9_900L,
                        signals = setOf(
                            PositioningSignal.WIFI,
                            PositioningSignal.CELL_TOWER,
                        ),
                    ),
                ),
                lastConfirmed = null,
                anonymousBluetooth = null,
                nowMillis = 10_000L,
            ),
        )

        assertFalse(result.gnssAvailable)
    }

    @Test
    fun anonymousBluetoothOnlyAnnotatesLastConfirmedArea() {
        val evidence = AnonymousBluetoothMotionEvidence(
            stableSignalCount = 4,
            likelyStationary = true,
            validUntilMillis = 11_000L,
        )
        val result = assertIs<FamilyLocationEstimate.LastConfirmedArea>(
            policy.estimate(
                candidates = emptyList(),
                lastConfirmed = snapshot(
                    accuracy = 20f,
                    observedAt = 8_000L,
                    signals = setOf(PositioningSignal.GNSS),
                ),
                anonymousBluetooth = evidence,
                nowMillis = 10_000L,
            ),
        )

        assertTrue(result.anonymousRadioEnvironmentAppearsStable)
    }

    private fun snapshot(
        accuracy: Float,
        observedAt: Long,
        signals: Set<PositioningSignal>,
    ) = DeviceLocationSnapshot(
        latitude = 55.7558,
        longitude = 37.6173,
        accuracyMeters = accuracy,
        observedAtMillis = observedAt,
        provider = "test",
        possibleSignals = signals,
    )
}
