# Forge Sentinel Mobile

**By Vince Milan / CodeLineCore** · Android 11+ (API 30–35) · Pure-black AMOLED UI (`#000000` + Forge Orange `#FF6600`)

**Website & Live Auto-Updating Download:** https://beans-melon.github.io/Forge-Sentinel-Mobile/  
**Latest Release:** https://github.com/Beans-Melon/Forge-Sentinel-Mobile/releases/latest

---

## Overview

Forge Sentinel Mobile is an all-in-one Android system diagnostics, battery protection, privacy/security, productivity, and media suite built in native Java with a compact 4-tier UI, roll-to-side horizontal action rails, and collapsible drawers. All OTA updates are signed with a pinned deterministic keystore (`app/debug-ota.keystore`) so in-app updates install seamlessly across releases.

---

## Core Modules & Features

### 1. System Telemetry & Optimization
- **Overview Dashboard:** 2×2 equal-height live telemetry grid (**Memory**, **Storage**, **Battery**, **Thermal**) with one-tap **Boost** (clear background processes & notifications), persistent background monitor service (with auto-start on boot), and built-in GitHub Releases OTA updater.
- **Optimize:** App & bloatware inspector (`Bloatware`, `User Apps`, `Disabled`), duplicate file scanner, temp/empty-folder cleaner, and App Screen-Time usage insights.
- **Hardware & Sensors:** Complete device, OS, CPU, display, battery hardware, and live sensor diagnostics.

### 2. Charge Sentinel (Unrooted Bypass & Battery Protection)
- **Event-Driven Guard (`ChargeSentinelService`):** Zero-polling `BroadcastReceiver` listening to `ACTION_BATTERY_CHANGED` and `ACTION_POWER_DISCONNECTED`.
- **Live Telemetry HUD:** Battery `%`, live current flow (`mA`, highlighting `BYPASS ACTIVE` near `0 mA`), voltage (`mV`), temperature (`°C`), and charger type (`AC / USB-PD`, `USB`, `Wireless`).
- **3 Protection Modes (100% Unrooted, No `su`):**
  1. **Shizuku Bypass:** Executes `settings put system pass_through 1/0` via Shizuku `UserService` (`IChargeShellService.aidl`) with `>= 25%` safety floor and automatic reset on unplug or service stop.
  2. **Smart Plug Webhook (Universal):** Fires configurable HTTP Cutoff & Resume webhook URLs with one-tap test trigger.
  3. **Monitor & Alert Fallback:** High-priority cutoff notifications + shortcut to OS 80% Charge Limit settings.
- **Controls:** Cutoff slider (`60%–95%`), hysteresis resume slider (`50%–90%`, ≥ 3% below cutoff), and Thermal Guard (`≥ 40.0°C`).

### 3. Security, Privacy & Anti-Theft
- **Intruder Guard:** `DeviceAdminReceiver` monitoring failed unlock attempts (`watch-login` + `force-lock`); captures front & rear photos, records 5s video, logs GPS coordinates, and sends alerts via SSL SMTP or HTTPS webhook.
- **SMS Remote Commands & SIM-Swap Watch:** Trigger loud alarm, immediate lockdown, or location email via secret SMS command; alerts on SIM swap at boot.
- **FS App Locker:** Protect any installed app with PIN, Pattern, or Biometric lock, custom relock rules, and intruder selfie capture.
- **FS Vault (Password Manager):** Local **AES-256-GCM** + **PBKDF2-HMAC-SHA256** encrypted vault for Logins, Cards, Wi-Fi, Notes, and Keys, with **RFC-6238 Base32 TOTP** 2FA codes, configurable password/passphrase generator, security audit, and encrypted `.fsvault` backup export/import.
- **Security Posture Audit & Link Safety Scanner:** Local configuration audit + phishing/tracker URL check.

### 4. Browser, Downloads & Media
- **FS Browser:** Hardened WebView with tracker/ad host blocking, redirect guard, private mode, bookmarks, and live media detection.
- **FS Download Pro:** 32-segment parallel HTTP downloader, unified **Torrent & `magnet:`** swarm downloader (`libtorrent4j`) sharing the same 32-segment progress bar and Pause/Resume/Cancel controls, configurable thread count (`1–32`), bandwidth speed limiter (`KB/s`), Wi-Fi-only guard, persistent queue, batch link grabber, MD5/SHA-256 checksum verifier, and Zip-Slip-safe ZIP extractor.
- **FS Media Player:** Full-screen local audio/video player with playback speed, aspect-ratio scaling, track selection, and gesture controls.

### 5. Files, Scanner, Uninstaller & Utilities
- **FS File Manager Pro:** Dual-pane explorer with split view, multi-select batch Copy/Move/Zip/AES-256-GCM Encrypt & Decrypt, Storage Analyzer, deep recursive search, and direct handoff from **Storage Diagnostics → Large Files**.
- **FS Scanner:** Document & ID scanner with real-time edge detection overlay, perspective correction, Magic Color Pro enhancement, OCR, and multi-page PDF export.
- **FS Uninstaller Pro:** User, System, and History tabs, instant search, 6-way sorting (Name/Size/Date ↑/↓), batch multi-select uninstall, APK backup/export, app details, and Play Store lookup.
- **FS Holy Bible:** 100% offline **KJV** + **BBE** translations (66 books), parallel comparison mode, **Audio Bible (`TextToSpeech`)** with chapter auto-advance, 6-color highlights, bookmarks, study notes, search, daily verse, and 4 reading plans.
- **Multi-Metal Valuation & Installment Calculators:** Pure-math live spot valuation for **Gold (`XAU`)**, **Silver (`XAG`)**, **Platinum (`XPT`)**, **Palladium (`XPD`)**, and **Copper (`XCU`)** + live FX (`1 USD = 3.64 QAR` peg), making charges, flexible currency cards, provenance badges, and a separate synced **Installment Plan Calculator** window with Flat/Reducing Balance EMI and month-by-month amortization.
- **Cloud Backup & Windows Companion:** SAF folder / WebDAV auto-transfer and local Wi-Fi companion sync (`LanSyncService`).

---

## Build & Release

- **GitHub Actions CI:** `.github/workflows/build-apk.yml` builds on every push to `main` using JDK 17, Android SDK 35, and Gradle 8.9.
- **Canonical Release Asset:** `Forge-Sentinel-Mobile-v<version>.apk` published under GitHub Releases.
- **Google Play / Internal Testing (`.aab`):** Trigger **Actions → Build Forge Sentinel Mobile → Run workflow** to produce an Android App Bundle (`:app:bundleRelease`) ready for upload to Google Play Console (Internal Testing / Production) so Play Protect trusts your signed releases natively.
