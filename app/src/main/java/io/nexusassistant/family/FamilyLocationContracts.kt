/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.family

data class TrustedGuardianDevice(
    val guardianId: String,
    val displayName: String,
    val deviceId: String,
    val encryptionPublicKey: ByteArray,
    val pairedAtMillis: Long,
    val revoked: Boolean,
)

data class ChildLocationSample(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val capturedAtMillis: Long,
    val batteryPercent: Int,
)

/**
 * Only this encrypted packet may leave the child device. The transport must
 * never receive ChildLocationSample or a conversation-memory key.
 */
data class EncryptedChildLocationPacket(
    val guardianDeviceId: String,
    val sequence: Long,
    val capturedAtMillis: Long,
    val ephemeralPublicKey: ByteArray,
    val nonce: ByteArray,
    val cipherText: ByteArray,
)

data class GuardianPairingRequest(
    val oneTimeCode: String,
    val guardianDeviceId: String,
    val guardianDisplayName: String,
    val encryptionPublicKey: ByteArray,
    val expiresAtMillis: Long,
)

interface FamilyLocationTransport {
    val isConfigured: Boolean
    suspend fun upload(packet: EncryptedChildLocationPacket): Boolean
}

class DisabledFamilyLocationTransport : FamilyLocationTransport {
    override val isConfigured: Boolean = false
    override suspend fun upload(packet: EncryptedChildLocationPacket): Boolean = false
}
