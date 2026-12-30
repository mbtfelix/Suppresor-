# Suppresor

Ultra-lightweight, open-source Android app (`com.mbtfelix.suppresor`) that caps device volume levels 24/7 on low-RAM phones (2 GB RAM / 32 GB storage) running Android 8 (API 26) through Android 12 (API 31/32) and Android 16 (API 36) custom ROMs — without root or Shizuku.

## Features

- **24/7 Volume Limiter (`VolumeGuardService`):** Runs in an isolated `:bg` process with zero UI/Compose overhead, monitoring `Settings.System.CONTENT_URI` and `android.media.VOLUME_CHANGED_ACTION` to immediately clamp Media, Ring, Alarm, and Notification streams to your configured limits.
- **Auto-Start on Boot (`BootReceiver`):** Starts automatically on `BOOT_COMPLETED` and `LOCKED_BOOT_COMPLETED` (Direct Boot aware).
- **Optional Key-Blocker Fallback (`VolumeKeyService`):** Disabled-by-default `AccessibilityService` that intercepts `KEYCODE_VOLUME_UP` before volume spikes. If `WRITE_SECURE_SETTINGS` is granted and the fallback toggle is enabled, `VolumeGuardService` periodically re-enables it if the OS turns it off.

## One-Time ADB Setup (No Root / No Shizuku)

After installing the app, connect your device over USB or Wireless Debugging and run these three commands once:

```sh
adb shell dumpsys deviceidle whitelist +com.mbtfelix.suppresor
adb shell appops set com.mbtfelix.suppresor RUN_ANY_IN_BACKGROUND allow
adb shell pm grant com.mbtfelix.suppresor android.permission.WRITE_SECURE_SETTINGS
```

## License

This project is licensed under the GNU General Public License v3.0 or later — see the [LICENSE](LICENSE) file for details.
