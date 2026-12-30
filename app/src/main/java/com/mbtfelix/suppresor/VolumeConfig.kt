// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 mbtfelix

package com.mbtfelix.suppresor

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager

/**
 * Lightweight configuration store backed by device-protected storage so it remains
 * readable during Direct Boot (ACTION_LOCKED_BOOT_COMPLETED) without touching UI objects.
 */
object VolumeConfig {
    const val ACTION_RELOAD_CONFIG = "com.mbtfelix.suppresor.ACTION_RELOAD_CONFIG"

    private const val PREFS_NAME = "suppresor_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_CAP_MUSIC = "cap_music"
    private const val KEY_CAP_RING = "cap_ring"
    private const val KEY_CAP_ALARM = "cap_alarm"
    private const val KEY_CAP_NOTIFICATION = "cap_notification"
    private const val KEY_KEEP_ACCESSIBILITY = "keep_accessibility"

    data class Config(
        val enabled: Boolean,
        val capMusic: Int,
        val capRing: Int,
        val capAlarm: Int,
        val capNotification: Int,
        val keepAccessibility: Boolean
    )

    private fun prefs(context: Context): SharedPreferences {
        val storageContext = context.createDeviceProtectedStorageContext()
        return storageContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun load(context: Context): Config {
        val p = prefs(context)
        val audio = context.getSystemService(AudioManager::class.java)
        val maxMusic = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15
        val maxRing = audio?.getStreamMaxVolume(AudioManager.STREAM_RING) ?: 7
        val maxAlarm = audio?.getStreamMaxVolume(AudioManager.STREAM_ALARM) ?: 7
        val maxNotification = audio?.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION) ?: 7

        return Config(
            enabled = p.getBoolean(KEY_ENABLED, false),
            capMusic = p.getInt(KEY_CAP_MUSIC, maxMusic).coerceIn(0, maxMusic),
            capRing = p.getInt(KEY_CAP_RING, maxRing).coerceIn(0, maxRing),
            capAlarm = p.getInt(KEY_CAP_ALARM, maxAlarm).coerceIn(0, maxAlarm),
            capNotification = p.getInt(KEY_CAP_NOTIFICATION, maxNotification).coerceIn(0, maxNotification),
            keepAccessibility = p.getBoolean(KEY_KEEP_ACCESSIBILITY, false)
        )
    }

    fun save(context: Context, config: Config) {
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putInt(KEY_CAP_MUSIC, config.capMusic)
            .putInt(KEY_CAP_RING, config.capRing)
            .putInt(KEY_CAP_ALARM, config.capAlarm)
            .putInt(KEY_CAP_NOTIFICATION, config.capNotification)
            .putBoolean(KEY_KEEP_ACCESSIBILITY, config.keepAccessibility)
            .apply()
    }

    fun putIntoIntent(intent: Intent, config: Config) {
        intent.putExtra(KEY_ENABLED, config.enabled)
        intent.putExtra(KEY_CAP_MUSIC, config.capMusic)
        intent.putExtra(KEY_CAP_RING, config.capRing)
        intent.putExtra(KEY_CAP_ALARM, config.capAlarm)
        intent.putExtra(KEY_CAP_NOTIFICATION, config.capNotification)
        intent.putExtra(KEY_KEEP_ACCESSIBILITY, config.keepAccessibility)
    }

    fun fromIntent(intent: Intent, fallback: Config): Config {
        return Config(
            enabled = intent.getBooleanExtra(KEY_ENABLED, fallback.enabled),
            capMusic = intent.getIntExtra(KEY_CAP_MUSIC, fallback.capMusic),
            capRing = intent.getIntExtra(KEY_CAP_RING, fallback.capRing),
            capAlarm = intent.getIntExtra(KEY_CAP_ALARM, fallback.capAlarm),
            capNotification = intent.getIntExtra(KEY_CAP_NOTIFICATION, fallback.capNotification),
            keepAccessibility = intent.getBooleanExtra(KEY_KEEP_ACCESSIBILITY, fallback.keepAccessibility)
        )
    }

    fun broadcastReload(context: Context, config: Config) {
        val intent = Intent(ACTION_RELOAD_CONFIG).apply {
            setPackage(context.packageName)
            putIntoIntent(this, config)
        }
        context.sendBroadcast(intent)
    }
}
