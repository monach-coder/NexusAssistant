/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.family

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FamilyLocationPolicyTest {
    private val policy = FamilyLocationPolicy()
    private val guardian = TrustedGuardianDevice(
        guardianId = "guardian-1",
        displayName = "Мама",
        deviceId = "device-1",
        encryptionPublicKey = ByteArray(32) { 1 },
        pairedAtMillis = 1L,
        revoked = false,
    )

    @Test
    fun sharingIsOffWithoutVisibleDisclosure() {
        assertNull(
            policy.schedule(
                FamilyLocationSettings(
                    mode = SharingMode.SAFETY_TRACKING,
                    visibleDisclosureAccepted = false,
                    trustedGuardians = listOf(guardian),
                ),
            ),
        )
    }

    @Test
    fun safetyTrackingKeepsRouteForExactlyOneDay() {
        val schedule = policy.schedule(
            FamilyLocationSettings(
                mode = SharingMode.SAFETY_TRACKING,
                visibleDisclosureAccepted = true,
                trustedGuardians = listOf(guardian),
            ),
        )
        assertEquals(FamilyLocationPolicy.ROUTE_RETENTION_MILLIS, schedule?.retainOnServerMillis)
        assertTrue(schedule?.requiresVisibleNotification == true)
    }

    @Test
    fun pairingRequiresNonExpiredPhysicalCode() {
        assertTrue(
            policy.canPair(
                GuardianPairingRequest(
                    oneTimeCode = "12345678",
                    guardianDeviceId = "device-1",
                    guardianDisplayName = "Мама",
                    encryptionPublicKey = ByteArray(32) { 1 },
                    expiresAtMillis = 2_000L,
                ),
                nowMillis = 1_000L,
            ),
        )
    }
}
