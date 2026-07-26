/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.safety

import io.nexusassistant.command.AssistantCommand
import java.util.Locale

enum class SafetyVerdict {
    ALLOW,
    REQUIRE_PARENT,
    BLOCK,
}

data class SafetyDecision(
    val verdict: SafetyVerdict,
    val childMessage: String,
)

class ChildSafetyPolicy {
    fun evaluate(
        command: AssistantCommand,
        parentPolicy: ParentPolicy,
        resolvedPackage: String? = null,
    ): SafetyDecision = when (command) {
        is AssistantCommand.Conversation -> allow()
        is AssistantCommand.TypeText ->
            if (parentPolicy.textEntryEnabled) allow() else requireParent()
        is AssistantCommand.WebSearch ->
            if (parentPolicy.webSearchEnabled) allow() else requireParent()
        is AssistantCommand.OpenApp ->
            if (resolvedPackage != null && resolvedPackage in parentPolicy.allowedPackages) {
                allow()
            } else {
                requireParent()
            }
        is AssistantCommand.ClickText -> evaluateClick(
            label = command.label,
            screenControlEnabled = parentPolicy.screenControlEnabled,
        )
    }

    private fun evaluateClick(
        label: String,
        screenControlEnabled: Boolean,
    ): SafetyDecision {
        val normalized = label.lowercase(Locale.forLanguageTag("ru-RU"))
        return if (DANGEROUS_CLICK_WORDS.any(normalized::contains)) {
            SafetyDecision(
                SafetyVerdict.BLOCK,
                "Я не буду нажимать эту кнопку без взрослого.",
            )
        } else if (!screenControlEnabled) {
            requireParent()
        } else {
            allow()
        }
    }

    private fun allow() = SafetyDecision(SafetyVerdict.ALLOW, "Хорошо.")

    private fun requireParent() = SafetyDecision(
        SafetyVerdict.REQUIRE_PARENT,
        "Для этого нужно разрешение взрослого.",
    )

    private companion object {
        val DANGEROUS_CLICK_WORDS = setOf(
            "купить",
            "оплатить",
            "заказать",
            "удалить",
            "сбросить",
            "подтвердить перевод",
            "разрешить установку",
        )
    }
}
