// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 mbtfelix

package com.mbtfelix.suppresor

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * Persistent background service running in :bg process.
 * Monitors system volume changes via ContentObserver + VOLUME_CHANGED_ACTION
 * and clamps streams exceeding configured limits.
 */
class VolumeGuardService : Service() {

    companion object {
        private const val CHANNEL_ID = "suppresor_guard"
        private const val NOTIFICATION_ID = 1001
        private const val VOLUME_CHANGED_ACTION = "android.media.VOLUME_CHANGED_ACTION"
        private const val HEAL_INTERVAL_MS = 30_000L
    }

    private lateinit var audioManager: AudioManager
    private lateinit var handler: Handler
    @Volatile
    private var config: VolumeConfig.Config = VolumeConfig.Config(
        enabled = false,
        capMusic = 15,
        capRing = 7,
        capAlarm = 7,
        capNotification = 7,
        keepAccessibility = false
    )

    private var volumeObserver: ContentObserver? = null

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == VOLUME_CHANGED_ACTION) {
                enforceCaps()
            }
        }
    }

    private val configReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == VolumeConfig.ACTION_RELOAD_CONFIG) {
                config = VolumeConfig.fromIntent(intent, config)
                if (!config.enabled) {
                    stopSelf()
                } else {
                    enforceCaps()
                }
            }
        }
    }

    private val healRunnable = object : Runnable {
        override fun run() {
            ensureAccessibilityFallbackAlive()
            handler.postDelayed(this, HEAL_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        handler = Handler(Looper.getMainLooper())
        config = VolumeConfig.load(this)

        startForegroundNotification()
        registerObserversAndReceivers()

        enforceCaps()
        handler.postDelayed(healRunnable, HEAL_INTERVAL_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        config = VolumeConfig.load(this)
        if (!config.enabled) {
            stopSelf()
            return START_NOT_STICKY
        }
        enforceCaps()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(healRunnable)
        volumeObserver?.let { contentResolver.unregisterContentObserver(it) }
        try {
            unregisterReceiver(volumeReceiver)
        } catch (_: IllegalArgumentException) {
        }
        try {
            unregisterReceiver(configReceiver)
        } catch (_: IllegalArgumentException) {
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Volume Guard",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode)
            .setContentTitle("Suppresor active")
            .setContentText("Monitoring volume limits")
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun registerObserversAndReceivers() {
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                enforceCaps()
            }
        }
        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        volumeObserver = observer

        ContextCompat.registerReceiver(
            this,
            volumeReceiver,
            IntentFilter(VOLUME_CHANGED_ACTION),
            ContextCompat.RECEIVER_EXPORTED
        )

        ContextCompat.registerReceiver(
            this,
            configReceiver,
            IntentFilter(VolumeConfig.ACTION_RELOAD_CONFIG),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    private fun enforceCaps() {
        val currentConfig = config
        if (!currentConfig.enabled) return

        clampStream(AudioManager.STREAM_MUSIC, currentConfig.capMusic)
        clampStream(AudioManager.STREAM_RING, currentConfig.capRing)
        clampStream(AudioManager.STREAM_ALARM, currentConfig.capAlarm)
        clampStream(AudioManager.STREAM_NOTIFICATION, currentConfig.capNotification)
    }

    private fun clampStream(stream: Int, maxAllowed: Int) {
        if (maxAllowed < 0) return
        val current = audioManager.getStreamVolume(stream)
        if (current > maxAllowed) {
            try {
                audioManager.setStreamVolume(stream, maxAllowed, 0)
            } catch (_: SecurityException) {
                // Ignore if device is in a restricted DND state for ring/notification
            }
        }
    }

    private fun ensureAccessibilityFallbackAlive() {
        val currentConfig = config
        if (!currentConfig.enabled || !currentConfig.keepAccessibility) return

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_SECURE_SETTINGS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val serviceId = ComponentName(this, VolumeKeyService::class.java).flattenToString()
        val shortId = "${packageName}/.${VolumeKeyService::class.java.simpleName}"
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()

        val list = enabledServices.split(':').filter { it.isNotBlank() }
        if (serviceId in list || shortId in list) {
            if (Settings.Secure.getInt(contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) != 1) {
                Settings.Secure.putInt(contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            }
            return
        }

        val updated = if (enabledServices.isBlank()) {
            serviceId
        } else {
            "$enabledServices:$serviceId"
        }
        Settings.Secure.putString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            updated
        )
        Settings.Secure.putInt(contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
    }
}
