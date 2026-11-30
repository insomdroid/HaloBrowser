# HaloBrowser — Floating Browser Specification 1.0

**Status:** Product baseline agreed on 30 November 2026  
**Package:** `com.insomdroid.halobrowser`  
**Platform:** Android 7.0–16 (API 24–36)  
**Target / compile SDK:** 36  
**Implementation:** Kotlin, Jetpack Compose for app-owned UI, Android Views + WebView for browser/overlay surfaces

This document is the product and engineering source of truth for implementation. It separates agreed requirements from implementation status. A requirement listed here is not considered implemented until the code and its tests demonstrate it.

## 1. Product definition

HaloBrowser is an ad-free Android floating browser. Users can open several independent browser sessions represented by floating bubbles and switch between them while only one browser panel is visible at a time.

The app must not display in-app advertisements and must not include analytics, accounts, cloud sync, or server-side browsing data collection.

## 2. Platform and technology decisions

- Minimum supported Android version: Android 7.0 (API 24).
- Maximum validated platform target for this specification: Android 16 (API 36).
- `compileSdk` and `targetSdk`: 36.
- Kotlin with Jetpack Compose for the application-owned screens and controls.
- Android `WebView` hosted with Android Views for web content and overlay integration.
- Foreground service and `SYSTEM_ALERT_WINDOW` overlay permission for user-visible floating browser operation.
- Room for browser records and metadata: bookmarks, history, and downloads.
- DataStore for app preferences and persisted bubble/overlay positions.
- Coroutines and Flow for asynchronous work and observable state.

Use stable AndroidX/Compose APIs compatible with compileSdk 36. Do not raise compileSdk or dependency baselines without checking SDK availability in GitHub Actions and updating this specification.

## 3. Core product requirements

### 3.1 Floating bubbles

- Support multiple browser bubbles/sessions at the same time.
- Each bubble represents its own browser session and retains its own navigation state.
- Users can create, select, drag, reposition, snap to screen edges, and close bubbles.
- Bubble management must remain usable while another app is in the foreground.
- Provide a dedicated bubble manager/strip for selecting and managing sessions.
- The initial acceptance target is at least five simultaneously available bubbles.
- Bubble position/preferences must be restored after the app/service is restarted where Android permits.

### 3.2 Single visible browser panel

- Only one browser panel is visible at any moment.
- Selecting a bubble switches the active session into the panel; it must not accidentally merge or replace another session's WebView state.
- Switching away from a session must preserve its state and allow it to continue loading in the background when the platform permits.
- The panel must be resizable and repositionable, with its geometry handled independently from bubble positions.
- Closing the panel hides it; it must not implicitly close the browser session.

### 3.3 Browser panel controls

The browser panel must provide:

- Address/search input with URL normalization and web search for non-URL text.
- Back, forward, reload/stop navigation controls.
- Page loading progress and page title/favicon where available.
- Mobile and desktop user-agent modes.
- Page zoom controls and WebView zoom support.
- JavaScript control/preference.
- File upload through the WebView file chooser.
- Download handling with visible progress/result and Android download/storage integration.
- Correct keyboard/IME handling and navigation behavior.

### 3.4 Browser Manager

Provide a manager screen/panel with these sections:

- **Tabs:** list and switch to open sessions; close sessions.
- **Bookmarks:** add, list, open, edit, and delete saved bookmarks.
- **History:** list and open visited pages; clear history.
- **Downloads:** list download records and expose their completion/error state and file-opening action where available.

The manager must not expose private/incognito browsing records.

## 4. Session lifecycle and persistence

### 4.1 Session states

The session controller must model these lifecycle states:

- `COLD`: session exists but its WebView has not been created.
- `ACTIVE`: session is attached to the visible browser panel.
- `BACKGROUND_WARM`: WebView is retained while another session is active.
- `SUSPENDED`: WebView resources have been released or paused under memory pressure; session metadata remains available for recovery.
- `CLOSED`: session is removed and its owned resources are destroyed.

State transitions must be explicit and tested. A session switch must not create duplicate WebViews or leak a WebView parent.

### 4.2 Persistence

- Persist normal-session metadata and enough navigation information to restore sessions after process/service recreation.
- Persist bookmarks, history, and download metadata in Room.
- Persist user preferences and bubble/overlay positions in DataStore.
- Handle corrupt or partially written data without crashing the browser.
- Do not promise restoration of WebView renderer memory/process state; recover by recreating a WebView and restoring the last safe URL/state.

### 4.3 Incognito

- Normal and incognito sessions must use isolated WebView profiles/data stores.
- Incognito sessions must not write browsing history, bookmarks automatically, or normal-session persistence.
- Incognito session metadata must not be restored after process death.
- When the last private session is closed, clear its private browsing data and destroy its WebView/profile resources.
- Private records must never appear in Browser Manager history/download views unless a user explicitly saves a downloaded file through Android's system flow; the app must not retain private browsing metadata.

## 5. Security and privacy requirements

- No app advertisements, analytics SDKs, accounts, cloud sync, or remote browsing telemetry.
- Keep WebView file access disabled by default; enable only the narrowly required file chooser flow.
- Do not expose JavaScript interfaces/bridges to arbitrary web pages.
- Keep Safe Browsing enabled when supported.
- Restrict top-level navigation to supported HTTP/HTTPS schemes; handle external schemes through an explicit safe handoff rather than silently loading them.
- Validate download destinations and file names; do not expose arbitrary filesystem paths to web content.
- Do not enable cleartext HTTP globally.
- Use separate normal/private storage profiles and test that cookies, cache, local storage, and history do not cross the boundary.
- Request overlay, notification, and foreground-service permissions only when needed and explain their purpose to the user.
- Review Android foreground-service type and Play distribution eligibility before release.

## 6. Optional local ad blocking

A local, user-controlled blocklist may be added as an optional browser feature. It must run on-device, must not use a remote filtering service, and must not introduce analytics or advertising. This is not a prerequisite for the first functional milestone.

## 7. Architecture responsibilities

Keep Android framework objects out of repositories and ViewModels unless the component explicitly owns the Android UI/service boundary. Do not store Activity, View, WebView, or WebView container instances in ViewModels.

Expected responsibilities (names describe the intended boundaries; implementation may be introduced incrementally):

- `FloatingBrowserService`: lifecycle/foreground-service entry point for the floating browser.
- `OverlayController`: add, update, resize, reposition, and remove overlay windows safely.
- `BubbleCoordinator`: create/select/close bubbles and coordinate bubble layout/selection.
- `BrowserHost`: attach/detach the active WebView to the one visible panel.
- `BrowserSessionRegistry`: own session identity, lookup, and lifecycle state.
- `BrowserSessionController`: navigation and lifecycle operations for one session.
- `BrowserManager`: coordinate tabs, bookmarks, history, and downloads UI/use cases.
- `SessionRepository`: persist and restore normal session metadata.
- `WebViewProfileManager`: create and isolate normal/private WebView data profiles.
- `DownloadController`: validate, enqueue, observe, and record downloads.

Prefer clear ownership and lifecycle boundaries over putting all browser behavior in one Service class. Compose screens should observe state rather than repeatedly query PackageManager/WebView or perform blocking work during recomposition.

## 8. Implementation milestones

Implement in this order, keeping every milestone buildable:

1. **Foundation:** Gradle/CI, app entry, permissions, foreground-service lifecycle.
2. **Overlay and bubbles:** overlay controller, draggable/repositionable bubbles, safe window lifecycle.
3. **Single browser panel:** WebView host, address/search, navigation, progress, panel geometry.
4. **Multi-session:** independent session registry/controllers, switch without losing session state, background loading.
5. **Browser Manager:** tabs, bookmarks, history, downloads screens and actions.
6. **Persistence:** Room records, DataStore preferences/positions, restore and corruption handling.
7. **Incognito:** isolated profiles, no persistence/history leakage, cleanup on last private close.
8. **Browser features:** user-agent mode, zoom, JavaScript preference, upload and download flows.
9. **Hardening:** renderer crash recovery, memory pressure/suspension, lifecycle/security tests, Android 12–16 validation.

Do not mark a milestone complete merely because the APK compiles; its behavior and acceptance checks must also pass.

## 9. Acceptance criteria

A release candidate must demonstrate:

- CI builds and uploads the expected APK artifact from the current `main` commit.
- Compatibility is checked on Android API 24 and representative versions through API 36; Android 12–16 are the primary modern-device validation range.
- At least five bubbles can be created and selected without losing the independent session URLs/navigation state.
- Exactly one browser panel is visible, and switching sessions attaches the correct WebView.
- A background session can continue a page load when Android resource/lifecycle conditions permit.
- Bubble and normal-session metadata restore after service/process recreation.
- Bookmarks, history, and downloads are available in Browser Manager and survive app restart.
- Incognito cookies/storage/history remain isolated from normal sessions; private sessions are not restored and their profile data is cleared when the last private session closes.
- File upload and download flows work with supported sites and Android system pickers/download handling.
- A WebView renderer crash can be recovered without crashing the entire app or corrupting other sessions.
- Overlay/service teardown does not leak windows, WebViews, or foreground notifications.
- No in-app ads, analytics, accounts, or cloud browsing-data services are present.

## 10. Out of scope

Unless the product specification is explicitly revised, do not add:

- App advertising or monetization SDKs.
- Analytics, telemetry, accounts, or cloud synchronization.
- Remote browsing-data collection or cloud-based ad filtering.
- Unrelated launcher features or unrelated general-purpose app functionality.

## 11. Current implementation status

The repository currently contains an early foundation: app entry/overlay permission flow, a foreground floating service, a basic bubble strip, a single WebView panel, basic address/navigation controls, and SharedPreferences session metadata. This is not yet the complete Floating Browser 1.0 specification.

The following are still planned/incomplete until verified in code and tests: robust independent bubble positioning/snapping and resizing, dedicated architecture components, Room and DataStore migration, Browser Manager, isolated incognito profiles, file upload, downloads manager, bookmarks/history, background loading guarantees, renderer recovery, lifecycle/security hardening, and broad API-level validation.

Update this section whenever a milestone is completed. Do not describe planned functionality as shipped.
