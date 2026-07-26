/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.identity

import java.util.Locale

data class Introduction(
    val displayName: String,
    val relationship: String,
    val role: PersonRole,
)

class IntroductionParser {
    fun parse(text: String): Introduction? {
        val normalized = text
            .trim()
            .lowercase(Locale.forLanguageTag("ru-RU"))
            .replace(PUNCTUATION, " ")
            .replace(WHITESPACE, " ")

        val payload = INTRODUCTION_PREFIXES
            .firstOrNull(normalized::startsWith)
            ?.let { normalized.removePrefix(it).trim() }
            ?: return null
        if (payload.isBlank()) return null

        val relation = RELATIONSHIPS.firstOrNull { payload.startsWith("$it ") }
        val name = if (relation == null) payload else payload.removePrefix(relation).trim()
        if (!NAME.matches(name)) return null

        return Introduction(
            displayName = name.replaceFirstChar { it.titlecase() },
            relationship = relation ?: "знакомый",
            role = when (relation) {
                "мама", "папа" -> PersonRole.PARENT
                "бабушка", "дедушка", "брат", "сестра", "тётя", "дядя" -> PersonRole.FAMILY
                else -> PersonRole.FRIEND
            },
        )
    }

    private companion object {
        val INTRODUCTION_PREFIXES = listOf(
            "познакомься это моя ",
            "познакомься это мой ",
            "познакомься это ",
            "познакомься с моей ",
            "познакомься с моим ",
            "познакомься с ",
        )
        val RELATIONSHIPS = listOf(
            "мама",
            "папа",
            "бабушка",
            "дедушка",
            "брат",
            "сестра",
            "тётя",
            "дядя",
            "друг",
            "подруга",
        )
        val PUNCTUATION = Regex("[,!.?:;—–-]+")
        val WHITESPACE = Regex("\\s+")
        val NAME = Regex("[а-яёa-z]{2,24}(?:\\s+[а-яёa-z]{2,24})?")
    }
}
