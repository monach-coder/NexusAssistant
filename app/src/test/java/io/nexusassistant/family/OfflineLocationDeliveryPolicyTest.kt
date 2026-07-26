/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.family

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OfflineLocationDeliveryPolicyTest {
    private val policy = OfflineLocationDeliveryPolicy()

    @Test
    fun encryptedSmsIsPreferredWhenInternetIsMissing() {
        val plan = policy.plan(
            DeliveryAvailability(
                internetAvailable = false,
                smsAvailable = true,
                pairedGuardianNearbyByBluetooth = false,
                pairedGuardianNearbyByWifiDirect = false,
                optedInNexusRelayNearby = false,
            ),
        )

        assertEquals(LocationDeliveryChannel.ENCRYPTED_SMS, plan.primary)
        assertTrue(LocationDeliveryChannel.ENCRYPTED_LOCAL_QUEUE in plan.fallbacks)
    }

    @Test
    fun blindRelayCanCarryCiphertextWithoutInternet() {
        val plan = policy.plan(
            DeliveryAvailability(
                internetAvailable = false,
                smsAvailable = false,
                pairedGuardianNearbyByBluetooth = false,
                pairedGuardianNearbyByWifiDirect = false,
                optedInNexusRelayNearby = true,
            ),
        )

        assertEquals(LocationDeliveryChannel.BLIND_NEXUS_RELAY, plan.primary)
    }

    @Test
    fun ciphertextIsQueuedWhenEveryRadioChannelIsUnavailable() {
        val plan = policy.plan(
            DeliveryAvailability(
                internetAvailable = false,
                smsAvailable = false,
                pairedGuardianNearbyByBluetooth = false,
                pairedGuardianNearbyByWifiDirect = false,
                optedInNexusRelayNearby = false,
            ),
        )

        assertEquals(LocationDeliveryChannel.ENCRYPTED_LOCAL_QUEUE, plan.primary)
    }
}
