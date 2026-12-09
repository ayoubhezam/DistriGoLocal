package com.distrigo.app.data.pilot

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The role a debug build was given by hand (PilotDebugCard), or null for none: the license decides.
 *
 * In the app's preferences, not the database, so a backup never carries it to another phone. Only debug builds read
 * it ([PilotIdentity.resolve]).
 */
class PilotDebugStore(private val prefs: SharedPreferences) {

    private val _role = MutableStateFlow(load())
    val role: StateFlow<PilotDebugRole?> = _role.asStateFlow()

    fun set(role: PilotDebugRole?) {
        prefs.edit().apply { if (role == null) remove(KEY) else putString(KEY, role.name) }.apply()
        _role.value = role
    }

    private fun load(): PilotDebugRole? =
        prefs.getString(KEY, null)?.let { stored -> PilotDebugRole.entries.firstOrNull { it.name == stored } }

    companion object {
        private const val FILE = "pilot_debug"
        private const val KEY = "role"

        fun forApp(context: Context): PilotDebugStore =
            PilotDebugStore(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE))
    }
}
