/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.command

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class CommandRouterTest {
    private val router = CommandRouter()

    @Test
    fun routesRussianOpenCommand() {
        val command = assertIs<AssistantCommand.OpenApp>(router.route("Открой Калькулятор"))
        assertEquals("Калькулятор", command.appName)
    }

    @Test
    fun routesTextEntryCommand() {
        val command = assertIs<AssistantCommand.TypeText>(router.route("Напиши привет, мама"))
        assertEquals("привет, мама", command.text)
    }

    @Test
    fun keepsConversationAsConversation() {
        assertIs<AssistantCommand.Conversation>(router.route("Почему небо голубое?"))
    }
}

