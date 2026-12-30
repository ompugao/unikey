package dev.unikey.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.unikeyDataStore: DataStore<Preferences> by preferencesDataStore(name = "unikey_settings")

data class UnikeySettings(
    val liveConversionEnabled: Boolean = false,
    val autoAsciiQuickPunctuation: Boolean = true,
    val hapticFeedbackEnabled: Boolean = true,
    val useSystemHaptics: Boolean = true,
    val hapticDurationMs: Int = 20,
    val flickThresholdDp: Float = 24f,
    val userProfile: String = "",
    val customModelPath: String = "",
    val recentEmojis: List<String> = emptyList(),
)

class SettingsRepository(private val context: Context) {
    private object Keys {
        val LIVE_CONVERSION = booleanPreferencesKey("live_conversion_enabled")
        val AUTO_ASCII_PUNCT = booleanPreferencesKey("auto_ascii_quick_punctuation")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback_enabled")
        val USE_SYSTEM_HAPTICS = booleanPreferencesKey("use_system_haptics")
        val HAPTIC_DURATION_MS = androidx.datastore.preferences.core.intPreferencesKey("haptic_duration_ms")
        val FLICK_THRESHOLD_DP = floatPreferencesKey("flick_threshold_dp")
        val USER_PROFILE = stringPreferencesKey("user_profile")
        val CUSTOM_MODEL_PATH = stringPreferencesKey("custom_model_path")
        val RECENT_EMOJIS = stringPreferencesKey("recent_emojis")
    }

    val settingsFlow: Flow<UnikeySettings> = context.unikeyDataStore.data.map { prefs ->
        val rawRecent = prefs[Keys.RECENT_EMOJIS].orEmpty()
        val parsedRecents = if (rawRecent.isBlank()) {
            emptyList()
        } else {
            rawRecent.split('\u001F').filter { it.isNotEmpty() }
        }
        UnikeySettings(
            liveConversionEnabled = prefs[Keys.LIVE_CONVERSION] ?: false,
            autoAsciiQuickPunctuation = prefs[Keys.AUTO_ASCII_PUNCT] ?: true,
            hapticFeedbackEnabled = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
            useSystemHaptics = prefs[Keys.USE_SYSTEM_HAPTICS] ?: true,
            hapticDurationMs = (prefs[Keys.HAPTIC_DURATION_MS] ?: 20).coerceIn(6, 50),
            flickThresholdDp = prefs[Keys.FLICK_THRESHOLD_DP] ?: 24f,
            userProfile = prefs[Keys.USER_PROFILE] ?: "",
            customModelPath = prefs[Keys.CUSTOM_MODEL_PATH] ?: "",
            recentEmojis = parsedRecents,
        )
    }

    suspend fun setLiveConversionEnabled(enabled: Boolean) {
        context.unikeyDataStore.edit { it[Keys.LIVE_CONVERSION] = enabled }
    }

    suspend fun setAutoAsciiQuickPunctuation(enabled: Boolean) {
        context.unikeyDataStore.edit { it[Keys.AUTO_ASCII_PUNCT] = enabled }
    }

    suspend fun setHapticFeedbackEnabled(enabled: Boolean) {
        context.unikeyDataStore.edit { it[Keys.HAPTIC_FEEDBACK] = enabled }
    }

    suspend fun setUseSystemHaptics(useSystem: Boolean) {
        context.unikeyDataStore.edit { it[Keys.USE_SYSTEM_HAPTICS] = useSystem }
    }

    suspend fun setHapticDurationMs(durationMs: Int) {
        context.unikeyDataStore.edit { it[Keys.HAPTIC_DURATION_MS] = durationMs.coerceIn(6, 50) }
    }

    suspend fun setFlickThresholdDp(dp: Float) {
        context.unikeyDataStore.edit { it[Keys.FLICK_THRESHOLD_DP] = dp.coerceIn(14f, 44f) }
    }

    suspend fun setUserProfile(profile: String) {
        context.unikeyDataStore.edit { it[Keys.USER_PROFILE] = profile.take(40) }
    }

    suspend fun setCustomModelPath(path: String) {
        context.unikeyDataStore.edit { it[Keys.CUSTOM_MODEL_PATH] = path }
    }

    suspend fun saveRecentEmojis(emojis: List<String>) {
        context.unikeyDataStore.edit {
            it[Keys.RECENT_EMOJIS] = emojis.take(32).joinToString("\u001F")
        }
    }
}
