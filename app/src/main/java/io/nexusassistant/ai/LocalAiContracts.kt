/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.ai

data class ChildProfile(
    val profileId: String,
    val displayName: String,
    val ageBand: AgeBand,
)

enum class AgeBand {
    PRESCHOOL,
    PRIMARY,
    PRETEEN,
    TEEN,
}

data class ConversationContext(
    val child: ChildProfile,
    val recentTurns: List<ConversationTurn>,
)

data class ConversationTurn(
    val role: Role,
    val text: String,
) {
    enum class Role { CHILD, ASSISTANT }
}

data class SafeReply(
    val text: String,
    val suggestedAction: String? = null,
)

interface LocalConversationEngine {
    val engineId: String
    val isReady: Boolean

    suspend fun reply(prompt: String, context: ConversationContext): SafeReply
}

interface LocalEmbeddingEngine {
    val engineId: String
    suspend fun embed(text: String): FloatArray
}

interface LocalVisionEngine {
    val engineId: String
    val isReady: Boolean

    suspend fun describe(imageBytes: ByteArray, question: String?): SafeReply
}

/**
 * The neural conversation engine never executes device actions directly.
 * It can only propose text; deterministic policy and command layers decide.
 */
class NotInstalledConversationEngine : LocalConversationEngine {
    override val engineId: String = "not-installed"
    override val isReady: Boolean = false

    override suspend fun reply(
        prompt: String,
        context: ConversationContext,
    ): SafeReply = SafeReply(
        text = "Мой локальный разговорный модуль ещё устанавливается. " +
            "Но простые команды устройства уже можно проверять.",
    )
}

