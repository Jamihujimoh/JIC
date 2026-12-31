package com.example.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware-backed Android Keystore AES-256-GCM encryption wrapper for session tokens,
 * device credentials, and identity keys. Zero hardcoded keys, zero plaintext token storage.
 */
class SecureCredentialStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val keyStore: KeyStore? = runCatching {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    }.getOrNull()

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = keyStore ?: error("AndroidKeyStore unavailable")
        if (!ks.containsAlias(MASTER_KEY_ALIAS)) {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            generator.init(spec)
            generator.generateKey()
        }
        return (ks.getEntry(MASTER_KEY_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
    }

    private val memoryFallback = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun putSecret(key: String, value: String?) {
        if (value == null) {
            memoryFallback.remove(key)
            prefs.edit().remove(key).apply()
            return
        }
        memoryFallback[key] = value
        runCatching {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(value.toByteArray(StandardCharsets.UTF_8))
            val packed = ByteBuffer.allocate(4 + iv.size + ciphertext.size)
                .putInt(iv.size)
                .put(iv)
                .put(ciphertext)
                .array()
            prefs.edit().putString(key, Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
        }
    }

    fun getSecret(key: String): String? {
        memoryFallback[key]?.let { return it }
        val encoded = prefs.getString(key, null) ?: return null
        return runCatching {
            val packed = Base64.decode(encoded, Base64.NO_WRAP)
            val buf = ByteBuffer.wrap(packed)
            val ivLen = buf.int
            if (ivLen !in 12..16) return null
            val iv = ByteArray(ivLen)
            buf.get(iv)
            val ciphertext = ByteArray(buf.remaining())
            buf.get(ciphertext)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
        }.getOrNull()
    }

    fun clearSession() {
        listOf(KEY_AUTH_TOKEN, KEY_USER_ID, KEY_USER_EMAIL, KEY_USER_NAME).forEach {
            memoryFallback.remove(it)
        }
        prefs.edit()
            .remove(KEY_AUTH_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_USER_EMAIL)
            .remove(KEY_USER_NAME)
            .apply()
    }

    fun clearAll() {
        memoryFallback.clear()
        prefs.edit().clear().apply()
    }

    var authToken: String?
        get() = getSecret(KEY_AUTH_TOKEN)
        set(value) = putSecret(KEY_AUTH_TOKEN, value)

    var userId: String?
        get() = getSecret(KEY_USER_ID)
        set(value) = putSecret(KEY_USER_ID, value)

    var userEmail: String?
        get() = getSecret(KEY_USER_EMAIL)
        set(value) = putSecret(KEY_USER_EMAIL, value)

    var userName: String?
        get() = getSecret(KEY_USER_NAME)
        set(value) = putSecret(KEY_USER_NAME, value)

    var deviceId: String?
        get() = getSecret(KEY_DEVICE_ID)
        set(value) = putSecret(KEY_DEVICE_ID, value)

    var deviceCode: String?
        get() = getSecret(KEY_DEVICE_CODE)
        set(value) = putSecret(KEY_DEVICE_CODE, value)

    var devicePublicKeyBase64: String?
        get() = getSecret(KEY_IDENTITY_PUB)
        set(value) = putSecret(KEY_IDENTITY_PUB, value)

    var devicePrivateKeyBase64: String?
        get() = getSecret(KEY_IDENTITY_PRIV)
        set(value) = putSecret(KEY_IDENTITY_PRIV, value)

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "jic_master_aes_gcm_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "jic_secure_store"

        private const val KEY_AUTH_TOKEN = "auth_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_USER_EMAIL = "user_email"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_CODE = "device_code"
        private const val KEY_IDENTITY_PUB = "identity_pub"
        private const val KEY_IDENTITY_PRIV = "identity_priv"
    }
}

/**
 * Cryptographic primitives for JIC device identity & ephemeral tunnel session encryption.
 * Uses ECDH P-256 + HKDF-SHA256 + AES-256-GCM (supported natively on Android API 24+ across
 * both arm64-v8a and armeabi-v7a with zero external native library dependencies).
 */
object TunnelCrypto {
    private const val CURVE_NAME = "secp256r1"
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128
    private val random = SecureRandom()

    fun generateEcdhKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec(CURVE_NAME), random)
        return kpg.generateKeyPair()
    }

    fun encodePublicKey(publicKey: PublicKey): String =
        Base64.encodeToString(publicKey.encoded, Base64.NO_WRAP)

    fun decodePublicKey(encoded: String): PublicKey {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        return KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    }

    fun publicKeyFingerprint(publicKeyBase64: String): String {
        if (publicKeyBase64.isBlank()) return "Not generated"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(publicKeyBase64.toByteArray(StandardCharsets.UTF_8))
        return digest.take(8).joinToString(":") { "%02X".format(it) }
    }

    fun deriveSessionKey(
        localPrivateKey: PrivateKey,
        remotePublicKey: PublicKey,
        sessionSalt: String
    ): SecretKey {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(localPrivateKey)
        agreement.doPhase(remotePublicKey, true)
        val sharedSecret = agreement.generateSecret()
        val okm = hkdfSha256(
            ikm = sharedSecret,
            salt = sessionSalt.toByteArray(StandardCharsets.UTF_8),
            info = "JIC-TUNNEL-AES256GCM-v1".toByteArray(StandardCharsets.UTF_8),
            length = 32
        )
        return SecretKeySpec(okm, "AES")
    }

    fun deriveSymmetricKeyFromToken(sessionId: String, relayToken: String): SecretKey {
        val okm = hkdfSha256(
            ikm = "$sessionId:$relayToken".toByteArray(StandardCharsets.UTF_8),
            salt = "JIC-RELAY-SALT-v1".toByteArray(StandardCharsets.UTF_8),
            info = "JIC-TUNNEL-SESSION-KEY".toByteArray(StandardCharsets.UTF_8),
            length = 32
        )
        return SecretKeySpec(okm, "AES")
    }

    fun encryptFrame(key: SecretKey, plaintext: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        val nonce = ByteArray(NONCE_SIZE)
        random.nextBytes(nonce)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        val ct = cipher.doFinal(plaintext)
        return ByteBuffer.allocate(NONCE_SIZE + ct.size)
            .put(nonce)
            .put(ct)
            .array()
    }

    fun decryptFrame(key: SecretKey, packet: ByteArray, aad: ByteArray = ByteArray(0)): ByteArray {
        require(packet.size > NONCE_SIZE + 16) { "Encrypted frame too short" }
        val nonce = packet.copyOfRange(0, NONCE_SIZE)
        val ct = packet.copyOfRange(NONCE_SIZE, packet.size)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
        if (aad.isNotEmpty()) cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prkMac = Mac.getInstance("HmacSHA256")
        prkMac.init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
        val prk = prkMac.doFinal(ikm)

        val expandMac = Mac.getInstance("HmacSHA256")
        expandMac.init(SecretKeySpec(prk, "HmacSHA256"))
        val result = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            expandMac.reset()
            expandMac.update(t)
            expandMac.update(info)
            expandMac.update(counter.toByte())
            t = expandMac.doFinal()
            val toCopy = minOf(t.size, length - offset)
            System.arraycopy(t, 0, result, offset, toCopy)
            offset += toCopy
            counter++
        }
        return result
    }
}

object InputValidators {
    private val emailRegex = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val deviceCodeRegex = Regex("^JIC-[A-Z0-9]{4}-[A-Z0-9]{4}$")

    fun isValidEmail(email: String): Boolean = emailRegex.matches(email.trim())
    fun isValidPassword(password: String): Boolean = password.length >= 8
    fun normalizeDeviceCode(raw: String): String {
        val cleaned = raw.trim().uppercase().replace(" ", "")
        return if (cleaned.startsWith("JIC://")) {
            cleaned.removePrefix("JIC://").substringBefore("?")
        } else cleaned
    }
    fun isValidDeviceCode(raw: String): Boolean = deviceCodeRegex.matches(normalizeDeviceCode(raw))

    fun isValidBackendUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return true
        return (trimmed.startsWith("https://") ||
            trimmed.startsWith("http://localhost") ||
            trimmed.startsWith("http://127.0.0.1") ||
            trimmed.startsWith("http://10.0.2.2"))
    }
}
