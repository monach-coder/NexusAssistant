/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.discovery

import io.nexusassistant.location.DeviceLocationSnapshot

enum class PlaceCategory {
    MONUMENT,
    ARCHITECTURE,
    MUSEUM,
    MEMORIAL,
    ARCHAEOLOGY,
    NATURE,
    SCIENCE,
}

data class NearbyPlace(
    val placeId: String,
    val name: String,
    val category: PlaceCategory,
    val distanceMeters: Float,
    val childSafeConfidence: Float,
    val sourceIds: List<String>,
)

data class PlaceStory(
    val placeId: String,
    val title: String,
    val shortOffer: String,
    val ageAppropriateFacts: List<String>,
    val sourceUrls: List<String>,
)

interface NearbyPlaceProvider {
    val isReady: Boolean
    suspend fun nearby(location: DeviceLocationSnapshot, radiusMeters: Int): List<NearbyPlace>
}

interface ChildSafePlaceKnowledgeProvider {
    val isReady: Boolean
    suspend fun story(place: NearbyPlace, childAge: Int): PlaceStory?
}

class NotInstalledNearbyPlaceProvider : NearbyPlaceProvider {
    override val isReady: Boolean = false
    override suspend fun nearby(
        location: DeviceLocationSnapshot,
        radiusMeters: Int,
    ): List<NearbyPlace> = emptyList()
}

class NotInstalledPlaceKnowledgeProvider : ChildSafePlaceKnowledgeProvider {
    override val isReady: Boolean = false
    override suspend fun story(place: NearbyPlace, childAge: Int): PlaceStory? = null
}
