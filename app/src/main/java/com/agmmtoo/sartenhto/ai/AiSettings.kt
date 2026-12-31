package com.agmmtoo.sartenhto.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class AiSettings(
    val provider: AiProvider = AiProvider.OpenAi,
    val wishes: TranslationWishes = TranslationWishes("Burmese", "", ""),
)

/**
 * Remembers how the user likes to translate, and their API keys.
 *
 * Keys are stored encrypted. The encryption key is made in the phone's secure hardware and can't be
 * taken out of it. The file is also left out of backups (see data_extraction_rules.xml).
 */
class AiSettingsStore(context: Context, name: String = "ai") {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    var settings: AiSettings
        get() {
            val defaults = AiSettings()
            return AiSettings(
                AiProvider.entries.find { it.name == prefs.getString("provider", null) } ?: defaults.provider,
                TranslationWishes(
                    prefs.getString("language", null) ?: defaults.wishes.language,
                    prefs.getString("tone", null).orEmpty(),
                    prefs.getString("notes", null).orEmpty(),
                ),
            )
        }
        set(value) = prefs.edit {
            putString("provider", value.provider.name)
            putString("language", value.wishes.language)
            putString("tone", value.wishes.tone)
            putString("notes", value.wishes.notes)
        }

    fun model(provider: AiProvider) = prefs.getString("model_${provider.name}", null) ?: provider.defaultModel

    fun setModel(provider: AiProvider, model: String) = prefs.edit { putString("model_${provider.name}", model) }

    fun hasKey(provider: AiProvider) = prefs.contains("key_${provider.name}")

    fun key(provider: AiProvider): String? {
        val stored = prefs.getString("key_${provider.name}", null) ?: return null
        return try {
            val (iv, encrypted) = stored.split(':').map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, iv))
            cipher.doFinal(encrypted).decodeToString()
        } catch (e: GeneralSecurityException) {
            // The phone can lose the encryption key, for example after a restore.
            Log.w("Ai", "A stored key can't be read any more", e)
            setKey(provider, null)
            null
        }
    }

    /** Null forgets the key. */
    fun setKey(provider: AiProvider, key: String?) {
        val name = "key_${provider.name}"
        if (key == null) return prefs.edit { remove(name) }
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, secret())
        val parts = listOf(cipher.iv, cipher.doFinal(key.encodeToByteArray()))
        prefs.edit { putString(name, parts.joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }) }
    }

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "ai_keys"
        const val CIPHER = "AES/GCM/NoPadding"
    }
}
