// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 mbtfelix

package com.mbtfelix.suppresor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Starts VolumeGuardService on device boot (including Direct Boot before first unlock).
 * Runs in :bg process.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            val config = VolumeConfig.load(context)
            if (config.enabled) {
                val serviceIntent = Intent(context, VolumeGuardService::class.java)
                ContextCompat.startForegroundService(context, serviceIntent)
            }
        }
    }
}
