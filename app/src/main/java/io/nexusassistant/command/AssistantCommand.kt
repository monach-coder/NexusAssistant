/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.command

sealed interface AssistantCommand {
    val originalText: String

    data class OpenApp(
        val appName: String,
        override val originalText: String,
    ) : AssistantCommand

    data class TypeText(
        val text: String,
        override val originalText: String,
    ) : AssistantCommand

    data class ClickText(
        val label: String,
        override val originalText: String,
    ) : AssistantCommand

    data class WebSearch(
        val query: String,
        override val originalText: String,
    ) : AssistantCommand

    data class Conversation(
        override val originalText: String,
    ) : AssistantCommand
}

