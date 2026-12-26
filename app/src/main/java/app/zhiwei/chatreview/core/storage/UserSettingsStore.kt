package app.zhiwei.chatreview.core.storage

import android.content.Context
import app.zhiwei.chatreview.core.model.ArchivePromptMode
import app.zhiwei.chatreview.core.model.StorageMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class UserSettings(
    val storageMode: StorageMode = StorageMode.METRICS_ONLY,
    val archivePromptMode: ArchivePromptMode = ArchivePromptMode.MANUAL,
    val hasAcknowledgedArchivePrivacy: Boolean = false,
    val proDataMode: Boolean = false,
)

interface SettingsStore {
    val settings: StateFlow<UserSettings>
    fun setStorageMode(mode: StorageMode)
    fun setArchivePromptMode(mode: ArchivePromptMode)
    fun setProDataMode(enabled: Boolean)
    fun markArchivePrivacyAcknowledged()
    fun resetAll()
}

class SharedPrefsSettingsStore(context: Context) : SettingsStore {

    companion object {
        private const val PREFS_NAME = "zhiwei_user_settings"
        private const val KEY_STORAGE_MODE = "storage_mode"
        private const val KEY_ARCHIVE_PROMPT = "archive_prompt_mode"
        private const val KEY_PRIVACY_ACK = "archive_privacy_ack"
        private const val KEY_PRO_DATA_MODE = "pro_data_mode"
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    override val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    private fun load(): UserSettings {
        val storage = StorageMode.entries.firstOrNull {
            it.name == prefs.getString(KEY_STORAGE_MODE, StorageMode.METRICS_ONLY.name)
        } ?: StorageMode.METRICS_ONLY
        val prompt = ArchivePromptMode.entries.firstOrNull {
            it.name == prefs.getString(KEY_ARCHIVE_PROMPT, ArchivePromptMode.MANUAL.name)
        } ?: ArchivePromptMode.MANUAL
        val ack = prefs.getBoolean(KEY_PRIVACY_ACK, false)
        val proMode = prefs.getBoolean(KEY_PRO_DATA_MODE, false)
        return UserSettings(
            storageMode = storage,
            archivePromptMode = prompt,
            hasAcknowledgedArchivePrivacy = ack,
            proDataMode = proMode,
        )
    }

    override fun setStorageMode(mode: StorageMode) {
        prefs.edit().putString(KEY_STORAGE_MODE, mode.name).apply()
        _settings.value = _settings.value.copy(storageMode = mode)
    }

    override fun setArchivePromptMode(mode: ArchivePromptMode) {
        prefs.edit().putString(KEY_ARCHIVE_PROMPT, mode.name).apply()
        _settings.value = _settings.value.copy(archivePromptMode = mode)
    }

    override fun setProDataMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PRO_DATA_MODE, enabled).apply()
        _settings.value = _settings.value.copy(proDataMode = enabled)
    }

    override fun markArchivePrivacyAcknowledged() {
        prefs.edit().putBoolean(KEY_PRIVACY_ACK, true).apply()
        _settings.value = _settings.value.copy(hasAcknowledgedArchivePrivacy = true)
    }

    override fun resetAll() {
        prefs.edit().clear().apply()
        _settings.value = UserSettings()
    }
}
