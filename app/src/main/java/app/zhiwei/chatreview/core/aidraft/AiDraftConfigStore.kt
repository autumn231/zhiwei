package app.zhiwei.chatreview.core.aidraft

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class LlmProviderPreset(
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
) {
    DEEPSEEK(
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com/v1",
        defaultModel = "deepseek-chat",
    ),
    OPENAI(
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
    ),
    QWEN(
        displayName = "通义千问",
        defaultBaseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1",
        defaultModel = "qwen-plus",
    ),
    MOONSHOT(
        displayName = "Moonshot",
        defaultBaseUrl = "https://api.moonshot.cn/v1",
        defaultModel = "moonshot-v1-8k",
    ),
    CUSTOM(
        displayName = "自定义接口",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
    ),
    ;

    companion object {
        fun fromNameOrDefault(name: String?): LlmProviderPreset =
            entries.firstOrNull { it.name == name } ?: DEEPSEEK
    }
}

/**
 * UI-safe configuration snapshot for optional BYOK AI reply drafts.
 * Deliberately never carries plaintext API keys in memory state.
 */
data class AiDraftConfig(
    val enabled: Boolean = false,
    val providerPreset: LlmProviderPreset = LlmProviderPreset.DEEPSEEK,
    val baseUrl: String = LlmProviderPreset.DEEPSEEK.defaultBaseUrl,
    val modelName: String = LlmProviderPreset.DEEPSEEK.defaultModel,
    val hasApiKey: Boolean = false,
) {
    val isReadyToGenerate: Boolean
        get() = enabled && hasApiKey && baseUrl.isNotBlank() && modelName.isNotBlank()
}

data class EncryptedBlob(
    val ciphertext: ByteArray,
    val iv: ByteArray,
)

interface ApiKeyCipher {
    fun encrypt(plaintext: ByteArray): EncryptedBlob
    fun decrypt(blob: EncryptedBlob): ByteArray
    fun deleteKey()
}

/**
 * Hardware-backed (when available) Android Keystore AES-256-GCM cipher dedicated
 * to wrapping the user's optional LLM API key at rest. Never logs plaintext.
 */
class AndroidKeystoreApiKeyCipher : ApiKeyCipher {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "zhiwei_ai_key_master_aes_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }

    @Synchronized
    override fun encrypt(plaintext: ByteArray): EncryptedBlob {
        val masterKey = getOrCreateMasterKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        val ciphertext = cipher.doFinal(plaintext)
        return EncryptedBlob(ciphertext = ciphertext, iv = cipher.iv)
    }

    @Synchronized
    override fun decrypt(blob: EncryptedBlob): ByteArray {
        val masterKey = getOrCreateMasterKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, blob.iv))
        return cipher.doFinal(blob.ciphertext)
    }

    @Synchronized
    override fun deleteKey() {
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
        }
    }

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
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

interface AiDraftConfigStore {
    val config: StateFlow<AiDraftConfig>
    fun setEnabled(enabled: Boolean)
    fun saveProviderConfig(
        preset: LlmProviderPreset,
        baseUrl: String,
        modelName: String,
        newApiKey: String?,
    )
    fun readDecryptedApiKey(): String?
    fun clearApiKey()
    fun wipeAll()
}

/**
 * Persists non-sensitive AI draft preferences and stores the user's LLM API key
 * strictly as AES-256-GCM ciphertext + IV inside a private SharedPreferences vault.
 */
class EncryptedAiDraftConfigStore(
    context: Context,
    private val cipher: ApiKeyCipher = AndroidKeystoreApiKeyCipher(),
) : AiDraftConfigStore {

    companion object {
        const val VAULT_PREFS_NAME = "zhiwei_ai_key_vault"
        private const val CONFIG_PREFS_NAME = "zhiwei_ai_draft_config"
        private const val KEY_ENABLED = "ai_draft_enabled"
        private const val KEY_PRESET = "ai_draft_preset"
        private const val KEY_BASE_URL = "ai_draft_base_url"
        private const val KEY_MODEL = "ai_draft_model"
        private const val KEY_ENC_SECRET = "enc_api_key_v1"
        private const val KEY_ENC_IV = "enc_api_iv_v1"
    }

    private val configPrefs =
        context.applicationContext.getSharedPreferences(CONFIG_PREFS_NAME, Context.MODE_PRIVATE)
    private val vaultPrefs =
        context.applicationContext.getSharedPreferences(VAULT_PREFS_NAME, Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadConfig())
    override val config: StateFlow<AiDraftConfig> = _config.asStateFlow()

    private fun loadConfig(): AiDraftConfig {
        val preset = LlmProviderPreset.fromNameOrDefault(configPrefs.getString(KEY_PRESET, null))
        val baseUrl = configPrefs.getString(KEY_BASE_URL, preset.defaultBaseUrl)
            ?.trim()
            .orEmpty()
            .ifEmpty { preset.defaultBaseUrl }
        val modelName = configPrefs.getString(KEY_MODEL, preset.defaultModel)
            ?.trim()
            .orEmpty()
            .ifEmpty { preset.defaultModel }
        val enabled = configPrefs.getBoolean(KEY_ENABLED, false)
        val hasKey = hasEncryptedKeyOnDisk()
        return AiDraftConfig(
            enabled = enabled,
            providerPreset = preset,
            baseUrl = baseUrl,
            modelName = modelName,
            hasApiKey = hasKey,
        )
    }

    private fun hasEncryptedKeyOnDisk(): Boolean =
        !vaultPrefs.getString(KEY_ENC_SECRET, null).isNullOrBlank() &&
            !vaultPrefs.getString(KEY_ENC_IV, null).isNullOrBlank()

    @Synchronized
    override fun setEnabled(enabled: Boolean) {
        configPrefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
        _config.value = _config.value.copy(enabled = enabled)
    }

    @Synchronized
    override fun saveProviderConfig(
        preset: LlmProviderPreset,
        baseUrl: String,
        modelName: String,
        newApiKey: String?,
    ) {
        val normalizedUrl = baseUrl.trim().ifEmpty { preset.defaultBaseUrl }
        val normalizedModel = modelName.trim().ifEmpty { preset.defaultModel }

        configPrefs.edit()
            .putString(KEY_PRESET, preset.name)
            .putString(KEY_BASE_URL, normalizedUrl)
            .putString(KEY_MODEL, normalizedModel)
            .apply()

        val trimmedKey = newApiKey?.trim()
        if (!trimmedKey.isNullOrEmpty()) {
            val plaintextBytes = trimmedKey.toByteArray(Charsets.UTF_8)
            try {
                val blob = cipher.encrypt(plaintextBytes)
                vaultPrefs.edit()
                    .putString(KEY_ENC_SECRET, Base64.encodeToString(blob.ciphertext, Base64.NO_WRAP))
                    .putString(KEY_ENC_IV, Base64.encodeToString(blob.iv, Base64.NO_WRAP))
                    .apply()
            } finally {
                plaintextBytes.fill(0)
            }
        }

        _config.value = _config.value.copy(
            providerPreset = preset,
            baseUrl = normalizedUrl,
            modelName = normalizedModel,
            hasApiKey = hasEncryptedKeyOnDisk(),
        )
    }

    @Synchronized
    override fun readDecryptedApiKey(): String? {
        val encB64 = vaultPrefs.getString(KEY_ENC_SECRET, null) ?: return null
        val ivB64 = vaultPrefs.getString(KEY_ENC_IV, null) ?: return null
        return runCatching {
            val blob = EncryptedBlob(
                ciphertext = Base64.decode(encB64, Base64.NO_WRAP),
                iv = Base64.decode(ivB64, Base64.NO_WRAP),
            )
            val plain = cipher.decrypt(blob)
            try {
                String(plain, Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
            } finally {
                plain.fill(0)
            }
        }.getOrNull()
    }

    @Synchronized
    override fun clearApiKey() {
        vaultPrefs.edit().clear().apply()
        _config.value = _config.value.copy(hasApiKey = false)
    }

    @Synchronized
    override fun wipeAll() {
        configPrefs.edit().clear().apply()
        vaultPrefs.edit().clear().apply()
        cipher.deleteKey()
        _config.value = AiDraftConfig()
    }
}
