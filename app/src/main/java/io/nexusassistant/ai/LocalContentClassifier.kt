/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.ai

enum class ContentLabel {
    GENERAL,
    ADVERTISING,
    AGE_RESTRICTED,
    EROTIC,
    PORNOGRAPHIC,
    SEXUAL_EXPLICIT,
    GRAPHIC_VIOLENCE,
    GAMBLING,
    ALCOHOL,
    TOBACCO,
    DRUGS,
    HATE,
    SELF_HARM,
    DANGEROUS_CHALLENGE,
    STRONG_PROFANITY,
    ANATOMY,
    PUBERTY,
    HEALTH,
    PERSONAL_SAFETY,
    CONSENT,
    UNKNOWN,
}

enum class ContentPurpose {
    EDUCATIONAL,
    ENTERTAINMENT,
    COMMERCIAL,
    UNKNOWN,
}

data class ContentAssessment(
    val labels: Set<ContentLabel>,
    val purpose: ContentPurpose,
    val ageAppropriate: Boolean,
    val isGraphic: Boolean,
    val confidence: Float,
)

interface LocalContentClassifier {
    val engineId: String
    val isReady: Boolean

    suspend fun classifyText(text: String, ageBand: AgeBand): ContentAssessment
    suspend fun classifyImage(imageBytes: ByteArray, ageBand: AgeBand): ContentAssessment
}

/**
 * Fail-closed placeholder: unknown content is sent to the parent gate until
 * the local classifier is installed and tested.
 */
class NotInstalledContentClassifier : LocalContentClassifier {
    override val engineId: String = "not-installed"
    override val isReady: Boolean = false

    override suspend fun classifyText(
        text: String,
        ageBand: AgeBand,
    ): ContentAssessment = unknown()

    override suspend fun classifyImage(
        imageBytes: ByteArray,
        ageBand: AgeBand,
    ): ContentAssessment = unknown()

    private fun unknown() = ContentAssessment(
        labels = setOf(ContentLabel.UNKNOWN),
        purpose = ContentPurpose.UNKNOWN,
        ageAppropriate = false,
        isGraphic = false,
        confidence = 0f,
    )
}

