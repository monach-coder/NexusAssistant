/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

import java.util.Locale

data class WakePhraseMatch(
    val command: String?,
)

class WakePhraseParser(
    private val assistantName: String = DEFAULT_ASSISTANT_NAME,
) {
    private val locale = Locale.forLanguageTag("ru-RU")
    private val normalizedName = assistantName.lowercase(locale)

    fun parse(utterance: String): WakePhraseMatch? {
        val words = utterance
            .trim()
            .split(WORD_BREAKS)
            .filter(String::isNotBlank)
        val nameIndex = words.indexOfFirst { it.lowercase(locale) == normalizedName }
        if (nameIndex < 0) return null

        val command = words
            .drop(nameIndex + 1)
            .joinToString(" ")
            .trim()
            .takeIf(String::isNotBlank)
        return WakePhraseMatch(command)
    }

    companion object {
        const val DEFAULT_ASSISTANT_NAME = "Нексус"
        private val WORD_BREAKS = Regex("[\\s,!.?:;—–-]+")
    }
}
