# NewsReader (Android) — Pre-Release Analysis & Recommendations

**Analysis date:** 13 November 2026
**Project:** `D:\programming\AndroidStudioProjects\NewsReader`
**Version analysed:** 1.0 (versionCode 1), git commit `dae1b30`
**Specification:** `rss_app_spec.txt`
**Documentation used as guide:** Qoder RepoWiki (`/.qoder/repowiki/en/content/**`)

**Method.** Static review of every Kotlin source file, resource, manifest and Gradle script in `app/src` (43 Kotlin files, 22 layouts/menus, 4 value files), cross-checked against the RepoWiki pages and the specification, including the user-feedback log appended to the spec. Every claim is referenced to a file and line so it can be independently checked.

**Live verification.** The installed build (`versionCode 1`, `versionName 1.0`, `targetSdk 34`, installed from `app-debug.apk` dated 16 Jul 2026) was then exercised on a connected device: **Xiaomi M2101K7BNY (Redmi Note 10S), Android 13 / API 33, 1080×2400, MIUI**. Checks performed: cold start and process-death restart; feed/category popup; article list and reader; favourite/unfavourite; Favorites filter; refresh; dark/light toggle and persistence; Settings (every visible preference); OPML export; Manage Feeds; rotation with an open dialog; WorkManager job state (`dumpsys jobscheduler`); notification delivery (`dumpsys notification`); runtime permission state; and direct inspection of the pulled Room database (729 articles, 8 feeds, 2 categories) with SQLite. Findings marked *Verified* below were observed on this device, with screenshots and logs retained in the analysis workspace. **Not run:** Gradle build, lint, unit/instrumentation tests (no build was required — the installed APK matches the current source timestamps).

---

## 1. Executive summary

NewsReader is a **working, local-only RSS reader with a genuinely usable core**: feeds, categories, a date-sorted article list, read/unread, article and (article-level) favourites, share, OPML export, dark theme and pull-to-refresh all exist and are wired together. The architecture (Room + Flow repository + coroutines + WorkManager) is sound for a small app.

It is, however, **not ready for a public release**, and several headline features that the UI advertises simply do not function:

1. **Background updates never run.** Periodic sync is scheduled *only* in `BootReceiver` (i.e. after a device reboot) — see `BootReceiver.kt:12-26`. The app never schedules work at install, at start-up, when a setting changes, or when a feed is added. Additionally every boot enqueues *another* periodic worker (plain `enqueue`, not `enqueueUniquePeriodicWork`), so a long-lived install accumulates duplicate sync jobs.
2. **The Update and Notification settings sections are inert.** `RssSyncService`, `NotificationService` and `BootReceiver` read `context.getSharedPreferences("settings", …)` (`RssSyncService.kt:23`, `NotificationService.kt:33`, `BootReceiver.kt:19`) while the Settings UI writes to `PreferenceManager.getDefaultSharedPreferences(…)` — a different file (`<package>_preferences`). Therefore "Wi-Fi only", "Auto update", "Update interval", "Notifications", "Sound" and "Vibrate" are **never read**; the code always sees the hard-coded defaults.
3. **The specified "scheduled update time" does nothing.** The time picker stores `scheduled_hour`/`scheduled_minute` (`SettingsFragment.kt:145-153`) and no code anywhere reads them.
4. **Offline reading does not exist.** There is no article pre-fetch, no image download, no image cache and no cache-size accounting; `Feed.downloadAllPictures` is stored but never used, `Article.imageUrl` is never populated, and `image_cache_size` is read by nothing. The About screen advertises "Offline reading support" (`AboutActivity.kt:17-30`) and the README advertises the same — that is currently false advertising.
5. **The specification's left sidebar does not exist.** The drawer code is commented out (`MainActivity.kt:89-113`) and the drawer is absent from `activity_main.xml`. Navigation is a `PopupMenu` built with ASCII decorations (`MainActivity.kt:233-295`), and its "All Feeds" item has **no click listener** (`MainActivity.kt:246`), so it does nothing.
6. **Notifications are effectively broken on modern Android**: `POST_NOTIFICATIONS` is declared (`AndroidManifest.xml:9`) but never requested anywhere (0 hits for `requestPermissions`), sound/vibrate are set per-notification and therefore ignored on API 26+ (channel-controlled), the notification ID is hard-coded to `1` (`NotificationService.kt:16,62`), notifications fire on *manual* refreshes too (`RssSyncService.kt:69-78`), and there is no deep link to the article and no grouping.
7. **Per-feed "retrieve full article text" is effectively dead code.** `RssParser` stores `content = description` for every article (`RssParser.kt:118-127`), and the detail screen only fetches full text when `content` is **empty** (`ArticleDetailActivity.kt:73-91`). For any feed with a description, the setting is never consulted. Even when it fires, it dumps the raw HTML of the page (ads, navigation, CSS) into the WebView.
8. **Release compliance blockers**: `targetSdk 34` (`app/build.gradle:14`) is below the Google Play requirement for new apps/updates in Nov 2026 (API 36, deadline 31 Aug 2026, extension to 1 Nov 2026); no signing config, no AAB path, no privacy policy, no Data safety preparation, and `usesCleartextTraffic="true"` permits plaintext HTTP for every feed and WebView (`AndroidManifest.xml:23`).
9. **Crash-class defects**: `EditFeedDialog`/`EditCategoryDialog`/`AddCategoryDialog` take constructor parameters (`EditFeedDialog.kt:19-22`, `EditCategoryDialog.kt:13-16`, `AddCategoryDialog.kt:13-15`). `DialogFragment` must have a public no-arg constructor; a rotation or process-death restore while a dialog is open will throw `Fragment.InstantiationException`.
10. **Security hardening for a content viewer is missing**: JavaScript is enabled in a WebView showing untrusted feed HTML with no URL interception, no file-access restrictions, no Safe Browsing (`ArticleDetailActivity.kt:66-70`), and feed URLs are never validated (no scheme allow-list, so `file:`, `content:` or `javascript:` URLs are accepted via Add Feed or OPML import).
11. **The app opens to a blank screen on every cold start** — reproduced 3/3 times on device after process death. 729 articles and 8 feeds exist in the database, but the list stays empty with **no empty-state message** until the user taps a filter chip. Cause: the adapter is created asynchronously while `loadArticles()` returns early if it is not yet initialised, and nothing retries (`MainActivity.kt:186-231,343-344`). This is the most visible defect a new user will hit.
12. **Rotating the screen with an Edit Feed dialog open crashes the app** — reproduced. `Fragment$InstantiationException: Unable to instantiate fragment … EditFeedDialog: could not find Fragment constructor` (the dialog takes constructor arguments; `EditFeedDialog.kt:19-22`). The process dies; the same applies to the category dialogs.
13. **Dates are wrong for at least one major feed** — Sound on Sound publishes `<pubDate>Tue, 03 Nov 2026 18:25 +0000</pubDate>` (RFC 822 without seconds). The parser's six formats all require seconds (`RssParser.kt:16-23`), the date silently becomes "now", and every newly ingested item from that feed is stamped with the sync time. The reader then shows "Nov 13, 2026 at 16:04" for an article published on 3 November. Verified in the database (the newest batch shares the sync timestamp) and on screen.

A more detailed but still compact verdict: **the "read the news" loop works; the "stay up to date automatically", "work offline", "notify me" and "publish it" loops do not — and two of the defects above (blank start, rotation crash) would each be a one-star review on their own.**

**Release recommendation:** do not publish yet. Fix the P0 items in §12 (estimated 2–4 weeks of focused work for a single developer), then ship a closed beta on Play internal testing / F-Droid before a public launch.

---

## 2. What exists today (architecture at a glance)

```
UI (Activities + DialogFragments + one ListAdapter)
  MainActivity            article list, chips, feed/category popup, FAB
  ArticleDetailActivity   WebView reader, share, favourite, read/unread
  SettingsActivity → SettingsFragment (PreferenceFragmentCompat)
  ManageFeedsActivity / ManageCategoriesActivity (list + dialogs)
  AboutActivity
        │
        ▼
NewsRepository (thin pass-through to DAOs)
        │
        ▼
Room 3.0 schema (categories ─┬─ feeds ── articles)
        │
        ▼
Services: RssParser (XmlPullParser), RssSyncService, NotificationService,
          OpmlManager, RssSyncWorker (WorkManager), BootReceiver
```

Good decisions worth keeping: Room as the single source of truth with `Flow`-based observation; sensible foreign keys (`CASCADE` articles on feed delete, `SET_NULL` feeds on category delete — `Article.kt:8-25`, `Feed.kt:8-19`); unique `(guid, feedId)` index; repository indirection; work confined to `Dispatchers.IO`; no account, no analytics, no ads, no network calls other than user-added feeds (a real privacy selling point).

---

## 3. Feature status against the specification

### 3.1 Fully implemented

| # | Feature | Evidence |
|---|---|---|
| 1 | Local persistence of categories, feeds and articles with referential integrity | `NewsReaderDatabase.kt`, `Category.kt`, `Feed.kt`, `Article.kt:8-25` |
| 2 | Add feed with name, display name, URL, category and per-feed flags | `AddFeedDialog.kt:19-87` |
| 3 | Edit/delete feed, including change of category, display name and flags | `EditFeedDialog.kt:31-109`, `ManageFeedsActivity.kt:77-91` |
| 4 | Add/edit/delete category; deleting a category keeps its feeds (uncategorised) | `ManageCategoriesActivity.kt`, `Feed.kt:10-17` |
| 5 | Article list aggregated across all feeds and sorted by **date**, not source | `ArticleDao.kt:9-10` |
| 6 | Newest / oldest sort, favourites-only filter, with visual chip selection | `MainActivity.kt:297-328`, `ArticleDao.kt:21-22,33-34` |
| 7 | Open an article and mark it read automatically | `MainActivity.kt:384-393` |
| 8 | Mark read / unread explicitly from the article screen | `ArticleDetailActivity.kt:160-171` |
| 9 | Favourite (star) an **article** from the list and the reader, with gold star state and toast | `ArticleAdapter.kt:47-58`, `ArticleDetailActivity.kt:172-187` |
| 10 | Favourites filter | `MainActivity.kt:322-327` |
| 11 | Share an article (`ACTION_SEND` chooser) from menu and FAB | `ArticleDetailActivity.kt:192-198` |
| 12 | Open article in the phone's browser | `ArticleDetailActivity.kt:200-205` |
| 13 | Manual refresh from the toolbar and pull-to-refresh | `MainActivity.kt:225-230,402-405` |
| 14 | Dark/light toggle persisted and applied across screens | `NewsReaderApplication.kt:25-38`, `SettingsFragment.kt:78-100`, `values-night/themes.xml` |
| 15 | OPML export to `Download/` with a timestamped file name | `OpmlManager.kt:72-93,95-123` |
| 16 | Manual cleanup of read articles with selectable retention (1 day – 4 weeks) | `SettingsFragment.kt:177-196`, `ArticleDao.kt:57-58` |
| 17 | Basic About screen | `AboutActivity.kt`, `activity_about.xml` |
| 18 | Empty states for "no feeds"/"no articles" and for the manage screens | `MainActivity.kt:368-379`, `*Activity.kt` |
| 19 | Unit + instrumentation test scaffolding (7 files, ~1,250 lines) | `app/src/test`, `app/src/androidTest` |

### 3.2 Partially implemented (present but broken, fragile or incomplete)

| Feature | What exists | What is wrong | Evidence |
|---|---|---|---|
| **Background sync** | `RssSyncWorker`, `BootReceiver`, periodic builder | Scheduled only on boot; duplicates per boot; no constraints; no re-schedule after settings change; never at first run | `BootReceiver.kt:12-26` |
| **Update interval / auto-update / update-on-start / scheduled time / Wi-Fi-only** | Settings UI and stored values | Settings file mismatch — values never read; scheduled time never used; `update_on_start` never read | `preferences.xml:17-46`, `RssSyncService.kt:23`, `BootReceiver.kt:19-21` |
| **Notifications** | Channel creation, builder, sound/vibrate code | No `POST_NOTIFICATIONS` request; prefs never read; sound/vibrate ignored on API 26+; fixed ID; fires on manual refresh; no deep link/group/summary | `NotificationService.kt:32-63`, `RssSyncService.kt:69-78` |
| **In-app browser / full content** | WebView with feed HTML, share, open-in-browser | Renders feed `description`, not the article page; `loadDataWithBaseURL(null, …)` breaks relative images; JS enabled; links navigate away with no back support; duplicate title | `ArticleDetailActivity.kt:66-93` |
| **Images in articles** | HTML `<img>` can render if absolute | No base URL, no `content:encoded`/`media:*` parsing, no `imageUrl`, no thumbnails, no download, no cache | `RssParser.kt:39-107`, `Article.kt:36` |
| **Filter by source** | Feed/category hierarchy in a popup menu | "All Feeds" header has no listener; headers are not clickable as real navigation; selection not reflected in the chip row or title | `MainActivity.kt:242-292` |
| **Per-feed "retrieve full text"** | Checkbox, DB flag, fetch code | Unreachable for articles with a description; raw page HTML stored; no readability extraction; no sanitisation | `RssParser.kt:118-127`, `ArticleDetailActivity.kt:73-91,143-153` |
| **Per-feed "download all pictures"** | Checkbox and DB flag | Never read anywhere | `AddFeedDialog.kt:68`, `EditFeedDialog.kt:92` (0 consumers) |
| **Per-feed Wi-Fi only** | DB flag checked during sync | Works, but has no user feedback and is silently skipped; global setting above it is broken | `RssSyncService.kt:32-34` |
| **Cache management** | Retention list, clean-now action, keep-favourites switch, image cache size | Only manual cleanup works; `auto_cleanup_days` and `image_cache_size` are read by nothing; `keep_favorites` switch is ignored because the SQL always excludes favourites | `SettingsFragment.kt:177-196`, `ArticleDao.kt:57-58` |
| **OPML import** | File picker + parser + insert | Nesting/level tracking broken (category reset on any `</outline>`); no dedupe; no validation; toast claims success even on failure; no `atom` type; no report | `OpmlManager.kt:31-70`, `SettingsFragment.kt:198-209` |
| **Dark mode** | Toggle, night resources, per-activity `localNightMode` | Works but fragile: each Activity duplicates theme logic, `ArticleDetailActivity`/`AboutActivity` do not; no "follow system"; hard-coded hex colours; no edge-to-edge | `MainActivity.kt:51-63`, `ManageFeedsActivity.kt:32-35`, `ArticleDetailActivity.kt:25-35` |
| **Read/unread** | Auto-read on open, explicit menu actions | No visual read state in the list, no swipe/long-press action, no "mark all read", no unread filter chip (enum exists but is unreachable) | `ArticleAdapter.kt:39-63`, `MainActivity.kt:42-44` |
| **Favouriting** | Article star works | Favourite a **feed** is not exposed anywhere (`Feed.isFavorite` has no reader/writer in UI) | `Feed.kt:27` |
| **Cold start / first render** | Adapter created when the feed flow emits; `loadArticles()` called in `onCreate`/`onResume` | Blank list with no empty-state message on cold start, even with 729 articles and 8 feeds; list appears only after a filter chip is tapped (reproduced 3/3 on device) | `MainActivity.kt:186-231,343-344` |
| **Dates** | Six `SimpleDateFormat` patterns | Feeds whose dates omit seconds (e.g. Sound on Sound's `Tue, 03 Nov 2026 18:25 +0000`) fall back to `System.currentTimeMillis()`; the feed appears "Just now" and the detail screen shows the sync time, not the publication time (verified) | `RssParser.kt:16-23,114,130-141` |
| **Tests** | 7 files | No UI tests, parser tests use reflection, OPML test asserts invalid (unescaped) XML as expected behaviour, no sync/notification/background tests, no CI | `RssParserTest.kt:22-34`, `OpmlManagerTest.kt:17-25,101-107` |

### 3.3 Not implemented

| Feature (required by spec unless noted) | Status |
|---|---|
| Left sidebar / navigation drawer showing categories and their feeds (or individual feeds when no categories) | **Absent.** Code commented out (`MainActivity.kt:89-113`), no drawer in layout, `nav_menu.xml`/`nav_header.xml` are orphan resources |
| Offline reading — download full articles for later | **Absent.** No prefetch, no storage of full text at sync time, no offline indicator |
| Image cache with configurable maximum size | **Absent.** No image pipeline; Glide is declared but never referenced |
| Auto-cleanup of read items on a schedule | **Absent** (`auto_cleanup_days` unused) |
| Scheduled update at a pre-determined time | **Absent** (`scheduled_hour/minute` written, never read) |
| Auto-update at launch | **Absent** (`update_on_start` unused) |
| Favourite/star a feed and filter by it | **Absent** (field only) |
| Filter by source as a first-class filter | **Partial only** (popup; does not compose with newest/oldest) |
| Unread filter | **Missing from UI** |
| Search (articles or feeds) | **Absent** (not in spec, but a competitive baseline) |
| Mark all as read | **Absent** |
| Reader typography controls (font size, line height, theme) | **Absent** |
| Widget / notification deep link / share-target OPML import | **Absent** |
| RSS/Atom completeness: Atom `<link href>`, RDF/RSS 1.0, `content:encoded`, `media:content`, `<enclosure>`, `dc:creator`, `dc:date`, JSON Feed | **Absent** (parser handles only a subset of RSS 2.0 — `RssParser.kt:55-85`) |
| Feed discovery / URL validation / duplicate detection | **Absent** (`getFeedByUrl` exists, never called) |
| Per-feed notification control, quiet hours, sync errors surfaced to the user | **Absent** |
| Localisation (any language) | **Absent** — 154 hard-coded UI strings in Kotlin, plus 9 in layouts; only 27 in `strings.xml` |

### 3.4 Spec scorecard

| Status | Count | Items |
|---|---|---|
| Fully met | 8 | date-sorted list; no eager full download; refresh; share; external browser; feed CRUD; category CRUD + assignment; About |
| Partially met | 11 | sidebar (no), in-app reader, images, source filter, read/unread, favourites (feed), dark mode, OPML, notifications, cache, per-feed settings |
| Not met | 3 | sidebar, scheduled/auto updates, offline reading |

> Note: the table above counts each numbered requirement in the spec from line 3 to line 27. The app thus covers roughly **36% fully, 50% partially, 14% not at all** of the written requirements — but the partial items include most of the *user-visible* ones, which is why it feels further along than it is.

---

## 4. Settings audit — which switches actually do something

This is the single most important table in this document, because inert settings are a trust problem, not just a bug.

| Preference key | UI location | Actually read by | Effective? |
|---|---|---|---|
| `dark_mode` | Display | `NewsReaderApplication`, `MainActivity`, `SettingsActivity`, `Manage*Activity`, `ArticleDetailActivity` | ✅ Yes |
| `update_interval` | Updates | `BootReceiver` only, from the wrong file; the UI shows **"Not set"** because the ListPreference value is absent | ❌ No |
| `update_on_start` | Updates | nothing | ❌ No |
| `auto_update` | Updates | `BootReceiver` only, wrong file | ❌ No — **verified**: the switch was OFF on the device, yet a periodic sync ran at 16:02 and two jobs stayed scheduled |
| `scheduled_update_time` | Updates | nothing (writes `scheduled_hour/minute`, no reader) | ❌ No |
| `wifi_only` | Updates | `RssSyncService` reads `"settings"` file, so always `false` | ❌ No |
| `notifications_enabled` | Notifications | `NotificationService` reads `"settings"` file | ❌ No |
| `notification_sound` | Notifications | same wrong file **and** ignored on API 26+ | ❌ No |
| `notification_vibrate` | Notifications | same wrong file **and** ignored on API 26+ | ❌ No |
| `cache_keep_days` | Cache | `SettingsFragment.cleanCache` | ✅ Yes (manual only) |
| `auto_cleanup_days` | Cache | nothing | ❌ No |
| `keep_favorites` | Cache | nothing (SQL hard-codes "don't delete favourites") | ⚠️ Always-on, switch meaningless |
| `image_cache_size` | Cache | nothing (no image cache) | ❌ No |
| `clean_cache` (action) | Cache | `SettingsFragment` | ✅ Yes |
| `import_opml` / `export_opml` | Import/Export | `SettingsFragment` / `OpmlManager` | ⚠️ Export works only where legacy storage is available; import is lossy |
| `manage_feeds` / `manage_categories` | Feeds / Categories | launches screens | ✅ Yes |

**Result: 4 of 14 settings have the effect their label promises.** Fixing this (one shared `SharedPreferences` plus real consumers) turns the product from "misleading" into "as advertised" and is not architecturally hard.

**On-device confirmation (Android 13):**
- The Updates screen displays **"Update Interval — Not set"**, because the ListPreference has no persisted value, while the scheduler independently assumed 1 hour.
- With **Auto Update switched OFF**, `dumpsys jobscheduler` still showed **two** WorkManager `SystemJobService` jobs for `com.newsreader`, each with ~58 minutes of minimum latency — the duplicate periodic workers created on different boots, all reading `auto_update` from the empty `"settings"` file and therefore defaulting to `true`. A background sync did run at 16:02 without any user action.
- Notifications: `dumpsys notification` reports `AppSettings: com.newsreader importance=NONE userSet=false`, `numEnqueuedByApp=12`, `numPostedByApp=0` — twelve notifications were attempted during testing, none reached the user, and the app never asks for the permission.
- The notification channel is created with `mVibrationEnabled=false` even though the "Vibrate" preference default is `true`, demonstrating that per-notification vibrate is ignored on API 26+.
- OPML export **did work** on this device (see §7.2, S-05): a 1,374-byte file appeared in `Download/`.

Root cause and fix sketch:

```kotlin
// Single source of truth (e.g. a SettingsRepository or extension)
val prefs = PreferenceManager.getDefaultSharedPreferences(context)

// Interval is a ListPreference → stored as String!
val intervalMs = (prefs.getString("update_interval", "3600000") ?: "3600000").toLong()
```

Then have `RssSyncService`, `NotificationService`, `BootReceiver` and any new scheduler read from that one place. `BootReceiver` currently calls `getLong("update_interval", 3600000L)` on a key the ListPreference stores as a `String` — harmless today only because the key is absent from the `"settings"` file; unifying the files without changing this line would throw `ClassCastException` on boot (`BootReceiver.kt:21`).

---

## 5. Status of the issues recorded in the user-feedback log (`rss_app_spec.txt`)

| User-reported issue | Current state | Notes |
|---|---|---|
| No way to refresh feed / refresh button unclear | ✅ Fixed | Toolbar refresh + swipe-to-refresh |
| Swipe-down refresh | ✅ Implemented | `MainActivity.kt:225-230` |
| Source shows "Unknown" / "RSS: News" | ⚠️ Improved in the UI, root cause remains | `displayName` works, but sync **overwrites** `Feed.name` with the parsed channel title on every fetch (`RssSyncService.kt:49-54`). Verified in the device DB: Pitchfork's `name` is `"RSS: News"` and `displayName` is `"Pitchfork"`; FutureMusic's `name` is the 130-character page title. OPML export writes `name`, so exports carry the ugly titles again. |
| Duplicated title on detail screen | ❌ Still duplicated | Toolbar title (`:57`) and body `articleTitle` (`:60`) both show the title |
| Star doesn't indicate state | ✅ Fixed | Gold star, toast, filter works |
| Feed/category lists disappearing from Settings | ✅ Fixed | Dedicated Manage screens |
| Dark mode not working | ✅ Fixed (fragile) | Per-activity `localNightMode`; no system-follow option |
| HTML shown in descriptions | ✅ Fixed | List strips tags; reader renders HTML. Better: parse with Jsoup (`echo` entities/scripts still leak) |
| Feed display name | ✅ Implemented | `Feed.displayName` is used in the list, reader, picker and Manage Feeds — but **not** in OPML export (`OpmlManager.kt:111`) |
| New: cold start shows a blank screen | ❌ New/confirmed | 729 articles present, list empty until a chip is tapped; no empty-state text (`MainActivity.kt:343-344`) |
| New: "Display" heading missing in Settings | ❌ Still present | The heading exists in the view tree but is laid out **under the app bar** (`uiautomator` bounds `[0,96][1080,215]`), so it is permanently hidden |
| New: dates wrong for some feeds | ❌ New/confirmed | Sound on Sound dates omit seconds → parser falls back to "now"; detail shows "Nov 13, 2026 at 16:04" for a 3 Nov article |
| New: notifications never delivered | ❌ Confirmed | 12 enqueued, 0 posted, permission never requested on API 33 |
| OPML export location | ⚠️ Works on some OS versions only | Writes public Downloads with `File`; on scoped storage this can fail (`OpmlManager.kt:75-85`) |
| OPML import loses categories | ❌ Not fixed | Level tracking resets on every `</outline>` (`OpmlManager.kt:61-66`) |
| Filter chips "All" is redundant with "Newest" | ❌ Not fixed | Both set `ALL`/`NEWEST` (`MainActivity.kt:298-312`) |
| Settings headings / separators / Display section | ✅ Addressed | Custom header layout, `DISPLAY` category first (`preferences.xml:4-12`) |
| About text clipped / version size / © year | ✅ Addressed | Hard-coded `marginTop="44dp"` hack (`activity_about.xml:39`); should use proper insets |
| Feed list dropdowns in Settings | ✅ Addressed via Manage screens | Not dropdowns, but legible and scalable |
| Category not shown when editing feed | ✅ Addressed | Spinner preselects (`EditFeedDialog.kt:64-70`) |
| Share button in detail | ✅ Works | Also FAB |
| Newly added feed not appearing | ⚠️ Race remains | Sync launched in the dialog's `lifecycleScope` after the dialog is dismissed (`AddFeedDialog.kt:61-79`); the coroutine may be cancelled. The list also only refreshes on `onResume` |

Two spec requirements were quietly dropped rather than fixed: the **left sidebar** and **auto/scheduled updates**. The popup menu is a workaround for the first; the second has never worked.

---

## 6. RepoWiki accuracy — treat the docs as aspiration, not evidence

The Qoder pages describe the intended system well but overstate several things and are stale in places:

| RepoWiki claim | Reality |
|---|---|
| "Background synchronization … WorkManager for reliable background scheduling" (`Project Overview`, `Background Processing`) | Scheduled only in `BootReceiver`; duplicates; no constraints; settings never read |
| "Offline-first design … Local caching via Room minimises repeated network requests" | Cache stores only feed body/description; no offline article or image download |
| "Lightweight adapters with diffing" | True (`ListAdapter`), but the host activity re-creates collectors on every filter change |
| "Comprehensive testing … Espresso UI tests, Mockito, 1500 lines" (`Testing Strategy`) | ~1,250 lines, no Espresso/UI tests, MockK (not Mockito), no sync/notification tests, reflection-based tests |
| "Validate migrations" | `fallbackToDestructiveMigration()` and `exportSchema = false`; no migrations exist |
| "Notification settings validated by tests" | No such tests; settings are not even read |
| Line references (e.g. `MainActivity.kt#L1-L426`, `build.gradle#L1-L46`) | Files are now 431 and 103 lines respectively; many references are off |
| "Release configuration, signing setup" (`Deployment and Distribution`) | No `signingConfig`, no minification, lint not gating, no CI |
| "OPML import handles nested category structures" | It does not |

**Recommendation:** after the fixes below, regenerate the RepoWiki, add a "Known limitations" page, and mark every claim that is not covered by a test. As it stands, a reader of the docs would believe the app already has offline mode, working scheduling and a tested notification system.

---

## 7. Security & privacy review

### 7.1 Declared permissions

| Permission | Declared | Used? | Assessment |
|---|---|---|---|
| `INTERNET` | ✅ | Yes | Required |
| `ACCESS_NETWORK_STATE` | ✅ | Yes (`RssSyncService.kt:84-96`) | Required for the connectivity/Wi-Fi gate |
| `WAKE_LOCK` | ✅ (`:7`) | Not by app code | Added transitively by WorkManager; declaring it explicitly is unnecessary noise |
| `RECEIVE_BOOT_COMPLETED` | ✅ | Yes (`BootReceiver`) | Only justified once scheduling is actually correct; otherwise remove |
| `POST_NOTIFICATIONS` | ✅ (`:9`) | **Never requested** | Permission prompt missing → notifications suppressed on Android 13+ |
| `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion=28`) | ✅ (`:10-11`) | Only by the legacy Downloads write | Not requested at runtime; unnecessary once SAF is used |
| `READ_EXTERNAL_STORAGE` (`maxSdkVersion=32`) | ✅ (`:12-13`) | **Unused** (SAF picker needs no permission) | Remove |

A modern, privacy-respecting reader needs **exactly two** permissions: `INTERNET` and `ACCESS_NETWORK_STATE`. Everything else here is either broken or avoidable.

### 7.2 Findings

| ID | Severity | Finding | Evidence | Recommendation |
|---|---|---|---|---|
| S-01 | **High** | `android:usesCleartextTraffic="true"` allows plaintext HTTP for every feed, redirect and WebView subresource. Feed content is rendered as HTML with JavaScript enabled, so an on-path attacker can inject script. | `AndroidManifest.xml:23` | Remove the flag; add `network_security_config.xml` permitting cleartext only for explicitly opted-in domains (or none); prefer HTTPS and surface a "this feed is not secure" notice |
| S-02 | **High** | WebView renders untrusted feed HTML with JavaScript on, default file access, no URL interception, no Safe Browsing, no base URL. Scripts in a malicious/compromised feed execute; links navigate inside the reader and there is no back handling (`canGoBack` unused), so Back exits the screen while the WebView has moved elsewhere. | `ArticleDetailActivity.kt:66-70,93` | JS off by default; `allowFileAccess=false`, `allowContentAccess=false`, `setSafeBrowsingEnabled(true)`; `shouldOverrideUrlLoading` → Custom Tab/browser (or in-WebView with working Back); sanitise with Jsoup (already a dependency, unused); `loadDataWithBaseURL(article.link, …)` so images resolve; `webView.destroy()` in `onDestroy` (currently absent) |
| S-03 | **High** | No validation of user-supplied feed URLs. `URL(url).openConnection()` accepts `file:`, `content:`, `javascript:`, as well as `http(s)://localhost` and private LAN addresses, and OPML import can add any of these without confirmation. | `RssParser.kt:27`, `AddFeedDialog.kt:50-83`, `OpmlManager.kt:49-52` | Allow-list `http`/`https`; reject loopback/link-local/private ranges by default; warn on HTTP; validate reachability and duplicate URL before insert; cap imports |
| S-04 | **Medium** | Unbounded reads. `getInputStream()` is consumed without a size limit or content-type check (`RssParser.kt:30,148`), and articles are stored without length caps → a hostile/huge feed can OOM the app and bloat the DB. | `RssParser.kt:27-31,143-153` | Cap response (e.g. 2 MB feed, 5 MB article), check `Content-Type`, stream with limits, truncate stored HTML |
| S-05 | **Medium** | OPML export writes to the public Downloads folder via `Environment.getExternalStoragePublicDirectory` + `FileOutputStream`, with no runtime permission and a write permission capped at API 28. **Verified on the test device (Android 13 / MIUI): the file was written successfully** (`Download/newsreader_export_20261113_160747.opml`, 1,374 bytes), so this is not currently broken — but it depends on OEM/provider leniency rather than a supported API, can fail on other Android 10+ devices, and will break if a future target SDK or ROM enforces scoped storage strictly. | `OpmlManager.kt:72-93` | `ACTION_CREATE_DOCUMENT` (SAF) with `application/xml`; return the chosen URI; delete both storage permissions; keep the current path only as a legacy fallback |
| S-06 | **Medium** | `allowBackup=true` with no `dataExtractionRules`/`fullBackupContent`. The Room DB (all subscriptions and reading history) is silently included in cloud backups. | `AndroidManifest.xml:17` | Add `android:dataExtractionRules` (31+) and `android:fullBackupContent` (≤30); decide explicitly whether subscriptions are backed up, and document it |
| S-07 | **Medium** | Notifications: permission missing, no channel-level control, no redaction/grouping, hard-coded ID, and manual refreshes trigger notifications. | `NotificationService.kt:32-63`, `RssSyncService.kt:69-78` | Request `POST_NOTIFICATIONS` with rationale; two channels (sound/vibrate vs silent) or one channel + user guidance; per-sync summary with `InboxStyle`, `setGroup`, unique IDs; only notify from background work, never from user-initiated refresh |
| S-08 | **Medium** | OPML export does not XML-escape names/URLs (`Tom & Jerry` produces invalid XML), and import accepts arbitrary counts of feeds. The unit test enshrines the escaping bug. | `OpmlManager.kt:109-118`, `OpmlManagerTest.kt:101-107` | Emit with `XmlSerializer`/`Xml.newSerializer`; escape; add `htmlUrl`, `type`; import in a transaction with dedupe and a per-import cap |
| S-09 | Low | `Log.e` writes feed URLs and exception details to logcat. | `RssParser.kt:34,150`, `RssSyncService.kt:39` | Trim URLs to host in logs; strip in release via a logging façade |
| S-10 | Low | Release build is unminified and unobfuscated; `proguard-rules.pro` keeps classes of a library that is not on the classpath. | `app/build.gradle:27`, `proguard-rules.pro:6` | Enable R8/minification with correct keep rules; remove stale rules |
| S-11 | Low | `BootReceiver` is `exported=true`; `tools:targetApi="31"` is misapplied on `<application>`. | `AndroidManifest.xml:23-24,62-69` | `exported=false` (system broadcasts are still delivered); remove the stray attribute |
| S-12 | Info | No certificate handling overrides, no custom `TrustManager`, no analytics SDK — genuinely good defaults. Backup of subscriptions is the only data leaving the device and only through OS backup. | — | Keep it that way; state "no data collected" in Data safety |

### 7.3 Data handling summary (for the Data safety form)

- Collected: **none** transmitted to the developer. Feed URLs, subscriptions, reading state stay in the local Room DB.
- Shared: only what the user chooses to share via Android share sheet.
- Network: direct connections to feed hosts the user adds; no analytics, ads or crash reporting.
- If a privacy policy says "we don't collect data", ensure the About screen and store listing match (currently they don't mention OFF by default permissions, and they do claim offline support that doesn't exist).

---

## 8. Google Play & distribution compliance

| ID | Requirement | Current state | Action |
|---|---|---|---|
| C-01 | **Target API 36** for new apps and updates from 31 Aug 2026 (extension 1 Nov 2026) | `targetSdk 34`, `compileSdk 34`, AGP 8.1.4 — confirmed by `dumpsys package` on the device (`targetSdk=34`) | Upgrade toolchain: Gradle 8.13+, AGP 8.13+/9.x, Kotlin 2.1+, `compileSdk = 36`, `targetSdk = 36`; migrate `kapt` → KSP; JDK 17/21 toolchain; test API 21 → 36 |
| C-02 | **Edge-to-edge** enforced at targetSdk 35+ | No insets handling: `AppBarLayout`/`FrameLayout`/`NestedScrollView` rely on system window fitting; M2 components do not auto-inset | Enable `enableEdgeToEdge()`, apply `WindowInsets` padding per screen (or migrate to Material 3), test with gesture nav and 3-button nav |
| C-03 | **Predictive back** at API 36 (system back animation; `onBackPressed` no longer called) | No `android:enableOnBackInvokedCallback`; no back handling in the WebView | Set `enableOnBackInvokedCallback="true"`, use `OnBackPressedDispatcher`, intercept back in the reader when the WebView can go back |
| C-04 | **Data safety form + privacy policy** mandatory | Neither exists in the repo; no privacy policy link in About | Draft policy ("no data collected, local-only"), complete Data safety, add link to About and Play listing |
| C-05 | **Storage access**: broad storage permissions discouraged; scoped storage | Legacy Downloads write + storage permissions | Move OPML to SAF, drop permissions (see S-05) |
| C-06 | **News apps policy** — apps declaring as news (or in News & Magazines, or describing themselves as news/magazines) must self-declare and provide verifiable per-source contact info; the FOSS reader **Flym** was archived after Play blocked updates on this basis (unverified third-party reporting) | App is named "News Reader", aggregates news feeds, no contact/source metadata | Decide positioning now: ship as a *feed/RSS reader*, avoid news-publisher claims, keep a support contact and privacy policy, be ready to complete the news self-declaration; consider F-Droid/GitHub as a parallel channel to de-risk |
| C-07 | **AAB**, signing, versioning | No `signingConfig`, `versionCode 1`, `versionName "1.0"`, `applicationId "com.newsreader"` (generic; likely taken/impersonation-prone) | Enrol in Play App Signing, build `bundleRelease`, bump version, choose a unique `applicationId` (e.g. reverse-DNS of a real domain) and an app name you can defend |
| C-08 | **No misleading claims** | About + README claim offline reading, image cache, "comprehensive" background sync | Remove or implement (see P0/P1) |
| C-09 | **Accessibility** (not a hard gate, but reviewed and user-visible) | 32dp star, low-contrast green on grey, decorative menu glyphs | See §9 |
| C-10 | **Lint/CI**: `abortOnError false`, `checkReleaseBuilds false`; no CI workflow | `app/build.gradle:32-35`; no `.github/` | Gate on `lintRelease`, add CI with unit tests + lint + assemble; fix lint baseline |

**Also required for a store listing:** screenshots/feature graphic, short/long description, content rating questionnaire, target audience, ads declaration ("no ads"), app access instructions ("no login required"), support email and website. None exist yet.

---

## 9. UI, design and accessibility

### 9.1 What works
- Consistent green primary colour, Material card list, chips for filters, FAB for the primary action, drawer replaced by a popup. The card list (`item_article.xml`) is readable and the relative-date formatting is friendly (`ArticleAdapter.kt:84-99`).
- Dark theme exists with `values-night` and a dark preference-header variant; the settings page now has section headers with separators and a Display section.
- Empty states and toasts provide minimal feedback.

### 9.2 Gaps and defects

| ID | Area | Issue | Evidence |
|---|---|---|---|
| U-01 | Navigation | No sidebar/drawer as specified; category/feed browsing is a popup with `"═══"`, `"▼"`, `"    •"` glyphs. "All Feeds" and "Uncategorised" headers are not actionable. TalkBack reads the glyphs literally. | `MainActivity.kt:233-295` |
| U-02 | Filters | "All" and "Newest" are identical; no Unread chip; the selected feed/category is invisible (no title change, no chip state); no unread counts | `MainActivity.kt:297-328`, `activity_main.xml:65-92` |
| U-03 | Reading list | No read/unread visual distinction; no swipe actions; no "mark all read"; no "new articles" divider | `ArticleAdapter.kt:39-63` |
| U-04 | Article screen | Title duplicated (toolbar + body); WebView nested inside `NestedScrollView` with `wrap_content` + `minHeight=400dp` (measurement/scroll jank); FAB overlays text; no author, no hero image, no reading progress | `activity_article_detail.xml:24-83`, `ArticleDetailActivity.kt:57-60` |
| U-05 | Images | No thumbnails in the list; inline images only when URLs are absolute; the parser never fills `imageUrl` | `item_article.xml`, `Article.kt:36` |
| U-06 | Feedback | Sync failures are silent (logged only); no "last updated" indicator; no error banner per feed; add-feed gives "Feed added" before any fetch has succeeded | `RssSyncService.kt:38-40,79-81`, `AddFeedDialog.kt:71-79` |
| U-07 | Dialogs | "Delete" is the *negative* button (easy mis-tap) in edit dialogs; no inline validation; no duplicate detection; adding from Manage Feeds does not refresh the list; dialogs crash on rotation (see §10) | `EditFeedDialog.kt:73-108`, `EditCategoryDialog.kt:29-49`, `ManageFeedsActivity.kt:52-54` |
| U-08 | Theme | Dark mode is applied per-Activity with duplicated code; no "system default"; hard-coded `#4CAF50`, `#FFD700`, `#E8E8E8`, `#2D2D2D`; `android:textColorPrimary` forced black/white, defeating `DayNight` semantics | `MainActivity.kt:50-63`, `values/themes.xml:3-17`, `values-night/themes.xml:4-19` |
| U-09 | Icon | Legacy green-square PNG icon (RSS globe glyph), no monochrome/themed layer, no adaptive safe-zone verification, `app:logo` of the launcher foreground is drawn in every toolbar (visual clutter) | `mipmap-*/ic_launcher.png`, `mipmap-anydpi-v26/ic_launcher.xml`, `activity_main.xml:23` |
| U-10 | Accessibility | 32dp favourite button; Chip default height ~32dp; `#4CAF50` on `#E8E8E8` is ≈2.7:1 (WCAG AA needs 4.5:1 below 18sp); 154 hard-coded strings prevent localisation of labels and content descriptions; no `plurals`; no TalkBack/switch-access testing | `item_article.xml:32-39`, `preference_category_header.xml:22-24`, `strings.xml` |
| U-11 | i18n | English-only; dates use hard-coded patterns (`"MMM dd, yyyy 'at' HH:mm"`, `"MMM dd, HH:mm"`), "1 hours ago" fixed but "2 days ago" is not pluralised; no RTL testing despite `supportsRtl="true"` | `ArticleDetailActivity.kt:131-134`, `ArticleAdapter.kt:84-99` |
| U-12 | About | Hard-coded feature list including unimplemented offline support; version string hard-coded rather than `BuildConfig.VERSION_NAME`; `marginTop="44dp"` hack positions text | `AboutActivity.kt:15-30`, `activity_about.xml:39` |
| U-13 | Structure | Settings still contains inert controls; per-feed settings live in a cramped dialog rather than a dedicated screen; no way to reorder categories/feeds (`Category.order` unused) | `preferences.xml`, `CategoryDao.kt:9` |
| U-14 | Layout | **Settings content underlaps the app bar**: the first "DISPLAY" header is laid out at y 96–215 while the green toolbar covers y 93–218, so it is permanently invisible. Verified with `uiautomator` bounds; visible in both light and dark themes. The About screen works around the same class of problem with `layout_marginTop="44dp"` | `activity_settings.xml:28-35`, `activity_about.xml:39` |
| U-15 | Settings copy | "Update Interval" displays **"Not set"** because the `ListPreference` has no persisted value; the scheduler silently uses 1 hour instead | `SettingsFragment.kt:44-53` |
| U-16 | Theme consistency (verified visually) | The FAB is cyan (`colorSecondary`) while the app bar/chips are green; the app bar stays bright green in dark mode; in light mode the section headers are pale green on pale grey (≈2.7:1, below WCAG AA) | `activity_main.xml:133-141`, `values/themes.xml:4-9` |

### 9.3 Design baseline for 2026
The current UI is Material 2 (`Theme.MaterialComponents.DayNight`). The contemporary baseline — and what FOSS peers such as Feeder, Capy Reader, Readrops and Aggregator ship — is **Material 3 with dynamic colour, edge-to-edge layout, a navigation rail on large screens and drawer on compact screens, and a reading view with typography controls**. This does not have to be a rewrite: migrating the theme to `Theme.Material3.DayNight` plus `enableEdgeToEdge()` and insets handling gets most of the visual benefit, and Material 3 components fix the low-contrast chips automatically. If a full redesign is out of scope, at minimum fix contrast, touch targets, the drawer/sidebar requirement and the duplicated title before launch.

---

## 10. Code-quality, robustness and crash risks

| ID | Severity | Defect | Evidence | Impact |
|---|---|---|---|---|
| B-01 | **Crash** | `DialogFragment`s with constructor arguments — **verified**: rotating with the Edit Feed dialog open threw `Fragment$InstantiationException: … could not find Fragment constructor` and killed the process | `AddCategoryDialog.kt:13-15`, `EditCategoryDialog.kt:13-16`, `EditFeedDialog.kt:19-22` | `InstantiationException` on rotation/process restore while a dialog is open (these dialogs receive the feed/category/listener this way) |
| B-02 | **High** | New `collect` launched on every filter change, never cancelled | `MainActivity.kt:343-382` | Multiple simultaneous collectors overwrite the list; stale filters win; coroutine/flow leak; contributes to the "filters don't work" history |
| B-03 | **High** | Adapter created asynchronously; `loadArticles()` returns early if not initialised; nothing re-triggers it — **verified on device: blank list with no empty-state text on 3/3 cold starts**, despite 729 articles in the DB; the list appears only after tapping a chip | `MainActivity.kt:186-231,343-344` | Cold start looks like data loss; a new user's first impression is an empty app |
| B-04 | **High** | Sync overwrites the user's feed `name` with the parsed channel title — verified in the device DB (`name="RSS: News"`, `displayName="Pitchfork"`; FutureMusic's `name` is a 130-character page title), and OPML export serialises `name` | `RssSyncService.kt:48-55`, `OpmlManager.kt:111` | User-edited names are lost on every sync; exports carry unusable titles; the "Unknown"/"RSS: News" symptom persists in data |
| B-05 | **High** | Full-text branch unreachable because `content = description` on insert — verified: `content = description` for **729/729** rows and `imageUrl`/`author` are empty for all of them | `RssParser.kt:118-127`, `ArticleDetailActivity.kt:73-91` | Per-feed "retrieve full text" silently does nothing; no image or author data is ever stored |
| B-06 | **High** | Periodic work accumulates: plain `enqueue` on every boot, no unique name, no constraints, no cancel on disable — **verified: two `SystemJobService` jobs scheduled simultaneously with ~58 min latency** | `BootReceiver.kt:22-25` | Duplicate syncs, battery/data drain, notifications at random times |
| B-07 | **High** | Room `fallbackToDestructiveMigration` at version 3, `exportSchema=false` | `NewsReaderDatabase.kt:16-17,35` | Every schema change wipes all subscriptions/articles for existing users |
| B-08 | Medium | `OnConflictStrategy.REPLACE` + autoGenerate id: a duplicate GUID insert deletes and re-inserts, losing read/favourite state | `ArticleDao.kt:36-40`, `Article.kt:18-24` | Reading state resets; possible duplicates via concurrent sync |
| B-09 | Medium | N+1 queries in sync: one `getArticleByGuid` per article, plus per-feed update | `RssSyncService.kt:58-64` | Slow sync, battery drain on large feeds |
| B-10 | Medium | `AddFeedDialog` triggers sync in the dialog's `lifecycleScope` after the dialog is dismissed; no callback to refresh the host list | `AddFeedDialog.kt:61-79` | Newly added feed may not sync; Manage Feeds list does not show it |
| B-11 | Medium | Date parsing: six fixed `SimpleDateFormat`s requiring seconds; falls back to `System.currentTimeMillis()` for unknown formats — **verified: Sound on Sound's `Tue, 03 Nov 2026 18:25 +0000` is unparseable, so items are stamped with sync time and the reader shows "Nov 13, 2026 at 16:04"** | `RssParser.kt:16-23,114,130-141` | Wrong dates, wrong sort order, misleading "Just now" labels |
| B-12 | Medium | Parser ignores Atom `<link href>`, `content:encoded`, `media:*`, `<enclosure>`, `dc:*`, JSON Feed; always decodes UTF-8 | `RssParser.kt:39-107` | Missing links/images for Atom and modern feeds; mojibake for non-UTF-8 |
| B-13 | Medium | `fetchFullContent` stores the entire raw page HTML | `RssParser.kt:143-153` | Reader shows ads/nav/CSS, huge rows, no images/relative URLs |
| B-14 | Medium | `stripHtml` regex-based; leaves `<script>` text and numeric entities; image-only posts become "No description available" | `ArticleAdapter.kt:65-78` | Garbled previews |
| B-15 | Medium | WebView never destroyed; no `onSaveInstanceState`; no state restoration for filters/scroll | `ArticleDetailActivity.kt`, `MainActivity.kt` | Memory leak, lost context on rotation, refetch on rotate |
| B-16 | Low | `RssSyncWorker.Result.retry()` is nearly unreachable because `syncAllFeeds` swallows every exception | `RssSyncWorker.kt:11-19`, `RssSyncService.kt:36-40` | Failures never retried with backoff |
| B-17 | Low | Dead/commented code: drawer, navigation handler, `updateNavigationMenu()` called from `onResume` | `MainActivity.kt:89-184,424-430` | Confusing maintenance, false impressions |
| B-18 | Low | Unused dependencies: Glide, Jsoup, webkit, navigation, viewmodel/livedata, `WAKE_LOCK` | `app/build.gradle:54-94` | ~1–2 MB APK bloat, longer builds, stale security surface |
| B-19 | Low | `gradle.properties` pins `org.gradle.java.home` to one machine's JDK 21 path | `gradle.properties:6` | Build breaks for contributors/CI |
| B-20 | Low | `Category.order` is never set or used; categories ordered arbitrarily | `CategoryDao.kt:9` | No user-defined ordering (competitive gap) |
| B-21 | Medium | OPML export serialises `Feed.name` (the parser-overwritten value) instead of `displayName`; the exported file contains "RSS: News" and the 130-character FutureMusic title | `OpmlManager.kt:109-118` | Round-trips through OPML re-import the ugly titles |
| B-22 | Medium | Settings content underlaps the toolbar, hiding the first section header (see U-14) | `activity_settings.xml:28-35` | The "DISPLAY" heading the user asked for is invisible |
| B-23 | Low | `update_interval` has no persisted value; the summary shows "Not set" while the scheduler assumes 1 hour | `SettingsFragment.kt:44-53` | Confusing, and hides the effective default |
| B-24 | Low | OPML export toast concatenates the path after `\n`; the toast truncates before the path is readable | `SettingsFragment.kt:170` | User cannot see where the file was saved |
| B-25 | Low | Notification attempts are silently dropped when permission is denied (12 enqueued / 0 posted, no user feedback or prompt) | `NotificationService.kt:32-63` | User believes notifications are enabled but never receives any |

---

## 11. Comparison with other Android RSS readers

### 11.1 Feature comparison (Nov 2026)

Where a cell could not be verified from first-party documentation it is marked *unverified*. "Local" means on-device only, with no account.

| App | Model | Offline & images | Full text / reader mode | OPML | Search | Widgets | Notes |
|---|---|---|---|---|---|---|---|
| **NewsReader (this app)** | Local, Room | **No offline downloads, no image cache, no thumbnails** | Description HTML only; "full text" path dead | Export works; import lossy | No | No | No account, ~8 MB APK, minSdk 21 |
| [Feeder](https://f-droid.org/packages/com.nononsenseapps.feeder/) | Local (GPLv3) | Yes | Parses HTML into native text | Yes | Yes (unverified) | unverified | Active (2.25.0, Oct 2026); closest FOSS peer |
| [Capy Reader](https://f-droid.org/packages/com.capyreader.app/) | Feedbin / FreshRSS / Miniflux / on-device | Yes | Full-content mode | Import/export | Yes | Headlines widget | Very active; dataSync FGS |
| [Readrops](https://f-droid.org/packages/com.readrops.app/) | Local + FreshRSS/Nextcloud/Fever/Google Reader | DB cache | unverified | Yes | unverified | No | Multi-account, folders |
| [Aggregator](https://f-droid.org/packages/com.tughi.aggregator/) | Local | Yes (local DB) | unverified | Yes + backup | unverified | No | Periodic jobs, folders; last release Jun 2024 |
| [Handy Reading](https://f-droid.org/packages/ru.yanus171.feedexfork/) | Local, offline-first | Yes, full text cached | Yes | Yes + auto-backup | Feed search (via cloud) | unverified | Very feature-rich, no sync by design |
| [FocusReader](https://play.google.com/store/apps/details?id=allen.town.focus.reader) | Local/OPML or Feedly, Inoreader, FreshRSS, Fever, Feedbin, BazQux, TT-RSS | Full article caching | Reading mode, 2 full-text services | Import | Yes | unverified | Free + ads/IAP |
| [FeedMe](https://play.google.com/store/apps/details?id=com.seazon.feedme) | Feedly/Inoreader/FreshRSS/TT-RSS/Fever/local | Offline with images + full text | Full-text offline, TTS | Yes (unverified) | unverified | unverified | No ads, IAP |
| [Pluma](https://play.google.com/store/apps/details?id=qijaz221.android.rss.reader) | Local + Inoreader | unverified | unverified | Export (secondary source) | Built-in feed search | unverified | Free + paid upgrade |
| [Feedly](https://feeder.co/knowledge-base/rss-basics/feedly-vs-inoreader/) | Cloud account | unverified offline on free tier | unverified | unverified | Pro | unverified | Free 100 feeds/3 folders, sponsored ads; Pro ~$6–8/mo |
| [Inoreader](https://www.inoreader.com/help/pro/offline-mode/what-is-offline-mode) | Cloud account | Pro offline: feeds, folders, tags, images, full content | Pro offline download | unverified | Pro | unverified | Free 150 feeds, no ads; Pro ~$9.99/mo |
| [NewsBlur](https://www.newsblur.com/features/native-apps) | Cloud account | Yes, stories + images | Text mode auto-fetches | unverified | Yes | Yes (unread/article) | Apps free; premium subscription |
| [Readwise Reader](https://alternativeto.net/software/readwise-reader/about/) | Cloud account | Offline caching | Reader mode, TTS | Yes | Full-text | unverified | Paid; read-later focus |

### 11.2 Where NewsReader stands

**Strengths**
- **Privacy position is genuinely differentiating**: no account, no ads, no analytics, no sync service — subscriptions stay on the device. Feedly/Inoreader/NewsBlur/Readwise all require accounts; FocusReader and FeedMe are ad/IAP-funded; Feeder/Capy/Readrops are the only true local-first peers.
- **Small surface area**: 8 MB debug APK, minSdk 21, no Google Play Services dependencies. F-Droid-friendly (once the news-policy/Play concerns are set aside).
- **Sane core**: date-sorted unified timeline, categories, per-feed flags, OPML — the "table stakes" are present.
- **Transparent failures**: the app has no lock-in; OPML export means users can leave (and therefore trust it more).

**Weaknesses against the FOSS baseline** (Feeder, Capy, Readrops, Aggregator, Handy Reading):
1. **Background sync is not reliable** — the single most important expectation of a reader ("news is there when I open it"). Every peer does this with WorkManager or a foreground sync service.
2. **No offline downloads or image caching** — peers cache articles and images; some (Handy Reading, FocusReader, FeedMe) are explicitly offline-first.
3. **Weak parser** — no `content:encoded`, `media:*`, Atom links, RDF, JSON Feed. Handy Reading and FocusReader handle these; Feeder parses HTML into native text for a cleaner reading surface.
4. **No full-text extraction quality** — dumping raw HTML into a WebView is far below the readability/reader-mode baseline.
5. **No search** — Feeder, Capy, FocusReader, NewsBlur, Inoreader all offer search; it is a top-three request in reader reviews.
6. **No widgets, no notification deep links, no unread counts** — standard in FocusReader, FeedMe, Capy (headlines widget), NewsBlur.
7. **No Material 3 / edge-to-edge / dynamic colour**, weaker accessibility and no localisation — visibly older than Feeder 2.25 (Oct 2026) or Capy Reader.
8. **No sync-service support** (FreshRSS, Miniflux, Feedbin, Fever, Google Reader API) — this is how Readrops, Capy, FocusReader and FeedMe let users keep devices in step; local-only is fine as a *choice*, but then the offline/background story must be excellent.

**Weaknesses against commercial apps** (Feedly, Inoreader, NewsBlur, Readwise):
- No cross-device read-state sync; no rules/filters/automation; no AI/read-later/TTS; no team/sharing features; no web app.
- These are out of scope for a v1 local reader, but they set user expectations for "RSS app" search results, so the store listing and About screen should be explicit about being **local-only**.

**Net position:** NewsReader is a credible **privacy-first local reader** that currently loses on the three things users actually judge daily — *does it update reliably*, *does it work offline*, *does it look modern* — and on the two things reviewers check — *search* and *accessibility*. Closing the P0/P1 items below would put it roughly at feature parity with Feeder/Readrops for a v1, with privacy as the differentiator.

---

## 12. Recommendations

Prioritised as **P0 = must fix before any public build**, **P1 = before/at public launch (first 4–8 weeks)**, **P2 = post-launch roadmap**. Each P0 has a concrete implementation direction. Items tagged *Verified* were reproduced on the connected Android 13 device; the rest are code-derived.

### P0 — Release blockers (do these first)

#### P0-1. Rebuild background sync properly
- Create a single `SyncScheduler` that uses `enqueueUniquePeriodicWork("feed-sync", ExistingPeriodicWorkPolicy.UPDATE, request)` with:
  - `Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED)`;
  - interval from the (now correctly read) preference, clamped to WorkManager's 15-minute minimum;
  - `setBackoffCriteria(EXPONENTIAL, 30s)`.
- Call it from `Application.onCreate()` (only when `auto_update`), from `BootReceiver`, and whenever `auto_update`/`update_interval` changes (`OnSharedPreferenceChangeListener`).
- Implement `scheduled_update_time` as a `OneTimeWorkRequest` with `setInitialDelay(until next HH:mm)` that re-arms itself; cancel on disable.
- Cancel all work by tag when auto-update is switched off.
- Use a foreground-free design (WorkManager only); do not add a foreground service for periodic sync.

#### P0-2. Unify preferences and make every switch real
- Replace the three `getSharedPreferences("settings", …)` calls with `PreferenceManager.getDefaultSharedPreferences`.
- Change `BootReceiver`'s `getLong` to `getString(...).toLong()`.
- Wire `wifi_only` (global) into `syncAllFeeds`, `update_on_start` into app start, `notifications_*` into `NotificationService`, `auto_cleanup_days` into a daily cleanup worker, `keep_favorites` into the delete query, `image_cache_size` into the image cache (P1).
- Add an instrumentation test that flips each preference and asserts the consumer sees it.

#### P0-3. Notifications that work on Android 13+
- Request `POST_NOTIFICATIONS` with rationale on first sync (or first launch after onboarding) using `ActivityResultContracts.RequestPermission`.
- Model sound/vibrate as **channels** (e.g. `news_sound` with sound+vibration, `news_silent` without) or document that the OS controls them; do not rely on per-notification `setSound`/`setVibrate` on API 26+.
- Post **one summary notification per sync** (`InboxStyle`, `setGroup`, `setGroupSummary`) with stable IDs; deep-link to the article list with the feed filter, or to the specific article.
- Only notify from background work; manual refresh must not notify.
- Respect `notifications_enabled`; for API < 26 check `NotificationManagerCompat.areNotificationsEnabled()`.

#### P0-4. Play compliance and toolchain
- Upgrade to `compileSdk/targetSdk 36`, AGP 8.13+/Gradle 8.13+, Kotlin 2.1+, KSP instead of kapt, JDK 17+.
- Adopt `enableEdgeToEdge()` and window-inset handling on every screen; verify on Android 15/16 and with gesture navigation.
- Add `android:enableOnBackInvokedCallback="true"` and `OnBackPressedDispatcher` handling (especially in the reader).
- Remove the machine-specific `org.gradle.java.home`.
- Add `signingConfig` (Play App Signing), build AAB, bump `versionCode`; choose a defensible `applicationId` and app name (see C-06/C-07).
- Enable R8/minification with correct keep rules; remove the stale `com.prof18.rssparser` rule.

#### P0-5. Security hardening
- Remove `usesCleartextTraffic`; add `res/xml/network_security_config.xml` with `cleartextTrafficPermitted="false"` by default and an explicit per-domain opt-in (or a user-level "allow insecure feeds" preference that warns).
- WebView: JS off, `allowFileAccess=false`, `allowContentAccess=false`, `setSafeBrowsingEnabled(true)`, `shouldOverrideUrlLoading` → Custom Tab/browser, `loadDataWithBaseURL(article.link, …)`, sanitise HTML with Jsoup (already a dependency), `webView.destroy()` in `onDestroy`.
- Validate feed URLs: `http`/`https` only, reject private/loopback hosts by default, warn on plaintext, dedupe on URL before insert.
- Cap response sizes and stored HTML lengths; check `Content-Type`.
- Remove `READ_EXTERNAL_STORAGE` and `WAKE_LOCK`; move OPML to SAF (`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT` with persistable permission) and delete `WRITE_EXTERNAL_STORAGE`.
- Add `dataExtractionRules` + `fullBackupContent`; set `BootReceiver exported=false`.

#### P0-6. Fix data-loss and correctness bugs
- Stop overwriting `Feed.name` in sync; store the fetched title in a separate `fetchedTitle` column and only use it when the user has not set a name/display name.
- Fix the full-text path: keep `content` distinct from `description` (parse `content:encoded` when available), trigger fetch when content is empty **or** shorter than the description, and store extracted text separately from raw HTML.
- Replace `fallbackToDestructiveMigration()` with real migrations; set `exportSchema = true` and commit schemas; write a migration for version 3 → 4 (add `fetchedTitle`, `etag`, `lastModified`, `readAt`, `imageUrl`).
- Change article insert to `OnConflictStrategy.IGNORE` (or an `UPSERT` that preserves `isRead`/`isFavorite`); dedupe by GUID with a stable identity.
- Fix OPML import (level-based nesting, dedupe, validation, a real success/failure report) and export (XmlSerializer escaping, `htmlUrl`, `type`).
- Fix the dialogs: no constructor arguments (use `arguments` bundle/newInstance + a ViewModel or fragment-result listener), and make Delete a separate destructive action, not the negative button.
- Fix `MainActivity`: one ViewModel + `StateFlow` selection/filter state, a single `flatMapLatest` flow, restore state on rotation; recreate the adapter exactly once and load articles after creation; make the popup's "All Feeds"/"Uncategorised" items actionable.
- **Fix the cold-start blank screen** (verified): initialise the adapter before the first load, always emit a list state (loading / empty / content), show a "No articles yet — add a feed or pull to refresh" action instead of an unlabelled blank screen, and call `loadArticles()` exactly once per filter change.
- **Fix date parsing** (verified): replace the six fixed patterns with a lenient parser that accepts RFC 822/1123 with and without seconds and numeric offsets (`Tue, 03 Nov 2026 18:25 +0000`), ISO 8601/RFC 3339 with `Z`/offsets/fractional seconds, and RFC 822 with obsolete zone names; store `pubDate` as `Instant`/epoch millis; never substitute "now" — store `null` and display "Undated" or the feed name. Add fixtures for each case.
- **Fix the Settings layout** (verified): the container must sit below the app bar (`app:layout_constraintTop_toBottomOf="@id/appBarLayout"`, or a `CoordinatorLayout` with `appbar_scrolling_view_behavior`); apply the same fix to About and remove its `44dp` margin hack.
- **Fix OPML output**: export `displayName` as `text` (and `name` as `title`), include `htmlUrl`, XML-escape, and surface the saved path in a dialog rather than a truncated toast.

#### P0-7. Honesty in the product
- Either implement offline reading or remove it from the About screen and README; same for "image cache size" and "auto cleanup".
- Show sync status (last updated, error per feed, "feed added but fetch failed") instead of claiming success prematurely.
- Add a privacy policy link and Data safety entry.

### P1 — Before/at public launch (first 4–8 weeks)

1. **Offline reading** (the biggest differentiator still missing): prefetch enabled articles at sync time (bounded, Wi-Fi-aware), store extracted text + image files, add a "Download" toggle per feed, an offline indicator, and a "remove downloads" action with storage accounting. Cache images with Coil 3 and enforce `image_cache_size`.
2. **Parser overhaul**: adopt a maintained RSS/Atom/JSON Feed parser (or extend the current one) covering Atom `<link href>`, `content:encoded`, `media:content`/`media:thumbnail`, `<enclosure>`, `dc:creator`, `dc:date`, RDF/RSS 1.0, charset detection, conditional GET (`If-None-Match`/`If-Modified-Since`), redirects, 429/503 backoff, gzip, and a max-articles-per-feed cap. Add fixture tests for each format.
3. **Full-text extraction**: integrate a readability-style extractor (Jsoup-based or `Readability4J`-style library), sanitise, store, and render with a stable base URL; show a "load original page" fallback.
4. **Search and filtering**: `SearchView`/search screen with FTS or indexed LIKE over title/description/author; combine source + unread + favourite + sort in one filter model; unread counts per feed/category; mark-all-read.
5. **Reading experience**: remove the duplicated title, add thumbnails to the list, reader typography controls (font size/line height), "follow system" dark mode, AMOLED option, date formatting via `DateUtils`/`DateTimeFormatter`, author and feed attribution, pull-to-refresh in the reader (optional), copy link.
6. **Cache lifecycle**: daily `PeriodicWorkRequest` for auto-cleanup, enforce `keep_favorites`, `image_cache_size`, and show "storage used". Add "delete all read" action.
7. **Accessibility pass**: 48dp minimum touch targets, ≥4.5:1 contrast (fix `#4CAF50` on light surfaces), content descriptions for all icon actions, TalkBack traversal order, font-scale testing at 200%, RTL, colour-blind-safe favourite state (icon shape + colour).
8. **Localisation**: extract all 154 hard-coded strings to `strings.xml`, add `plurals` (`1 hour`, `2 days`), ICU date formats, and one translated locale to prove the pipeline.
9. **App icon and branding**: adaptive icon with safe-zone-compliant foreground, monochrome/themed layer, round variant, no legacy square PNGs; consistent name ("NewsReader" vs "News Reader"); remove the launcher logo from toolbars.
10. **Testing and CI**: unit tests for parser fixtures, OPML round-trip, sync orchestration (MockWebServer), ViewModel state; Robolectric for Android-dependent logic; Espresso/Compose UI tests for the main flows; GitHub Actions running `testDebugUnitTest`, `lintDebug`, `assembleDebug`; a manual device matrix (API 21/25/29/31/33/35/36).
11. **Release engineering**: Play Console internal testing → closed testing → production; privacy policy; Data safety; store listing; content rating; news-policy decision; crash reporting (opt-in) and a feedback channel.

### P2 — Roadmap after launch

- Sync backends: FreshRSS, Miniflux, Feedbin, Fever, Google Reader API, Feedly/Inoreader OAuth (Readrops/Capy/FocusReader parity).
- Widgets (Glance): unread count, headlines list; notification digest improvements.
- Rules/automation: per-feed filters, mark-as-read rules, keyword muting.
- Reading extras: TTS, translation, read-later export (Pocket/Wallabag/Instapaper), save as PDF, share-as-image.
- Podcast/enclosure support (audio/video playback, media session).
- Feed discovery (paste a website URL, find its feed), import from other apps, OPML share target.
- Tablet/two-pane layout, navigation rail, dynamic colour, Material 3 Expressive refresh.
- Performance: Paging 3 for the article list, baseline profiles, image pipeline, incremental parsing.
- Data protection: optional SQLCipher-encrypted DB, biometric app lock.
- F-Droid listing + reproducible builds; GitHub Releases APK; public roadmap/changelog.

---

## 13. Suggested release plan

| Phase | Duration (1 dev) | Exit criteria |
|---|---|---|
| **Phase 1 – Stop the bleeding** | 1 week | P0-2 (prefs), P0-3 (notifications baseline), P0-6 (data-loss/crash fixes), P0-7 (honest copy) |
| **Phase 2 – Make "automatic" true** | 1 week | P0-1 sync scheduler + constraints + settings consumers + tests; background sync runs on a freshly installed app without reboot |
| **Phase 3 – Publish safely** | 1 week | P0-4 toolchain/edge-to-edge/back, P0-5 security/SAF/permissions, privacy policy, Data safety, AAB + signed release, internal testing track |
| **Phase 4 – Reach parity** | 2–4 weeks | P1-1 offline/images, P1-2/3 parser + full text, P1-4 search/filters, P1-7/8 accessibility + localisation |
| **Phase 5 – Public launch** | — | Closed testing feedback triaged; crash-free sessions > 99%; store assets; support channel; F-Droid in parallel |

**Go/no-go checklist for a public build**

- [ ] Background sync runs on a fresh install and after settings changes (no reboot required)
- [ ] Cold start shows content (or an explicit empty/loading state) without requiring a tap
- [ ] Rotating with dialogs open, and rotating the reader, never crashes
- [ ] Feed dates are correct for all test feeds, including feeds whose `pubDate` omits seconds
- [ ] Every Settings toggle verified to affect behaviour (instrumentation test)
- [ ] Notifications appear on API 33+ after granting the permission and respect the user's choice
- [ ] OPML export/import round-trips categories and special characters, on API 29–36
- [ ] Cleartext disabled by default; WebView hardened; URL validation in place
- [ ] No storage permissions; backup rules defined
- [ ] targetSdk 36, edge-to-edge and predictive back verified on Android 15/16
- [ ] Rotation/process-death tested on the reader, dialogs and main list (no crash, state restored)
- [ ] Offline reading either works or is not claimed anywhere
- [ ] Accessibility: contrast ≥ 4.5:1, 48dp targets, TalkBack pass
- [ ] Crash reporting or at least a feedback path; version/CHANGELOG; signing; privacy policy

---

## 14. Appendix A — Suggested target architecture (incremental, no rewrite)

```
ui/            Activities + Fragments, ViewModel per screen, StateFlow<UiState>
  main/        ArticleListViewModel: selection (all/feed/category/favourite/unread) + sort
  reader/      ReaderViewModel, WebView + Jsoup-sanitised content, font/theme prefs
  settings/    PreferenceFragmentCompat + a SettingsRepository wrapper
domain/        Use cases: SyncFeeds, MarkRead, ToggleFavourite, ExportOpml, ImportOpml
data/
  local/       Room (migrations, FTS), DAOs, entities with etag/lastModified/readAt
  remote/      FeedFetcher (OkHttp + conditional GET), FeedParser, ReadabilityExtractor
  prefs/       SettingsRepository (single source of truth)
work/          SyncScheduler, SyncWorker, CleanupWorker, DownloadWorker
```

This can be introduced screen by screen (`MainActivity` first) while keeping the existing Room schema, and it directly removes B-02/B-03/B-10/B-15.

---

## 15. Appendix B — Evidence index (file:line)

- Manifest/permissions: `app/src/main/AndroidManifest.xml:5-13,17,23-24,62-69`
- Build config: `app/build.gradle:9,13-16,27,32-35,54-102`; `gradle.properties:6`; `proguard-rules.pro:6`
- Database: `app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt:16-17,35`
- Entities/DAOs: `Article.kt:18-24,36`; `Feed.kt:27-30`; `ArticleDao.kt:9-10,21-22,33-34,36-40,57-58`; `FeedDao.kt:24-28`; `CategoryDao.kt:9`
- Parser/sync: `RssParser.kt:16-31,39-107,109-128,143-153`; `RssSyncService.kt:17-41,44-82,84-96`; `RssSyncWorker.kt:10-19`; `BootReceiver.kt:12-26`
- Notifications: `NotificationService.kt:14-30,32-63`
- OPML: `OpmlManager.kt:21-70,72-93,95-123`; `SettingsFragment.kt:156-175,198-209`
- Main UI: `MainActivity.kt:50-63,77-113,141-184,186-231,233-295,297-328,330-337,343-393,400-430`
- Reader: `ArticleDetailActivity.kt:25-35,44-96,98-134,136-190,192-205`
- Adapter/list: `ArticleAdapter.kt:39-63,65-78,84-99`; `item_article.xml:22-73`
- Settings: `preferences.xml:4-141`; `SettingsFragment.kt:23-137,139-154,177-196`; `arrays.xml:3-39`
- Dialogs/manage screens: `AddFeedDialog.kt:19-87`; `EditFeedDialog.kt:19-109`; `AddCategoryDialog.kt:13-37`; `EditCategoryDialog.kt:13-51`; `ManageFeedsActivity.kt:31-128`; `ManageCategoriesActivity.kt:32-137`
- Theme/resources: `values/themes.xml:3-35`; `values-night/themes.xml:4-37`; `preference_category_header.xml:6,25`; `layout-night/preference_category_header.xml:6,25`; `activity_about.xml:27-64`; `AboutActivity.kt:15-30`
- Tests: `app/src/test/.../NewsRepositoryTest.kt`, `OpmlManagerTest.kt:17-25,101-107`; `app/src/androidTest/.../RssParserTest.kt:18-35`, `ArticleDaoTest.kt`, `FeedDaoTest.kt`, `CategoryDaoTest.kt`, `RssSyncServiceTest.kt` (1,252 lines total)

## 16. Appendix C — External sources

- Google Play target API requirements: https://developer.android.com/google/play/requirements/target-sdk
- Android 15 behaviour changes (edge-to-edge): https://developer.android.com/about/versions/15/behavior-changes-15
- Android 16 behaviour changes (edge-to-edge, predictive back): https://developer.android.com/about/versions/16/behavior-changes-16
- Notification runtime permission: https://developer.android.com/develop/ui/views/notifications/notification-permission
- Scoped storage / Android 11 storage updates: https://developer.android.com/about/versions/11/privacy/storage
- Network security config: https://developer.android.com/privacy-and-security/security-config
- WebView cross-app scripting risk: https://developer.android.com/privacy-and-security/risks/cross-app-scripting
- WebView unsafe file inclusion: https://developer.android.com/privacy-and-security/risks/webview-unsafe-file-inclusion
- Play WebView file-based XSS FAQ: https://support.google.com/faqs/answer/7668153
- Background work guidance: https://developer.android.com/develop/background-work/background-tasks
- Data safety form: https://support.google.com/googleplay/android-developer/answer/10787469
- News app policy / self-declaration: https://support.google.com/googleplay/android-developer/answer/10523915
- OWASP MASVS-NETWORK (certificate validation): https://mas.owasp.org/MASWE/MASVS-NETWORK/MASWE-0027/
- OWASP MASVS-STORAGE (backup exposure): https://mas.owasp.org/MASWE/MASVS-STORAGE/MASWE-0006/
- Android accessibility guidance: https://developer.android.com/guide/topics/ui/accessibility/apps
- Material 3: https://m3.material.io/
- Feeder (F-Droid): https://f-droid.org/packages/com.nononsenseapps.feeder/
- Capy Reader (F-Droid): https://f-droid.org/packages/com.capyreader.app/
- Readrops (F-Droid): https://f-droid.org/packages/com.readrops.app/
- Aggregator (F-Droid): https://f-droid.org/packages/com.tughi.aggregator/
- Handy Reading (F-Droid): https://f-droid.org/packages/ru.yanus171.feedexfork/
- FocusReader (Play): https://play.google.com/store/apps/details?id=allen.town.focus.reader
- FeedMe (Play): https://play.google.com/store/apps/details?id=com.seazon.feedme
- Pluma (Play): https://play.google.com/store/apps/details?id=qijaz221.android.rss.reader
- Inoreader offline mode: https://www.inoreader.com/help/pro/offline-mode/what-is-offline-mode
- NewsBlur native apps: https://www.newsblur.com/features/native-apps
- Feedly vs Inoreader comparison: https://feeder.co/knowledge-base/rss-basics/feedly-vs-inoreader/

## 17. Appendix D — Live device verification log

**Device:** Xiaomi M2101K7BNY (Redmi Note 10S), Android 13 (API 33), 1080×2400 @ 440 dpi, MIUI, connected over ADB.
**Build:** `com.newsreader` versionCode 1 / versionName 1.0, installed APK matches the reviewed sources.
**Data present:** 8 feeds, 2 categories, 729 articles (17 read, 1 favourite before testing).

| Check | Result | Evidence |
|---|---|---|
| App launches and renders the main screen | ✅ | `am start`, screenshots |
| Cold start after process death shows articles | ❌ **Blank list 3/3**, no empty-state text; appears only after tapping a filter chip | screenshots at 16:04, 16:05, 16:09; DB has 729 articles |
| Feed/category popup shows hierarchy | ✅ | Music News → Pitchfork/Xlr8r; Music Technology → 5 feeds; Uncategorised → MusicTech |
| "All Feeds" menu item | ❌ Does nothing (menu dismisses, no state change) | tap test |
| Filter chips (All/Newest/Oldest/Favorites) | ⚠️ Work, but All == Newest; no Unread; selected source not shown | tap tests + code |
| Reader renders article HTML and images | ✅ | iZotope/Photon article renders inline image + text |
| Reader title duplication | ❌ Present (toolbar "iZot…" + body title) | screenshot |
| Reader date correctness | ❌ Sound on Sound article dated 3 Nov 2026 shown as "Nov 13, 2026 at 16:04" | screenshot + DB |
| Favourite from list | ✅ Gold star + toast; Favorites filter shows it | screenshots |
| Un-favourite | ✅ Removed from Favorites | verified |
| Read state visible in list | ❌ No distinction between read and unread cards | screenshot |
| Refresh (toolbar) | ✅ Sync ran; articles updated; no progress/error UI | logcat, DB timestamps |
| OPML export | ✅ File written to `Download/` (1,374 bytes) on Android 13 | logcat + pulled file |
| OPML export content | ⚠️ Uses `Feed.name`, so "RSS: News" and the long FutureMusic title are exported; no `htmlUrl` | pulled file |
| Dark mode toggle + persistence | ✅ Applied immediately, persisted across process death | screenshots |
| Settings "Display" heading | ❌ Hidden under the app bar (`uiautomator` bounds) | UI dump |
| "Update Interval" summary | ❌ Displays "Not set" | screenshot |
| Auto Update OFF | ❌ Ignored: background sync ran and two periodic jobs remained scheduled | `dumpsys jobscheduler` |
| Duplicate work | ❌ Two `SystemJobService` jobs with ~58 min latency | `dumpsys jobscheduler` |
| Notifications | ❌ 12 enqueued / 0 posted; permission never requested; channel vibration disabled | `dumpsys notification` |
| Notification permission | ❌ `granted=false`, no prompt ever shown | `dumpsys package` |
| Rotation with Edit Feed dialog open | ❌ **Crash**: `Fragment$InstantiationException`; process dies | logcat stack trace |
| Manage Feeds list | ✅ Uses display names; no category shown per row | screenshot |
| About screen | ✅ Text at top, not clipped; claims "Offline reading support" (untrue) | screenshot |
| Dark theme visual quality | ⚠️ App bar stays bright green; FAB cyan; text/background contrast fine | screenshots |
| Light theme visual quality | ⚠️ Section headers pale green on pale grey (≈2.7:1) | screenshot |

Screenshots and the pulled database/log excerpts are retained in the analysis workspace (`nr_*.png`, `set_*.png`, `nrdb/`) and were not added to the repository.

---

*Prepared as a static code/documentation review plus live verification on one Android 13 device. No source files were modified; the only changes to device data were test interactions (one article opened, one temporary favourite added and removed, one OPML export). Items depending on other OS versions (storage access, edge-to-edge, notification behaviour) remain qualified in place and should be confirmed on a wider device matrix before release.*
