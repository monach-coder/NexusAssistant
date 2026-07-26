/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.discovery

data class PlaceOfferHistory(
    val placeId: String,
    val lastOfferedAtMillis: Long,
)

data class DiscoveryContext(
    val nowMillis: Long,
    val locationAccuracyMeters: Float,
    val offersToday: Int,
    val recentOffers: List<PlaceOfferHistory>,
    val childIsMovingFast: Boolean,
)

sealed interface DiscoveryDecision {
    data class Offer(val place: NearbyPlace, val phrase: String) : DiscoveryDecision
    data object StayQuiet : DiscoveryDecision
}

class NearbyDiscoveryPolicy {
    fun decide(
        candidates: List<NearbyPlace>,
        context: DiscoveryContext,
    ): DiscoveryDecision {
        if (context.locationAccuracyMeters > MAX_LOCATION_ACCURACY_METERS) {
            return DiscoveryDecision.StayQuiet
        }
        if (context.offersToday >= MAX_DAILY_OFFERS || context.childIsMovingFast) {
            return DiscoveryDecision.StayQuiet
        }

        val candidate = candidates
            .asSequence()
            .filter { it.distanceMeters <= offerRadius(it.category) }
            .filter { it.childSafeConfidence >= MIN_CHILD_SAFE_CONFIDENCE }
            .filterNot { place ->
                context.recentOffers.any { history ->
                    history.placeId == place.placeId &&
                        context.nowMillis - history.lastOfferedAtMillis < PLACE_COOLDOWN_MILLIS
                }
            }
            .sortedWith(
                compareBy<NearbyPlace>(NearbyPlace::distanceMeters)
                    .thenByDescending(NearbyPlace::childSafeConfidence),
            )
            .firstOrNull()
            ?: return DiscoveryDecision.StayQuiet

        return DiscoveryDecision.Offer(
            place = candidate,
            phrase = "Рядом ${candidate.name}. Хочешь, расскажу интересные факты?",
        )
    }

    private fun offerRadius(category: PlaceCategory): Float = when (category) {
        PlaceCategory.MONUMENT, PlaceCategory.MEMORIAL -> 90f
        PlaceCategory.ARCHITECTURE, PlaceCategory.MUSEUM -> 120f
        PlaceCategory.ARCHAEOLOGY, PlaceCategory.NATURE, PlaceCategory.SCIENCE -> 150f
    }

    companion object {
        const val MAX_DAILY_OFFERS = 4
        const val MIN_CHILD_SAFE_CONFIDENCE = 0.85f
        const val MAX_LOCATION_ACCURACY_METERS = 80f
        const val PLACE_COOLDOWN_MILLIS = 7L * 24L * 60L * 60L * 1_000L
    }
}
