package it.guiduz.seniorcare.core

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** Un valore serializzabile salvato come JSON nel DataStore dell'app. */
class JsonStore<T>(
    private val dataStore: DataStore<Preferences>,
    name: String,
    private val serializer: KSerializer<T>,
    private val default: T,
) {
    private val key = stringPreferencesKey(name)

    val flow: Flow<T> = dataStore.data.map { decode(it[key]) }.distinctUntilChanged()

    suspend fun current(): T = flow.first()

    suspend fun update(transform: (T) -> T) {
        dataStore.edit { it[key] = json.encodeToString(serializer, transform(decode(it[key]))) }
    }

    private fun decode(raw: String?): T =
        raw?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() } ?: default

    private companion object {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }
}

typealias SettingsRepository = JsonStore<AppSettings>
