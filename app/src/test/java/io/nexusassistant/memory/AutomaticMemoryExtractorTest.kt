/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.memory

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AutomaticMemoryExtractorTest {
    @Test
    fun remembersPreferenceWithoutCommand() {
        val facts = AutomaticMemoryExtractor.extract("Я люблю динозавров")
        assertEquals("Ребёнок любит динозавров", facts.single().text)
        assertEquals(MemoryKind.PREFERENCE, facts.single().kind)
    }

    @Test
    fun remembersNameWithoutCommand() {
        val facts = AutomaticMemoryExtractor.extract("Привет, меня зовут Миша")
        assertEquals("Ребёнка зовут Миша", facts.single().text)
    }

    @Test
    fun keepsOrdinarySpeechAsConversationEvenWithoutExtractedFact() {
        assertTrue(AutomaticMemoryExtractor.extract("Как образуются облака?").isEmpty())
        assertTrue(MemoryAdmissionPolicy.keepAsShortTermConversation("Как образуются облака?"))
    }

    @Test
    fun discardsNoiseAndDeviceCommands() {
        assertTrue(!MemoryAdmissionPolicy.keepAsShortTermConversation("Да"))
        assertTrue(!MemoryAdmissionPolicy.keepAsShortTermConversation("Открой калькулятор"))
    }

    @Test
    fun neverStoresLikelySecrets() {
        assertTrue(MemoryAdmissionPolicy.mayContainSecret("Мой пароль радуга 123"))
        assertTrue(MemoryAdmissionPolicy.mayContainSecret("Код из СМС 4821"))
    }
}
