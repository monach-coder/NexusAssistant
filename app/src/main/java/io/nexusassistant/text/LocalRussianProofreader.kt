/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.text

import java.util.Locale

data class ProofreadResult(
    val original: String,
    val corrected: String,
    val changes: List<String>,
)

/**
 * Deterministic, offline first-pass proofreader.
 *
 * It deliberately avoids claiming full linguistic coverage. A compact local
 * language model can replace this implementation later through the interface,
 * while the mandatory review/confirmation gate remains unchanged.
 */
interface LocalTextProofreader {
    fun proofread(text: String): ProofreadResult
}

class RuleBasedRussianProofreader : LocalTextProofreader {
    override fun proofread(text: String): ProofreadResult {
        val changes = mutableListOf<String>()
        var corrected = text.trim().replace(WHITESPACE, " ")

        COMMON_MISTAKES.forEach { (mistake, replacement) ->
            val regex = Regex("\\b${Regex.escape(mistake)}\\b", RegexOption.IGNORE_CASE)
            if (regex.containsMatchIn(corrected)) {
                corrected = regex.replace(corrected) { preserveCase(it.value, replacement) }
                changes += "«$mistake» → «$replacement»"
            }
        }

        val withoutSpaceBeforePunctuation = corrected.replace(SPACE_BEFORE_PUNCTUATION, "$1")
        if (withoutSpaceBeforePunctuation != corrected) {
            corrected = withoutSpaceBeforePunctuation
            changes += "убраны лишние пробелы перед знаками"
        }

        val withSpaceAfterPunctuation = corrected.replace(MISSING_SPACE_AFTER_PUNCTUATION, "$1 ")
        if (withSpaceAfterPunctuation != corrected) {
            corrected = withSpaceAfterPunctuation
            changes += "добавлены пробелы после знаков"
        }

        corrected = addVocativeComma(corrected, changes)

        val capitalized = corrected.replaceFirstChar { char ->
            if (char.isLowerCase()) char.titlecase(Locale.forLanguageTag("ru-RU")) else char.toString()
        }
        if (capitalized != corrected) {
            corrected = capitalized
            changes += "предложение начинается с заглавной буквы"
        }

        if (corrected.isNotBlank() && corrected.last() !in TERMINAL_PUNCTUATION) {
            corrected += "."
            changes += "добавлен знак в конце предложения"
        }

        return ProofreadResult(
            original = text,
            corrected = corrected,
            changes = changes.distinct(),
        )
    }

    private fun addVocativeComma(text: String, changes: MutableList<String>): String {
        val match = VOCATIVE_AT_START.find(text) ?: return text
        if (match.value.endsWith(",")) return text
        changes += "добавлена запятая при обращении"
        return text.replaceRange(match.range, match.value.trimEnd() + ", ")
    }

    private fun preserveCase(source: String, replacement: String): String =
        if (source.firstOrNull()?.isUpperCase() == true) {
            replacement.replaceFirstChar { it.titlecase(Locale.forLanguageTag("ru-RU")) }
        } else {
            replacement
        }

    private companion object {
        val WHITESPACE = Regex("\\s+")
        val SPACE_BEFORE_PUNCTUATION = Regex("\\s+([,.!?;:])")
        val MISSING_SPACE_AFTER_PUNCTUATION = Regex("([,;:])(?=\\p{L})")
        val VOCATIVE_AT_START = Regex(
            "^(мама|папа|бабушка|дедушка|учитель|учительница)\\s+",
            RegexOption.IGNORE_CASE,
        )
        val TERMINAL_PUNCTUATION = setOf('.', '!', '?', '…')
        val COMMON_MISTAKES = linkedMapOf(
            "извените" to "извините",
            "пожалуста" to "пожалуйста",
            "здраствуйте" to "здравствуйте",
            "спосибо" to "спасибо",
            "харошо" to "хорошо",
            "щас" to "сейчас",
            "врятли" to "вряд ли",
            "незнаю" to "не знаю",
            "немогу" to "не могу",
            "почемуто" to "почему-то",
            "чтото" to "что-то",
            "ктонибудь" to "кто-нибудь",
        )
    }
}
