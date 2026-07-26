/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.identity

enum class PersonRole {
    OWNER_CHILD,
    PARENT,
    FAMILY,
    FRIEND,
}

data class PersonProfile(
    val profileId: String,
    val displayName: String,
    val relationship: String,
    val role: PersonRole,
    val voiceEnrolled: Boolean,
) {
    val isPrimaryOwner: Boolean
        get() = role == PersonRole.OWNER_CHILD
}

data class VoiceIdentityMatch(
    val profile: PersonProfile?,
    val confidence: Float,
) {
    val isRecognized: Boolean
        get() = profile != null && confidence >= MIN_RECOGNITION_CONFIDENCE

    companion object {
        const val MIN_RECOGNITION_CONFIDENCE = 0.82f
    }
}

/**
 * Speaker identity is personalization, never authorization. Payments, parent
 * settings, installs, deletion and safety overrides require a parent PIN or
 * Android's trusted system authentication even after a voice match.
 */
interface LocalVoiceIdentityEngine {
    val engineId: String
    val isReady: Boolean

    fun enroll(profile: PersonProfile, pcm16Samples: List<ShortArray>): Boolean
    fun identify(pcm16: ShortArray, profiles: List<PersonProfile>): VoiceIdentityMatch
    fun deleteVoicePrint(profileId: String)
}

class NotInstalledVoiceIdentityEngine : LocalVoiceIdentityEngine {
    override val engineId: String = "not-installed"
    override val isReady: Boolean = false

    override fun enroll(profile: PersonProfile, pcm16Samples: List<ShortArray>): Boolean = false

    override fun identify(
        pcm16: ShortArray,
        profiles: List<PersonProfile>,
    ): VoiceIdentityMatch = VoiceIdentityMatch(profile = null, confidence = 0f)

    override fun deleteVoicePrint(profileId: String) = Unit
}

class PersonalAddressPolicy {
    fun selectIdentity(matches: List<VoiceIdentityMatch>): PersonProfile? = matches
        .filter(VoiceIdentityMatch::isRecognized)
        .sortedWith(
            compareByDescending<VoiceIdentityMatch> { it.confidence }
                .thenByDescending { it.profile?.isPrimaryOwner == true },
        )
        .firstOrNull()
        ?.profile

    fun greeting(match: VoiceIdentityMatch): String =
        if (match.isRecognized) {
            "Рад тебя слышать, ${match.profile?.displayName}."
        } else {
            "Привет! Я пока не уверен, кто говорит. Представься, пожалуйста."
        }
}
