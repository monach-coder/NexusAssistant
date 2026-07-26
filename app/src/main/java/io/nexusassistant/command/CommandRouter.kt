/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.command

import java.util.Locale

class CommandRouter {
    fun route(raw: String): AssistantCommand {
        val cleaned = raw.trim()
        val normalized = cleaned.lowercase(RUSSIAN)

        return matchArgument(normalized, cleaned, OPEN_PREFIXES) { argument ->
            AssistantCommand.OpenApp(argument, cleaned)
        } ?: matchArgument(normalized, cleaned, TYPE_PREFIXES) { argument ->
            AssistantCommand.TypeText(argument, cleaned)
        } ?: matchArgument(normalized, cleaned, CLICK_PREFIXES) { argument ->
            AssistantCommand.ClickText(argument, cleaned)
        } ?: matchArgument(normalized, cleaned, SEARCH_PREFIXES) { argument ->
            AssistantCommand.WebSearch(argument, cleaned)
        } ?: AssistantCommand.Conversation(cleaned)
    }

    private fun matchArgument(
        normalized: String,
        original: String,
        prefixes: List<String>,
        factory: (String) -> AssistantCommand,
    ): AssistantCommand? {
        val prefix = prefixes.firstOrNull { normalized.startsWith(it) } ?: return null
        val argument = original.drop(prefix.length).trim()
        return argument.takeIf(String::isNotBlank)?.let(factory)
    }

    private companion object {
        val RUSSIAN: Locale = Locale.forLanguageTag("ru-RU")
        val OPEN_PREFIXES = listOf("открой ", "запусти ", "включи приложение ")
        val TYPE_PREFIXES = listOf("напиши ", "введи ", "набери ")
        val CLICK_PREFIXES = listOf("нажми ", "выбери кнопку ")
        val SEARCH_PREFIXES = listOf("найди в интернете ", "поищи ", "поиск ")
    }
}

