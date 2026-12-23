package org.dnsbunker.android.core

import android.app.Application
import android.os.Build

class StatsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Blocklists.load(this)
        if (Build.VERSION.SDK_INT < 23) return
        val preferences = getSharedPreferences("dnsbunker_preferences", MODE_PRIVATE)
        val enabled = preferences.getBoolean("advanced_stats", false)
        val mode = when (preferences.getString("stats_storage", null)) {
            null -> StorageMode.OFF
            "on" -> StorageMode.ON
            else -> StorageMode.ERASE
        }
        val storage = StatsStorage(this)
        val backend = StatsBackend(storage::read, storage::write, storage::delete) { next ->
            val value = when (next) {
                StorageMode.OFF -> null
                StorageMode.ON -> "on"
                StorageMode.ERASE -> "erase"
            }
            preferences.edit().putString("stats_storage", value).apply()
        }
        AdvancedStats.initialize(enabled, mode, backend)
    }
}
