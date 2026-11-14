# Forge Sentinel Mobile v0.10 — source prototype
By Vince Milan / CodeLineCore. Android 11+.

Native Java Android UI (no external runtime libraries); original supplied branding. Live device-wide memory, internal data partition storage, battery level/status/temperature, diagnostic snapshot, hardware information, and shortcuts to system settings. Refresh stops when the app is not visible. No network permissions, root, or cleaning actions.

## Build an APK on GitHub
1. Extract this ZIP. Create a GitHub repository and upload the *contents* of the FS-Mobile directory, including the hidden `.github` directory (Git or GitHub Desktop recommended).
2. Open Actions > Build Forge Sentinel Mobile > Run workflow. A push to main/master also triggers a build.
3. After success, download the artifact named Forge-Sentinel-Mobile-v0.10-debug, extract it, and install app-debug.apk on your test phone. Do not enable unknown-source installs permanently.

## Local build
Open the project in Android Studio with JDK 17, Android SDK 35, Android build tools, and Gradle 8.9. Sync and select Build APK(s), or run `gradle :app:assembleDebug` with Gradle 8.9 installed. The output is app/build/outputs/apk/debug/app-debug.apk.

## Limitations
Source was generated but not compiled or device-tested here because the Android SDK/Gradle are unavailable and downloads are blocked. The workflow is supplied, not run. The Java native UI is a deliberate dependency-minimizing change from the proposed Kotlin/Compose plan. No duplicate detection, malware scanner, speed test, automation, USB, or Windows pairing yet. The debug APK is for testing, not production; use your own stable release signing key for distribution. Device readings are OS estimates; battery temperature is not CPU temperature.
