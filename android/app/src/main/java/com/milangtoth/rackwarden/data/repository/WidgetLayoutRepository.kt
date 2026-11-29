package com.milangtoth.rackwarden.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.milangtoth.rackwarden.domain.model.WidgetLayout
import com.milangtoth.rackwarden.domain.model.WidgetTab
import com.milangtoth.rackwarden.util.ServiceType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Saves the widgets on Home and Servarr. */
@Singleton
class WidgetLayoutRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    private val json = Json { ignoreUnknownKeys = true }

    val layout: Flow<WidgetLayout> = dataStore.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { decode(it[WIDGETS_KEY]) ?: WidgetLayout() }

    suspend fun addWidget(instanceId: String, tab: WidgetTab) = update { it.append(instanceId, tab) }

    suspend fun removeWidget(widgetId: String, tab: WidgetTab) = update { it.remove(widgetId, tab) }

    suspend fun moveWidget(widgetId: String, toIndex: Int, tab: WidgetTab) = update { it.move(widgetId, toIndex, tab) }

    suspend fun moveWidgetBy(widgetId: String, offset: Int, tab: WidgetTab) = update { it.moveBy(widgetId, offset, tab) }

    /** Puts a service added anywhere in the app on its tab. */
    suspend fun onInstanceAdded(instanceId: String, type: ServiceType) =
        update { it.append(instanceId, WidgetTab.tabFor(type)) }

    suspend fun prune(instanceIds: Set<String>) = update { it.prune(instanceIds) }

    /**
     * On the first start of 2.1.0, builds the layout from the reorder list of earlier versions.
     * Afterwards, drops widgets of services that no longer exist.
     */
    suspend fun ensureLayout(instancesOfType: (ServiceType) -> List<String>, instanceIds: Set<String>) {
        dataStore.edit { preferences ->
            val saved = decode(preferences[WIDGETS_KEY])
            val layout = saved?.prune(instanceIds) ?: WidgetLayout.migrated(
                order = preferences[LEGACY_ORDER_KEY].orEmpty().split(",").mapNotNull(::storedType),
                hidden = preferences[LEGACY_HIDDEN_KEY].orEmpty().split(",").mapNotNull(::storedType).toSet(),
                instancesOfType = instancesOfType
            )
            if (layout != saved) preferences[WIDGETS_KEY] = json.encodeToString(WidgetLayout.serializer(), layout)
        }
    }

    private suspend fun update(change: (WidgetLayout) -> WidgetLayout) {
        dataStore.edit { preferences ->
            val current = decode(preferences[WIDGETS_KEY]) ?: WidgetLayout()
            val updated = change(current)
            if (updated != current) preferences[WIDGETS_KEY] = json.encodeToString(WidgetLayout.serializer(), updated)
        }
    }

    suspend fun current(): WidgetLayout = layout.first()

    private fun decode(raw: String?): WidgetLayout? =
        raw?.let { runCatching { json.decodeFromString(WidgetLayout.serializer(), it) }.getOrNull() }

    private fun storedType(raw: String): ServiceType? =
        ServiceType.fromStoredName(raw.trim()).takeUnless { it == ServiceType.UNKNOWN }

    private companion object {
        val WIDGETS_KEY = stringPreferencesKey("widgets_v1")
        // The reorder list of earlier versions, only read once to build the first layout.
        val LEGACY_ORDER_KEY = stringPreferencesKey("service_order")
        val LEGACY_HIDDEN_KEY = stringPreferencesKey("hidden_services")
    }
}
