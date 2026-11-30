# HaloBrowser

HaloBrowser is an ad-free Android floating browser built around draggable browser bubbles and independent browser sessions.

## Project status

The repository starts with the first implementation milestone:

- Android application shell using Kotlin and Jetpack Compose.
- Overlay permission and foreground-service entry flow.
- Floating browser service and WebView panel.
- Multiple independent browser sessions with one visible panel.
- GitHub Actions debug APK build.

This is an early implementation. Incognito profile isolation, Room persistence, downloads, bookmarks, history manager, and production hardening are not yet complete.

## Build

The project uses Gradle from GitHub Actions and Android SDK API 37. Run:

```bash
gradle assembleDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

## Platform

- Minimum Android: 7.0 (API 24)
- Compile SDK: 37
- Target SDK: 36

## Permissions

The floating browser requires the user to grant the Android "Display over other apps" permission. The service uses the Android special-use foreground-service type for its user-visible floating browser session. Distribution eligibility and store policy must be reviewed before a Play Store release.

## Package

`com.insomdroid.halobrowser`
