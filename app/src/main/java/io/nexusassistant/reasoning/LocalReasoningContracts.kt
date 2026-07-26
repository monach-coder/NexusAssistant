/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.reasoning

import io.nexusassistant.command.AssistantCommand

/**
 * Minimal, already-filtered context supplied to the local reasoning model.
 *
 * The engine receives relevant facts, not the complete confidential memory
 * vault. Transient model scratch work must never be persisted.
 */
data class ReasoningRequest(
    val childUtterance: String,
    val relevantMemory: List<String> = emptyList(),
    val visibleScreenSummary: String? = null,
    val deviceSummary: String? = null,
    val ageBand: IntRange = 8..10,
    val localeTag: String = "ru-RU",
)

sealed interface ReasoningDecision {
    /**
     * A direct, child-friendly answer that does not operate the device.
     */
    data class Answer(
        val text: String,
        val childExplanation: String? = null,
    ) : ReasoningDecision

    /**
     * Used instead of guessing when the request is ambiguous or risky.
     */
    data class AskClarifyingQuestion(
        val question: String,
    ) : ReasoningDecision

    /**
     * A proposed action. It is only a proposal: CommandExecutor and
     * ChildSafetyPolicy still decide whether anything may run.
     */
    data class ProposeAction(
        val command: AssistantCommand,
        val childExplanation: String,
    ) : ReasoningDecision

    /**
     * The model recognized a sensitive or unsuitable request.
     */
    data class RefuseSafely(
        val childMessage: String,
        val educationalAlternative: String? = null,
    ) : ReasoningDecision
}

interface LocalReasoningEngine {
    val isReady: Boolean

    suspend fun reason(request: ReasoningRequest): ReasoningDecision
}

/**
 * Safe placeholder until model weights are selected and benchmarked.
 */
class NotInstalledLocalReasoningEngine : LocalReasoningEngine {
    override val isReady: Boolean = false

    override suspend fun reason(request: ReasoningRequest): ReasoningDecision =
        ReasoningDecision.AskClarifyingQuestion(
            "Я пока умею выполнять точные команды. Объясни, пожалуйста, что нужно сделать.",
        )
}
