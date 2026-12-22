package com.personalai.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.personalai.app.domain.model.ModelInfo
import com.personalai.app.domain.model.ModelRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "user_preferences")
private val ACTIVE_MODEL_ID = stringPreferencesKey("active_model_id")
private val SPEECH_MODEL_ID = stringPreferencesKey("speech_model_id")
private val SPEECH_LANGUAGE = stringPreferencesKey("speech_language")

/** Which language to expect in recordings. [code] is what Whisper is told; null decides per stretch of speech. */
enum class SpeechLanguage(val code: String?) { MIXED(null), HINDI("hi"), ENGLISH("en") }

/** Persists lightweight user settings: which models are active and what language is spoken. */
interface UserPreferences {
    val activeModel: Flow<ModelInfo>
    val speechModel: Flow<ModelInfo>
    val speechLanguage: Flow<SpeechLanguage>
    suspend fun setActiveModel(model: ModelInfo)
    suspend fun setSpeechModel(model: ModelInfo)
    suspend fun setSpeechLanguage(language: SpeechLanguage)
}

/** DataStore-backed implementation used in the running app. */
class UserPreferencesImpl(private val context: Context) : UserPreferences {

    override val activeModel: Flow<ModelInfo> = context.dataStore.data.map { prefs ->
        prefs[ACTIVE_MODEL_ID]?.let { ModelRegistry.byId(it) } ?: ModelRegistry.default
    }

    override val speechModel: Flow<ModelInfo> = context.dataStore.data.map { prefs ->
        prefs[SPEECH_MODEL_ID]?.let { id -> ModelRegistry.all.firstOrNull { it.id == id } } ?: ModelRegistry.defaultSpeech
    }

    override val speechLanguage: Flow<SpeechLanguage> = context.dataStore.data.map { prefs ->
        SpeechLanguage.entries.firstOrNull { it.name == prefs[SPEECH_LANGUAGE] } ?: SpeechLanguage.MIXED
    }

    override suspend fun setActiveModel(model: ModelInfo) {
        context.dataStore.edit { prefs -> prefs[ACTIVE_MODEL_ID] = model.id }
    }

    override suspend fun setSpeechModel(model: ModelInfo) {
        context.dataStore.edit { prefs -> prefs[SPEECH_MODEL_ID] = model.id }
    }

    override suspend fun setSpeechLanguage(language: SpeechLanguage) {
        context.dataStore.edit { prefs -> prefs[SPEECH_LANGUAGE] = language.name }
    }
}
