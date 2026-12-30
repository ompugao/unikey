package dev.unikey.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.unikey.converter.dict.UserDictEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.unikeyDataStore: DataStore<Preferences> by preferencesDataStore(name = "unikey_settings")

enum class HapticLevel(val label: String) {
    OFF("オフ"),
    LIGHT("弱"),
    MEDIUM("中"),
    STRONG("強"),
}

data class UnikeySettings(
    val liveConversionEnabled: Boolean = false,
    val nextWordPredictionEnabled: Boolean = true,
    val autoAsciiQuickPunctuation: Boolean = true,
    val hapticLevel: HapticLevel = HapticLevel.LIGHT,
    val flickThresholdDp: Float = 24f,
    val userProfile: String = "",
    val customModelPath: String = "",
    val recentEmojis: List<String> = emptyList(),
    val userDictionary: List<UserDictEntry> = emptyList(),
    val learningRevision: Long = 0L,
) {
    val hapticFeedbackEnabled: Boolean get() = hapticLevel != HapticLevel.OFF
}

class SettingsRepository(private val context: Context) {
    private object Keys {
        val LIVE_CONVERSION = booleanPreferencesKey("live_conversion_enabled")
        val NEXT_WORD_PREDICTION = booleanPreferencesKey("next_word_prediction_enabled")
        val AUTO_ASCII_PUNCT = booleanPreferencesKey("auto_ascii_quick_punctuation")
        val HAPTIC_LEVEL = stringPreferencesKey("haptic_level")
        val FLICK_THRESHOLD_DP = floatPreferencesKey("flick_threshold_dp")
        val USER_PROFILE = stringPreferencesKey("user_profile")
        val CUSTOM_MODEL_PATH = stringPreferencesKey("custom_model_path")
        val RECENT_EMOJIS = stringPreferencesKey("recent_emojis")
        val USER_DICTIONARY = stringPreferencesKey("user_dictionary")
        val LEARNING_REVISION = longPreferencesKey("learning_revision")
    }

    val settingsFlow: Flow<UnikeySettings> = context.unikeyDataStore.data.map { prefs ->
        val rawRecent = prefs[Keys.RECENT_EMOJIS].orEmpty()
        val parsedRecents = if (rawRecent.isBlank()) {
            emptyList()
        } else {
            rawRecent.split(RECORD_SEP).filter { it.isNotEmpty() }
        }
        val level = prefs[Keys.HAPTIC_LEVEL]
            ?.let { runCatching { HapticLevel.valueOf(it) }.getOrNull() }
            ?: HapticLevel.LIGHT

        val parsedUserDict = parseUserDictionary(prefs[Keys.USER_DICTIONARY].orEmpty())

        UnikeySettings(
            liveConversionEnabled = prefs[Keys.LIVE_CONVERSION] ?: false,
            nextWordPredictionEnabled = prefs[Keys.NEXT_WORD_PREDICTION] ?: true,
            autoAsciiQuickPunctuation = prefs[Keys.AUTO_ASCII_PUNCT] ?: true,
            hapticLevel = level,
            flickThresholdDp = prefs[Keys.FLICK_THRESHOLD_DP] ?: 24f,
            userProfile = prefs[Keys.USER_PROFILE] ?: "",
            customModelPath = prefs[Keys.CUSTOM_MODEL_PATH] ?: "",
            recentEmojis = parsedRecents,
            userDictionary = parsedUserDict,
            learningRevision = prefs[Keys.LEARNING_REVISION] ?: 0L,
        )
    }

    suspend fun setLiveConversionEnabled(enabled: Boolean) {
        context.unikeyDataStore.edit { it[Keys.LIVE_CONVERSION] = enabled }
    }

    suspend fun setNextWordPredictionEnabled(enabled: Boolean) {
        context.unikeyDataStore.edit { it[Keys.NEXT_WORD_PREDICTION] = enabled }
    }

    suspend fun setAutoAsciiQuickPunctuation(enabled: Boolean) {
        context.unikeyDataStore.edit { it[Keys.AUTO_ASCII_PUNCT] = enabled }
    }

    suspend fun setHapticLevel(level: HapticLevel) {
        context.unikeyDataStore.edit { it[Keys.HAPTIC_LEVEL] = level.name }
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
            it[Keys.RECENT_EMOJIS] = emojis.take(32).joinToString(RECORD_SEP.toString())
        }
    }

    suspend fun bumpLearningRevision() {
        context.unikeyDataStore.edit { prefs ->
            prefs[Keys.LEARNING_REVISION] = (prefs[Keys.LEARNING_REVISION] ?: 0L) + 1L
        }
    }

    suspend fun addUserDictEntry(reading: String, surface: String) {
        val cleanReading = sanitizeField(reading)
        val cleanSurface = sanitizeField(surface)
        if (cleanReading.isEmpty() || cleanSurface.isEmpty()) return
        context.unikeyDataStore.edit { prefs ->
            val current = parseUserDictionary(prefs[Keys.USER_DICTIONARY].orEmpty())
            val entry = UserDictEntry(reading = cleanReading, surface = cleanSurface)
            val updated = (listOf(entry) + current.filterNot { it == entry }).take(MAX_USER_DICT_ENTRIES)
            prefs[Keys.USER_DICTIONARY] = encodeUserDictionary(updated)
        }
    }

    suspend fun removeUserDictEntry(entry: UserDictEntry) {
        context.unikeyDataStore.edit { prefs ->
            val current = parseUserDictionary(prefs[Keys.USER_DICTIONARY].orEmpty())
            val updated = current.filterNot { it == entry }
            prefs[Keys.USER_DICTIONARY] = encodeUserDictionary(updated)
        }
    }

    companion object {
        private const val RECORD_SEP = '\u001F'
        private const val FIELD_SEP = '\u001E'
        private const val MAX_USER_DICT_ENTRIES = 500

        private fun sanitizeField(value: String): String =
            value.trim().replace(RECORD_SEP.toString(), "").replace(FIELD_SEP.toString(), "")

        internal fun parseUserDictionary(raw: String): List<UserDictEntry> {
            if (raw.isBlank()) return emptyList()
            return raw.split(RECORD_SEP).mapNotNull { rec ->
                val idx = rec.indexOf(FIELD_SEP)
                if (idx <= 0 || idx >= rec.length - 1) return@mapNotNull null
                val reading = rec.substring(0, idx)
                val surface = rec.substring(idx + 1)
                if (reading.isNotEmpty() && surface.isNotEmpty()) {
                    UserDictEntry(reading = reading, surface = surface)
                } else {
                    null
                }
            }
        }

        internal fun encodeUserDictionary(entries: List<UserDictEntry>): String =
            entries.joinToString(RECORD_SEP.toString()) { "${it.reading}$FIELD_SEP${it.surface}" }
    }
}
