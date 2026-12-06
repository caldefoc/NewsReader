---
kind: logging_system
name: Android Logcat via android.util.Log with per-class tag strings
category: logging_system
scope:
    - '**'
source_files:
    - app/src/main/java/com/newsreader/service/RssParser.kt
    - app/src/main/java/com/newsreader/service/RssSyncService.kt
    - app/src/main/java/com/newsreader/work/CleanupWorker.kt
    - app/src/main/java/com/newsreader/ui/MainActivity.kt
    - app/src/main/java/com/newsreader/ui/SettingsActivity.kt
    - app/src/main/java/com/newsreader/ui/SettingsFragment.kt
    - app/src/main/java/com/newsreader/NewsReaderApplication.kt
    - app/build.gradle
---

## What system/approach is used

The NewsReader Android app has **no dedicated logging framework** (no Timber, SLF4J, java.util.logging, or custom logger abstraction). All log output goes directly through the Android framework API `android.util.Log`, writing to logcat.

There is no dependency on any logging library in `app/build.gradle`; the only logging-related import across the codebase is `android.util.Log`.

## Key files and packages

- `app/src/main/java/com/newsreader/service/RssParser.kt` — uses `Log.e("RssParser", ...)` for network and parsing errors.
- `app/src/main/java/com/newsreader/service/RssSyncService.kt` — uses `Log.d` for connectivity checks and `Log.e` for transport/invalid-feed/network/sync failures.
- `app/src/main/java/com/newsreader/work/CleanupWorker.kt` — uses `Log.e(TAG, "Cleanup failed", error)`.
- `app/src/main/java/com/newsreader/ui/MainActivity.kt` — uses `android.util.Log.e("MainActivity", "Refresh crashed", error)` at two crash sites.
- `app/src/main/java/com/newsreader/ui/SettingsActivity.kt` — uses `android.util.Log.d("SettingsActivity", ...)` for dark-mode preference tracing.
- `app/src/main/java/com/newsreader/ui/SettingsFragment.kt` — uses both `Log.d` and `Log.e` for settings lifecycle, OPML export/import, cache cleanup, and download removal.
- `app/src/main/java/com/newsreader/NewsReaderApplication.kt` — uses `android.util.Log.d("NewsReaderApplication", ...)` to trace dark mode preference.
- Test sources (`androidTest/...`) also use `android.util.Log` directly (e.g. `NotificationDeliveryDeviceTest.kt`).

## Architecture and conventions

1. **No central logger instance.** Each call site imports `android.util.Log` (or references it as `android.util.Log`) and writes directly.
2. **Tag convention:** A string literal class name is passed as the first argument to every `Log.*` call: `"RssParser"`, `"RssSyncService"`, `"MainActivity"`, `"SettingsActivity"`, `"SettingsFragment"`, `"CleanupWorker"`, `"NewsReaderApplication"`. The `CleanupWorker` additionally defines a `TAG` constant and passes it as `Log.e(TAG, ...)`, while all other files inline the string literal.
3. **Level usage pattern:** Errors go through `Log.e`, informational/debug traces through `Log.d`. No `Log.i`, `Log.w`, or `Log.v` calls appear in main source code (only `Log.w` appears in test code).
4. **Structured fields:** There is no structured logging. Messages are plain Kotlin string templates, e.g. `"Transport error at ${FeedUrlPolicy.safeHost(feed.url)}: ${error.reason}"`, embedding contextual values into the message text rather than passing separate key/value pairs.
5. **No log-level configuration or filtering.** Because `android.util.Log` is used directly, there is no runtime level switch; logs are emitted unconditionally.
6. **No ProGuard/R8 rules for logging.** The `proguard-rules.pro` file exists but contains no logging-specific keep rules, meaning log tags and messages are subject to normal minification/shrinking.
7. **Build types do not alter logging behavior.** The `release` build type enables `minifyEnabled true` and `shrinkResources true`, but does not strip `Log` calls or gate them behind a debug flag.

## Conventions and constraints

- **Observed convention:** Every production log call uses `android.util.Log` with a string-literal tag matching the owning class name. This is enforced by the current code style, not by a linter rule (no lint rule enforcing this was found).
- **Observed constraint:** No third-party logging library is declared in dependencies, so adding one would require an explicit Gradle change.
- **Not enforced:** There is no compile-time or runtime mechanism preventing direct `Log` calls from business logic; callers can log anywhere.
- **Not enforced:** There is no distinction between debug/release logging levels — all `Log.d` and `Log.e` calls emit in release builds.