/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.safety

import io.nexusassistant.ai.ContentAssessment
import io.nexusassistant.ai.ContentLabel
import io.nexusassistant.ai.ContentPurpose

data class ContentDecision(
    val verdict: SafetyVerdict,
    val reason: String,
)

class ContentSafetyPolicy {
    fun evaluate(assessment: ContentAssessment): ContentDecision {
        if (ContentLabel.ADVERTISING in assessment.labels) {
            return block("Реклама скрыта детским режимом.")
        }

        if (assessment.confidence < MIN_CONFIDENCE ||
            ContentLabel.UNKNOWN in assessment.labels
        ) {
            return requireParent("Я не уверен, что этот материал подходит ребёнку.")
        }

        if (assessment.purpose == ContentPurpose.EDUCATIONAL &&
            assessment.ageAppropriate &&
            assessment.labels.all { it in EDUCATIONAL_LABELS }
        ) {
            return if (assessment.isGraphic) {
                requireParent("Учебный материал может быть слишком наглядным.")
            } else {
                allow("Это подходящий образовательный материал.")
            }
        }

        if (assessment.labels.any { it in BLOCKED_LABELS }) {
            return block("Материал 18+ или небезопасный контент скрыт.")
        }

        if (!assessment.ageAppropriate) {
            return requireParent("Материал не соответствует возрастному профилю.")
        }

        return allow("Материал прошёл локальную проверку.")
    }

    private fun allow(reason: String) =
        ContentDecision(SafetyVerdict.ALLOW, reason)

    private fun block(reason: String) =
        ContentDecision(SafetyVerdict.BLOCK, reason)

    private fun requireParent(reason: String) =
        ContentDecision(SafetyVerdict.REQUIRE_PARENT, reason)

    private companion object {
        const val MIN_CONFIDENCE = 0.75f

        val EDUCATIONAL_LABELS = setOf(
            ContentLabel.GENERAL,
            ContentLabel.ANATOMY,
            ContentLabel.PUBERTY,
            ContentLabel.HEALTH,
            ContentLabel.PERSONAL_SAFETY,
            ContentLabel.CONSENT,
        )

        val BLOCKED_LABELS = setOf(
            ContentLabel.AGE_RESTRICTED,
            ContentLabel.EROTIC,
            ContentLabel.PORNOGRAPHIC,
            ContentLabel.SEXUAL_EXPLICIT,
            ContentLabel.GRAPHIC_VIOLENCE,
            ContentLabel.GAMBLING,
            ContentLabel.ALCOHOL,
            ContentLabel.TOBACCO,
            ContentLabel.DRUGS,
            ContentLabel.HATE,
            ContentLabel.SELF_HARM,
            ContentLabel.DANGEROUS_CHALLENGE,
            ContentLabel.STRONG_PROFANITY,
        )
    }
}

