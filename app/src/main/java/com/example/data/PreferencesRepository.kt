package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AutomationRoutine
import com.example.data.model.DefaultBindings
import com.example.data.model.GestureBinding
import com.example.data.model.SpeechSettings
import com.example.data.model.UserProfileBackup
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
    private val gestureListType = Types.newParameterizedType(List::class.java, GestureBinding::class.java)
    private val gestureListAdapter = moshi.adapter<List<GestureBinding>>(gestureListType)
    private val voiceListType = Types.newParameterizedType(List::class.java, VoiceCommandBinding::class.java)
    private val voiceListAdapter = moshi.adapter<List<VoiceCommandBinding>>(voiceListType)
    private val routineListType = Types.newParameterizedType(List::class.java, AutomationRoutine::class.java)
    private val routineListAdapter = moshi.adapter<List<AutomationRoutine>>(routineListType)
    private val backupAdapter = moshi.adapter(UserProfileBackup::class.java).indent("  ")

    private object Keys {
        val SPEECH_SETTINGS = stringPreferencesKey("speech_settings_json")
        val GESTURE_BINDINGS = stringPreferencesKey("gesture_bindings_json")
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

    val gestureBindings: Flow<Map<String, GestureBinding>> = context.dataStore.data.map { prefs ->
        val defaults = DefaultBindings.gestures().toMutableMap()
        val raw = prefs[Keys.GESTURE_BINDINGS]
        if (!raw.isNullOrBlank()) {
            runCatching { gestureListAdapter.fromJson(raw) }.getOrNull()?.forEach { binding ->
                defaults[binding.gestureId] = binding
            }
        }
        defaults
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

    suspend fun updateGestureBinding(binding: GestureBinding) {
        val current = gestureBindings.first().toMutableMap()
        current[binding.gestureId] = binding
        context.dataStore.edit { prefs ->
            prefs[Keys.GESTURE_BINDINGS] = gestureListAdapter.toJson(current.values.toList())
        }
    }

    suspend fun resetGestureBindings() {
        context.dataStore.edit { prefs ->
            prefs[Keys.GESTURE_BINDINGS] = gestureListAdapter.toJson(DefaultBindings.gestures().values.toList())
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

    suspend fun exportProfileJson(): String {
        val backup = UserProfileBackup(
            version = 1,
            exportedAtMs = System.currentTimeMillis(),
            speechSettings = speechSettings.first(),
            gestureBindings = gestureBindings.first().values.toList(),
            voiceCommands = voiceCommands.first(),
            routines = routines.first()
        )
        return backupAdapter.toJson(backup)
    }

    suspend fun importProfileJson(json: String): Result<UserProfileBackup> {
        return runCatching {
            val parsed = backupAdapter.fromJson(json)
                ?: error("Could not read profile file. Please pick a valid MyScreenReader JSON file.")
            context.dataStore.edit { prefs ->
                prefs[Keys.SPEECH_SETTINGS] = settingsAdapter.toJson(parsed.speechSettings)
                if (parsed.gestureBindings.isNotEmpty()) {
                    val merged = DefaultBindings.gestures().toMutableMap()
                    parsed.gestureBindings.forEach { merged[it.gestureId] = it }
                    prefs[Keys.GESTURE_BINDINGS] = gestureListAdapter.toJson(merged.values.toList())
                }
                if (parsed.voiceCommands.isNotEmpty()) {
                    prefs[Keys.VOICE_COMMANDS] = voiceListAdapter.toJson(parsed.voiceCommands)
                }
                if (parsed.routines.isNotEmpty()) {
                    prefs[Keys.AUTOMATION_ROUTINES] = routineListAdapter.toJson(parsed.routines)
                }
            }
            parsed
        }
    }
}
