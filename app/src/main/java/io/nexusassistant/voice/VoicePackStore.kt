/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

import android.content.Context
import android.net.ConnectivityManager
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream

class VoicePackStore(context: Context) {
    private val appContext = context.applicationContext
    val packDirectory: File = File(appContext.filesDir, "local-models/$PACK_ID")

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
            "https://api.github.com/repos/monach-coder/NexusAssistant/releases/assets/490478694",
        )
        const val DOWNLOAD_SHA256 =
            "7f200769b2805024f8ac8875c2d0fbe4d538b8b4fa58e9b0e7ebe053c84e3326"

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
 * Downloads only a fixed, versioned model pack from our GitHub Release.
 *
 * The archive is verified before extraction, protected from path traversal,
 * and swapped into internal app storage only after every required file exists.
 */
class VoicePackInstaller private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val store = VoicePackStore(appContext)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nexus-voice-pack-installer").apply { isDaemon = true }
    }
    private val running = AtomicBoolean(false)
    private val listeners = CopyOnWriteArraySet<(VoicePackInstallState) -> Unit>()

    @Volatile
    var state: VoicePackInstallState =
        if (store.isInstalled) VoicePackInstallState.Installed
        else VoicePackInstallState.NotInstalled
        private set

    fun addListener(listener: (VoicePackInstallState) -> Unit) {
        listeners += listener
        listener(state)
    }

    fun removeListener(listener: (VoicePackInstallState) -> Unit) {
        listeners -= listener
    }

    fun install(allowMetered: Boolean = false) {
        if (store.isInstalled) {
            publish(VoicePackInstallState.Installed)
            return
        }
        if (!allowMetered && appContext.getSystemService(ConnectivityManager::class.java)
                .isActiveNetworkMetered
        ) {
            publish(
                VoicePackInstallState.Failed(
                    "Подключись к Wi‑Fi: пакет русского голоса занимает около 140 МБ.",
                ),
            )
            return
        }
        if (!running.compareAndSet(false, true)) return

        worker.execute {
            val download = File(appContext.cacheDir, "${VoicePackStore.PACK_ID}.download")
            val modelsRoot = requireNotNull(store.packDirectory.parentFile)
            val staging = File(modelsRoot, ".${VoicePackStore.PACK_ID}.staging")
            val backup = File(modelsRoot, ".${VoicePackStore.PACK_ID}.backup")
            try {
                modelsRoot.mkdirs()
                downloadPack(download)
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
        }
    }

    private fun downloadPack(output: File) {
        val failures = mutableListOf<String>()
        for (url in VoicePackStore.DOWNLOAD_URLS) {
            try {
                downloadFrom(url, output)
                return
            } catch (error: Throwable) {
                output.delete()
                failures += "${URL(url).host}: ${error.message ?: error.javaClass.simpleName}"
            }
        }
        error(
            "Не удалось найти сервер голосового пакета. Проверь Wi‑Fi, VPN и настройку " +
                "«Частный DNS», затем повтори. ${failures.joinToString(" · ")}",
        )
    }

    private fun downloadFrom(url: String, output: File) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = true
            connection.connectTimeout = 20_000
            connection.readTimeout = 45_000
            connection.setRequestProperty("User-Agent", "NexusAssistant/${VoicePackStore.PACK_ID}")
            connection.setRequestProperty("Accept", "application/octet-stream")
            connection.connect()
            check(connection.responseCode in 200..299) {
                "сервер ответил кодом ${connection.responseCode}"
            }
            val total = connection.contentLengthLong.takeIf { it > 0 }
                ?: VoicePackStore.DOWNLOAD_SIZE_BYTES
            var received = 0L
            var lastPercent = -1
            BufferedInputStream(connection.inputStream).use { input ->
                BufferedOutputStream(FileOutputStream(output)).use { file ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        file.write(buffer, 0, count)
                        received += count
                        val percent = ((received * 100) / total).toInt().coerceIn(0, 99)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            publish(VoicePackInstallState.Downloading(percent))
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun verifySha256(file: File) {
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
        check(actual == VoicePackStore.DOWNLOAD_SHA256) {
            "Проверка целостности не пройдена. Пакет удалён."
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
        @Volatile
        private var instance: VoicePackInstaller? = null

        fun get(context: Context): VoicePackInstaller =
            instance ?: synchronized(this) {
                instance ?: VoicePackInstaller(context).also { instance = it }
            }
    }
}
