package com.volam.cloneandroid.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class SecretBox(private val dataDir: File) {
    private val prefix = "enc:v1:"
    private val keyAlias = "dstk_clone_db_master_v1"
    private val cipherTransform = "AES/GCM/NoPadding"
    private val gcmTagBits = 128

    @Volatile
    private var cachedKey: SecretKey? = null

    private fun getOrCreateKey(): SecretKey {
        cachedKey?.let { return it }
        synchronized(this) {
            cachedKey?.let { return it }
            val created = tryAndroidKeyStore() ?: loadOrCreateFileKey()
            cachedKey = created
            return created
        }
    }

    private fun tryAndroidKeyStore(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            val existing = ks.getKey(keyAlias, null) as? SecretKey
            if (existing != null) return existing
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            gen.init(spec)
            gen.generateKey()
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadOrCreateFileKey(): SecretKey {
        if (!dataDir.exists()) dataDir.mkdirs()
        val keyFile = File(dataDir, ".master.key")
        if (keyFile.exists()) {
            try {
                val raw = Base64.getDecoder().decode(keyFile.readText(Charsets.UTF_8).trim())
                if (raw.size == 32) return SecretKeySpec(raw, "AES")
            } catch (_: Throwable) {}
        }
        val raw = ByteArray(32)
        SecureRandom().nextBytes(raw)
        keyFile.writeText(Base64.getEncoder().encodeToString(raw), Charsets.UTF_8)
        try {
            keyFile.setReadable(false, false)
            keyFile.setReadable(true, true)
            keyFile.setWritable(false, false)
            keyFile.setWritable(true, true)
        } catch (_: Throwable) {}
        return SecretKeySpec(raw, "AES")
    }

    fun isEncrypted(value: String?): Boolean = !value.isNullOrEmpty() && value.startsWith(prefix)

    fun encrypt(plain: String?): String {
        if (plain.isNullOrEmpty()) return ""
        if (isEncrypted(plain)) return plain
        return try {
            val cipher = Cipher.getInstance(cipherTransform)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            val enc = Base64.getEncoder()
            "$prefix${enc.encodeToString(iv)}:${enc.encodeToString(ct)}"
        } catch (_: Throwable) {
            plain
        }
    }

    fun decrypt(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        if (!isEncrypted(value)) return value
        return try {
            val parts = value.removePrefix(prefix).split(":")
            if (parts.size != 2) return ""
            val dec = Base64.getDecoder()
            val iv = dec.decode(parts[0])
            val ct = dec.decode(parts[1])
            val cipher = Cipher.getInstance(cipherTransform)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(gcmTagBits, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }
}
