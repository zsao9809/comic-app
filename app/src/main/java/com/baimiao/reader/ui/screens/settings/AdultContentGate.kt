package com.baimiao.reader.ui.screens.settings

import android.content.Context
import android.content.SharedPreferences

/**
 * Remembers which adult content sources the user has explicitly confirmed.
 *
 * The confirmation is stored in private SharedPreferences so it survives process restarts after
 * the first opt-in, while still prompting again on a fresh install. Unit tests that never call
 * [init] get an in-memory session-only implementation.
 */
internal object AdultContentGate {
    private const val PREFS_NAME = "baimiao_source_gate"
    private const val KEY_CONFIRMED_ADULT_SOURCES = "confirmed_adult_sources"

    @Volatile
    private var prefs: SharedPreferences? = null
    private val sessionConfirmed = mutableSetOf<String>()

    fun init(context: Context) {
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    prefs = context.applicationContext.getSharedPreferences(
                        PREFS_NAME,
                        Context.MODE_PRIVATE,
                    )
                }
            }
        }
    }

    fun isConfirmed(sourceId: String): Boolean = synchronized(this) {
        sourceId in sessionConfirmed ||
            prefs?.getStringSet(KEY_CONFIRMED_ADULT_SOURCES, emptySet())?.contains(sourceId) == true
    }

    fun confirm(sourceId: String) {
        synchronized(this) {
            sessionConfirmed += sourceId
            val currentPrefs = prefs ?: return
            val updated = currentPrefs.getStringSet(KEY_CONFIRMED_ADULT_SOURCES, emptySet())
                .orEmpty() + sourceId
            currentPrefs.edit().putStringSet(KEY_CONFIRMED_ADULT_SOURCES, updated).apply()
        }
    }

    internal fun resetForTest() {
        synchronized(this) {
            sessionConfirmed.clear()
            prefs = null
        }
    }
}
