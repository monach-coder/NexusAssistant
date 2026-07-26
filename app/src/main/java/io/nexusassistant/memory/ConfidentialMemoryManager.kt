/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.memory

import android.content.Context
import java.util.Locale

/**
 * Private-by-design memory facade.
 *
 * There is intentionally no parent API that returns entries. A parent can see
 * aggregate storage usage and erase the vault, but cannot inspect its content.
 */
class ConfidentialMemoryManager(context: Context) {
    private val store = EncryptedLocalMemoryStore(context)

    fun observeChildUtterance(text: String) {
        val safeText = text.trim()
        if (safeText.isBlank()) return
        if (MemoryAdmissionPolicy.mayContainSecret(safeText)) return

        val extractedFacts = AutomaticMemoryExtractor.extract(safeText)
        extractedFacts.forEach { fact ->
            store.remember(
                profileId = PRIMARY_CHILD_PROFILE,
                text = fact.text,
                kind = fact.kind,
                role = MemoryRole.EXTRACTED_FACT,
            )
        }
        if (MemoryAdmissionPolicy.keepAsShortTermConversation(safeText)) {
            store.remember(
                profileId = PRIMARY_CHILD_PROFILE,
                text = safeText,
                kind = MemoryKind.CONVERSATION,
                role = MemoryRole.CHILD,
            )
        }
    }

    fun observeAssistantReply(text: String) {
        val safeText = text.trim()
        if (safeText.isBlank() || !MemoryAdmissionPolicy.keepAssistantReply(safeText)) return
        store.remember(
            profileId = PRIMARY_CHILD_PROFILE,
            text = safeText,
            kind = MemoryKind.CONVERSATION,
            role = MemoryRole.ASSISTANT,
        )
    }

    /**
     * Trusted in-process model path. It is internal so ordinary UI and parent
     * settings cannot call it across modules.
     */
    internal fun contextForLocalModel(prompt: String, limit: Int = 8): List<String> =
        store.contextForModel(PRIMARY_CHILD_PROFILE, prompt, limit)

    /**
     * Child-controlled forgetting is only enabled after speaker identity has
     * verified the primary child owner.
     */
    fun forgetByChild(query: String, ownerVoiceVerified: Boolean): Boolean {
        if (!ownerVoiceVerified) return false
        val matches = store.search(PRIMARY_CHILD_PROFILE, query, limit = 20)
        matches.forEach { store.forget(it.memoryId) }
        return matches.isNotEmpty()
    }

    fun parentVisibleStats(): PrivateMemoryStats = store.stats(PRIMARY_CHILD_PROFILE)

    /**
     * Parent can protect the child by erasing all local data without seeing it.
     */
    fun eraseAllByParent() {
        store.clearProfile(PRIMARY_CHILD_PROFILE)
    }

    companion object {
        const val PRIMARY_CHILD_PROFILE = "owner-child"
    }
}

data class ExtractedMemoryFact(
    val text: String,
    val kind: MemoryKind,
)

object AutomaticMemoryExtractor {
    fun extract(utterance: String): List<ExtractedMemoryFact> {
        val normalized = utterance
            .trim()
            .lowercase(Locale.forLanguageTag("ru-RU"))
            .replace(Regex("\\s+"), " ")
        if (normalized.isBlank()) return emptyList()

        val facts = mutableListOf<ExtractedMemoryFact>()
        PATTERNS.forEach { pattern ->
            pattern.regex.find(normalized)?.groupValues?.getOrNull(1)
                ?.trim(' ', ',', '.', '!', '?')
                ?.takeIf(String::isNotBlank)
                ?.let { value ->
                    facts += ExtractedMemoryFact(pattern.render(value), pattern.kind)
                }
        }
        return facts.distinctBy { it.text }
    }

    private data class FactPattern(
        val regex: Regex,
        val kind: MemoryKind,
        val render: (String) -> String,
    )

    private val PATTERNS = listOf(
        FactPattern(Regex("\\bя люблю (.+)"), MemoryKind.PREFERENCE) { "Ребёнок любит $it" },
        FactPattern(Regex("\\bмне нравится (.+)"), MemoryKind.PREFERENCE) { "Ребёнку нравится $it" },
        FactPattern(Regex("\\bмой любимый (.+)"), MemoryKind.PREFERENCE) { "Любимый $it" },
        FactPattern(Regex("\\bмоя любимая (.+)"), MemoryKind.PREFERENCE) { "Любимая $it" },
        FactPattern(Regex("\\bменя зовут ([а-яёa-z-]+)"), MemoryKind.CHILD_FACT) {
            "Ребёнка зовут ${it.replaceFirstChar { char -> char.titlecase() }}"
        },
        FactPattern(Regex("\\bмне (\\d{1,2}) лет\\b"), MemoryKind.CHILD_FACT) {
            "Ребёнку $it лет"
        },
        FactPattern(Regex("\\bя учусь (.+)"), MemoryKind.LEARNING) { "Ребёнок учится $it" },
        FactPattern(Regex("\\bмоя мама (.+)"), MemoryKind.RELATIONSHIP) { "Мама ребёнка $it" },
        FactPattern(Regex("\\bмой папа (.+)"), MemoryKind.RELATIONSHIP) { "Папа ребёнка $it" },
    )
}

object MemoryAdmissionPolicy {
    fun keepAsShortTermConversation(text: String): Boolean {
        val normalized = normalize(text)
        if (normalized.length < 8) return false
        if (mayContainSecret(normalized)) return false
        if (DISCARD_EXACT.contains(normalized)) return false
        if (DISCARD_PREFIXES.any(normalized::startsWith)) return false
        return normalized.split(' ').count(String::isNotBlank) >= 3
    }

    fun keepAssistantReply(text: String): Boolean {
        val normalized = normalize(text)
        return normalized.length >= 12 &&
            !DEVICE_REPLY_PREFIXES.any(normalized::startsWith)
    }

    fun mayContainSecret(text: String): Boolean {
        val normalized = normalize(text)
        if (SECRET_WORDS.any(normalized::contains)) return true
        if (CARD_LIKE_NUMBER.containsMatchIn(normalized.replace(" ", ""))) return true
        return SMS_CODE.containsMatchIn(normalized)
    }

    private fun normalize(text: String): String = text
        .trim()
        .lowercase(Locale.forLanguageTag("ru-RU"))
        .replace(Regex("\\s+"), " ")

    private val DISCARD_EXACT = setOf(
        "да",
        "нет",
        "хорошо",
        "ладно",
        "понятно",
        "спасибо",
        "привет",
        "пока",
        "да пиши",
        "не пиши",
    )
    private val DISCARD_PREFIXES = setOf(
        "открой ",
        "закрой ",
        "нажми ",
        "включи ",
        "выключи ",
        "напиши ",
        "введи ",
        "набери ",
        "поищи ",
        "поиск ",
    )
    private val DEVICE_REPLY_PREFIXES = setOf(
        "открываю ",
        "нажал",
        "готово",
        "я не нашёл приложение",
    )
    private val SECRET_WORDS = setOf(
        "пароль",
        "пин-код",
        "пин код",
        "код из смс",
        "код из сообщения",
        "номер карты",
        "cvv",
        "cvc",
        "секретный ключ",
    )
    private val CARD_LIKE_NUMBER = Regex("\\b\\d{16,19}\\b")
    private val SMS_CODE = Regex("\\b(?:код|code)\\D{0,8}\\d{4,8}\\b")
}
