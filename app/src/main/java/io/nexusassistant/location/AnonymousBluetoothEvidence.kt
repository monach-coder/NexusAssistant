/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.location

import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * Short-lived radio evidence for filtering implausible location jumps indoors.
 *
 * The platform Bluetooth identifier is accepted only at the ingestion
 * boundary. It is immediately transformed with a random in-memory session key
 * and is never stored, logged or transmitted.
 */
class AnonymousBluetoothEvidenceWindow(
    secureRandom: SecureRandom = SecureRandom(),
) {
    private val sessionKey = ByteArray(32).also(secureRandom::nextBytes)
    private val samples = ArrayDeque<AnonymousBluetoothSample>()

    fun observe(
        platformRadioIdentifier: String,
        rssiDbm: Int,
        observedAtMillis: Long,
    ) {
        require(platformRadioIdentifier.isNotBlank())
        samples.addLast(
            AnonymousBluetoothSample(
                sessionToken = tokenFor(platformRadioIdentifier),
                rssiDbm = rssiDbm.coerceIn(MIN_RSSI_DBM, MAX_RSSI_DBM),
                observedAtMillis = observedAtMillis,
            ),
        )
        prune(observedAtMillis)
    }

    fun evidence(nowMillis: Long): AnonymousBluetoothMotionEvidence {
        prune(nowMillis)
        val grouped = samples.groupBy { it.sessionToken }
        val stableSignals = grouped.values.count { observations ->
            if (observations.size < MIN_OBSERVATIONS_PER_SIGNAL) {
                false
            } else {
                val rssiValues = observations.map { it.rssiDbm }
                abs(rssiValues.max() - rssiValues.min()) <= STABLE_RSSI_SPREAD_DB
            }
        }
        return AnonymousBluetoothMotionEvidence(
            stableSignalCount = stableSignals,
            likelyStationary = stableSignals >= MIN_STABLE_SIGNALS,
            validUntilMillis = nowMillis + EVIDENCE_TTL_MILLIS,
        )
    }

    fun clear() {
        samples.clear()
        sessionKey.fill(0)
    }

    private fun prune(nowMillis: Long) {
        while (
            samples.firstOrNull()?.observedAtMillis?.let {
                nowMillis - it > SAMPLE_TTL_MILLIS
            } == true
        ) {
            samples.removeFirst()
        }
    }

    private fun tokenFor(platformRadioIdentifier: String): String {
        val digest = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(sessionKey, "HmacSHA256"))
            doFinal(platformRadioIdentifier.toByteArray(StandardCharsets.UTF_8))
        }
        return buildString(ANONYMOUS_TOKEN_BYTES * 2) {
            repeat(ANONYMOUS_TOKEN_BYTES) { index ->
                append(HEX[digest[index].toInt().ushr(4) and 0x0f])
                append(HEX[digest[index].toInt() and 0x0f])
            }
        }.also { digest.fill(0) }
    }

    private data class AnonymousBluetoothSample(
        val sessionToken: String,
        val rssiDbm: Int,
        val observedAtMillis: Long,
    )

    companion object {
        const val SAMPLE_TTL_MILLIS = 30_000L
        const val EVIDENCE_TTL_MILLIS = 5_000L
        const val MIN_STABLE_SIGNALS = 3
        const val MIN_OBSERVATIONS_PER_SIGNAL = 2
        const val STABLE_RSSI_SPREAD_DB = 6
        const val MIN_RSSI_DBM = -127
        const val MAX_RSSI_DBM = 20
        const val ANONYMOUS_TOKEN_BYTES = 12
        private const val HEX = "0123456789abcdef"
    }
}

/**
 * This is confidence evidence, never an absolute coordinate. A location fusion
 * layer may use it to reject a sudden GNSS jump while the radio environment is
 * stable, but must not invent latitude/longitude from anonymous phones.
 */
data class AnonymousBluetoothMotionEvidence(
    val stableSignalCount: Int,
    val likelyStationary: Boolean,
    val validUntilMillis: Long,
)
