package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ModelId
import com.example.model.PinnedModelManifest
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.VoiceGradientPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

private val Context.wordlyDataStore: DataStore<Preferences> by preferencesDataStore(name = "wordly_prefs")

enum class MicTriggerMode(val id: String, val label: String) {
    TAP("tap", "Tap to start / stop"),
    HOLD("hold", "Hold to talk");

    companion object {
        fun fromId(id: String?): MicTriggerMode = entries.firstOrNull { it.id == id } ?: TAP
    }
}

data class WordlySettings(
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val gradientPreset: VoiceGradientPreset = VoiceGradientPreset.PURPLE_PINK,
    val wifiOnlyDownloads: Boolean = true,
    val selectedModelId: ModelId = ModelId.PARAKEET_TDT_V2,
    val hasHfToken: Boolean = false,
    val micTriggerMode: MicTriggerMode = MicTriggerMode.TAP,
    val hapticsEnabled: Boolean = true,
    val silenceTimeoutSeconds: Int = 8, // 0 = off
    val autoCapitalize: Boolean = true,
    val fillerCleanupEnabled: Boolean = true,
    val onboardingCompletedOnce: Boolean = false,
)

data class PersistedDownloadRecord(
    val stateKind: String = "none", // none, paused, verifying, ready, error, error_cellular
    val message: String = "",
    val bytesDownloaded: Long = 0L,
    val totalBytes: Long = 0L,
    val checksumVerified: Boolean = false,
    val verifiedAtEpochMs: Long = 0L,
    val activeCommitSha: String = "",
)

class WordlyPreferences(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val GRADIENT_PRESET = stringPreferencesKey("gradient_preset")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only_downloads")
        val SELECTED_MODEL = stringPreferencesKey("selected_model_id")
        val ENCRYPTED_HF_TOKEN = stringPreferencesKey("encrypted_hf_token")

        val MIC_TRIGGER_MODE = stringPreferencesKey("mic_trigger_mode")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val SILENCE_TIMEOUT_SEC = intPreferencesKey("silence_timeout_sec")
        val AUTO_CAPITALIZE = booleanPreferencesKey("auto_capitalize")
        val FILLER_CLEANUP = booleanPreferencesKey("filler_cleanup")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")

        fun manualPinnedSha(modelId: ModelId) = stringPreferencesKey("manual_pinned_sha_${modelId.name}")
        fun manifestJson(modelId: ModelId) = stringPreferencesKey("manifest_json_${modelId.name}")
        fun dlKind(modelId: ModelId) = stringPreferencesKey("dl_kind_${modelId.name}")
        fun dlMsg(modelId: ModelId) = stringPreferencesKey("dl_msg_${modelId.name}")
        fun dlBytes(modelId: ModelId) = longPreferencesKey("dl_bytes_${modelId.name}")
        fun dlTotal(modelId: ModelId) = longPreferencesKey("dl_total_${modelId.name}")
        fun dlVerified(modelId: ModelId) = booleanPreferencesKey("dl_verified_${modelId.name}")
        fun dlVerifiedAt(modelId: ModelId) = longPreferencesKey("dl_verified_at_${modelId.name}")
        fun dlCommit(modelId: ModelId) = stringPreferencesKey("dl_commit_${modelId.name}")
    }

    val settingsFlow: Flow<WordlySettings> = context.wordlyDataStore.data.map { prefs ->
        WordlySettings(
            themeMode = ThemeMode.fromId(prefs[Keys.THEME_MODE]),
            gradientPreset = VoiceGradientPreset.fromId(prefs[Keys.GRADIENT_PRESET]),
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY] ?: true,
            selectedModelId = ModelId.fromStored(prefs[Keys.SELECTED_MODEL]),
            hasHfToken = !prefs[Keys.ENCRYPTED_HF_TOKEN].isNullOrBlank(),
            micTriggerMode = MicTriggerMode.fromId(prefs[Keys.MIC_TRIGGER_MODE]),
            hapticsEnabled = prefs[Keys.HAPTICS_ENABLED] ?: true,
            silenceTimeoutSeconds = prefs[Keys.SILENCE_TIMEOUT_SEC] ?: 8,
            autoCapitalize = prefs[Keys.AUTO_CAPITALIZE] ?: true,
            fillerCleanupEnabled = prefs[Keys.FILLER_CLEANUP] ?: true,
            onboardingCompletedOnce = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
        )
    }

    fun downloadRecordFlow(modelId: ModelId): Flow<PersistedDownloadRecord> =
        context.wordlyDataStore.data.map { prefs ->
            PersistedDownloadRecord(
                stateKind = prefs[Keys.dlKind(modelId)] ?: "none",
                message = prefs[Keys.dlMsg(modelId)] ?: "",
                bytesDownloaded = prefs[Keys.dlBytes(modelId)] ?: 0L,
                totalBytes = prefs[Keys.dlTotal(modelId)] ?: 0L,
                checksumVerified = prefs[Keys.dlVerified(modelId)] ?: false,
                verifiedAtEpochMs = prefs[Keys.dlVerifiedAt(modelId)] ?: 0L,
                activeCommitSha = prefs[Keys.dlCommit(modelId)] ?: "",
            )
        }

    fun pinnedManifestFlow(modelId: ModelId): Flow<PinnedModelManifest?> =
        context.wordlyDataStore.data.map { prefs ->
            prefs[Keys.manifestJson(modelId)]?.let { raw ->
                runCatching { json.decodeFromString(PinnedModelManifest.serializer(), raw) }.getOrNull()
            }
        }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.wordlyDataStore.edit { it[Keys.THEME_MODE] = mode.id }
    }

    suspend fun setGradientPreset(preset: VoiceGradientPreset) {
        context.wordlyDataStore.edit { it[Keys.GRADIENT_PRESET] = preset.id }
    }

    suspend fun setWifiOnlyDownloads(wifiOnly: Boolean) {
        context.wordlyDataStore.edit { it[Keys.WIFI_ONLY] = wifiOnly }
    }

    suspend fun setSelectedModelId(modelId: ModelId) {
        context.wordlyDataStore.edit { it[Keys.SELECTED_MODEL] = modelId.name }
    }

    suspend fun setMicTriggerMode(mode: MicTriggerMode) {
        context.wordlyDataStore.edit { it[Keys.MIC_TRIGGER_MODE] = mode.id }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        context.wordlyDataStore.edit { it[Keys.HAPTICS_ENABLED] = enabled }
    }

    suspend fun setSilenceTimeoutSeconds(seconds: Int) {
        context.wordlyDataStore.edit { it[Keys.SILENCE_TIMEOUT_SEC] = seconds.coerceIn(0, 60) }
    }

    suspend fun setAutoCapitalize(enabled: Boolean) {
        context.wordlyDataStore.edit { it[Keys.AUTO_CAPITALIZE] = enabled }
    }

    suspend fun setFillerCleanupEnabled(enabled: Boolean) {
        context.wordlyDataStore.edit { it[Keys.FILLER_CLEANUP] = enabled }
    }

    suspend fun setOnboardingCompletedOnce(completed: Boolean) {
        context.wordlyDataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun saveEncryptedHfToken(encoded: String) {
        context.wordlyDataStore.edit { it[Keys.ENCRYPTED_HF_TOKEN] = encoded }
    }

    suspend fun getEncryptedHfTokenOnce(): String? =
        context.wordlyDataStore.data.first()[Keys.ENCRYPTED_HF_TOKEN]

    suspend fun clearEncryptedHfToken() {
        context.wordlyDataStore.edit { it.remove(Keys.ENCRYPTED_HF_TOKEN) }
    }

    suspend fun getManualPinnedSha(modelId: ModelId): String? =
        context.wordlyDataStore.data.first()[Keys.manualPinnedSha(modelId)]
            ?.takeIf { it.isNotBlank() }

    suspend fun setManualPinnedSha(modelId: ModelId, sha: String?) {
        context.wordlyDataStore.edit { prefs ->
            val cleaned = sha?.trim().orEmpty()
            if (cleaned.isEmpty()) {
                prefs.remove(Keys.manualPinnedSha(modelId))
            } else {
                prefs[Keys.manualPinnedSha(modelId)] = cleaned
            }
            prefs.remove(Keys.manifestJson(modelId))
        }
    }

    suspend fun getPinnedManifestOnce(modelId: ModelId): PinnedModelManifest? {
        val raw = context.wordlyDataStore.data.first()[Keys.manifestJson(modelId)] ?: return null
        return runCatching { json.decodeFromString(PinnedModelManifest.serializer(), raw) }.getOrNull()
    }

    suspend fun savePinnedManifest(modelId: ModelId, manifest: PinnedModelManifest) {
        val encoded = json.encodeToString(PinnedModelManifest.serializer(), manifest)
        context.wordlyDataStore.edit {
            it[Keys.manifestJson(modelId)] = encoded
            it[Keys.dlCommit(modelId)] = manifest.commitSha
        }
    }

    suspend fun saveDownloadRecord(modelId: ModelId, record: PersistedDownloadRecord) {
        context.wordlyDataStore.edit { prefs ->
            prefs[Keys.dlKind(modelId)] = record.stateKind
            prefs[Keys.dlMsg(modelId)] = record.message
            prefs[Keys.dlBytes(modelId)] = record.bytesDownloaded
            prefs[Keys.dlTotal(modelId)] = record.totalBytes
            prefs[Keys.dlVerified(modelId)] = record.checksumVerified
            prefs[Keys.dlVerifiedAt(modelId)] = record.verifiedAtEpochMs
            if (record.activeCommitSha.isNotBlank()) {
                prefs[Keys.dlCommit(modelId)] = record.activeCommitSha
            }
        }
    }

    suspend fun clearDownloadRecord(modelId: ModelId) {
        context.wordlyDataStore.edit { prefs ->
            prefs.remove(Keys.dlKind(modelId))
            prefs.remove(Keys.dlMsg(modelId))
            prefs.remove(Keys.dlBytes(modelId))
            prefs.remove(Keys.dlTotal(modelId))
            prefs.remove(Keys.dlVerified(modelId))
            prefs.remove(Keys.dlVerifiedAt(modelId))
            prefs.remove(Keys.dlCommit(modelId))
        }
    }
}
