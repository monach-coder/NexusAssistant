/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.location

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class TrustedBluetoothPositioningPolicyTest {
    private val policy = TrustedBluetoothPositioningPolicy()
    private val trustedAnchor = TrustedBluetoothAnchor(
        rotatingSessionId = "rotating-session-0001",
        anchorDeviceId = "parent-device",
        latitude = 55.7558,
        longitude = 37.6173,
        anchorAccuracyMeters = 12f,
        estimatedDistanceMeters = 8f,
        observedAtMillis = 9_950L,
        signatureVerified = true,
        consentTokenValid = true,
    )

    @Test
    fun trustedFreshPhoneCanBeUsedAsConservativeFallback() {
        val decision = assertIs<CooperativePositioningDecision.UseAsFallback>(
            policy.evaluate(trustedAnchor, nowMillis = 10_000L),
        )
        assertEquals(20f, decision.snapshot.accuracyMeters)
        assertEquals(
            setOf(PositioningSignal.TRUSTED_BLUETOOTH_RELAY),
            decision.snapshot.possibleSignals,
        )
    }

    @Test
    fun unknownPhoneIsIgnored() {
        assertIs<CooperativePositioningDecision.Ignore>(
            policy.evaluate(
                trustedAnchor.copy(signatureVerified = false),
                nowMillis = 10_000L,
            ),
        )
    }

    @Test
    fun stalePhoneCoordinateIsIgnored() {
        assertIs<CooperativePositioningDecision.Ignore>(
            policy.evaluate(trustedAnchor, nowMillis = 80_000L),
        )
    }
}
