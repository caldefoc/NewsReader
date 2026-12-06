---
kind: configuration_system
name: Android SharedPreferences + PreferenceScreen Configuration System
category: configuration_system
scope:
    - '**'
source_files:
    - app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt
    - app/src/main/res/xml/preferences.xml
    - app/src/main/java/com/newsreader/NewsReaderApplication.kt
    - app/build.gradle
    - gradle.properties
---

## Approach

The app uses the Android platform's `SharedPreferences` backed by a declarative `PreferenceScreen` XML (`res/xml/preferences.xml`) as its sole user-facing configuration mechanism. There is no feature-flag framework, no `.env` files, and no runtime config service — all settings are persisted in the default preference file via `androidx.preference.PreferenceManager`. Build-time configuration (Gradle properties, signing keys) is handled separately through Gradle.

## Key Files

- `app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt` — typed, single-source-of-truth wrapper over `SharedPreferences`; every consumer reads through it rather than opening preferences directly.
- `app/src/main/res/xml/preferences.xml` — declarative UI for all user-editable settings (display, updates, notifications, cache, feeds/categories, import/export).
- `app/src/main/java/com/newsreader/NewsReaderApplication.kt` — bootstraps defaults via `PreferenceManager.setDefaultValues(...)` and runs legacy migration before defaults are stamped.
- `app/build.gradle` — build-time configuration: applicationId, SDK targets, signing, ProGuard, dependencies; release signing is loaded from environment variables or an untracked `keystore.properties`.
- `gradle.properties` — project-wide Gradle flags (AndroidX, Jetifier, Kotlin code style).

## Architecture & Conventions

1. **Single repository class.** `SettingsRepository` exposes each setting as a typed property (`updateIntervalMillis`, `wifiOnly`, `notificationsEnabled`, `darkMode`, `imageCacheSizeMb`, `cacheKeepDays`, `autoCleanupDays`, `scheduledHour/Minute`, …). Consumers construct it with a `Context` and read values — there is no global singleton accessor.

2. **Defaults declared in XML, validated in code.** `preferences.xml` declares `app:defaultValue` for every preference. `SettingsRepository` re-declares the same defaults (e.g. `DEFAULT_INTERVAL_TEXT = "3600000"`, `DEFAULT_IMAGE_CACHE_SIZE_TEXT = "100"`) and applies bounds at read time (`coerceAtLeast(MIN_INTERVAL_MILLIS)`, `coerceIn(MIN_IMAGE_CACHE_MB, MAX_IMAGE_CACHE_MB)`), so typos cannot disable the cache or reserve the whole device.

3. **One-time initialization in `Application.onCreate`.** The order is deliberate:
   - `SettingsRepository.migrateLegacy(this)` copies values from the old `settings` SharedPreferences file into the new default file (only if absent).
   - `PreferenceManager.setDefaultValues(context, R.xml.preferences, false)` stamps defaults only for missing keys.
   - Dark mode is applied to `AppCompatDelegate` immediately.
   - Notification channel is created.
   - Sync reconciliation is intentionally deferred until first launch (see comment about Robolectric Room connection issues).

4. **Legacy migration path.** Older builds stored some values in a separate `settings` SharedPreferences file under a different key set. `migrateLegacy` / `migrateFrom` copies them once (guarded by `KEY_LEGACY_MIGRATED`), converting the interval from `Long` to the `String` representation that `ListPreference` expects. Keys not present in the legacy file are untouched.

5. **Special sentinel values.** `NEVER = "never"` is used for `auto_cleanup_days` and `cache_keep_days`; `SettingsRepository.keepDaysOrNull` returns `null` for this sentinel, which callers interpret as "disabled". The scheduled time keys (`scheduled_hour`, `scheduled_minute`) are deliberately *not* declared in `preferences.xml`; their presence/absence is the signal distinguishing "scheduled for 00:00" from "never configured".

6. **Consumers everywhere.** `SettingsRepository` is instantiated in `MainActivity`, `NotificationService`, `RssSyncService`, `CleanupWorker`, `DownloadScheduler`, `DownloadWorker`, `SyncScheduler`, `SettingsFragment`, and `NewsReaderGlideModule` (for Glide image cache size). All of these are read-only accessors — writes happen exclusively from the Settings screen.

7. **Build-time secrets via env vars.** `app/build.gradle` loads signing credentials from `NEWSREADER_KEYSTORE_FILE`, `NEWSREADER_KEYSTORE_PASSWORD`, `NEWSREADER_KEY_ALIAS`, `NEWSREADER_KEY_PASSWORD` environment variables, falling back to an untracked `keystore.properties` in the repo root. If any value is missing, `hasReleaseSigning` is false and the release build proceeds unsigned — CI can still run `bundleRelease`.

8. **Room schema generation.** Kapt arguments configure Room to write JSON schemas to `app/schemas/`; generated migration files live alongside the database definition.

## Conventions & Constraints

- Every user-visible setting has a matching entry in `preferences.xml` with an `app:key` that matches the corresponding constant in `SettingsRepository.Companion` (e.g. `dark_mode`, `update_interval`, `wifi_only`, `notifications_enabled`, `cache_keep_days`, `auto_cleanup_days`, `keep_favorites`, `image_cache_size`).
- Defaults in `preferences.xml` and defaults/constants in `SettingsRepository` must stay in sync; the repository re-validates on read as a safety net.
- Values are bounded at read time: update intervals are coerced to at least `MIN_INTERVAL_MILLIS` (15 min); image cache size is coerced to `[MIN_IMAGE_CACHE_MB, MAX_IMAGE_CACHE_MB]` (10–1000 MB).
- Legacy migration is idempotent: both `migrateLegacy` and `migrateFrom` check `KEY_LEGACY_MIGRATED` and return early if already migrated.
- Scheduled time is represented by two separate integer keys (`scheduled_hour`, `scheduled_minute`) rather than a single preference; `scheduledTimeSet` checks whether either key exists.
- Release signing requires all four credential fields to be non-null and non-empty; otherwise the build continues unsigned — this is enforced by the `every { value -> value != null && !value.toString().trim().isEmpty() }` check in `app/build.gradle`.
- `gradle.properties` pins project-wide flags (`android.useAndroidX=true`, `android.enableJetifier=false`, `kotlin.code.style=official`) but contains no secrets.