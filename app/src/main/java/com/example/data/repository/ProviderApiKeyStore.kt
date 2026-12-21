package com.example.data.repository

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.util.EnumMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class KeyedProviderType(
    val providerId: String,
    val prefKey: String,
    val displayName: String,
) {
    SMITHSONIAN("smithsonian", "smithsonian_api_key_blob", "Smithsonian Open Access"),
    EUROPEANA("europeana", "europeana_api_key_blob", "Europeana"),
}

data class ProviderApiKeysStatus(
    val smithsonianConfigured: Boolean = false,
    val europeanaConfigured: Boolean = false,
    val smithsonianHint: String? = null,
    val europeanaHint: String? = null,
) {
    fun isConfigured(provider: KeyedProviderType): Boolean = when (provider) {
        KeyedProviderType.SMITHSONIAN -> smithsonianConfigured
        KeyedProviderType.EUROPEANA -> europeanaConfigured
    }

    fun hintFor(provider: KeyedProviderType): String? = when (provider) {
        KeyedProviderType.SMITHSONIAN -> smithsonianHint
        KeyedProviderType.EUROPEANA -> europeanaHint
    }
}

interface ProviderApiKeyStore {
    val statusFlow: StateFlow<ProviderApiKeysStatus>
    fun getKey(provider: KeyedProviderType): String?
    fun setKey(provider: KeyedProviderType, rawKey: String): Boolean
    fun removeKey(provider: KeyedProviderType)
    fun hasKey(provider: KeyedProviderType): Boolean = !getKey(provider).isNullOrBlank()
}

internal fun maskProviderApiKeyHint(trimmedKey: String?): String? {
    val clean = trimmedKey?.trim().orEmpty()
    if (clean.isEmpty()) return null
    return if (clean.length >= 6) "••••${clean.takeLast(4)}" else "Configured"
}

class InMemoryProviderApiKeyStore(
    initialKeys: Map<KeyedProviderType, String> = emptyMap(),
) : ProviderApiKeyStore {
    private val lock = Any()
    private val keys = EnumMap<KeyedProviderType, String>(KeyedProviderType::class.java).apply {
        initialKeys.forEach { (provider, value) ->
            val trimmed = value.trim()
            if (trimmed.isNotEmpty()) put(provider, trimmed)
        }
    }
    private val _statusFlow = MutableStateFlow(computeStatus())
    override val statusFlow: StateFlow<ProviderApiKeysStatus> = _statusFlow.asStateFlow()

    override fun getKey(provider: KeyedProviderType): String? = synchronized(lock) {
        keys[provider]
    }

    override fun setKey(provider: KeyedProviderType, rawKey: String): Boolean = synchronized(lock) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            keys.remove(provider)
            _statusFlow.value = computeStatus()
            false
        } else {
            keys[provider] = trimmed
            _statusFlow.value = computeStatus()
            true
        }
    }

    override fun removeKey(provider: KeyedProviderType) {
        synchronized(lock) {
            keys.remove(provider)
            _statusFlow.value = computeStatus()
        }
    }

    private fun computeStatus(): ProviderApiKeysStatus {
        val smithsonian = keys[KeyedProviderType.SMITHSONIAN]
        val europeana = keys[KeyedProviderType.EUROPEANA]
        return ProviderApiKeysStatus(
            smithsonianConfigured = !smithsonian.isNullOrBlank(),
            europeanaConfigured = !europeana.isNullOrBlank(),
            smithsonianHint = maskProviderApiKeyHint(smithsonian),
            europeanaHint = maskProviderApiKeyHint(europeana),
        )
    }
}

/**
 * Android Keystore AES-256-GCM encrypted store for optional provider API keys.
 * Keys are encrypted locally with a non-exportable Keystore key and saved in MODE_PRIVATE
 * SharedPreferences excluded from cloud backup / device transfer.
 */
class EncryptedProviderApiKeyStore(context: Context) : ProviderApiKeyStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()
    private val _statusFlow = MutableStateFlow(ProviderApiKeysStatus())
    override val statusFlow: StateFlow<ProviderApiKeysStatus> = _statusFlow.asStateFlow()

    init {
        refreshStatus()
    }

    override fun getKey(provider: KeyedProviderType): String? = synchronized(lock) {
        decryptLocked(provider)
    }

    override fun setKey(provider: KeyedProviderType, rawKey: String): Boolean = synchronized(lock) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            prefs.edit().remove(provider.prefKey).apply()
            _statusFlow.value = computeStatusLocked()
            return@synchronized false
        }

        val saved = runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + ciphertext.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
            prefs.edit().putString(provider.prefKey, Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
            true
        }.getOrElse {
            prefs.edit().remove(provider.prefKey).apply()
            false
        }
        _statusFlow.value = computeStatusLocked()
        saved
    }

    override fun removeKey(provider: KeyedProviderType) {
        synchronized(lock) {
            prefs.edit().remove(provider.prefKey).apply()
            _statusFlow.value = computeStatusLocked()
        }
    }

    private fun refreshStatus() {
        synchronized(lock) {
            _statusFlow.value = computeStatusLocked()
        }
    }

    private fun computeStatusLocked(): ProviderApiKeysStatus {
        val smithsonian = decryptLocked(KeyedProviderType.SMITHSONIAN)
        val europeana = decryptLocked(KeyedProviderType.EUROPEANA)
        return ProviderApiKeysStatus(
            smithsonianConfigured = !smithsonian.isNullOrBlank(),
            europeanaConfigured = !europeana.isNullOrBlank(),
            smithsonianHint = maskProviderApiKeyHint(smithsonian),
            europeanaHint = maskProviderApiKeyHint(europeana),
        )
    }

    private fun decryptLocked(provider: KeyedProviderType): String? {
        val encoded = prefs.getString(provider.prefKey, null) ?: return null
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 2) error("Invalid encrypted payload")
            val ivLen = combined[0].toInt() and 0xFF
            if (ivLen <= 0 || combined.size <= 1 + ivLen) error("Invalid IV length")
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext).toString(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
        }.onFailure {
            prefs.edit().remove(provider.prefKey).apply()
        }.getOrNull()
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
        const val KEY_ALIAS = "kroma_provider_api_keys_aes"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_TAG_BITS = 128
        const val PREFS_NAME = "kroma_secure_provider_keys"
    }
}
