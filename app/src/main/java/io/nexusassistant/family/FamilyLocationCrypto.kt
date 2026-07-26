/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.family

import io.nexusassistant.location.PositioningSignal
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object FamilyLocationCryptoSuite {
    const val KEY_AGREEMENT = "EC-P256"
    const val SUITE = "ECDH-P256/HKDF-SHA256/AES-256-GCM"
    const val PACKET_VERSION: Byte = 1
    const val NONCE_BYTES = 12
    const val KEY_BYTES = 32
}

/**
 * Encrypts a location separately for one physically paired guardian device.
 * The server receives only the resulting packet and cannot derive the key.
 */
class FamilyLocationPacketCrypto(
    private val secureRandom: SecureRandom = SecureRandom(),
) {
    fun encryptForGuardian(
        sample: ChildLocationSample,
        guardian: TrustedGuardianDevice,
        sequence: Long,
    ): EncryptedChildLocationPacket {
        require(!guardian.revoked) { "Cannot encrypt for a revoked guardian" }
        require(guardian.encryptionAlgorithm == FamilyLocationCryptoSuite.KEY_AGREEMENT) {
            "Unsupported guardian key algorithm"
        }
        require(sequence >= 0L) { "Sequence must be non-negative" }

        val guardianPublicKey = KeyFactory.getInstance("EC").generatePublic(
            X509EncodedKeySpec(guardian.encryptionPublicKey),
        )
        val ephemeralGenerator = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        }
        val ephemeralPair = ephemeralGenerator.generateKeyPair()
        val sharedSecret = KeyAgreement.getInstance("ECDH").run {
            init(ephemeralPair.private)
            doPhase(guardianPublicKey, true)
            generateSecret()
        }
        val aad = packetAad(
            guardianDeviceId = guardian.deviceId,
            sequence = sequence,
            capturedAtMillis = sample.capturedAtMillis,
            keyId = guardian.encryptionKeyId,
        )
        val keyBytes = hkdfSha256(
            inputKeyMaterial = sharedSecret,
            salt = aad,
            info = "NexusAssistant family location v1".toByteArray(StandardCharsets.UTF_8),
            outputLength = FamilyLocationCryptoSuite.KEY_BYTES,
        )
        val nonce = ByteArray(FamilyLocationCryptoSuite.NONCE_BYTES).also(secureRandom::nextBytes)
        val cipherText = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(128, nonce),
            )
            updateAAD(aad)
            doFinal(serialize(sample))
        }
        sharedSecret.fill(0)
        keyBytes.fill(0)

        return EncryptedChildLocationPacket(
            guardianDeviceId = guardian.deviceId,
            sequence = sequence,
            capturedAtMillis = sample.capturedAtMillis,
            ephemeralPublicKey = ephemeralPair.public.encoded,
            nonce = nonce,
            cipherText = cipherText,
            keyId = guardian.encryptionKeyId,
        )
    }

    /**
     * Intended for the separate guardian application. Decryption succeeds only
     * with the private key matching the physically paired public key.
     */
    fun decryptForGuardian(
        packet: EncryptedChildLocationPacket,
        guardianPrivateKey: PrivateKey,
    ): ChildLocationSample {
        require(packet.encryptionSuite == FamilyLocationCryptoSuite.SUITE) {
            "Unsupported location packet suite"
        }
        val ephemeralPublicKey = KeyFactory.getInstance("EC").generatePublic(
            X509EncodedKeySpec(packet.ephemeralPublicKey),
        )
        val sharedSecret = KeyAgreement.getInstance("ECDH").run {
            init(guardianPrivateKey)
            doPhase(ephemeralPublicKey, true)
            generateSecret()
        }
        val aad = packetAad(
            guardianDeviceId = packet.guardianDeviceId,
            sequence = packet.sequence,
            capturedAtMillis = packet.capturedAtMillis,
            keyId = packet.keyId,
        )
        val keyBytes = hkdfSha256(
            inputKeyMaterial = sharedSecret,
            salt = aad,
            info = "NexusAssistant family location v1".toByteArray(StandardCharsets.UTF_8),
            outputLength = FamilyLocationCryptoSuite.KEY_BYTES,
        )
        val plainText = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(128, packet.nonce),
            )
            updateAAD(aad)
            doFinal(packet.cipherText)
        }
        sharedSecret.fill(0)
        keyBytes.fill(0)
        return deserialize(plainText).also { plainText.fill(0) }
    }

    private fun serialize(sample: ChildLocationSample): ByteArray {
        val signalMask = sample.positioningSignals.fold(0L) { mask, signal ->
            mask or (1L shl signal.ordinal)
        }
        return ByteBuffer.allocate(1 + 8 + 8 + 4 + 8 + 4 + 8)
            .put(FamilyLocationCryptoSuite.PACKET_VERSION)
            .putDouble(sample.latitude)
            .putDouble(sample.longitude)
            .putFloat(sample.accuracyMeters)
            .putLong(sample.capturedAtMillis)
            .putInt(sample.batteryPercent)
            .putLong(signalMask)
            .array()
    }

    private fun deserialize(bytes: ByteArray): ChildLocationSample {
        val buffer = ByteBuffer.wrap(bytes)
        require(buffer.get() == FamilyLocationCryptoSuite.PACKET_VERSION) {
            "Unsupported location packet version"
        }
        val latitude = buffer.double
        val longitude = buffer.double
        val accuracy = buffer.float
        val capturedAtMillis = buffer.long
        val batteryPercent = buffer.int
        val signalMask = buffer.long
        val signals = PositioningSignal.entries.filterTo(mutableSetOf()) { signal ->
            signalMask and (1L shl signal.ordinal) != 0L
        }
        return ChildLocationSample(
            latitude = latitude,
            longitude = longitude,
            accuracyMeters = accuracy,
            capturedAtMillis = capturedAtMillis,
            batteryPercent = batteryPercent,
            positioningSignals = signals,
        )
    }

    private fun packetAad(
        guardianDeviceId: String,
        sequence: Long,
        capturedAtMillis: Long,
        keyId: String,
    ): ByteArray {
        val device = guardianDeviceId.toByteArray(StandardCharsets.UTF_8)
        val key = keyId.toByteArray(StandardCharsets.UTF_8)
        return ByteBuffer.allocate(1 + 4 + device.size + 8 + 8 + 4 + key.size)
            .put(FamilyLocationCryptoSuite.PACKET_VERSION)
            .putInt(device.size)
            .put(device)
            .putLong(sequence)
            .putLong(capturedAtMillis)
            .putInt(key.size)
            .put(key)
            .array()
    }

    private fun hkdfSha256(
        inputKeyMaterial: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        outputLength: Int,
    ): ByteArray {
        val extract = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(salt, "HmacSHA256"))
            doFinal(inputKeyMaterial)
        }
        val output = ByteArray(outputLength)
        var previous = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < outputLength) {
            previous = Mac.getInstance("HmacSHA256").run {
                init(SecretKeySpec(extract, "HmacSHA256"))
                update(previous)
                update(info)
                update(counter.toByte())
                doFinal()
            }
            val bytesToCopy = minOf(previous.size, outputLength - offset)
            previous.copyInto(output, offset, 0, bytesToCopy)
            offset += bytesToCopy
            counter += 1
        }
        extract.fill(0)
        previous.fill(0)
        return output
    }
}
