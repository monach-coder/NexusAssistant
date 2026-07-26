/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.discovery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class NearbyDiscoveryPolicyTest {
    private val policy = NearbyDiscoveryPolicy()
    private val monument = NearbyPlace(
        placeId = "monument-1",
        name = "памятник исследователю",
        category = PlaceCategory.MONUMENT,
        distanceMeters = 55f,
        childSafeConfidence = 0.96f,
        sourceIds = listOf("wikidata:Q1"),
    )

    @Test
    fun offersNearbySafePlace() {
        val decision = assertIs<DiscoveryDecision.Offer>(
            policy.decide(listOf(monument), context()),
        )
        assertEquals(monument, decision.place)
    }

    @Test
    fun staysQuietAfterDailyLimit() {
        assertIs<DiscoveryDecision.StayQuiet>(
            policy.decide(
                listOf(monument),
                context(offersToday = NearbyDiscoveryPolicy.MAX_DAILY_OFFERS),
            ),
        )
    }

    @Test
    fun doesNotRepeatSamePlaceDuringCooldown() {
        assertIs<DiscoveryDecision.StayQuiet>(
            policy.decide(
                listOf(monument),
                context(
                    recentOffers = listOf(
                        PlaceOfferHistory(monument.placeId, NOW - 60_000L),
                    ),
                ),
            ),
        )
    }

    private fun context(
        offersToday: Int = 0,
        recentOffers: List<PlaceOfferHistory> = emptyList(),
    ) = DiscoveryContext(
        nowMillis = NOW,
        locationAccuracyMeters = 20f,
        offersToday = offersToday,
        recentOffers = recentOffers,
        childIsMovingFast = false,
    )

    private companion object {
        const val NOW = 2_000_000_000_000L
    }
}
