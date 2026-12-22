package app.zhiwei.chatreview.core.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Manages the 256-bit SQLCipher database passphrase wrapped by a non-exportable
 * Android Keystore AES-256-GCM master key. Never logs or exposes plaintext keys.
 */
class KeystoreKeyManager(context: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS = "zhiwei_archive_master_aes_v1"
        private const val PREFS_NAME = "zhiwei_vault_meta"
        private const val KEY_WRAPPED_DB_KEY = "wrapped_db_key_v1"
        private const val KEY_WRAPPED_IV = "wrapped_db_iv_v1"
        private const val GCM_TAG_BITS = 128
        private const val DB_KEY_BYTES = 32
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun getOrCreateDatabasePassphrase(): ByteArray {
        val existingCiphertext = prefs.getString(KEY_WRAPPED_DB_KEY, null)
        val existingIv = prefs.getString(KEY_WRAPPED_IV, null)
        val masterKey = getOrCreateMasterKey()

        if (existingCiphertext != null && existingIv != null) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val iv = Base64.decode(existingIv, Base64.NO_WRAP)
            cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            return cipher.doFinal(Base64.decode(existingCiphertext, Base64.NO_WRAP))
        }

        val rawPassphrase = ByteArray(DB_KEY_BYTES)
        SecureRandom().nextBytes(rawPassphrase)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        val wrapped = cipher.doFinal(rawPassphrase)
        val iv = cipher.iv

        prefs.edit()
            .putString(KEY_WRAPPED_DB_KEY, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            .putString(KEY_WRAPPED_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
            .apply()

        return rawPassphrase
    }

    @Synchronized
    fun wipeWrappedKey() {
        prefs.edit().clear().apply()
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(MASTER_KEY_ALIAS)) {
                ks.deleteEntry(MASTER_KEY_ALIAS)
            }
        }
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
