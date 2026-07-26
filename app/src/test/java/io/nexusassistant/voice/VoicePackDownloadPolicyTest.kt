/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VoicePackDownloadPolicyTest {
    @Test
    fun `partial response appends to saved bytes`() {
        assertEquals(
            DownloadWriteMode.APPEND,
            decideDownloadWriteMode(
                existingBytes = 50L,
                expectedBytes = 100L,
                responseCode = 206,
            ),
        )
    }

    @Test
    fun `full response safely restarts when server ignores range`() {
        assertEquals(
            DownloadWriteMode.RESTART,
            decideDownloadWriteMode(
                existingBytes = 50L,
                expectedBytes = 100L,
                responseCode = 200,
            ),
        )
    }

    @Test
    fun `range error accepts an already complete file`() {
        assertEquals(
            DownloadWriteMode.COMPLETE,
            decideDownloadWriteMode(
                existingBytes = 100L,
                expectedBytes = 100L,
                responseCode = 416,
            ),
        )
    }

    @Test
    fun `server error does not touch saved bytes`() {
        assertFailsWith<IllegalStateException> {
            decideDownloadWriteMode(
                existingBytes = 50L,
                expectedBytes = 100L,
                responseCode = 503,
            )
        }
    }
}
