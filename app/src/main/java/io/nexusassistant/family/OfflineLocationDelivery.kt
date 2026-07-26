/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.family

enum class LocationDeliveryChannel {
    ONLINE_E2E_RELAY,
    ENCRYPTED_SMS,
    DIRECT_BLUETOOTH,
    WIFI_DIRECT,
    BLIND_NEXUS_RELAY,
    ENCRYPTED_LOCAL_QUEUE,
}

data class DeliveryAvailability(
    val internetAvailable: Boolean,
    val smsAvailable: Boolean,
    val pairedGuardianNearbyByBluetooth: Boolean,
    val pairedGuardianNearbyByWifiDirect: Boolean,
    val optedInNexusRelayNearby: Boolean,
)

data class DeliveryPlan(
    val primary: LocationDeliveryChannel,
    val fallbacks: List<LocationDeliveryChannel>,
)

/**
 * Every channel receives EncryptedChildLocationPacket only. SMS, nearby
 * devices and relays must never receive a plaintext ChildLocationSample.
 */
class OfflineLocationDeliveryPolicy {
    fun plan(availability: DeliveryAvailability): DeliveryPlan {
        val available = buildList {
            if (availability.internetAvailable) {
                add(LocationDeliveryChannel.ONLINE_E2E_RELAY)
            }
            if (availability.smsAvailable) {
                add(LocationDeliveryChannel.ENCRYPTED_SMS)
            }
            if (availability.pairedGuardianNearbyByWifiDirect) {
                add(LocationDeliveryChannel.WIFI_DIRECT)
            }
            if (availability.pairedGuardianNearbyByBluetooth) {
                add(LocationDeliveryChannel.DIRECT_BLUETOOTH)
            }
            if (availability.optedInNexusRelayNearby) {
                add(LocationDeliveryChannel.BLIND_NEXUS_RELAY)
            }
            add(LocationDeliveryChannel.ENCRYPTED_LOCAL_QUEUE)
        }
        return DeliveryPlan(
            primary = available.first(),
            fallbacks = available.drop(1),
        )
    }
}

data class OfflineDeliveryReceipt(
    val packetSequence: Long,
    val channel: LocationDeliveryChannel,
    val acceptedAtMillis: Long,
)

interface OfflineFamilyLocationTransport {
    val channel: LocationDeliveryChannel

    /**
     * Implementations receive only an already E2E-encrypted packet. A blind
     * relay may cache it until online, but must delete it no later than the
     * route's 24-hour retention deadline.
     */
    suspend fun deliver(packet: EncryptedChildLocationPacket): OfflineDeliveryReceipt?
}
