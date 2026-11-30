# HaloBrowser

HaloBrowser is an ad-free Android floating browser built around draggable browser bubbles and independent browser sessions. Multiple sessions can remain available while one browser panel is visible at a time.

## Product specification

**The source of truth is [Floating Browser Specification 1.0](SPECIFICATION.md).** Read it before implementing features or changing architecture, dependencies, permissions, or build configuration.

The specification defines the agreed product behavior, security/privacy constraints, architecture boundaries, implementation milestones, and acceptance criteria. Keep this README and the implementation aligned with it.

## Current implementation status

The repository currently contains an early foundation:

- Kotlin Android app shell with a Jetpack Compose entry screen.
- Overlay permission flow and foreground floating-browser service.
- Basic floating bubble strip and one visible WebView panel.
- Basic address/search, back, forward, reload, and session switching.
- Basic session metadata persistence using SharedPreferences.
- GitHub Actions debug APK workflow.

This is not yet a complete Floating Browser 1.0 implementation. In particular, isolated incognito profiles, Room/DataStore persistence, Browser Manager, bookmarks/history/downloads, file upload, robust bubble resize/snap, renderer recovery, and production hardening remain incomplete.

## Build guide

Build and validate through GitHub Actions on the `main` branch. The build workflow is `.github/workflows/android.yml`. A separate scheduled watcher in `.github/workflows/build-watch.yml` checks the latest `main` build every 10 minutes and fails its own run if the current commit's build failed or its APK artifact is missing. The watcher reports status; it does not modify source code or repair a failed build.

Current build baseline (must remain compatible with the installed SDK packages in CI):

- JDK 17
- Gradle 9.6.0
- Android Gradle Plugin 9.5.0
- Kotlin Compose plugin 2.4.21
- compileSdk 36
- targetSdk 36
- minSdk 24
- Android SDK packages: `platforms;android-36` and `build-tools;36.0.0`
- Compose BOM 2026.04.01
- AndroidX Activity Compose 1.13.0
- AndroidX Core KTX 1.18.0

Run the same debug task locally in a compatible Android SDK environment:

```bash
gradle --no-daemon assembleDebug
```

Expected APK:

```
app/build/outputs/apk/debug/app-debug.apk
```

### Build rules

1. Do not change SDK/plugin/dependency versions based on guesswork. Verify that the exact artifact/version exists and is compatible with compileSdk 36 before committing.
2. Keep Kotlin, Android Gradle Plugin, Gradle, JDK, Compose compiler/plugin, Compose BOM, and AndroidX versions mutually compatible.
3. Keep the GitHub Actions SDK package list synchronized with `compileSdk` and build-tools versions.
4. Run the full debug build after each source/configuration change; do not treat dependency resolution or resource processing alone as a successful build.
5. A build is successful only when `assembleDebug` completes and the APK upload-artifact step succeeds for the current `main` commit.
6. Fix the actual first failing task from the Actions log. Do not mask errors with `continue-on-error`, skipped tasks, or weakened checks.
7. Keep the repository buildable at every milestone. Add tests for behavior as the relevant feature is introduced.
8. Do not claim a feature is implemented solely because a build passes; use the acceptance criteria in [SPECIFICATION.md](SPECIFICATION.md).

## Platform and permissions

- Minimum Android: 7.0 (API 24).
- Target/compile SDK: 36 (Android 16).
- Floating browser use requires the user to grant Android's "Display over other apps" permission.
- The foreground service is declared as `specialUse`; review platform requirements and distribution eligibility before release.

## Package

`com.insomdroid.halobrowser`
