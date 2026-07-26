/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

internal enum class DownloadWriteMode {
    RESTART,
    APPEND,
    COMPLETE,
}

internal fun decideDownloadWriteMode(
    existingBytes: Long,
    expectedBytes: Long,
    responseCode: Int,
): DownloadWriteMode {
    require(existingBytes >= 0L)
    require(expectedBytes > 0L)

    return when {
        existingBytes == expectedBytes && responseCode == HTTP_RANGE_NOT_SATISFIABLE ->
            DownloadWriteMode.COMPLETE
        responseCode == HTTP_PARTIAL && existingBytes in 1 until expectedBytes ->
            DownloadWriteMode.APPEND
        responseCode in 200..299 ->
            DownloadWriteMode.RESTART
        else -> error("сервер ответил кодом $responseCode")
    }
}

private const val HTTP_PARTIAL = 206
private const val HTTP_RANGE_NOT_SATISFIABLE = 416
