/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocalRussianProofreaderTest {
    private val proofreader = RuleBasedRussianProofreader()

    @Test
    fun fixesCommonMistakesAndPunctuation() {
        val result = proofreader.proofread("мама я незнаю щас")
        assertEquals("Мама, я не знаю сейчас.", result.corrected)
        assertTrue(result.changes.isNotEmpty())
    }

    @Test
    fun keepsExistingQuestionMark() {
        val result = proofreader.proofread("почему небо голубое?")
        assertEquals("Почему небо голубое?", result.corrected)
    }
}
