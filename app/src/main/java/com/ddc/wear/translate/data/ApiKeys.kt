package com.ddc.wear.translate.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Encrypts the API key typed on the watch with a key that never leaves the Android Keystore
 * (AES-256/GCM), like the other Ddc apps do. Where the Keystore is not available (unit tests),
 * the text is kept as is, inside the app's private storage.
 */
object KeyVault {
    private const val ALIAS = "translate_api_key"
    private const val PLAIN = "p:"
    private const val SEALED = "k:"

    fun seal(plain: String): String = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        SEALED + Base64.encodeToString(sealed, Base64.NO_WRAP)
    } catch (e: Exception) {
        PLAIN + plain
    }

    fun open(stored: String): String? = when {
        stored.startsWith(PLAIN) -> stored.removePrefix(PLAIN)
        stored.startsWith(SEALED) -> try {
            val bytes = Base64.decode(stored.removePrefix(SEALED), Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, 12))
            }
            String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        } catch (e: Exception) {
            // Keystore wiped (e.g. after a restore): the key has to be typed again.
            null
        }
        else -> null
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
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
}

/** Where the API key comes from. */
enum class KeySource { NONE, BUILT_IN, TYPED }

/**
 * The Google Cloud API key in use: the one typed on the watch if any, otherwise the one compiled
 * into the app (apikey.properties).
 */
class ApiKeys(private val settings: JsonStore<Settings>, private val builtIn: String) {
    private val _key = MutableStateFlow(resolve())
    val key: StateFlow<String> = _key.asStateFlow()

    val source: KeySource
        get() = when {
            typed() != null -> KeySource.TYPED
            builtIn.isNotBlank() -> KeySource.BUILT_IN
            else -> KeySource.NONE
        }

    /** Replaces the typed key; null or blank goes back to the built-in one. */
    fun setTyped(key: String?) {
        val clean = key?.let(::clean).orEmpty()
        settings.update { it.copy(apiKeyCipher = if (clean.isEmpty()) "" else KeyVault.seal(clean)) }
        _key.value = resolve()
    }

    private fun typed(): String? =
        settings.value.apiKeyCipher.takeIf { it.isNotEmpty() }?.let(KeyVault::open)?.takeIf { it.isNotBlank() }

    private fun resolve(): String = typed() ?: builtIn.trim()

    companion object {
        /** Keys are dictated or typed on a tiny keyboard: drop the spaces that sneak in. */
        fun clean(raw: String): String = raw.filterNot { it.isWhitespace() }

        /** Google API keys are "AIza" followed by 35 URL-safe characters. */
        fun looksValid(key: String): Boolean = Regex("^AIza[0-9A-Za-z_-]{35}$").matches(key)
    }
}
