/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.identity

/**
 * Metadata-only registry for the foundation flow.
 *
 * Nothing is persisted until encrypted storage and parent-controlled deletion
 * are connected. This avoids silently writing child biometric metadata before
 * the consent screen exists.
 */
class VoiceProfileRegistry {
    private val profiles = mutableListOf<PersonProfile>()

    fun profiles(): List<PersonProfile> = profiles.toList()

    fun primaryOwner(): PersonProfile? = profiles.firstOrNull(PersonProfile::isPrimaryOwner)

    fun setPrimaryChild(displayName: String): PersonProfile {
        profiles.removeAll(PersonProfile::isPrimaryOwner)
        return PersonProfile(
            profileId = "owner-child",
            displayName = displayName.trim(),
            relationship = "главный владелец",
            role = PersonRole.OWNER_CHILD,
            voiceEnrolled = false,
        ).also(profiles::add)
    }

    fun prepareIntroduction(introduction: Introduction): PersonProfile = PersonProfile(
        profileId = "pending-${introduction.displayName.lowercase()}",
        displayName = introduction.displayName,
        relationship = introduction.relationship,
        role = introduction.role,
        voiceEnrolled = false,
    ).also { candidate ->
        profiles.removeAll { it.profileId == candidate.profileId }
        profiles += candidate
    }
}
