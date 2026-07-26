/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.safety

import io.nexusassistant.command.AssistantCommand
import kotlin.test.Test
import kotlin.test.assertEquals

class ChildSafetyPolicyTest {
    private val policy = ChildSafetyPolicy()
    private val defaults = ParentPolicy(
        allowedPackages = emptySet(),
        webSearchEnabled = false,
        textEntryEnabled = true,
        screenControlEnabled = false,
    )

    @Test
    fun blocksPurchaseClicks() {
        val decision = policy.evaluate(
            AssistantCommand.ClickText("Купить сейчас", "нажми купить сейчас"),
            defaults,
        )
        assertEquals(SafetyVerdict.BLOCK, decision.verdict)
    }

    @Test
    fun requiresParentForWebByDefault() {
        val decision = policy.evaluate(
            AssistantCommand.WebSearch("динозавры", "поищи динозавров"),
            defaults,
        )
        assertEquals(SafetyVerdict.REQUIRE_PARENT, decision.verdict)
    }
}
