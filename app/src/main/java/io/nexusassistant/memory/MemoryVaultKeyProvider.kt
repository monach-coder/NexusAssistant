/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.memory

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The memory vault uses a portable random data key. Android Keystore wraps that
 * key for this device, instead of making the memory ciphertext itself depend on
 * a hardware-only key. A future sync layer can re-wrap the same vault key with
 * a child-family recovery key without exposing plaintext to the server.
 */
internal class MemoryVaultKeyProvider(context: Context) {
    private val wrappedKeyFile = File(context.noBackupFilesDir, WRAPPED_KEY_FILE)

    @Synchronized
    fun vaultKey(): SecretKey {
        val bytes = if (wrappedKeyFile.exists()) unwrapKey() else createAndWrapKey()
        require(bytes.size == VAULT_KEY_BYTES) { "Invalid memory vault key" }
        return SecretKeySpec(bytes, KeyProperties.KEY_ALGORITHM_AES)
    }

    private fun createAndWrapKey(): ByteArray {
        val vaultKey = ByteArray(VAULT_KEY_BYTES).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, deviceWrappingKey())
        val wrapped = cipher.doFinal(vaultKey)
        FileOutputStream(wrappedKeyFile).use { output ->
            DataOutputStream(output).use { data ->
                data.writeInt(KEY_FILE_VERSION)
                data.writeByte(cipher.iv.size)
                data.write(cipher.iv)
                data.write(wrapped)
                data.flush()
                output.fd.sync()
            }
        }
        return vaultKey
    }

    private fun unwrapKey(): ByteArray {
        val bytes = FileInputStream(wrappedKeyFile).use { it.readBytes() }
        val input = DataInputStream(ByteArrayInputStream(bytes))
        require(input.readInt() == KEY_FILE_VERSION) { "Unsupported vault key version" }
        val ivSize = input.readUnsignedByte()
        require(ivSize in 12..32) { "Invalid vault key IV" }
        val iv = ByteArray(ivSize).also(input::readFully)
        val cipherText = ByteArray(input.available()).also(input::readFully)
        val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, deviceWrappingKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherText)
    }

    private fun deviceWrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        (keyStore.getKey(DEVICE_KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE).run {
            init(
                KeyGenParameterSpec.Builder(
                    DEVICE_KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val DEVICE_KEY_ALIAS = "nexus_memory_device_wrap_v1"
        const val WRAPPED_KEY_FILE = "nexus-memory-key.bin"
        const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_FILE_VERSION = 1
        const val VAULT_KEY_BYTES = 32
    }
}
