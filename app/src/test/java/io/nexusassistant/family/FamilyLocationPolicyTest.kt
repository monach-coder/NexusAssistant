/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.family

import io.nexusassistant.location.PositioningSignal
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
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

    @Test
    fun routePointIsEncryptedForOneGuardianAndCanBeOpenedWithTheirPrivateKey() {
        val keyPair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()
        val pairedGuardian = guardian.copy(
            encryptionPublicKey = keyPair.public.encoded,
            encryptionKeyId = "parent-key-1",
        )
        val sample = ChildLocationSample(
            latitude = 55.7558,
            longitude = 37.6173,
            accuracyMeters = 18.5f,
            capturedAtMillis = 12_345L,
            batteryPercent = 62,
            positioningSignals = setOf(
                PositioningSignal.GNSS,
                PositioningSignal.WIFI,
                PositioningSignal.CELL_TOWER,
            ),
        )

        val crypto = FamilyLocationPacketCrypto()
        val packet = crypto.encryptForGuardian(sample, pairedGuardian, sequence = 7L)
        val decrypted = crypto.decryptForGuardian(packet, keyPair.private)

        assertEquals(sample, decrypted)
        assertEquals("device-1", packet.guardianDeviceId)
        assertEquals(FamilyLocationCryptoSuite.SUITE, packet.encryptionSuite)
        assertTrue(packet.cipherText.isNotEmpty())
    }
}
