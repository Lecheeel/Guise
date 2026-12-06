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

## ✨ Feature checklist

### App scope and per-app overrides

- [x] Set a shared profile for apps within scope
- [x] Choose an allowlist or blocklist, with per-app profiles taking precedence over the shared profile
- [x] Search by app name or package name, show system apps, and filter selected or configured apps
- [x] Sort by name, package name, install time, or update time, and refresh as apps are installed or removed
- [x] Search fields across groups, show only configured fields, and keep unsaved drafts
- [x] Copy or import a per-app profile via the clipboard, or reset it
- [x] Stop, restart, or clear data for a target app from its editor with root

### Device model, system properties, and app display

- [x] Brand, manufacturer, model, device codename, product name, and device characteristics
- [x] Android release, build ID, build display ID, build fingerprint, board, and hardware name
- [x] Custom system properties via a JSON object
- [x] App version name and 64-bit version code
- [x] Per-app language, time zone, font scale, and dark mode
- [x] Per-app DPI with a live preview of the smallest width

### Device and advertising identifiers

- [x] Android ID (SSAID) and Wi-Fi MAC address
- [x] IMEI, MEID, IMSI, ICCID, and device serial (development builds after v2.0.0)
- [x] Google advertising ID (GAID/AAID), OAID, MSA AAID, and Bluetooth MAC address (development builds after v2.0.0)
- [x] Generate values for supported identifiers, edit them manually, or clear them

### Location, networking, and device-wide simulation

- [x] Set per-app latitude and longitude for supported cached locations and location callbacks
- [x] Suppress satellite counts and supported GNSS and NMEA callbacks when per-app location is active
- [x] Set the connection type and mobile radio technology per app
- [x] Set Wi-Fi SSID, BSSID, and MAC, or hide supported Wi-Fi location data
- [x] Set cell CID, LAC/TAC, and PCI, or hide supported cell location data
- [x] Override the reported battery level (0–100%) per app or device-wide
- [x] Apply device-wide settings through approved system services for supported location, Wi-Fi, cell, and telephony APIs
- [x] Support applicable Android and Xiaomi fused location APIs

### SIM and carrier

- [x] Simulate a ready or absent SIM per app
- [x] Set the name, country or region, and MCC/MNC separately for the SIM operator and the current mobile network
- [x] Enter a phone number manually or generate one from supported country, carrier, and Chinese city numbering ranges
- [x] Apply SIM and carrier settings to the first SIM slot in device-wide mode

### Privacy controls

- [x] Follow the app's policy, allow screenshots, or block screenshots per app
- [x] Hide contacts query results
- [x] Independently hide results from the MediaStore image, video, and audio collections

### Environment capture

- [x] GPS coordinates, accuracy, altitude, speed, and bearing
- [x] GNSS satellite status, signal strength, frequency, and raw measurements
- [x] Wi-Fi scans with SSID, BSSID, frequency, and signal strength
- [x] BLE advertisements and identification of iBeacon, AltBeacon, and Eddystone beacons
- [x] Cellular observations and signal strength, SIM and carrier information, and battery level
- [x] Browse and delete local recordings, export JSON, and preview imports before saving

### Environment replay

- [x] Preview which readings can be replayed on the current device
- [x] Replay GPS coordinates and recorded accuracy, altitude, speed, and bearing
- [x] Replay GNSS satellite status and one epoch of raw measurements
- [x] Replay Wi-Fi scans, a supported registered cell of the same radio technology, and first-slot carrier data
- [x] Replay BLE advertisements with regular and batch scans, first-match callbacks, and match-lost callbacks
- [x] Replay battery level and restore the prior configuration when replay stops

Replay availability depends on the recording, Android version, device services, and permissions.

### Virtual camera

- [x] Select one target app by name or package name and start or stop its virtual camera
- [x] Built-in test color bars, a local image, or a muted looping video
- [x] Camera2 YUV and JPEG ImageReader output (v2.0.0)
- [x] Camera1 NV21 preview and JPEG capture callbacks (v2.0.0)
- [x] Use the same media source for standard Camera2 preview, analysis, and still capture (development builds after v2.0.0)
- [x] Inspect camera output by process to see virtual or live previews, pending frames, and output errors (development builds after v2.0.0)

The target app needs Android camera permission.

### Device presets, templates, and backups

- [x] Search 54,827 offline device records, filter by brand, or pick a random match
- [x] Browse an offline carrier catalog, filter by region, or search by name or MCC/MNC
- [x] Paste a build fingerprint or use the device's fingerprint, then preview and select the extracted fields
- [x] Use built-in templates for nearby network privacy, contact and media query privacy, larger text, and UTC
- [x] Create templates from drafts, edit them, and copy, hide, or restore built-in templates
- [x] Review changes before applying a template to one app or to multiple apps at once
- [x] Import templates from a JSON file, an HTTPS link, QR code images, or the live QR scanner
- [x] Review fields and duplicates before importing, and export JSON or single-page or multi-page QR codes
- [x] Back up shared profiles, per-app overrides, app scope, and device-wide settings, with restore previews, section selection, and the option to merge or replace overrides

### Framework diagnostics and hot reload

- [x] Sync remote configuration through libxposed API 102 when the framework reconnects
- [x] Automatically request scopes for eligible apps and device services, submit queued requests on reconnect, and track or retry pending requests
- [x] Automatically hot-reload processes that have loaded the module, retry reloads, or reload individual processes
- [x] View the framework version, approved scopes, and running processes, with search by package, process name, or PID
- [x] Inspect installed interceptors, static field writes, and installation warnings
- [x] Review sync, scope, and hot-reload activity, filter issues, and export a JSON diagnostic report

### Interface and app updates

- [x] Simplified Chinese, English, and Japanese, with Android's per-app language setting on Android 13+
- [x] System, light, and dark themes, wallpaper-based colors, preset colors, and custom hex colors
- [x] Wide-screen layouts, predictive back, protection for unsaved drafts, and reduced motion
- [x] Check for official updates manually or automatically, and dismiss or restore reminders for a version
- [x] Download updates in the background, verify APK SHA-256 and signatures, and update through the system installer in the officially signed build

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
