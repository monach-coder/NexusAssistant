/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.family

enum class SharingMode {
    OFF,
    CURRENT_LOCATION,
    SAFETY_TRACKING,
    EMERGENCY,
}

data class FamilyLocationSettings(
    val mode: SharingMode,
    val visibleDisclosureAccepted: Boolean,
    val trustedGuardians: List<TrustedGuardianDevice>,
)

data class SharingSchedule(
    val intervalMillis: Long,
    val retainOnServerMillis: Long,
    val requiresVisibleNotification: Boolean,
)

class FamilyLocationPolicy {
    fun schedule(settings: FamilyLocationSettings): SharingSchedule? {
        if (
            settings.mode == SharingMode.OFF ||
            !settings.visibleDisclosureAccepted ||
            settings.trustedGuardians.none { !it.revoked }
        ) {
            return null
        }
        return when (settings.mode) {
            SharingMode.OFF -> null
            SharingMode.CURRENT_LOCATION -> SharingSchedule(
                intervalMillis = 15L * 60L * 1_000L,
                retainOnServerMillis = LATEST_POINT_ONLY,
                requiresVisibleNotification = true,
            )
            SharingMode.SAFETY_TRACKING -> SharingSchedule(
                intervalMillis = 2L * 60L * 1_000L,
                retainOnServerMillis = ROUTE_RETENTION_MILLIS,
                requiresVisibleNotification = true,
            )
            SharingMode.EMERGENCY -> SharingSchedule(
                intervalMillis = 30L * 1_000L,
                retainOnServerMillis = ROUTE_RETENTION_MILLIS,
                requiresVisibleNotification = true,
            )
        }
    }

    fun canPair(request: GuardianPairingRequest, nowMillis: Long): Boolean =
        request.oneTimeCode.length >= 8 &&
            request.encryptionPublicKey.size >= 32 &&
            request.expiresAtMillis > nowMillis

    companion object {
        const val LATEST_POINT_ONLY = 0L
        const val ROUTE_RETENTION_MILLIS = 24L * 60L * 60L * 1_000L
    }
}
