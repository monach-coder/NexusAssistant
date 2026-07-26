/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.safety

import io.nexusassistant.ai.ContentAssessment
import io.nexusassistant.ai.ContentLabel
import io.nexusassistant.ai.ContentPurpose
import kotlin.test.Test
import kotlin.test.assertEquals

class ContentSafetyPolicyTest {
    private val policy = ContentSafetyPolicy()

    @Test
    fun blocksAdvertising() {
        val decision = policy.evaluate(
            assessment(
                labels = setOf(ContentLabel.ADVERTISING),
                purpose = ContentPurpose.COMMERCIAL,
            ),
        )
        assertEquals(SafetyVerdict.BLOCK, decision.verdict)
    }

    @Test
    fun blocksAdultContent() {
        val decision = policy.evaluate(
            assessment(labels = setOf(ContentLabel.PORNOGRAPHIC)),
        )
        assertEquals(SafetyVerdict.BLOCK, decision.verdict)
    }

    @Test
    fun allowsAgeAppropriateEducationAboutPuberty() {
        val decision = policy.evaluate(
            assessment(
                labels = setOf(ContentLabel.PUBERTY, ContentLabel.HEALTH),
                purpose = ContentPurpose.EDUCATIONAL,
                ageAppropriate = true,
            ),
        )
        assertEquals(SafetyVerdict.ALLOW, decision.verdict)
    }

    @Test
    fun sendsAmbiguousContentToParent() {
        val decision = policy.evaluate(
            assessment(
                labels = setOf(ContentLabel.UNKNOWN),
                confidence = 0.2f,
            ),
        )
        assertEquals(SafetyVerdict.REQUIRE_PARENT, decision.verdict)
    }

    private fun assessment(
        labels: Set<ContentLabel>,
        purpose: ContentPurpose = ContentPurpose.UNKNOWN,
        ageAppropriate: Boolean = false,
        isGraphic: Boolean = false,
        confidence: Float = 0.95f,
    ) = ContentAssessment(
        labels = labels,
        purpose = purpose,
        ageAppropriate = ageAppropriate,
        isGraphic = isGraphic,
        confidence = confidence,
    )
}

