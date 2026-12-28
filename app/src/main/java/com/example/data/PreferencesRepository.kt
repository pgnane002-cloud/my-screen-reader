package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AutomationRoutine
import com.example.data.model.CustomExtension
import com.example.data.model.CustomSoundScheme
import com.example.data.model.DefaultBindings
import com.example.data.model.DirectTouchSettings
import com.example.data.model.ExtensionApiKeys
import com.example.data.model.FocusSettings
import com.example.data.model.GestureBinding
import com.example.data.model.SoundFeedbackSettings
import com.example.data.model.SpeechSettings
import com.example.data.model.UserProfileBackup
import com.example.data.model.VerbositySettings
import com.example.data.model.VoiceCommandBinding
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "myscreenreader_prefs"
)

class PreferencesRepository(private val context: Context) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val settingsAdapter = moshi.adapter(SpeechSettings::class.java)
    private val soundSettingsAdapter = moshi.adapter(SoundFeedbackSettings::class.java)
    private val focusSettingsAdapter = moshi.adapter(FocusSettings::class.java)
    private val verbositySettingsAdapter = moshi.adapter(VerbositySettings::class.java)
    private val directTouchSettingsAdapter = moshi.adapter(DirectTouchSettings::class.java)
    private val extensionApiKeysAdapter = moshi.adapter(ExtensionApiKeys::class.java)
    private val schemeAdapter = moshi.adapter(CustomSoundScheme::class.java).indent("  ")
    private val gestureListType = Types.newParameterizedType(List::class.java, GestureBinding::class.java)
    private val gestureListAdapter = moshi.adapter<List<GestureBinding>>(gestureListType)
    private val voiceListType = Types.newParameterizedType(List::class.java, VoiceCommandBinding::class.java)
    private val voiceListAdapter = moshi.adapter<List<VoiceCommandBinding>>(voiceListType)
    private val routineListType = Types.newParameterizedType(List::class.java, AutomationRoutine::class.java)
    private val routineListAdapter = moshi.adapter<List<AutomationRoutine>>(routineListType)
    private val extensionListType = Types.newParameterizedType(List::class.java, CustomExtension::class.java)
    private val extensionListAdapter = moshi.adapter<List<CustomExtension>>(extensionListType)
    private val backupAdapter = moshi.adapter(UserProfileBackup::class.java).indent("  ")

    private object Keys {
        val SPEECH_SETTINGS = stringPreferencesKey("speech_settings_json")
        val SOUND_FEEDBACK = stringPreferencesKey("sound_feedback_settings_json")
        val FOCUS_SETTINGS = stringPreferencesKey("focus_settings_json")
        val VERBOSITY_SETTINGS = stringPreferencesKey("verbosity_settings_json")
        val DIRECT_TOUCH_SETTINGS = stringPreferencesKey("direct_touch_settings_json")
        val EXTENSIONS = stringPreferencesKey("custom_extensions_json")
        val EXTENSION_API_KEYS = stringPreferencesKey("extension_api_keys_json")
        val GESTURE_BINDINGS = stringPreferencesKey("gesture_bindings_json")
        val GESTURE_DEFAULTS_VERSION = intPreferencesKey("gesture_defaults_version")
        val CUSTOMIZED_GESTURE_IDS = stringSetPreferencesKey("customized_gesture_ids")
        val VOICE_COMMANDS = stringPreferencesKey("voice_commands_json")
        val AUTOMATION_ROUTINES = stringPreferencesKey("automation_routines_json")
    }

    val speechSettings: Flow<SpeechSettings> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.SPEECH_SETTINGS]
        if (raw.isNullOrBlank()) {
            SpeechSettings()
        } else {
            runCatching { settingsAdapter.fromJson(raw) }.getOrNull() ?: SpeechSettings()
        }
    }

    val soundFeedbackSettings: Flow<SoundFeedbackSettings> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.SOUND_FEEDBACK]
        if (raw.isNullOrBlank()) {
            SoundFeedbackSettings()
        } else {
            runCatching { soundSettingsAdapter.fromJson(raw) }.getOrNull() ?: SoundFeedbackSettings()
        }
    }

    val focusSettings: Flow<FocusSettings> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.FOCUS_SETTINGS]
        if (raw.isNullOrBlank()) {
            FocusSettings()
        } else {
            runCatching { focusSettingsAdapter.fromJson(raw) }.getOrNull() ?: FocusSettings()
        }
    }

    val verbositySettings: Flow<VerbositySettings> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.VERBOSITY_SETTINGS]
        if (raw.isNullOrBlank()) {
            VerbositySettings()
        } else {
            runCatching { verbositySettingsAdapter.fromJson(raw) }.getOrNull() ?: VerbositySettings()
        }
    }

    val directTouchSettings: Flow<DirectTouchSettings> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.DIRECT_TOUCH_SETTINGS]
        if (raw.isNullOrBlank()) {
            DirectTouchSettings()
        } else {
            (runCatching { directTouchSettingsAdapter.fromJson(raw) }.getOrNull() ?: DirectTouchSettings()).normalized()
        }
    }

    val extensions: Flow<List<CustomExtension>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.EXTENSIONS]
        if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { extensionListAdapter.fromJson(raw) }.getOrNull() ?: emptyList()
        }
    }

    val extensionApiKeys: Flow<ExtensionApiKeys> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.EXTENSION_API_KEYS]
        if (raw.isNullOrBlank()) {
            ExtensionApiKeys()
        } else {
            runCatching { extensionApiKeysAdapter.fromJson(raw) }.getOrNull() ?: ExtensionApiKeys()
        }
    }

    val gestureBindings: Flow<Map<String, GestureBinding>> = context.dataStore.data.map { prefs ->
        val savedVersion = prefs[Keys.GESTURE_DEFAULTS_VERSION] ?: 1
        val customized = prefs[Keys.CUSTOMIZED_GESTURE_IDS] ?: emptySet()
        mergeGestureBindings(prefs[Keys.GESTURE_BINDINGS], savedVersion, customized)
    }

    private fun mergeGestureBindings(
        rawJson: String?,
        savedVersion: Int,
        customizedIds: Set<String>
    ): Map<String, GestureBinding> {
        val merged = DefaultBindings.gestures().toMutableMap()
        if (rawJson.isNullOrBlank()) return merged

        val legacyV1 = DefaultBindings.legacyV1GestureDefaults()
        val legacyV2 = DefaultBindings.legacyV2GestureDefaults()
        val legacyV3 = DefaultBindings.legacyV3GestureDefaults()
        val parsed = runCatching { gestureListAdapter.fromJson(rawJson) }.getOrNull() ?: return merged
        for (binding in parsed) {
            val isUntouched = binding.gestureId !in customizedIds &&
                !binding.isCustomRoutine &&
                binding.targetLabel.isBlank() &&
                binding.targetValue.isBlank()
            val isUntouchedV1Default = savedVersion < 2 && isUntouched && legacyV1[binding.gestureId] == binding.actionId
            val isUntouchedV2Default = savedVersion < 3 && isUntouched && legacyV2[binding.gestureId] == binding.actionId
            val isUntouchedV3Default = savedVersion < 4 && isUntouched && legacyV3[binding.gestureId] == binding.actionId
            if (!isUntouchedV1Default && !isUntouchedV2Default && !isUntouchedV3Default) {
                merged[binding.gestureId] = binding
            }
        }
        return merged
    }

    /**
     * Persists the one-time upgrade of untouched v1 gesture defaults to v2 defaults,
     * leaving every user-customized gesture untouched.
     */
    suspend fun migrateGestureDefaultsIfNeeded() {
        context.dataStore.edit { prefs ->
            val savedVersion = prefs[Keys.GESTURE_DEFAULTS_VERSION] ?: 1
            if (savedVersion >= DefaultBindings.CURRENT_GESTURE_DEFAULTS_VERSION) return@edit
            val customized = prefs[Keys.CUSTOMIZED_GESTURE_IDS] ?: emptySet()
            val merged = mergeGestureBindings(prefs[Keys.GESTURE_BINDINGS], savedVersion, customized)
            prefs[Keys.GESTURE_BINDINGS] = gestureListAdapter.toJson(merged.values.toList())
            prefs[Keys.GESTURE_DEFAULTS_VERSION] = DefaultBindings.CURRENT_GESTURE_DEFAULTS_VERSION
        }
    }

    val voiceCommands: Flow<List<VoiceCommandBinding>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.VOICE_COMMANDS]
        if (raw.isNullOrBlank()) {
            DefaultBindings.voiceCommands()
        } else {
            runCatching { voiceListAdapter.fromJson(raw) }.getOrNull() ?: DefaultBindings.voiceCommands()
        }
    }

    val routines: Flow<List<AutomationRoutine>> = context.dataStore.data.map { prefs ->
        val raw = prefs[Keys.AUTOMATION_ROUTINES]
        if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { routineListAdapter.fromJson(raw) }.getOrNull() ?: emptyList()
        }
    }

    suspend fun saveSpeechSettings(settings: SpeechSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SPEECH_SETTINGS] = settingsAdapter.toJson(settings)
        }
    }

    suspend fun saveSoundFeedbackSettings(settings: SoundFeedbackSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SOUND_FEEDBACK] = soundSettingsAdapter.toJson(settings)
        }
    }

    suspend fun saveCustomSoundScheme(scheme: CustomSoundScheme, makeActive: Boolean = false) {
        val current = soundFeedbackSettings.first()
        val updatedList = current.customSchemes.toMutableList()
        val idx = updatedList.indexOfFirst { it.id == scheme.id }
        if (idx >= 0) updatedList[idx] = scheme else updatedList.add(scheme)
        val next = current.copy(
            customSchemes = updatedList,
            activeSchemeId = if (makeActive) scheme.id else current.activeSchemeId
        )
        saveSoundFeedbackSettings(next)
    }

    suspend fun deleteCustomSoundScheme(schemeId: String) {
        val current = soundFeedbackSettings.first()
        val updatedList = current.customSchemes.filterNot { it.id == schemeId }
        val nextActive = if (current.activeSchemeId == schemeId) {
            com.example.data.model.SoundPresetScheme.DEFAULT.id
        } else {
            current.activeSchemeId
        }
        saveSoundFeedbackSettings(current.copy(customSchemes = updatedList, activeSchemeId = nextActive))
    }

    fun exportSoundSchemeJson(scheme: CustomSoundScheme): String = schemeAdapter.toJson(scheme)

    suspend fun importSoundSchemeJson(json: String): Result<CustomSoundScheme> {
        return runCatching {
            val parsed = schemeAdapter.fromJson(json)
                ?: error("Could not read sound scheme file. Pick a valid JSON file.")
            val clean = parsed.copy(
                id = if (parsed.id.isBlank() || parsed.id.startsWith("preset_")) {
                    "scheme_${System.currentTimeMillis()}"
                } else {
                    parsed.id
                },
                name = parsed.name.trim().ifBlank { "Imported Scheme" }
            )
            saveCustomSoundScheme(clean, makeActive = true)
            clean
        }
    }

    suspend fun saveFocusSettings(settings: FocusSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.FOCUS_SETTINGS] = focusSettingsAdapter.toJson(settings)
        }
    }

    suspend fun updateGestureBinding(binding: GestureBinding) {
        context.dataStore.edit { prefs ->
            val savedVersion = prefs[Keys.GESTURE_DEFAULTS_VERSION] ?: 1
            val customized = (prefs[Keys.CUSTOMIZED_GESTURE_IDS] ?: emptySet()).toMutableSet()
            val current = mergeGestureBindings(prefs[Keys.GESTURE_BINDINGS], savedVersion, customized).toMutableMap()
            current[binding.gestureId] = binding
            customized.add(binding.gestureId)
            prefs[Keys.GESTURE_BINDINGS] = gestureListAdapter.toJson(current.values.toList())
            prefs[Keys.CUSTOMIZED_GESTURE_IDS] = customized
            prefs[Keys.GESTURE_DEFAULTS_VERSION] = DefaultBindings.CURRENT_GESTURE_DEFAULTS_VERSION
        }
    }

    suspend fun resetGestureBindings() {
        context.dataStore.edit { prefs ->
            prefs[Keys.GESTURE_BINDINGS] = gestureListAdapter.toJson(DefaultBindings.gestures().values.toList())
            prefs[Keys.CUSTOMIZED_GESTURE_IDS] = emptySet()
            prefs[Keys.GESTURE_DEFAULTS_VERSION] = DefaultBindings.CURRENT_GESTURE_DEFAULTS_VERSION
        }
    }

    suspend fun saveVoiceCommand(command: VoiceCommandBinding) {
        val current = voiceCommands.first().toMutableList()
        val idx = current.indexOfFirst { it.id == command.id }
        if (idx >= 0) current[idx] = command else current.add(0, command)
        context.dataStore.edit { prefs ->
            prefs[Keys.VOICE_COMMANDS] = voiceListAdapter.toJson(current)
        }
    }

    suspend fun deleteVoiceCommand(commandId: String) {
        val current = voiceCommands.first().filterNot { it.id == commandId }
        context.dataStore.edit { prefs ->
            prefs[Keys.VOICE_COMMANDS] = voiceListAdapter.toJson(current)
        }
    }

    suspend fun saveRoutine(routine: AutomationRoutine) {
        val current = routines.first().toMutableList()
        val idx = current.indexOfFirst { it.id == routine.id }
        if (idx >= 0) current[idx] = routine else current.add(0, routine)
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTOMATION_ROUTINES] = routineListAdapter.toJson(current)
        }
    }

    suspend fun deleteRoutine(routineId: String) {
        val current = routines.first().filterNot { it.id == routineId }
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTOMATION_ROUTINES] = routineListAdapter.toJson(current)
        }
    }

    suspend fun saveVerbositySettings(settings: VerbositySettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.VERBOSITY_SETTINGS] = verbositySettingsAdapter.toJson(settings)
        }
    }

    suspend fun saveDirectTouchSettings(settings: DirectTouchSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DIRECT_TOUCH_SETTINGS] = directTouchSettingsAdapter.toJson(settings.normalized())
        }
    }

    suspend fun saveExtensionApiKeys(keys: ExtensionApiKeys) {
        context.dataStore.edit { prefs ->
            prefs[Keys.EXTENSION_API_KEYS] = extensionApiKeysAdapter.toJson(keys)
        }
    }

    suspend fun saveExtension(extension: CustomExtension) {
        val current = extensions.first().toMutableList()
        val idx = current.indexOfFirst { it.id == extension.id }
        if (idx >= 0) current[idx] = extension else current.add(0, extension)
        context.dataStore.edit { prefs ->
            prefs[Keys.EXTENSIONS] = extensionListAdapter.toJson(current)
        }
    }

    suspend fun deleteExtension(extensionId: String) {
        val current = extensions.first().filterNot { it.id == extensionId }
        context.dataStore.edit { prefs ->
            prefs[Keys.EXTENSIONS] = extensionListAdapter.toJson(current)
        }
    }

    suspend fun exportProfileJson(): String {
        val backup = UserProfileBackup(
            version = 3,
            exportedAtMs = System.currentTimeMillis(),
            speechSettings = speechSettings.first(),
            soundFeedbackSettings = soundFeedbackSettings.first(),
            focusSettings = focusSettings.first(),
            verbositySettings = verbositySettings.first(),
            directTouchSettings = directTouchSettings.first(),
            gestureBindings = gestureBindings.first().values.toList(),
            voiceCommands = voiceCommands.first(),
            routines = routines.first(),
            extensions = extensions.first()
        )
        return backupAdapter.toJson(backup)
    }

    suspend fun importProfileJson(json: String): Result<UserProfileBackup> {
        return runCatching {
            val parsed = backupAdapter.fromJson(json)
                ?: error("Could not read profile file. Please pick a valid MyScreenReader JSON file.")
            context.dataStore.edit { prefs ->
                prefs[Keys.SPEECH_SETTINGS] = settingsAdapter.toJson(parsed.speechSettings)
                prefs[Keys.SOUND_FEEDBACK] = soundSettingsAdapter.toJson(parsed.soundFeedbackSettings)
                prefs[Keys.FOCUS_SETTINGS] = focusSettingsAdapter.toJson(parsed.focusSettings)
                prefs[Keys.VERBOSITY_SETTINGS] = verbositySettingsAdapter.toJson(parsed.verbositySettings)
                prefs[Keys.DIRECT_TOUCH_SETTINGS] = directTouchSettingsAdapter.toJson(parsed.directTouchSettings.normalized())
                if (parsed.gestureBindings.isNotEmpty()) {
                    val merged = DefaultBindings.gestures().toMutableMap()
                    parsed.gestureBindings.forEach { merged[it.gestureId] = it }
                    prefs[Keys.GESTURE_BINDINGS] = gestureListAdapter.toJson(merged.values.toList())
                    prefs[Keys.CUSTOMIZED_GESTURE_IDS] = parsed.gestureBindings.map { it.gestureId }.toSet()
                    prefs[Keys.GESTURE_DEFAULTS_VERSION] = DefaultBindings.CURRENT_GESTURE_DEFAULTS_VERSION
                }
                if (parsed.voiceCommands.isNotEmpty()) {
                    prefs[Keys.VOICE_COMMANDS] = voiceListAdapter.toJson(parsed.voiceCommands)
                }
                if (parsed.routines.isNotEmpty()) {
                    prefs[Keys.AUTOMATION_ROUTINES] = routineListAdapter.toJson(parsed.routines)
                }
                if (parsed.extensions.isNotEmpty()) {
                    prefs[Keys.EXTENSIONS] = extensionListAdapter.toJson(parsed.extensions)
                }
            }
            parsed
        }
    }
}
