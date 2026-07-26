/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

class VoicePackStore(context: Context) {
    private val appContext = context.applicationContext
    val packDirectory: File = File(appContext.filesDir, "local-models/$PACK_ID")
    val partialDownload: File =
        File(appContext.filesDir, "model-downloads/$PACK_ID.partial")

    val isInstalled: Boolean
        get() = File(packDirectory, "PACK_VERSION").readTextOrNull()?.trim() == PACK_ID &&
            REQUIRED_FILES.all { File(packDirectory, it).isFile }

    fun modelPath(relativePath: String): String =
        File(packDirectory, relativePath).absolutePath

    private fun File.readTextOrNull(): String? = runCatching(::readText).getOrNull()

    companion object {
        const val PACK_ID = "nexus-russian-voice-v1"
        const val DOWNLOAD_SIZE_BYTES = 146_185_675L
        val DOWNLOAD_URLS = listOf(
            "https://github.com/monach-coder/NexusAssistant/releases/download/" +
                "voice-pack-v1/nexus-russian-voice-v1.zip",
            "https://api.github.com/repos/monach-coder/NexusAssistant/releases/assets/490487984",
        )
        const val DOWNLOAD_SHA256 =
            "7821ad091ae86dff56c6dc5ce9e8fd9a3d0bcb68d586335774615ec8a9e7d2d4"

        val REQUIRED_FILES = listOf(
            "asr/silero_vad.onnx",
            "asr/encoder.int8.onnx",
            "asr/decoder.onnx",
            "asr/joiner.int8.onnx",
            "asr/tokens.txt",
            "tts/duration_predictor.int8.onnx",
            "tts/text_encoder.int8.onnx",
            "tts/vector_estimator.int8.onnx",
            "tts/vocoder.int8.onnx",
            "tts/tts.json",
            "tts/unicode_indexer.bin",
            "tts/voice.bin",
        )
    }
}

sealed interface VoicePackInstallState {
    data object NotInstalled : VoicePackInstallState
    data object Installed : VoicePackInstallState
    data class Downloading(val percent: Int) : VoicePackInstallState
    data object Verifying : VoicePackInstallState
    data object Installing : VoicePackInstallState
    data class Failed(val message: String) : VoicePackInstallState
}

/**
 * Coordinates a foreground download of one fixed, versioned model pack.
 *
 * The partial archive is kept in internal storage, resumed with HTTP Range,
 * verified before extraction, protected from path traversal, and swapped into
 * the final model directory only after every required file is present.
 */
class VoicePackInstaller private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val store = VoicePackStore(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val listeners = CopyOnWriteArraySet<(VoicePackInstallState) -> Unit>()

    @Volatile
    var state: VoicePackInstallState = initialState()
        private set

    fun addListener(listener: (VoicePackInstallState) -> Unit) {
        listeners += listener
        listener(state)
    }

    fun removeListener(listener: (VoicePackInstallState) -> Unit) {
        listeners -= listener
    }

    fun install(allowAnyNetwork: Boolean = false) {
        if (store.isInstalled) {
            publish(VoicePackInstallState.Installed)
            return
        }
        if (!canUseNetworkForVoicePack(allowAnyNetwork, isWifiConnected())) {
            publish(
                VoicePackInstallState.Failed(
                    "Wi‑Fi не подключён или скрыт настройками устройства. " +
                        "Подключись к Wi‑Fi либо выбери «Через любую сеть».",
                ),
            )
            return
        }

        val intent = Intent(appContext, VoicePackDownloadService::class.java)
            .setAction(VoicePackDownloadService.ACTION_DOWNLOAD)
            .putExtra(VoicePackDownloadService.EXTRA_ALLOW_ANY_NETWORK, allowAnyNetwork)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            appContext.startForegroundService(intent)
        } else {
            appContext.startService(intent)
        }
    }

    internal fun installInForeground(allowAnyNetwork: Boolean): VoicePackInstallState {
        if (store.isInstalled) {
            publish(VoicePackInstallState.Installed)
            return state
        }
        if (!running.compareAndSet(false, true)) return state

        val download = store.partialDownload
        val modelsRoot = requireNotNull(store.packDirectory.parentFile)
        val staging = File(modelsRoot, ".${VoicePackStore.PACK_ID}.staging")
        val backup = File(modelsRoot, ".${VoicePackStore.PACK_ID}.backup")
        try {
            check(canUseNetworkForVoicePack(allowAnyNetwork, isWifiConnected())) {
                "Wi‑Fi не подключён. Скачанная часть сохранена — подключись к Wi‑Fi " +
                    "либо выбери «Через любую сеть»."
            }
            modelsRoot.mkdirs()
            download.parentFile?.mkdirs()
            downloadPack(download, allowAnyNetwork)
            publish(VoicePackInstallState.Verifying)
            verifySha256(download)
            publish(VoicePackInstallState.Installing)

            staging.deleteRecursively()
            staging.mkdirs()
            extractSafely(download, staging)
            check(
                File(staging, "PACK_VERSION").readText().trim() ==
                    VoicePackStore.PACK_ID,
            ) { "У пакета неверная версия." }
            check(VoicePackStore.REQUIRED_FILES.all { File(staging, it).isFile }) {
                "В пакете не хватает файлов локального голоса."
            }

            backup.deleteRecursively()
            if (store.packDirectory.exists()) {
                check(store.packDirectory.renameTo(backup)) {
                    "Не удалось подготовить обновление голосового пакета."
                }
            }
            if (!staging.renameTo(store.packDirectory)) {
                backup.renameTo(store.packDirectory)
                error("Не удалось установить голосовой пакет.")
            }
            backup.deleteRecursively()
            download.delete()
            publish(VoicePackInstallState.Installed)
        } catch (error: Throwable) {
            staging.deleteRecursively()
            publish(
                VoicePackInstallState.Failed(
                    error.message ?: "Не получилось установить русский голос.",
                ),
            )
        } finally {
            running.set(false)
        }
        return state
    }

    private fun initialState(): VoicePackInstallState {
        if (store.isInstalled) return VoicePackInstallState.Installed
        val partialBytes = store.partialDownload.length()
        if (partialBytes <= 0L) return VoicePackInstallState.NotInstalled
        val percent = downloadPercent(partialBytes)
        return VoicePackInstallState.Failed(
            "Сохранено $percent% пакета. Нажми «Продолжить» — заново скачивать не придётся.",
        )
    }

    private fun isWifiConnected(): Boolean {
        val connectivity =
            appContext.getSystemService(ConnectivityManager::class.java)
        return connectivity.allNetworks.any { network ->
            val capabilities = connectivity.getNetworkCapabilities(network)
            capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }

    private fun downloadPack(output: File, allowAnyNetwork: Boolean) {
        if (output.length() == VoicePackStore.DOWNLOAD_SIZE_BYTES) return
        val failures = mutableListOf<String>()
        repeat(MAX_DOWNLOAD_ROUNDS) { round ->
            for (url in VoicePackStore.DOWNLOAD_URLS) {
                try {
                    downloadFrom(url, output, allowAnyNetwork)
                    check(output.length() == VoicePackStore.DOWNLOAD_SIZE_BYTES) {
                        "получено ${output.length()} из ${VoicePackStore.DOWNLOAD_SIZE_BYTES} байт"
                    }
                    return
                } catch (error: Throwable) {
                    failures += "${URL(url).host}: ${error.message ?: error.javaClass.simpleName}"
                }
            }
            if (round < MAX_DOWNLOAD_ROUNDS - 1) {
                Thread.sleep(RETRY_DELAYS_MS[round])
            }
        }
        error(
            "Загрузка прервалась, но уже скачанная часть сохранена. Проверь интернет, VPN и " +
                "«Частный DNS», затем нажми «Продолжить». ${failures.takeLast(2).joinToString(" · ")}",
        )
    }

    private fun downloadFrom(url: String, output: File, allowAnyNetwork: Boolean) {
        var existingBytes = output.length()
        if (existingBytes > VoicePackStore.DOWNLOAD_SIZE_BYTES) {
            output.delete()
            existingBytes = 0L
        }

        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 20_000
            connection.readTimeout = 45_000
            connection.setRequestProperty("User-Agent", "NexusAssistant/${VoicePackStore.PACK_ID}")
            connection.setRequestProperty("Accept", "application/octet-stream")
            if (existingBytes > 0L) {
                connection.setRequestProperty("Range", "bytes=$existingBytes-")
            }
            connection.connect()

            val mode = decideDownloadWriteMode(
                existingBytes = existingBytes,
                expectedBytes = VoicePackStore.DOWNLOAD_SIZE_BYTES,
                responseCode = connection.responseCode,
            )
            if (mode == DownloadWriteMode.COMPLETE) {
                publish(VoicePackInstallState.Downloading(99))
                return
            }

            val append = mode == DownloadWriteMode.APPEND
            if (!append) {
                existingBytes = 0L
            }
            var received = existingBytes
            var lastPercent = downloadPercent(received).coerceAtMost(99)
            publish(VoicePackInstallState.Downloading(lastPercent))

            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(output, append).use { rawFile ->
                    val file = BufferedOutputStream(rawFile)
                    try {
                        val buffer = ByteArray(128 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            check(
                                canUseNetworkForVoicePack(
                                    allowAnyNetwork,
                                    isWifiConnected(),
                                ),
                            ) {
                                "Wi‑Fi отключился. Скачанная часть сохранена. " +
                                    "Подключись снова либо выбери «Через любую сеть»."
                            }
                            file.write(buffer, 0, count)
                            received += count
                            val percent = downloadPercent(received).coerceAtMost(99)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                publish(VoicePackInstallState.Downloading(percent))
                            }
                        }
                        file.flush()
                        rawFile.fd.sync()
                    } finally {
                        file.close()
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadPercent(bytes: Long): Int =
        ((bytes.coerceAtLeast(0L) * 100L) / VoicePackStore.DOWNLOAD_SIZE_BYTES)
            .toInt()
            .coerceIn(0, 100)

    private fun verifySha256(file: File) {
        check(file.length() == VoicePackStore.DOWNLOAD_SIZE_BYTES) {
            "Пакет скачан не полностью. Сохранённая часть будет продолжена."
        }
        val digest = MessageDigest.getInstance("SHA-256")
        BufferedInputStream(file.inputStream()).use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != VoicePackStore.DOWNLOAD_SHA256) {
            file.delete()
            error(
                "Проверка целостности не пройдена. Неверный пакет удалён; " +
                    "безопасные модели и память не затронуты.",
            )
        }
    }

    private fun extractSafely(archive: File, destination: File) {
        val destinationPath = destination.canonicalFile.toPath()
        ZipInputStream(BufferedInputStream(archive.inputStream())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val relative = entry.name.removePrefix("russian-v1/")
                if (relative.isBlank()) continue
                val target = File(destination, relative).canonicalFile
                check(target.toPath().startsWith(destinationPath)) {
                    "Опасный путь внутри голосового пакета."
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    BufferedOutputStream(FileOutputStream(target)).use { output ->
                        zip.copyTo(output, 128 * 1024)
                    }
                }
                zip.closeEntry()
            }
        }
    }

    private fun publish(newState: VoicePackInstallState) {
        state = newState
        mainHandler.post {
            listeners.forEach { listener -> listener(newState) }
        }
    }

    companion object {
        private const val MAX_DOWNLOAD_ROUNDS = 3
        private val RETRY_DELAYS_MS = longArrayOf(1_500L, 4_000L)

        @Volatile
        private var instance: VoicePackInstaller? = null

        fun get(context: Context): VoicePackInstaller =
            instance ?: synchronized(this) {
                instance ?: VoicePackInstaller(context).also { instance = it }
            }
    }
}

internal fun canUseNetworkForVoicePack(
    allowAnyNetwork: Boolean,
    wifiConnected: Boolean,
): Boolean = allowAnyNetwork || wifiConnected
