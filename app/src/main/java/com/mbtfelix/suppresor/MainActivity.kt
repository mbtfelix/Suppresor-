// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 mbtfelix

package com.mbtfelix.suppresor

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : AppCompatActivity() {

    private lateinit var audioManager: AudioManager
    private lateinit var currentConfig: VolumeConfig.Config

    private lateinit var switchMaster: SwitchCompat
    private lateinit var tvGuardStatus: TextView
    private lateinit var tvCapMusic: TextView
    private lateinit var tvCapRing: TextView
    private lateinit var tvCapAlarm: TextView
    private lateinit var tvCapNotification: TextView
    private lateinit var seekMusic: SeekBar
    private lateinit var seekRing: SeekBar
    private lateinit var seekAlarm: SeekBar
    private lateinit var seekNotification: SeekBar
    private lateinit var tvBatteryStatus: TextView
    private lateinit var tvSecureSettingsStatus: TextView
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var switchKeepAccessibility: SwitchCompat

    private var suppressListeners = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Service can still run even if notification is hidden, so no blocking needed.
    }

    private val adbCommands by lazy {
        val pkg = packageName
        """
        adb shell dumpsys deviceidle whitelist +$pkg
        adb shell appops set $pkg RUN_ANY_IN_BACKGROUND allow
        adb shell pm grant $pkg android.permission.WRITE_SECURE_SETTINGS
        """.trimIndent()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setupEdgeToEdgeInsets()

        audioManager = getSystemService(AudioManager::class.java)
        currentConfig = VolumeConfig.load(this)

        bindViews()
        setupSeekBars()
        setupActions()
        applyConfigToUi()
    }

    override fun onResume() {
        super.onResume()
        refreshSystemStatus()
    }

    @Suppress("DEPRECATION")
    private fun setupEdgeToEdgeInsets() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val darkSurface = Color.parseColor("#0D0D0D")
        window.statusBarColor = darkSurface
        window.navigationBarColor = darkSurface

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false

        val root = findViewById<View>(R.id.rootLayout)
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        val baseBottom = root.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(
                baseLeft + insets.left,
                baseTop + insets.top,
                baseRight + insets.right,
                baseBottom + insets.bottom
            )
            windowInsets
        }
    }

    private fun bindViews() {
        switchMaster = findViewById(R.id.switchMaster)
        tvGuardStatus = findViewById(R.id.tvGuardStatus)
        tvCapMusic = findViewById(R.id.tvCapMusic)
        tvCapRing = findViewById(R.id.tvCapRing)
        tvCapAlarm = findViewById(R.id.tvCapAlarm)
        tvCapNotification = findViewById(R.id.tvCapNotification)
        seekMusic = findViewById(R.id.seekMusic)
        seekRing = findViewById(R.id.seekRing)
        seekAlarm = findViewById(R.id.seekAlarm)
        seekNotification = findViewById(R.id.seekNotification)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        tvSecureSettingsStatus = findViewById(R.id.tvSecureSettingsStatus)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        switchKeepAccessibility = findViewById(R.id.switchKeepAccessibility)

        findViewById<TextView>(R.id.tvAdbCommands).text = adbCommands
    }

    private fun setupSeekBars() {
        val maxMusic = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val maxRing = audioManager.getStreamMaxVolume(AudioManager.STREAM_RING)
        val maxAlarm = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        val maxNotification = audioManager.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION)

        seekMusic.max = maxMusic
        seekRing.max = maxRing
        seekAlarm.max = maxAlarm
        seekNotification.max = maxNotification

        bindSeekBar(seekMusic, tvCapMusic, maxMusic) { value ->
            currentConfig = currentConfig.copy(capMusic = value)
        }
        bindSeekBar(seekRing, tvCapRing, maxRing) { value ->
            currentConfig = currentConfig.copy(capRing = value)
        }
        bindSeekBar(seekAlarm, tvCapAlarm, maxAlarm) { value ->
            currentConfig = currentConfig.copy(capAlarm = value)
        }
        bindSeekBar(seekNotification, tvCapNotification, maxNotification) { value ->
            currentConfig = currentConfig.copy(capNotification = value)
        }
    }

    private fun bindSeekBar(
        seekBar: SeekBar,
        label: TextView,
        max: Int,
        onUpdate: (Int) -> Unit
    ) {
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                label.text = formatCap(progress, max)
                if (fromUser && !suppressListeners) {
                    onUpdate(progress)
                    persistAndBroadcast()
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun formatCap(value: Int, max: Int): String {
        val pct = if (max > 0) (value * 100) / max else 0
        return "$value / $max ($pct%)"
    }

    @SuppressLint("BatteryLife")
    private fun setupActions() {
        switchMaster.setOnCheckedChangeListener { _, isChecked ->
            if (suppressListeners) return@setOnCheckedChangeListener
            currentConfig = currentConfig.copy(enabled = isChecked)
            persistAndBroadcast()
            updateGuardServiceState(isChecked)
            updateGuardPill(isChecked)
        }

        switchKeepAccessibility.setOnCheckedChangeListener { _, isChecked ->
            if (suppressListeners) return@setOnCheckedChangeListener
            currentConfig = currentConfig.copy(keepAccessibility = isChecked)
            persistAndBroadcast()
        }

        findViewById<Button>(R.id.btnIgnoreBattery).setOnClickListener {
            val pm = getSystemService(PowerManager::class.java)
            if (pm.isIgnoringBatteryOptimizations(packageName)) {
                Toast.makeText(this, "Already ignoring battery optimizations", Toast.LENGTH_SHORT).show()
            } else {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }

        findViewById<Button>(R.id.btnOpenAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnCopyAdb).setOnClickListener {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("Suppresor ADB Commands", adbCommands))
            Toast.makeText(this, "ADB commands copied", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyConfigToUi() {
        suppressListeners = true
        switchMaster.isChecked = currentConfig.enabled
        switchKeepAccessibility.isChecked = currentConfig.keepAccessibility
        updateGuardPill(currentConfig.enabled)

        seekMusic.progress = currentConfig.capMusic
        seekRing.progress = currentConfig.capRing
        seekAlarm.progress = currentConfig.capAlarm
        seekNotification.progress = currentConfig.capNotification

        tvCapMusic.text = formatCap(currentConfig.capMusic, seekMusic.max)
        tvCapRing.text = formatCap(currentConfig.capRing, seekRing.max)
        tvCapAlarm.text = formatCap(currentConfig.capAlarm, seekAlarm.max)
        tvCapNotification.text = formatCap(currentConfig.capNotification, seekNotification.max)
        suppressListeners = false

        if (currentConfig.enabled) {
            updateGuardServiceState(true)
        }
    }

    private fun updateGuardPill(enabled: Boolean) {
        if (enabled) {
            tvGuardStatus.text = "ACTIVE"
            tvGuardStatus.setTextColor(Color.parseColor("#30D158"))
        } else {
            tvGuardStatus.text = "OFF"
            tvGuardStatus.setTextColor(Color.parseColor("#8E8E93"))
        }
    }

    private fun persistAndBroadcast() {
        VolumeConfig.save(this, currentConfig)
        VolumeConfig.broadcastReload(this, currentConfig)
    }

    private fun updateGuardServiceState(enabled: Boolean) {
        val serviceIntent = Intent(this, VolumeGuardService::class.java)
        if (enabled) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        } else {
            stopService(serviceIntent)
        }
    }

    private fun refreshSystemStatus() {
        val activeColor = Color.parseColor("#30D158")
        val mutedColor = Color.parseColor("#8E8E93")

        val pm = getSystemService(PowerManager::class.java)
        val batteryIgnored = pm.isIgnoringBatteryOptimizations(packageName)
        tvBatteryStatus.text = if (batteryIgnored) {
            "● Battery Exemption: Allowed"
        } else {
            "● Battery Exemption: Restricted"
        }
        tvBatteryStatus.setTextColor(if (batteryIgnored) activeColor else mutedColor)

        val secureGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.WRITE_SECURE_SETTINGS
        ) == PackageManager.PERMISSION_GRANTED
        tvSecureSettingsStatus.text = if (secureGranted) {
            "● WRITE_SECURE_SETTINGS: Granted"
        } else {
            "● WRITE_SECURE_SETTINGS: Not Granted"
        }
        tvSecureSettingsStatus.setTextColor(if (secureGranted) activeColor else mutedColor)

        val accessibilityEnabled = isAccessibilityServiceEnabled()
        tvAccessibilityStatus.text = if (accessibilityEnabled) {
            "● Key Guard: Enabled"
        } else {
            "● Key Guard: Off (Optional)"
        }
        tvAccessibilityStatus.setTextColor(if (accessibilityEnabled) activeColor else mutedColor)
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val serviceId = ComponentName(this, VolumeKeyService::class.java).flattenToString()
        val shortId = "${packageName}/.${VolumeKeyService::class.java.simpleName}"
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return enabledServices.split(':').any { it == serviceId || it == shortId }
    }
}
