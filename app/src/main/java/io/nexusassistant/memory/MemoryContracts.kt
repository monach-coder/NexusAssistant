/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.memory

enum class MemoryKind {
    CONVERSATION,
    CHILD_FACT,
    PREFERENCE,
    RELATIONSHIP,
    LEARNING,
    ROUTINE,
    OTHER,
}

enum class MemoryRole {
    CHILD,
    ASSISTANT,
    EXTRACTED_FACT,
}

data class MemoryEntry(
    val memoryId: String,
    val profileId: String,
    val text: String,
    val kind: MemoryKind,
    val role: MemoryRole,
    val createdAtMillis: Long,
    val importance: Int,
)

internal interface LocalMemoryStore {
    fun remember(
        profileId: String,
        text: String,
        kind: MemoryKind,
        role: MemoryRole,
    ): MemoryEntry

    fun recent(profileId: String, limit: Int = 8): List<MemoryEntry>
    fun search(profileId: String, query: String, limit: Int = 8): List<MemoryEntry>
    fun forget(memoryId: String): Boolean
    fun clearProfile(profileId: String)
}

data class PrivateMemoryStats(
    val entryCount: Int,
    val encryptedBytes: Long,
)

/**
 * Only the trusted local model adapter receives memory context. Parent-facing
 * code gets aggregate stats and erasure, never memory contents.
 */
internal interface LocalMemoryContextProvider {
    fun contextForModel(profileId: String, prompt: String, limit: Int = 8): List<String>
}
