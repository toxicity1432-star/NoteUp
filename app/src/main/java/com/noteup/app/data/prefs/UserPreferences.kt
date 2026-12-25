package com.noteup.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class NotesViewMode {
    LIST,
    GRID,
}

enum class NoteSortOrder {
    UPDATED_DESC,
    CREATED_DESC,
    TITLE_ASC,
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "noteup_prefs")

class UserPreferences(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val VIEW_MODE = stringPreferencesKey("notes_view_mode")
        val SORT_ORDER = stringPreferencesKey("notes_sort_order")
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        runCatching { ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    val viewMode: Flow<NotesViewMode> = context.dataStore.data.map { prefs ->
        runCatching { NotesViewMode.valueOf(prefs[Keys.VIEW_MODE] ?: NotesViewMode.LIST.name) }
            .getOrDefault(NotesViewMode.LIST)
    }

    val sortOrder: Flow<NoteSortOrder> = context.dataStore.data.map { prefs ->
        runCatching { NoteSortOrder.valueOf(prefs[Keys.SORT_ORDER] ?: NoteSortOrder.UPDATED_DESC.name) }
            .getOrDefault(NoteSortOrder.UPDATED_DESC)
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setViewMode(mode: NotesViewMode) {
        context.dataStore.edit { it[Keys.VIEW_MODE] = mode.name }
    }

    suspend fun setSortOrder(order: NoteSortOrder) {
        context.dataStore.edit { it[Keys.SORT_ORDER] = order.name }
    }
}
