/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.location

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AnonymousBluetoothEvidenceWindowTest {
    @Test
    fun severalStableAnonymousSignalsCanConfirmStationaryContext() {
        val window = AnonymousBluetoothEvidenceWindow()
        listOf("radio-a", "radio-b", "radio-c").forEach { radio ->
            window.observe(radio, rssiDbm = -62, observedAtMillis = 1_000L)
            window.observe(radio, rssiDbm = -64, observedAtMillis = 2_000L)
        }

        val evidence = window.evidence(nowMillis = 2_100L)

        assertEquals(3, evidence.stableSignalCount)
        assertTrue(evidence.likelyStationary)
    }

    @Test
    fun evidenceExpiresWithoutBuildingContactHistory() {
        val window = AnonymousBluetoothEvidenceWindow()
        listOf("radio-a", "radio-b", "radio-c").forEach { radio ->
            window.observe(radio, rssiDbm = -60, observedAtMillis = 1_000L)
            window.observe(radio, rssiDbm = -61, observedAtMillis = 2_000L)
        }

        val expired = window.evidence(
            nowMillis = 2_000L + AnonymousBluetoothEvidenceWindow.SAMPLE_TTL_MILLIS + 1L,
        )

        assertEquals(0, expired.stableSignalCount)
        assertFalse(expired.likelyStationary)
    }
}
