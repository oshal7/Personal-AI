package com.personalai.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.personalai.app.domain.model.Language
import com.personalai.app.domain.model.Languages
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.domain.model.ModelRegistry
import com.personalai.app.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "user_preferences")
private val ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
private val SPEECH_MODEL_ID = stringPreferencesKey("speech_model_id")

/** Replaced by [SPEECH_LANGUAGES]; still read so an update keeps the earlier choice. */
private val SPEECH_LANGUAGE = stringPreferencesKey("speech_language")

private val SPEECH_LANGUAGES = stringPreferencesKey("speech_languages")
private val SPOKEN_REPLIES = booleanPreferencesKey("spoken_replies")
private val LEARN_ABOUT_ME = booleanPreferencesKey("learn_about_me")
private val THEME_MODE = stringPreferencesKey("theme_mode")
private val SUGGESTIONS = stringPreferencesKey("suggestions")

/** Persists lightweight user settings. */
interface UserPreferences {
    val activeModel: Flow<ModelInfo>
    val speechModel: Flow<ModelInfo>

    /** The languages the user speaks, never empty. */
    val languages: Flow<List<Language>>

    /** Whether answers to spoken questions are read aloud. */
    val spokenReplies: Flow<Boolean>

    /** Whether lasting facts about the user are remembered from recordings and chats. */
    val learnAboutMe: Flow<Boolean>

    val themeMode: Flow<ThemeMode>

    /** Things to ask the assistant, thought up from recent recordings and tasks. */
    val suggestions: Flow<List<String>>

    suspend fun setActiveModel(model: ModelInfo)
    suspend fun setSpeechModel(model: ModelInfo)
    suspend fun setLanguages(languages: List<Language>)
    suspend fun setSpokenReplies(enabled: Boolean)
    suspend fun setLearnAboutMe(enabled: Boolean)
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setSuggestions(suggestions: List<String>)
}

/** DataStore-backed implementation used in the running app. */
class UserPreferencesImpl(private val context: Context, private val isDownloaded: (ModelInfo) -> Boolean) : UserPreferences {

    override val activeModel: Flow<ModelInfo> = context.dataStore.data.map { prefs ->
        prefs[ACTIVE_MODEL_ID]?.let { ModelRegistry.byId(it) }
            // Phones set up before Gemma 4 became the default keep the model they downloaded.
            ?: ModelRegistry.llama3b.takeIf { isDownloaded(it) && !isDownloaded(ModelRegistry.default) }
            ?: ModelRegistry.default
    }

    override val speechModel: Flow<ModelInfo> = context.dataStore.data.map { prefs ->
        prefs[SPEECH_MODEL_ID]?.let { id -> ModelRegistry.all.firstOrNull { it.id == id } } ?: ModelRegistry.defaultSpeech
    }

    override val languages: Flow<List<Language>> = context.dataStore.data.map { prefs ->
        val codes = prefs[SPEECH_LANGUAGES]?.split(',') ?: when (prefs[SPEECH_LANGUAGE]) {
            "HINDI" -> listOf("hi")
            "ENGLISH" -> listOf("en")
            else -> listOf("en", "hi")
        }
        codes.mapNotNull(Languages::byCode).ifEmpty { listOf(Languages.english) }
    }

    override val spokenReplies: Flow<Boolean> = context.dataStore.data.map { it[SPOKEN_REPLIES] ?: true }

    override val learnAboutMe: Flow<Boolean> = context.dataStore.data.map { it[LEARN_ABOUT_ME] ?: true }

    override val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        ThemeMode.entries.firstOrNull { it.name == prefs[THEME_MODE] } ?: ThemeMode.SYSTEM
    }

    override val suggestions: Flow<List<String>> = context.dataStore.data.map { prefs -> prefs[SUGGESTIONS].orEmpty().lines().filter { it.isNotBlank() } }

    override suspend fun setActiveModel(model: ModelInfo) = save(ACTIVE_MODEL_ID, model.id)

    override suspend fun setSpeechModel(model: ModelInfo) = save(SPEECH_MODEL_ID, model.id)

    override suspend fun setLanguages(languages: List<Language>) = save(SPEECH_LANGUAGES, languages.joinToString(",") { it.code })

    override suspend fun setSpokenReplies(enabled: Boolean) = save(SPOKEN_REPLIES, enabled)

    override suspend fun setLearnAboutMe(enabled: Boolean) = save(LEARN_ABOUT_ME, enabled)

    override suspend fun setThemeMode(mode: ThemeMode) = save(THEME_MODE, mode.name)

    override suspend fun setSuggestions(suggestions: List<String>) = save(SUGGESTIONS, suggestions.joinToString("\n") { it.replace('\n', ' ') })

    private suspend fun <T> save(key: Preferences.Key<T>, value: T) {
        context.dataStore.edit { it[key] = value }
    }
}
