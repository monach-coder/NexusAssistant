/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WakePhraseParserTest {
    private val parser = WakePhraseParser("Нексус")

    @Test
    fun matchesNameOnly() {
        assertNotNull(parser.parse("Нексус"))
    }

    @Test
    fun extractsInlineCommand() {
        assertEquals(
            "открой калькулятор",
            parser.parse("Нексус, открой калькулятор")?.command,
        )
    }

    @Test
    fun ignoresSpeechWithoutName() {
        assertNull(parser.parse("открой калькулятор"))
    }
}
