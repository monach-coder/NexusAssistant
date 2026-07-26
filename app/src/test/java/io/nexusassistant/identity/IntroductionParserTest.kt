/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.identity

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IntroductionParserTest {
    private val parser = IntroductionParser()

    @Test
    fun parsesParentIntroduction() {
        val result = parser.parse("Познакомься, это моя мама Оля")
        assertEquals("Оля", result?.displayName)
        assertEquals("мама", result?.relationship)
        assertEquals(PersonRole.PARENT, result?.role)
    }

    @Test
    fun parsesFriendIntroduction() {
        val result = parser.parse("Познакомься, это друг Миша")
        assertEquals("Миша", result?.displayName)
        assertEquals("друг", result?.relationship)
        assertEquals(PersonRole.FRIEND, result?.role)
    }

    @Test
    fun ignoresOrdinaryConversation() {
        assertNull(parser.parse("Моя мама Оля любит читать"))
    }
}
