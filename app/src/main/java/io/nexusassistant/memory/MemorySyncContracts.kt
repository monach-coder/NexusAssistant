/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.memory

/**
 * Versioned encrypted payload for future opt-in synchronization.
 * The transport never receives plaintext entries or an unwrapped vault key.
 */
data class EncryptedMemoryEnvelope(
    val vaultId: String,
    val deviceId: String,
    val revision: Long,
    val schemaVersion: Int,
    val encryptedPayload: ByteArray,
    val sha256: ByteArray,
)

interface MemorySyncTransport {
    val isConfigured: Boolean

    suspend fun upload(envelope: EncryptedMemoryEnvelope): Boolean
    suspend fun download(vaultId: String, afterRevision: Long): List<EncryptedMemoryEnvelope>
}

class DisabledMemorySyncTransport : MemorySyncTransport {
    override val isConfigured: Boolean = false

    override suspend fun upload(envelope: EncryptedMemoryEnvelope): Boolean = false

    override suspend fun download(
        vaultId: String,
        afterRevision: Long,
    ): List<EncryptedMemoryEnvelope> = emptyList()
}
