package lan.fmnode.android.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Result of reading the saved password: absent, readable or temporarily unavailable. */
sealed interface PasswordLoadResult {
    data object None : PasswordLoadResult
    data class Saved(val password: String) : PasswordLoadResult
    data class Error(val cause: Throwable? = null) : PasswordLoadResult
}

/** Local storage of the application password for the "save password" option (#22). */
interface PasswordStore {
    fun load(): String?
    /**
     * Distinguishes "no saved password" from a Keystore/storage failure. Older
     * implementations that only override [load] keep working through this default.
     */
    fun loadResult(): PasswordLoadResult =
        load()?.let { PasswordLoadResult.Saved(it) } ?: PasswordLoadResult.None
    fun save(password: String)
    fun clear()
}

/** Default used by tests and by callers that do not need credential storage. */
object NoopPasswordStore : PasswordStore {
    override fun load(): String? = null
    override fun loadResult(): PasswordLoadResult = PasswordLoadResult.None
    override fun save(password: String) = Unit
    override fun clear() = Unit
}

/**
 * Stores the application password encrypted with a non-exportable Android
 * Keystore AES key. Only the ciphertext and IV live in SharedPreferences, so a
 * root-level file copy does not expose the vault password.
 */
class KeystorePasswordStore(context: Context) : PasswordStore {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): String? =
        (loadResult() as? PasswordLoadResult.Saved)?.password

    override fun loadResult(): PasswordLoadResult {
        val stored = prefs.getString(KEY_PASSWORD, null) ?: return PasswordLoadResult.None
        return try {
            val separator = stored.indexOf(':')
            require(separator > 0) { "malformed saved password" }
            val iv = Base64.decode(stored.substring(0, separator), Base64.NO_WRAP)
            val ciphertext = Base64.decode(stored.substring(separator + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(create = false), GCMParameterSpec(TAG_BITS, iv))
            PasswordLoadResult.Saved(String(cipher.doFinal(ciphertext), Charsets.UTF_8))
        } catch (e: Exception) {
            Log.w(TAG, "saved password could not be decrypted", e)
            PasswordLoadResult.Error(e)
        }
    }

    override fun save(password: String) {
        runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey(create = true))
            val ciphertext = cipher.doFinal(password.toByteArray(Charsets.UTF_8))
            val encoded = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            // commit() (not apply()) so a process kill right after unlocking
            // cannot lose the saved password.
            if (!prefs.edit().putString(KEY_PASSWORD, encoded).commit()) {
                Log.w(TAG, "saved password could not be persisted")
            }
        }.onFailure { Log.w(TAG, "saved password could not be stored", it) }
    }

    override fun clear() {
        prefs.edit().remove(KEY_PASSWORD).commit()
    }

    private fun secretKey(create: Boolean): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
        check(create) { "saved-password key is not available yet" }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFS = "fm_credentials"
        const val KEY_PASSWORD = "saved_password"
        const val ALIAS = "fm_saved_password"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val TAG = "FmPassword"
    }
}
