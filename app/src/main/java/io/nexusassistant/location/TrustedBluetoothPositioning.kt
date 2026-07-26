/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.location

import kotlin.math.max

/**
 * A nearby phone can be a positioning fallback only when it explicitly
 * participates in Nexus, proves a trusted key and sends a fresh coordinate.
 * An ordinary Bluetooth address is never a location anchor.
 */
data class TrustedBluetoothAnchor(
    val rotatingSessionId: String,
    val anchorDeviceId: String,
    val latitude: Double,
    val longitude: Double,
    val anchorAccuracyMeters: Float,
    val estimatedDistanceMeters: Float,
    val observedAtMillis: Long,
    val signatureVerified: Boolean,
    val consentTokenValid: Boolean,
)

sealed interface CooperativePositioningDecision {
    data class UseAsFallback(val snapshot: DeviceLocationSnapshot) :
        CooperativePositioningDecision

    data class Ignore(val reason: String) : CooperativePositioningDecision
}

class TrustedBluetoothPositioningPolicy {
    fun evaluate(
        anchor: TrustedBluetoothAnchor,
        nowMillis: Long,
    ): CooperativePositioningDecision {
        if (!anchor.signatureVerified || !anchor.consentTokenValid) {
            return CooperativePositioningDecision.Ignore("untrusted_or_no_consent")
        }
        if (anchor.rotatingSessionId.length < 16) {
            return CooperativePositioningDecision.Ignore("non_private_identifier")
        }
        if (nowMillis - anchor.observedAtMillis !in 0L..MAX_ANCHOR_AGE_MILLIS) {
            return CooperativePositioningDecision.Ignore("stale_anchor")
        }
        if (
            anchor.anchorAccuracyMeters !in 0f..MAX_ANCHOR_ACCURACY_METERS ||
            anchor.estimatedDistanceMeters !in 0f..MAX_RELAY_DISTANCE_METERS
        ) {
            return CooperativePositioningDecision.Ignore("insufficient_accuracy")
        }
        val conservativeAccuracy = anchor.anchorAccuracyMeters +
            max(MIN_DISTANCE_UNCERTAINTY_METERS, anchor.estimatedDistanceMeters)
        return CooperativePositioningDecision.UseAsFallback(
            DeviceLocationSnapshot(
                latitude = anchor.latitude,
                longitude = anchor.longitude,
                accuracyMeters = conservativeAccuracy,
                observedAtMillis = anchor.observedAtMillis,
                provider = "trusted_bluetooth_relay",
                possibleSignals = setOf(PositioningSignal.TRUSTED_BLUETOOTH_RELAY),
            ),
        )
    }

    companion object {
        const val MAX_ANCHOR_AGE_MILLIS = 60_000L
        const val MAX_ANCHOR_ACCURACY_METERS = 100f
        const val MAX_RELAY_DISTANCE_METERS = 50f
        const val MIN_DISTANCE_UNCERTAINTY_METERS = 5f
    }
}
