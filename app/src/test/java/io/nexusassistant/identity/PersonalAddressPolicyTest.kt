/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.identity

import kotlin.test.Test
import kotlin.test.assertEquals

class PersonalAddressPolicyTest {
    private val policy = PersonalAddressPolicy()
    private val child = PersonProfile("child", "Миша", "главный владелец", PersonRole.OWNER_CHILD, true)
    private val parent = PersonProfile("parent", "Оля", "мама", PersonRole.PARENT, true)

    @Test
    fun greetsRecognizedPersonByName() {
        val greeting = policy.greeting(VoiceIdentityMatch(child, 0.93f))
        assertEquals("Рад тебя слышать, Миша.", greeting)
    }

    @Test
    fun doesNotGuessLowConfidenceVoice() {
        val greeting = policy.greeting(VoiceIdentityMatch(parent, 0.61f))
        assertEquals("Привет! Я пока не уверен, кто говорит. Представься, пожалуйста.", greeting)
    }

    @Test
    fun selectsHighestConfidenceMatch() {
        val selected = policy.selectIdentity(
            listOf(
                VoiceIdentityMatch(child, 0.88f),
                VoiceIdentityMatch(parent, 0.94f),
            ),
        )
        assertEquals("Оля", selected?.displayName)
    }
}
