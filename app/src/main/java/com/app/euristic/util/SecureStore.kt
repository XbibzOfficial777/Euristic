package com.app.euristic.util

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Small AES-GCM secret store backed by Android Keystore (login cookies/tokens). */
class SecureStore(context: Context) {
    private val dir = File(context.filesDir, "secrets").apply { mkdirs() }

    // Cached: key() used to reload the AndroidKeyStore (IPC + entry
    // fetch) on EVERY get/put, and startup reads several secrets.
    // Callers must still keep get/put off the main thread (file IO +
    // cipher); this only removes the repeated keystore round-trip.
    @Volatile private var cachedKey: SecretKey? = null

    private fun key(): SecretKey {
        cachedKey?.let { return it }
        return synchronized(this) {
            cachedKey?.let { return@synchronized it }
            loadOrCreateKey().also { cachedKey = it }
        }
    }

    private fun loadOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    /**
     * True only once the secret is durably in place. Writes a temp file in
     * the same directory and renames it over the target, so a crash or IO
     * error mid-write leaves the previous secret intact instead of a
     * truncated one; failures return false, never silently claim success.
     */
    fun put(name: String, value: String): Boolean {
        var temp: File? = null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val payload = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
            dir.mkdirs()
            // Unique temp: concurrent puts must not share a scratch file.
            val tmp = File.createTempFile("put-", ".tmp", dir).also { temp = it }
            tmp.writeText(payload)
            tmp.renameTo(File(dir, "$name.secret"))
        } catch (e: Exception) {
            false
        } finally {
            // No-op after a successful rename (path already moved);
            // removes the scratch file on every failure path.
            temp?.delete()
        }
    }

    fun get(name: String): String? = runCatching {
        val file = File(dir, "$name.secret")
        if (!file.exists()) return null
        val parts = file.readText().split(":", limit = 2)
        if (parts.size != 2) return null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()

    fun remove(name: String) {
        File(dir, "$name.secret").delete()
    }

    fun has(name: String): Boolean = !get(name).isNullOrBlank()

    private companion object { const val ALIAS = "euristic_secrets" }
}
