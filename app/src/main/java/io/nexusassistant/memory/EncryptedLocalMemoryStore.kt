/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.memory

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

internal class EncryptedLocalMemoryStore(context: Context) : LocalMemoryStore, LocalMemoryContextProvider {
    private val memoryFile = File(context.noBackupFilesDir, MEMORY_FILE)
    private val tempFile = File(context.noBackupFilesDir, "$MEMORY_FILE.tmp")
    private val vaultKeyProvider = MemoryVaultKeyProvider(context)

    @Synchronized
    override fun remember(
        profileId: String,
        text: String,
        kind: MemoryKind,
        role: MemoryRole,
    ): MemoryEntry {
        val safeText = text.trim().take(MAX_TEXT_LENGTH)
        require(safeText.isNotBlank()) { "Memory text cannot be blank" }
        val entries = retained(readEntries()).toMutableList()
        val entry = MemoryEntry(
            memoryId = UUID.randomUUID().toString(),
            profileId = profileId,
            text = safeText,
            kind = kind,
            role = role,
            createdAtMillis = System.currentTimeMillis(),
            importance = importanceFor(kind),
        )
        entries.removeAll {
            it.profileId == profileId && it.text.equals(safeText, ignoreCase = true)
        }
        entries += entry
        writeEntries(limitEntries(entries))
        return entry
    }

    @Synchronized
    override fun recent(profileId: String, limit: Int): List<MemoryEntry> = retained(readEntries())
        .asSequence()
        .filter { it.profileId == profileId }
        .sortedByDescending(MemoryEntry::createdAtMillis)
        .take(limit.coerceIn(1, MAX_QUERY_LIMIT))
        .toList()

    @Synchronized
    override fun search(profileId: String, query: String, limit: Int): List<MemoryEntry> {
        val queryTokens = MemoryRelevance.tokens(query)
        return retained(readEntries())
            .asSequence()
            .filter { it.profileId == profileId }
            .map { it to MemoryRelevance.score(it.text, queryTokens) }
            .filter { (_, score) -> score > 0 }
            .sortedWith(
                compareByDescending<Pair<MemoryEntry, Int>> { it.second }
                    .thenByDescending { it.first.importance }
                    .thenByDescending { it.first.createdAtMillis },
            )
            .take(limit.coerceIn(1, MAX_QUERY_LIMIT))
            .map(Pair<MemoryEntry, Int>::first)
            .toList()
    }

    @Synchronized
    override fun forget(memoryId: String): Boolean {
        val entries = retained(readEntries()).toMutableList()
        val changed = entries.removeAll { it.memoryId == memoryId }
        if (changed) writeEntries(entries)
        return changed
    }

    @Synchronized
    override fun clearProfile(profileId: String) {
        val entries = retained(readEntries()).filterNot { it.profileId == profileId }
        writeEntries(entries)
    }

    override fun contextForModel(profileId: String, prompt: String, limit: Int): List<String> {
        val relevant = search(profileId, prompt, limit)
        val recent = recent(profileId, limit)
        return (relevant + recent)
            .distinctBy(MemoryEntry::memoryId)
            .take(limit)
            .map { "${it.role.name}: ${it.text}" }
    }

    fun stats(profileId: String): PrivateMemoryStats = PrivateMemoryStats(
        entryCount = retained(readEntries()).count { it.profileId == profileId },
        encryptedBytes = memoryFile.takeIf(File::exists)?.length() ?: 0L,
    )

    private fun readEntries(): List<MemoryEntry> {
        if (!memoryFile.exists()) return emptyList()
        val encrypted = FileInputStream(memoryFile).use { it.readBytes() }
        if (encrypted.size < MIN_ENCRYPTED_SIZE) throw IllegalStateException("Memory file is damaged")
        val input = DataInputStream(ByteArrayInputStream(encrypted))
        val version = input.readInt()
        require(version == FILE_VERSION) { "Unsupported memory version" }
        val ivSize = input.readUnsignedByte()
        require(ivSize in 12..32) { "Invalid memory IV" }
        val iv = ByteArray(ivSize).also(input::readFully)
        val cipherText = ByteArray(input.available()).also(input::readFully)

        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, vaultKeyProvider.vaultKey(), GCMParameterSpec(128, iv))
        return deserialize(cipher.doFinal(cipherText))
    }

    private fun writeEntries(entries: List<MemoryEntry>) {
        val plain = serialize(entries)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, vaultKeyProvider.vaultKey())
        val cipherText = cipher.doFinal(plain)

        FileOutputStream(tempFile).use { output ->
            DataOutputStream(output).use { data ->
                data.writeInt(FILE_VERSION)
                data.writeByte(cipher.iv.size)
                data.write(cipher.iv)
                data.write(cipherText)
                data.flush()
                output.fd.sync()
            }
        }
        if (memoryFile.exists() && !memoryFile.delete()) {
            throw IllegalStateException("Cannot replace local memory")
        }
        if (!tempFile.renameTo(memoryFile)) throw IllegalStateException("Cannot save local memory")
    }

    private fun serialize(entries: List<MemoryEntry>): ByteArray {
        val output = ByteArrayOutputStream()
        DataOutputStream(output).use { data ->
            data.writeInt(entries.size)
            entries.forEach { entry ->
                data.writeUTF(entry.memoryId)
                data.writeUTF(entry.profileId)
                data.writeUTF(entry.text)
                data.writeInt(entry.kind.ordinal)
                data.writeInt(entry.role.ordinal)
                data.writeLong(entry.createdAtMillis)
                data.writeInt(entry.importance)
            }
        }
        return output.toByteArray()
    }

    private fun deserialize(bytes: ByteArray): List<MemoryEntry> {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val count = input.readInt()
        require(count in 0..MAX_ENTRIES) { "Invalid memory count" }
        return List(count) {
            MemoryEntry(
                memoryId = input.readUTF(),
                profileId = input.readUTF(),
                text = input.readUTF(),
                kind = MemoryKind.entries.getOrElse(input.readInt()) { MemoryKind.OTHER },
                role = MemoryRole.entries.getOrElse(input.readInt()) { MemoryRole.CHILD },
                createdAtMillis = input.readLong(),
                importance = input.readInt().coerceIn(1, 5),
            )
        }
    }

    private fun importanceFor(kind: MemoryKind): Int = when (kind) {
        MemoryKind.RELATIONSHIP -> 5
        MemoryKind.CHILD_FACT -> 4
        MemoryKind.PREFERENCE -> 3
        MemoryKind.ROUTINE -> 3
        MemoryKind.LEARNING -> 2
        MemoryKind.CONVERSATION -> 1
        MemoryKind.OTHER -> 1
    }

    private fun retained(
        entries: List<MemoryEntry>,
        now: Long = System.currentTimeMillis(),
    ): List<MemoryEntry> = entries.filter { entry ->
        when (entry.kind) {
            MemoryKind.CONVERSATION -> now - entry.createdAtMillis <= SHORT_TERM_TTL_MILLIS
            MemoryKind.OTHER -> now - entry.createdAtMillis <= LOW_VALUE_TTL_MILLIS
            else -> true
        }
    }

    private fun limitEntries(entries: List<MemoryEntry>): List<MemoryEntry> = entries
        .sortedWith(
            compareByDescending<MemoryEntry> { it.importance }
                .thenByDescending { it.createdAtMillis },
        )
        .take(MAX_ENTRIES)
        .sortedBy(MemoryEntry::createdAtMillis)

    private companion object {
        const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        const val MEMORY_FILE = "nexus-memory.bin"
        const val FILE_VERSION = 1
        const val MAX_ENTRIES = 800
        const val MAX_TEXT_LENGTH = 500
        const val MAX_QUERY_LIMIT = 20
        const val MIN_ENCRYPTED_SIZE = 18
        const val SHORT_TERM_TTL_MILLIS = 7L * 24L * 60L * 60L * 1_000L
        const val LOW_VALUE_TTL_MILLIS = 30L * 24L * 60L * 60L * 1_000L
    }
}

object MemoryRelevance {
    fun tokens(text: String): Set<String> = text
        .lowercase(Locale.forLanguageTag("ru-RU"))
        .split(Regex("[^\\p{L}\\p{N}]+"))
        .filter { it.length >= 2 && it !in STOP_WORDS }
        .toSet()

    fun score(text: String, queryTokens: Set<String>): Int {
        if (queryTokens.isEmpty()) return 0
        val memoryTokens = tokens(text)
        return queryTokens.count(memoryTokens::contains)
    }

    private val STOP_WORDS = setOf(
        "что",
        "это",
        "как",
        "про",
        "мне",
        "меня",
        "ты",
        "обо",
        "мой",
        "моя",
    )
}
