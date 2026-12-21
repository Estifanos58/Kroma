package com.example.data.repository

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredCommunitySession(
    val accessToken: String,
    val refreshToken: String?,
    val userId: String?,
    val email: String?,
    val displayName: String?,
    val role: String,
    val expiresAtEpochMs: Long?,
)

interface SessionTokenStore {
    fun save(session: StoredCommunitySession)
    fun load(): StoredCommunitySession?
    fun clear()
}

class InMemorySessionTokenStore : SessionTokenStore {
    @Volatile
    private var current: StoredCommunitySession? = null
    override fun save(session: StoredCommunitySession) {
        current = session
    }
    override fun load(): StoredCommunitySession? = current
    override fun clear() {
        current = null
    }
}

/**
 * Android Keystore AES-256-GCM encrypted token store.
 * Tokens are encrypted with a hardware/Keystore-backed non-exportable key before being stored
 * in MODE_PRIVATE SharedPreferences, ensuring zero plaintext tokens touch disk.
 */
class EncryptedSessionTokenStore(context: Context) : SessionTokenStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun save(session: StoredCommunitySession) {
        runCatching {
            val payload = JSONObject()
                .put("accessToken", session.accessToken)
                .put("refreshToken", session.refreshToken ?: JSONObject.NULL)
                .put("userId", session.userId ?: JSONObject.NULL)
                .put("email", session.email ?: JSONObject.NULL)
                .put("displayName", session.displayName ?: JSONObject.NULL)
                .put("role", session.role)
                .put("expiresAtEpochMs", session.expiresAtEpochMs ?: JSONObject.NULL)
                .toString()
                .toByteArray(Charsets.UTF_8)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(payload)
            val combined = ByteArray(1 + iv.size + ciphertext.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
            prefs.edit().putString(KEY_BLOB, Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
        }.onFailure {
            clear()
        }
    }

    override fun load(): StoredCommunitySession? {
        val encoded = prefs.getString(KEY_BLOB, null) ?: return null
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) error("Invalid blob")
            val ivLen = combined[0].toInt() and 0xFF
            if (ivLen <= 0 || combined.size <= 1 + ivLen) error("Invalid IV length")
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plain = cipher.doFinal(ciphertext).toString(Charsets.UTF_8)
            val obj = JSONObject(plain)
            val access = obj.optString("accessToken").takeIf { it.isNotBlank() } ?: return@runCatching null
            StoredCommunitySession(
                accessToken = access,
                refreshToken = obj.optString("refreshToken").takeIf { it.isNotBlank() && it != "null" },
                userId = obj.optString("userId").takeIf { it.isNotBlank() && it != "null" },
                email = obj.optString("email").takeIf { it.isNotBlank() && it != "null" },
                displayName = obj.optString("displayName").takeIf { it.isNotBlank() && it != "null" },
                role = obj.optString("role", "user").ifBlank { "user" },
                expiresAtEpochMs = if (obj.isNull("expiresAtEpochMs")) null else obj.optLong("expiresAtEpochMs"),
            )
        }.onFailure {
            // Corrupt/invalidated key blob — clear safely so user can sign in cleanly
            clear()
        }.getOrNull()
    }

    override fun clear() {
        prefs.edit().remove(KEY_BLOB).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).run {
            init(spec)
            generateKey()
        }
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "kroma_community_session_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val PREFS_NAME = "kroma_secure_session"
        const val KEY_BLOB = "encrypted_session_blob"
    }
}
