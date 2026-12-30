// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 mbtfelix

package com.mbtfelix.suppresor

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat

/**
 * Optional, disabled-by-default AccessibilityService that intercepts KEYCODE_VOLUME_UP
 * before the system raises volume past the configured limit.
 */
class VolumeKeyService : AccessibilityService() {

    private lateinit var audioManager: AudioManager
    @Volatile
    private var config: VolumeConfig.Config = VolumeConfig.Config(
        enabled = false,
        capMusic = 15,
        capRing = 7,
        capAlarm = 7,
        capNotification = 7,
        keepAccessibility = false
    )

    private val configReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == VolumeConfig.ACTION_RELOAD_CONFIG) {
                config = VolumeConfig.fromIntent(intent, config)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        audioManager = getSystemService(AudioManager::class.java)
        config = VolumeConfig.load(this)

        ContextCompat.registerReceiver(
            this,
            configReceiver,
            IntentFilter(VolumeConfig.ACTION_RELOAD_CONFIG),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onKeyEvent(event: KeyEvent?): Boolean {
        if (event?.keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            val currentConfig = config
            if (currentConfig.enabled) {
                val (stream, cap) = if (audioManager.isMusicActive) {
                    AudioManager.STREAM_MUSIC to currentConfig.capMusic
                } else {
                    AudioManager.STREAM_RING to currentConfig.capRing
                }
                if (audioManager.getStreamVolume(stream) >= cap) {
                    return true
                }
            }
        }
        return super.onKeyEvent(event)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not used; key event filtering only.
    }

    override fun onInterrupt() {
        // No-op.
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(configReceiver)
        } catch (_: IllegalArgumentException) {
        }
        super.onDestroy()
    }
}
