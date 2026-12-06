[简体中文](README.md) | English

<div align="center">

# Guise

[![Release](https://img.shields.io/github/v/release/Lecheeel/Guise?label=Release)](https://github.com/Lecheeel/Guise/releases/latest)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84)](https://github.com/Lecheeel/Guise/releases/latest)
[![libxposed API 102](https://img.shields.io/badge/libxposed%20API-102-blue)](https://github.com/libxposed/api)
[![Android checks](https://github.com/Lecheeel/Guise/actions/workflows/android.yml/badge.svg)](https://github.com/Lecheeel/Guise/actions/workflows/android.yml)

**Per-app spoofing and environment replay for Android**

</div>

Guise lets you choose which Android apps see custom device information, system settings, and environmental data. Share a profile across several apps and give individual apps their own overrides. Use captured environments and local camera media to reproduce test scenarios.

## ✨ Features

### Per-app spoofing

- **App scope and overrides** · Choose an allowlist or blocklist to control which apps get the shared profile. An individual app profile takes precedence within that scope.
- **Device profiles** · Change the model, brand, Android version, build fingerprint, Android ID, app version, language, time zone, DPI, font scale, and dark mode reported to apps.
- **Privacy controls** · Set a screenshot policy per app and return empty results for supported contacts, image, video, and audio queries.
- **Identifier overrides in development builds** · Override IMEI, MEID, IMSI, ICCID, device serial, GAID, OAID, MSA AAID, and Bluetooth MAC. These fields were added after v2.0.0.

### Device-wide settings and environment replay

- **Location, network, and battery** · Set coordinates, Wi-Fi, cell tower, SIM, carrier, or reported battery values through supported system services. Hide supported Wi-Fi and cell tower data.
- **Environment capture** · Record GPS fixes, GNSS satellite status and raw measurements, Wi-Fi scans, BLE advertisements, cellular observations, carrier data, and battery level. Browse recordings locally and import or export them as JSON.
- **Replay from a recording** · Replay GPS fixes, GNSS satellite status and one epoch of raw measurements, Wi-Fi scans, supported cell and carrier data, BLE advertisements, and battery level. Preview what's available on your device before starting. Stopping replay restores the previous configuration.

### Virtual camera

- Feed a selected app with test color bars, a local image, or a silently looping video. The app still needs Android camera permission.
- Replacement in v2.0.0 covers Camera2 YUV/JPEG ImageReader output and Camera1 NV21/JPEG callbacks.

### Templates, backups, and framework diagnostics

- **Offline presets** · Search 54,827 device records and browse carrier presets. Preview and select fields, or extract device and version information from a build fingerprint.
- **Templates and backups** · Review field changes before applying a template to multiple apps. Share templates as JSON or QR codes and review them before importing. Preview a configuration backup and choose what to restore.
- **API 102 hot reload** · Once the module is loaded, supported processes can receive configuration changes while running. The Framework diagnostics page shows scope approvals, processes, sync results, and hook installation details.

## 🚀 Quick start

1. Download and install the official APK. The current release provides an `arm64-v8a` build. [Download the latest release](https://github.com/Lecheeel/Guise/releases/latest)
2. Enable Guise in an Xposed framework with **libxposed API 102 and remote configuration** support. The APK requires Android 8.0 or later. The framework and individual features may require a newer version.
3. Save a shared profile or per-app override in Guise and approve the corresponding app scope in your framework manager. For device-wide features, approve the system service scopes prompted by Guise.
4. After the initial scope approval, restart the target app or system process to load the module. Open **Framework diagnostics** in Guise to check sync and hot-reload results.

## 🔗 Related project

**Portal** is an Android location toolkit maintained by Lecheeel, with route playback, a floating joystick, and advanced GNSS/NMEA simulation. Guise also uses some of Portal's SIM and carrier presets. [Lecheeel/Portal](https://github.com/Lecheeel/Portal)

## Development and feedback

- The management app uses Kotlin and Jetpack Compose. The runtime module loads through libxposed. [Architecture](docs/architecture.md)
- When reporting an issue, include your Android/ROM version, framework version, the feature involved, and steps to reproduce it. [GitHub Issues](https://github.com/Lecheeel/Guise/issues)

## Acknowledgments

Guise continues the original project developed by Lortunate. [Lortunate](https://github.com/Lortunate)
