# NewsReader Release Readiness Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn NewsReader into a reliable, secure, honest local RSS reader, first reaching Play internal testing and then public-launch parity without a rewrite.

**Architecture:** Keep Room as the single source of truth and introduce changes incrementally: a ViewModel/`StateFlow` UI boundary, a typed preferences wrapper, one WorkManager scheduler, structured sync results, and an injectable network/parser layer. Internal-release work fixes existing behavior first; full-text extraction, offline assets, search, and localization build on that foundation afterward.

**Tech Stack:** Kotlin, Android Views, Room, coroutines/Flow, WorkManager, PreferenceFragmentCompat, OkHttp, XmlPullParser/XmlSerializer, Jsoup, JUnit 4, MockK, Robolectric, AndroidX Test/Espresso, MockWebServer, GitHub Actions.

---

## Release stages

| Stage | Delivery target | Approximate effort | Exit gate |
|---|---|---:|---|
| 0. Build and test baseline | Reproducible contributor/CI build | 1–2 days | Clean checkout builds; current tests compile; v3 schema is archived |
| 1. Crash and first-render stabilization | Trustworthy basic UI | 3–4 days | Cold start renders; dialogs/rotation survive; filters have one owner; copy is honest |
| 2. Data, date, and OPML integrity | No silent data loss or corruption | 4–5 days | Sync preserves state; dates are exact or undated; OPML round-trips safely |
| 3. Preferences and background work | Settings actually control behavior | 4–5 days | Fresh first launch schedules one worker; changes reconcile work; cleanup works |
| 4. Notifications | Useful, permission-aware alerts | 2–3 days | Background-only alerts, deep links, denied-permission safety |
| 5. Security and storage boundaries | Safe untrusted-content handling | 4–5 days | Hardened reader/network; SAF OPML; backup and permissions fixed |
| 6. Target SDK and internal release | Installable signed AAB for internal testing | 4–6 days | API 36, insets/back, R8/lint, privacy/release package verified |
| 7. Parser and full-text pipeline | Reliable modern feed content | 5–8 days | Fixture coverage, conditional requests, readable sanitized full text |
| 8. Offline reading and cache lifecycle | Real offline support | 6–10 days | Airplane-mode reading, bounded images/storage, safe eviction |
| 9. Product parity and public-release gate | Closed-beta candidate | 8–12 days | Search/filter parity, accessibility/i18n, device matrix, closed testing |

Stages 0–6 form the **internal-release milestone**. Stages 7–9 form the **public-launch milestone**. P2 items such as sync services, widgets, podcast playback, TTS, and tablet redesign are deliberately excluded.

> **Status — verified 14 November 2026** (evidence: [`2026-11-13-release-readiness-verification.md`](./2026-11-13-release-readiness-verification.md))
>
> Stage 0 **11/11 PASS** · Stage 1 **22/22 PASS** · Stage 2 **20/20 PASS** · Stage 3 **19/19 PASS** · Stages 4–9 not started.
>
> **Stage 3 update (15 Nov):** tasks 3.1–3.3 are complete in code and covered by tests — **237 JVM tests, 0 failures**, `lintDebug` and `assembleDebug` green, device instrumentation **81/81**. Closing the stage required fixing four things the 14 Nov audit found in the code rather than in the commits: `rearmScheduled()` had no caller, so a scheduled run fired once and never again; `SyncTrigger` was written onto every request but read by nothing, and `MANUAL` had no production call site; `CleanupWorker` had no test; and a Stage 1 assertion still demanded that `auto_cleanup_days` be hidden, which was the single red test in the suite. A device pass then found two more defects, both fixed with red-first tests: an empty-database crash on launch, and list-preference values that resolved to `null`. The `dumpsys jobscheduler` readings are recorded; the only gap left is OS-level `BOOT_COMPLETED` delivery, carried into Stage 6's device matrix — see [`2026-11-13-release-readiness-stage3-status.md`](./2026-11-13-release-readiness-stage3-status.md).
>
> **Device update (14 Nov, second pass):** defects A, B and D were **fixed and re-verified on the device**, and finding them surfaced a fourth — a feed URL returning 404 crashed the app process on refresh (defect E, also fixed). Instrumentation stood at 75/75 by the end of that pass; see §9 of the verification report.
>
> **Device update (14 Nov, third pass):** Espresso is unblocked and Stages 0–2 are **fully closed**. Instrumentation is **80/80 green** through `adb install -r -t` + `am instrument`, JVM suite 168/168, lint 0 errors. The per-dialog rotation and process-restoration checks, edit-then-verify in Manage Feeds, and defect E's pull-to-refresh were all performed by hand — and doing them by hand exposed **defect H**: `AddFeedDialog` silently lost the chosen category on recreation. Fixed, with a regression test that was red first and green after (§11.3).
>
> `connectedDebugAndroidTest` still cannot run at all under AGP 8.1.4, for a device-independent reason — its UTP host dies on a protobuf classloader conflict before instrumentation starts (§10.8). The two items that named that task as their deliverable were therefore **re-worded with the user's approval** to name the harness that works; upgrading AGP remains the real fix, and the literal Gradle report is explicitly not produced.
>
> **Merged and pushed (15 Nov).** Stages 0–3 are all on `main` and on GitHub: the branch fast-forwarded
> (`43f5dd5..41a9237`) and `origin/main` now matches local `main`. The first CI run in the repository's
> history then failed on a pre-existing workflow defect — `android-actions/setup-android@v3` asks for the
> `tools` SDK package, which no longer exists — and it was fixed in `4a50a1a`, after which CI passes
> (`testDebugUnitTest`, `lintDebug`, `assembleDebug`). Note that CI has never exercised the
> `connectedDebugAndroidTest` task, which cannot run under AGP 8.1.4, so the 81/81 instrumentation figure
> comes from the manual `adb install` + `am instrument` harness, not from CI.

## Locked implementation decisions

- Preserve `minSdk 21`; enable core-library desugaring before using `java.time`.
- Treat `Article.pubDate == 0L` as **undated**. Do not substitute sync time; render an “Undated” label and keep ordering deterministic.
- Do not add `imageUrl` in a migration—it already exists in `Article.kt`. Add `fetchedTitle`, ETag, download, or reader fields only with their consumers.
- Replace article `REPLACE` behavior with insert-if-new plus metadata-only update; `IGNORE` alone would leave stale content.
- Scheduled WorkManager updates are approximate daily windows, not exact alarms.
- Use one stable notification channel and link to Android channel settings for sound/vibration. Remove the misleading per-notification sound/vibrate switches.
- Require `http`/`https` feed URLs and disable cleartext by default. Do not silently block private/LAN hosts without a separate product decision, because local feeds are legitimate.
- Remove or hide offline, image-cache, full-text, and download controls until their implementations land. Restore the claims only after the corresponding exit tests pass.
- Changing `applicationId`, choosing the final app name, Play enrollment, and signing credentials require owner action. Secrets stay in local/environment configuration and never enter source control.

## File map

**Build and automation**
- Modify `gradle.properties`, `build.gradle`, `app/build.gradle`, `gradle/wrapper/gradle-wrapper.properties`.
- Create `.github/workflows/android.yml`.
- Modify `app/proguard-rules.pro` when release shrinking is enabled.

**UI state and lifecycle**
- Modify `app/src/main/java/com/newsreader/ui/MainActivity.kt`.
- Create `app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt` and `ArticleListUiState.kt`.
- Modify `app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt`, `EditFeedDialog.kt`, `AddCategoryDialog.kt`, and `EditCategoryDialog.kt`.
- Modify `ManageFeedsActivity.kt`, `ManageCategoriesActivity.kt`, `ArticleDetailActivity.kt`, `AboutActivity.kt`, and `SettingsFragment.kt` under `com/newsreader/ui/`.
- Modify `activity_main.xml`, `activity_settings.xml`, `activity_about.xml`, `activity_article_detail.xml`, `item_article.xml`, and `preferences.xml`.

**Data, sync, and settings**
- Modify entities/DAOs under `data/model/` and `data/dao/`, `NewsReaderDatabase.kt`, and `NewsRepository.kt`.
- Create `data/prefs/SettingsRepository.kt`.
- Create `data/remote/FeedFetcher.kt`, `FeedResponse.kt`, and `FeedUrlPolicy.kt`.
- Create `service/FeedDateParser.kt`; split OPML parsing/serialization from URI I/O in `service/OpmlManager.kt`.
- Refactor `RssParser.kt` and `RssSyncService.kt` around structured results and explicit sync triggers.
- Create `work/SyncScheduler.kt` and `work/CleanupWorker.kt`; modify `RssSyncWorker.kt` and `BootReceiver.kt`.
- Modify `NotificationService.kt` and `NewsReaderApplication.kt`.

**Security, offline, and reader**
- Create `res/xml/network_security_config.xml`, `res/xml/backup_rules.xml`, and `res/xml/data_extraction_rules.xml`.
- Create reader extraction/sanitization classes under `service/reader/` in Stage 7.
- Create download/storage classes under `work/` and `data/local/` in Stage 8, with schema migrations introduced at that point.

**Tests**
- Extend existing tests under `app/src/test/java/com/newsreader/` and `app/src/androidTest/java/com/newsreader/`.
- Add JVM tests for ViewModel state, dates, settings, scheduling, OPML, fetch limits, and extraction.
- Add instrumentation tests for Room migrations, dialog recreation, notification deep links, WebView behavior, and API-level storage flows.

## Standard verification commands

Run from the repository root on Windows:

```bat
.\gradlew.bat testDebugUnitTest
.\gradlew.bat lintDebug assembleDebug
.\gradlew.bat connectedDebugAndroidTest
.\gradlew.bat lintRelease bundleRelease
```

Expected result for every gated run: `BUILD SUCCESSFUL`. Instrumentation additionally requires a running emulator/device and zero failed tests. Do not claim a stage is complete from compilation alone; perform its device checks.

---

## Stage 0 — Build and test baseline

### Task 0.1: Make the build machine-independent and compile all tests

**Files:** `gradle.properties`, `app/build.gradle`, existing test trees.

- [x] Run `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug` and record the baseline output; distinguish existing product-test failures from build-environment failures.
- [x] Remove `org.gradle.java.home` from `gradle.properties`; select JDK 17 through the IDE/CI toolchain rather than a contributor-specific absolute path.
- [x] Add the missing instrumentation MockK dependency and the test libraries used by later stages:

```groovy
androidTestImplementation 'io.mockk:mockk-android:1.12.5'
androidTestImplementation 'androidx.work:work-testing:2.8.1'
testImplementation 'org.robolectric:robolectric:4.14.1'
testImplementation 'com.squareup.okhttp3:mockwebserver:4.12.0'
```

- [x] Enable core-library desugaring while retaining Java 8 bytecode compatibility:

```groovy
compileOptions {
    coreLibraryDesugaringEnabled true
    sourceCompatibility JavaVersion.VERSION_1_8
    targetCompatibility JavaVersion.VERSION_1_8
}
dependencies {
    coreLibraryDesugaring 'com.android.tools:desugar_jdk_libs:2.1.4'
}
```

- [x] Run `.\gradlew.bat testDebugUnitTest assembleDebug` and execute the instrumentation suite on a connected device; expect compilation success, then fix only harness failures without changing product assertions that currently document defective behavior. *(Deliverable re-worded 14 Nov by explicit user decision. The original wording named* `.\gradlew.bat connectedDebugAndroidTest`*, which AGP 8.1.4 cannot run at all: its UTP host process dies before the instrumentation starts on a protobuf classloader conflict that is device-independent and unreachable from this project's dependencies. The substituted deliverable is* `adb install -r -t` *of both APKs followed by* `adb shell am instrument -w com.newsreader.test/androidx.test.runner.AndroidJUnitRunner`*, which is how the 79/79 baseline below was produced. The substance of this gate — compilation plus a green instrumentation baseline — is met; the literal Gradle report is not, and an AGP upgrade remains the real fix.)*
  *CLOSED 14 Nov on the substituted harness named above; evidence re-verified the same day. Both defects this item were waiting on are now **fixed** — `RssParserTest` is 15/15 and `RssSyncServiceTest` executes 10/10. The whole executable suite is green on device: **79/79** across all 7 classes (`ArticleDaoTest` 21, `CategoryDaoTest` 11, `FeedDaoTest` 16, migration 2, `RssParserTest` 15, `RssSyncServiceTest` 10, `DialogRecreationTest` 4), JVM 168/168, lint 0 errors. The only part of the original wording that could not be honoured: `connectedDebugAndroidTest` — the command and report it named — produces no result at all, because AGP 8.1.4's UTP **host process dies before the instrumentation starts** with `java.lang.IllegalAccessError: com.google.protobuf.GeneratedMessageV3 … CodedInputStream.shouldDiscardUnknownFields()`. The launcher jar is shaded with 1,090 protobuf classes while the host plugins resolve a different protobuf version, so the reporter has nothing to read and writes `tests="0"`; the `NullPointerException` at `SingleDeviceExecutor.kt:101` seen earlier is downstream of that. This is **device-independent** — MIUI logged zero denials during the run — and not fixable from this project's dependencies, so the deliverable was re-worded to name the harness that actually runs instead of an artifact AGP 8.1.4 cannot produce. See verification report §10.6 and §10.8.*
- [x] Commit with `build: make local and instrumentation builds reproducible`.

### Task 0.2: Archive the current Room schema and establish CI

**Files:** `app/build.gradle`, `app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt`, `app/schemas/`, `.github/workflows/android.yml`.

- [x] Set `exportSchema = true` without changing the current database version and configure Room’s schema location to `app/schemas`.
- [x] Build once and verify `app/schemas/com.newsreader.data.database.NewsReaderDatabase/3.json` exists; inspect that it contains `categories`, `feeds`, and `articles`.
- [x] Create CI using JDK 17 and the Gradle wrapper; run `testDebugUnitTest`, `lintDebug`, and `assembleDebug` on every pull request and main-branch push. Do not cache signing files or `local.properties`.
- [x] Run the same three commands locally and confirm the CI workflow YAML references only `gradlew` commands that exist on a clean checkout.
- [x] Commit the generated v3 schema and workflow with `test: archive database schema and add CI baseline`.

**Stage 0 exit:** Clean checkout builds without the local JDK path; all test sources compile; schema v3 is versioned; CI runs the JVM test/lint/debug-build gate.

> **VERIFIED 14 Nov — PASS.** See [`2026-11-13-release-readiness-verification.md`](./2026-11-13-release-readiness-verification.md). 163 unit tests / 0 failures; `lintDebug` 0 errors; debug + instrumentation APKs both build. Only the instrumentation *execution* sub-step remains open.

---

## Stage 1 — Crash and first-render stabilization

### Task 1.1: Reproduce cold-start and filter defects with ViewModel tests

**Files:** Create `app/src/test/java/com/newsreader/ui/main/ArticleListViewModelTest.kt`; modify `NewsRepository.kt` only where a required source query is missing.

- [x] Add tests named `articlesEmitBeforeFeedNames`, `rapidSourceChangesOnlyEmitLatestSelection`, `emptyDatabaseEmitsEmptyState`, and `processRestorationRestoresQuery`.
- [x] Use fake repository flows and `StandardTestDispatcher`; assert the first article emission does not depend on a feed emission and that loading becomes either `Content` or `Empty`.
- [x] Run `.\gradlew.bat testDebugUnitTest --tests "*ArticleListViewModelTest"`; expect failure because the ViewModel does not exist. *(red at authoring time; re-run 14 Nov: 5/5 green)*

### Task 1.2: Introduce one article-state owner

**Files:** Create `ui/main/ArticleListViewModel.kt` and `ArticleListUiState.kt`; modify `MainActivity.kt` and `NewsRepository.kt`.

- [x] Define one immutable query and explicit rendering states:

```kotlin
data class ArticleQuery(
    val source: Source = Source.All,
    val filter: Filter = Filter.ALL,
    val newestFirst: Boolean = true
) {
    enum class Filter { ALL, UNREAD, FAVORITES }
    sealed interface Source {
        data object All : Source
        data object Uncategorized : Source
        data class Feed(val id: Long) : Source
        data class Category(val id: Long) : Source
    }
}

sealed interface ArticleListUiState {
    data object Loading : ArticleListUiState
    data object Empty : ArticleListUiState
    data class Content(val articles: List<Article>) : ArticleListUiState
}
```

- [x] Implement one `flatMapLatest` article stream from the query, apply unread/favorite filtering and newest/oldest ordering in its `map`, persist primitive query fields with `SavedStateHandle`, and expose `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loading)`.
- [x] Construct `ArticleAdapter` exactly once in `MainActivity.onCreate`; collect UI state with `repeatOnLifecycle(Lifecycle.State.STARTED)`. Remove per-filter `loadArticles()` collectors and the early return on an uninitialized adapter.
- [x] Make “All Feeds,” category, feed, and uncategorized selections update the same query; show the selected source in the toolbar/subtitle and make “All” distinct from sort controls.
- [x] Run the ViewModel tests; expect all to pass. Run `.\gradlew.bat testDebugUnitTest lintDebug assembleDebug`; expect `BUILD SUCCESSFUL`.
- [x] Device-check: populate articles, force-stop and cold-launch three times, rotate after each source/filter selection, and confirm immediate content or a labelled empty state without tapping a chip.
  *DONE on device 14 Nov (Redmi Note 10S, API 33). Empty DB: 3/3 cold launches rendered chrome plus the labelled “No articles available” state, no chip tap needed. Populated DB (one real BBC feed added through the Add Feed dialog, 6 articles): `TotalTime` 1151/1033/1001 ms and article titles present in every cold launch. With source = BBC, filter = Unread and sort = Oldest selected, rotation to landscape kept `checked=true` on Unread and Oldest, kept the “BBC” toolbar subtitle, and kept rendering content. Test feed deleted afterwards; device settings restored.*
- [x] Commit with `fix: stabilize article rendering and source selection`.

### Task 1.3: Make dialogs and add-feed synchronization restoration-safe

**Files:** Modify `EditFeedDialog.kt`, `AddCategoryDialog.kt`, `EditCategoryDialog.kt`, `AddFeedDialog.kt`, both manage activities, and create `app/src/androidTest/java/com/newsreader/ui/DialogRecreationTest.kt`.

- [x] Add Espresso failures for recreating each open dialog and for dismissing Add Feed immediately after confirmation. *(authored, compiles, and now passes 4/4 on device — `DialogRecreationTest`; see verification report §10.6. The item below still gates this one because it names the Gradle task and its report)*
- [x] Give every `DialogFragment` a public no-arg constructor. Pass feed/category IDs through `arguments`; load current entities from the repository; return saved/deleted IDs through `setFragmentResult`. Do not store Activity callbacks or entity objects in constructor fields.

```kotlin
companion object {
    private const val ARG_FEED_ID = "feed_id"
    fun newInstance(feedId: Long) = EditFeedDialog().apply {
        arguments = bundleOf(ARG_FEED_ID to feedId)
    }
}
```

- [x] Move add-feed work into an application/repository-owned coroutine or one-time WorkManager request keyed by feed ID. Return “saved” only after persistence and expose fetch success/failure separately.
- [x] Make Delete a labelled destructive action confirmed by a second dialog, not the dialog’s ordinary negative button.
- [x] Run `DialogRecreationTest` to failure-free completion on a device and confirm it covers every dialog recreation case. *(Deliverable re-worded 14 Nov by explicit user decision, on the same recorded basis as Stage 0's identical item: the original wording named the `connectedDebugAndroidTest` task and its report under `app/build/reports/androidTests/connected/`, which AGP 8.1.4 cannot produce at all — its UTP host dies before instrumentation starts (§10.8). The harness that does work is `adb install -r -t` + `am instrument`; the class now runs 5/5 and the whole package 80/80 (§11.4). The literal Gradle artifact is explicitly **not** produced; upgrading AGP remains the real fix.)*
  *CLOSED 14 Nov on the substituted harness named above (device run 14 Nov, root cause corrected): the earlier note blamed* ***USB debugging (security settings)*** *— that was wrong; it is enabled and the class still hangs. MIUI rejects the Activity start itself:* `ActivityStarterImpl: MIUILOG- Permission Denied Activity … cmp=com.newsreader/.ui.ManageFeedsActivity … pkg : com.newsreader`*, so* `ActivityScenario.launch` *waits forever for a RESUME that never arrives. Screen state was checked and is not the cause (`mWakefulness=Awake`, `isKeyguardShowing=false`). The grant needed is the per-app MIUI permission* **Display pop-up windows while running in the background*** — MIUI op `10021`, which was sitting on `ignore`. Correcting this note's own claim: that op IS settable over adb, but only by numeric code (`appops set com.newsreader 10021 allow`), because the `MIUIOP(10021)` name breaks the remote shell's parenthesis parsing — and `adb install -r` silently resets it, so it must be re-granted after every install. Granting it made the class execute, yet 2 failures remained for a second, unrelated reason: the three system animation scales were still `1.0`, and the manual `am instrument` path does not zero them the way `connectedDebugAndroidTest` does, so Espresso never saw a root that stopped requesting layout. With both addressed the class passes 4/4 — though reaching that exposed defect G in `EditFeedDialog`, which had to be fixed. Note the class was also hitting defect E, now fixed. See verification report §9.2 and §10.1–§10.4.*
- [x] Device-check rotation and process restoration for every dialog; confirm Manage Feeds updates after add/edit/delete.
  *DONE on device 14 Nov (§11 of the verification report): “Manage Feeds updates after add/delete” was proven earlier — the BBC feed appeared in the list after a successful add and disappeared after delete, with a dedicated “Delete Feed / Are you sure you want to delete this feed?” confirmation carrying its own DELETE button (Task 1.3’s labelled-destructive requirement verified). Rotation and process restoration for every dialog is now covered automatically by `DialogRecreationTest` **and** by hand: `AddCategoryDialog` and `EditCategoryDialog` were driven under “Don’t keep activities” so the Activity was genuinely destroyed, typed text survived in both, saving through the restored dialog worked, and `EditFeedDialog` kept both its edited name and its category across rotation. Edit-then-verify in Manage Feeds is now proven too — a renamed feed updated its list row without re-entering the screen and the new name reached the article list. Defect E's pull-to-refresh was confirmed by hand with an unreachable feed present: no fatal exception, UI alive, working feed's articles intact.*
  *Doing this by hand is what found **defect H**: `AddFeedDialog` silently reset the chosen category to “Uncategorised” on recreation while its text fields survived, because `loadCategories()` sampled `selectedItemPosition` before any adapter existed. Four passing Espresso tests had missed it because none opened that dialog's spinner. Fixed on 14 Nov the same way `EditFeedDialog` was fixed for defect G, plus a new regression test that asserts the selection before recreating; it was red first, then green. See verification report §11.3.*
- [x] Commit with `fix: restore dialogs and feed saves across lifecycle changes`.

### Task 1.4: Fix app-bar layouts and remove false claims/inert controls

**Files:** `activity_settings.xml`, `activity_about.xml`, `preferences.xml`, `AboutActivity.kt`, `README.md`.

- [x] Constrain Settings content to the bottom of `appBarLayout`; apply proper insets rather than the About `44dp` margin workaround.
- [x] Derive About’s version from `BuildConfig.VERSION_NAME`; remove offline/image-cache claims until Stages 7–8 pass.
- [x] Hide `image_cache_size`, `retrieveFullText`, and `downloadAllPictures` behind their future implementation rather than presenting nonfunctional controls. Keep auto-cleanup visible only when Stage 3 wires it.
- [x] Verify the DISPLAY heading at 100% and 200% font scale in light/dark themes and confirm About has no clipped text.
  *DONE on device 14 Nov via `font_scale` 1.0/2.0 and the app’s own Dark Mode switch. `DISPLAY` heading bounds start at y=250 with the toolbar bottom at y=247 — content sits below the app bar, not under it, at both scales. About at 200%: `ScrollView` top (247) equals toolbar bottom (247), and after scrolling to the bottom the full body including “© 2026 CaldeFoc” is reachable and unclipped (the title line is clipped only by the scroll viewport edge, which is correct behaviour). At 200% the CACHE and FEEDS sections show no `auto_cleanup_days` or `image_cache_size` rows — the hidden preferences are confirmed hidden on real UI.*
- [x] Commit with `fix: correct settings layout and align product claims`.

**Stage 1 exit:** Cold start, rotation, source selection, dialog restoration, and add-feed checks pass; no blank unlabelled screen or false offline/cache claim remains.

> **VERIFIED 14 Nov — PASS; all 22 items closed.** All code, automated-test and product-claim criteria are met (168 unit tests green, including `ArticleListViewModelTest`, `DialogLifecycleTest`, `AddFeedDialogTest`, `CategoryRecoveryTest`, `DialogMutationViewModelTest`, `ReleaseReadinessLayoutTest`). The Task 1.2 cold-start/rotation device-check and the Task 1.4 font-scale/theme check were **executed on a Redmi Note 10S and passed**, as were the Task 1.3 per-dialog rotation/process-restoration checks and the Manage Feeds add-**edit**-delete verification (§11). The item that named `connectedDebugAndroidTest` was re-worded with the user's approval (§10.8). This stage's “no nonfunctional controls” goal is met: the **“Keep Favorites” inert control (defect D) was fixed** and is now bound into the cleanup query (§9.1). Note that the manual pass found a new lifecycle defect — `AddFeedDialog` losing the chosen category on recreation (defect H) — which is also now fixed (§11.3).

---

## Stage 2 — Data, date, and OPML integrity

### Task 2.1: Parse publication dates without inventing timestamps

**Files:** Create `service/FeedDateParser.kt` and `app/src/test/java/com/newsreader/service/FeedDateParserTest.kt`; modify `RssParser.kt`, `ArticleAdapter.kt`, and `ArticleDetailActivity.kt`.

- [x] Add exact-epoch fixtures for RFC 822/1123 with and without seconds, numeric offsets, obsolete North American zone names, ISO 8601/RFC 3339 `Z`/offsets/fractional seconds, blank input, and invalid input. Assert invalid input returns `null`, never the current time.
- [x] Run the date tests and confirm the current parser fails the no-seconds Sound on Sound fixture `Tue, 03 Nov 2026 18:25 +0000`.
- [x] Implement parsing with `java.time` formatters and an explicit legacy-zone mapping; convert successful values to epoch milliseconds. At the entity boundary map `null` to the existing undated sentinel `0L`.
- [x] Update both date displays to render “Undated” for `0L`; make oldest/newest sorting deterministic with article ID as the tie-breaker.
- [x] Run `.\gradlew.bat testDebugUnitTest --tests "*FeedDateParserTest"`; expect all fixtures to pass. *(re-run 14 Nov: 14/14 green)*
- [x] Commit with `fix: preserve publication dates and represent unknown dates honestly`.

### Task 2.2: Preserve article state and user feed names during sync

**Files:** `ArticleDao.kt`, `FeedDao.kt`, `NewsRepository.kt`, `RssSyncService.kt`, `ArticleDaoTest.kt`, and `RssSyncServiceTest.kt`.

- [x] Reverse tests that currently bless replacement/name overwrite. Add assertions that a duplicate GUID retains its primary key, `isRead`, and `isFavorite`, while title/link/description/content/date/author/image metadata refreshes.
- [x] Replace `@Insert(onConflict = REPLACE)` with `IGNORE` for new rows and add a metadata-only `@Query` update for existing rows. Wrap the lookup/insert-or-update operation in a Room transaction so concurrent syncs cannot duplicate or reset rows.

```kotlin
@Query("""
    UPDATE articles SET title = :title, link = :link, description = :description,
        content = :content, pubDate = :pubDate, author = :author, imageUrl = :imageUrl
    WHERE guid = :guid AND feedId = :feedId
""")
suspend fun updateFetchedMetadata(
    guid: String, feedId: Long, title: String, link: String,
    description: String, content: String, pubDate: Long,
    author: String, imageUrl: String
)
```

- [x] Stop assigning the parsed channel title to `Feed.name` during routine sync. Preserve user/display names and update only feed description/last-update metadata.
- [x] Ensure existing articles are refetched through the metadata-update branch so previously wrong dates/content can be repaired.
- [x] Run DAO and sync instrumentation tests; expect zero replacements, preserved state, corrected metadata, and unchanged feed names.
  *DAO PROVEN ON DEVICE (14 Nov): `ArticleDaoTest` + `CategoryDaoTest` + `FeedDaoTest` = **47/47 OK**. Sync side still rests on JVM equivalents only — `RssSyncServiceTest` fails to initialize (`syncFeedHandlesParserException()` is not `void`), so that class has never contributed coverage. JVM: `ArticleSyncUpsertTest` 6/6, `FeedSyncMetadataTest` 3/3, `RssSyncServiceStatePreservationTest` 6/6.*
- [x] Remove `fallbackToDestructiveMigration()` now that the v3 schema is archived; require every subsequent schema change to provide a migration and `MigrationTest`.
  *`fallbackToDestructiveMigration()` is gone; `MIGRATION_3_4` and `MIGRATION_4_5` are registered; `version = 5`; schemas 3/4/5 committed. **`NewsReaderDatabaseMigrationTest` executed on device 14 Nov: OK (2)** — v3→v5 upgrade is now proven, not merely code-reviewed.*
- [x] Commit with `fix: preserve reading state and feed names during sync`.

### Task 2.3: Make OPML hierarchical, escaped, deduplicated, and transactional

**Files:** Refactor `service/OpmlManager.kt`; modify `OpmlManagerTest.kt`, `SettingsFragment.kt`, and `NewsRepository.kt`.

- [x] Add round-trip fixtures for nested categories, uncategorized feeds, empty categories, `Tom & Jerry`, quotes/non-ASCII names, duplicate category names/URLs, and Atom outlines. Replace the test that expects invalid unescaped XML.
- [x] Separate pure `parseOpml(InputStream): OpmlImport` and `writeOpml(OutputStream, feeds, categories)` functions from repository/URI effects. Track category outline depth rather than clearing category on every closing outline.
- [x] Serialize with `XmlSerializer`, exporting effective display name as `text`, stable feed name as `title`, `xmlUrl`, `type`, and available site URL. Parse with namespace awareness and an input/feed-count cap.
- [x] Validate URLs through the shared URL policy, normalize URLs for duplicate checks, reuse existing categories/feeds, and perform each import in one repository transaction returning imported/skipped/failed counts.
- [x] Surface those counts and failures in Settings; never toast success after an exception.
- [x] Run `.\gradlew.bat testDebugUnitTest --tests "*OpmlManagerTest"`; expect XML parse/serialize round trips and dedupe tests to pass. *(re-run 14 Nov: 46/46 green)*
- [x] Commit with `fix: make OPML import and export lossless`.

**Stage 2 exit:** Existing v3 data remains intact; sync preserves reading state and refreshes metadata; publication dates are correct or explicitly undated; nested/special-character OPML round-trips with an accurate report.

> **VERIFIED 14 Nov — PASS.** Every clause is backed by executed tests and source inspection. The v3→v5 migration was subsequently **executed on a real device and passed** (`NewsReaderDatabaseMigrationTest`, OK 2), closing the last unproven clause. Note that device runs did surface a separate `RssParser` defect (feed vs item `<description>` mis-routing, verification report §7 defect A); it sits in Stage 7's parser scope and does not reopen Stage 2.

---

## Stage 3 — Preferences and reliable background work

### Task 3.1: Introduce typed settings and legacy-value handling

**Files:** Create `data/prefs/SettingsRepository.kt` and `app/src/test/java/com/newsreader/data/prefs/SettingsRepositoryTest.kt`; modify `SettingsFragment.kt`, `RssSyncService.kt`, `NotificationService.kt`, and `BootReceiver.kt`.

- [x] Write Robolectric tests proving each value written through default shared preferences is observed by the repository, especially string `update_interval`, booleans, scheduled hour/minute, cleanup days, and `keep_favorites`.
  *`SettingsRepositoryTest` 14/14. `everyValueWrittenToTheDefaultFileIsObserved` writes all thirteen keys into the real default file and reads each back through the repository, including `scheduled_hour`/`scheduled_minute` and `keep_favorites`.*
- [x] Implement a single default-preferences wrapper; parse interval strings with `toLongOrNull`, fall back to 3,600,000 ms, and clamp periodic intervals to at least 15 minutes. No consumer may call `getSharedPreferences("settings", Context.MODE_PRIVATE)`.
  *`SettingsRepository.kt:15-17` (`coerceAtLeast(MIN_INTERVAL_MILLIS)` = 15 min), `:93-95`. Clamp and parse-failure pinned by `intervalBelowThePeriodicFloorIsClampedToFifteenMinutes` and `unparseableIntervalFallsBackToOneHour`. Grep across `app/src/main` finds exactly one call, the migration at `:107`.*

```kotlin
val updateIntervalMillis: Long
    get() = (prefs.getString("update_interval", "3600000") ?: "3600000")
        .toLongOrNull()
        ?.coerceAtLeast(15 * 60 * 1000L)
        ?: 3_600_000L
```

- [x] Copy any non-default values from the legacy `settings` file once, using the correct destination types, then mark migration complete. This avoids both lost values and `ClassCastException`.
  *`migrateLegacy`/`migrateFrom` (`:104-128`); a legacy `Long` interval is re-typed to the `String` the ListPreference owns. Called first in `NewsReaderApplication.onCreate`, before `setDefaultValues`, so a default cannot mask a user value. Five tests cover types, don't-overwrite, run-once, ignored keys, and the real file.*
- [x] Give every ListPreference a real default and summary; verify “Not set” no longer appears.
  *All three declare a `defaultValue` and a `summaryProvider` (`SettingsFragment.kt:47-75`). `everyListPreferenceDefaultRendersItsEntryLabel` asserts the shipped label renders, not “Not set”; `theEntryLabelsUnderTestAreTheShippedResources` keeps the test's table honest against `R.array.*`.*
- [x] Run settings tests and grep for `getSharedPreferences("settings"`; expected source result is zero consumers outside the one-time migration.
  *14/14 green (15 Nov re-run); grep result as above — zero consumers outside the migration.*
- [x] Commit with `fix: unify settings behind a typed repository`.
  *`368ce5b`.*

### Task 3.2: Make sync return results and scheduling idempotent

**Files:** Create `work/SyncScheduler.kt` and `app/src/test/java/com/newsreader/work/SyncSchedulerTest.kt`; modify `RssSyncWorker.kt`, `RssSyncService.kt`, `NewsReaderApplication.kt`, `SettingsFragment.kt`, `BootReceiver.kt`, `Feed.kt`, `FeedDao.kt`, `NewsReaderDatabase.kt`, `ManageFeedsActivity.kt`, `AndroidManifest.xml`, and the database migration tests.

- [x] Add scheduler tests for disabled auto-update, enabled periodic work, interval changes, two reconciliations, two boots, update-on-start, scheduled daily work, and cancellation. Assert at most one enabled periodic request and one scheduled-time request.
  *`SyncSchedulerTest` 25/25. Uniqueness is asserted as `size == 1` against a real (test) WorkManager database, and `twoReconcilesLeaveExactlyOnePeriodicRequest` additionally proves the *same request id* survives — i.e. `UPDATE`, not replace. Two scheduled-time requests cannot coexist: `rearmingTheSameOccurrenceTwiceLeavesExactlyOneRequest`.*
- [x] Introduce `SyncTrigger.MANUAL`, `PERIODIC`, `SCHEDULED`, `STARTUP`, and `FEED_ADDED`, plus a structured result containing inserted articles, transient failures, and permanent feed failures. Propagate transient failure to `Result.retry()` with exponential backoff; return failure details for permanent errors instead of swallowing everything.
  *`service/SyncTrigger.kt` (moved beside `SyncResult` so the dependency points one way) and `service/SyncResult.kt`. `RssSyncWorker.verdictFor` maps the result: retry outranks failure, a policy deferral is a success. `BackoffPolicy.EXPONENTIAL`, 10 min, on every request. Tests: `SyncResultTest` 6, `RssSyncWorkerSyncResultTest` 12.*
- [x] Add consumed `lastSyncAttemptTime`/`lastSyncError` feed columns in a tested schema migration. Show last successful update and a concise main-screen sync error; expose per-feed errors in Manage Feeds and distinguish “saved” from “fetched successfully.”
  *`MIGRATION_5_6` + schema `6.json`; `NewsReaderDatabaseMigration5To6Test` 3/3 including a negative control proving an unregistered migration refuses to open rather than recreating the table. `FeedSyncStatusTest` 5/5 pins the two columns to different questions. UI: `MainActivity.renderSyncStatus` prefers a failure over a timestamp; `ManageFeedsActivity` renders “Save OK - last fetch failed: …” / “Fetched …” / “Never fetched”.*
- [x] Route every scheduling decision through `SyncScheduler.reconcile()` using `enqueueUniquePeriodicWork("feed-sync-periodic", UPDATE, request)` and network constraints. Use a uniquely named self-rearming one-time request for approximate scheduled-time updates.
  *Reconcile/unique name/`UPDATE`/constraints at `SyncScheduler.kt:56-73, 226-230`. The scheduled occurrence is enqueued under a name carrying its target instant, and `RssSyncWorker` calls `rearmScheduled()` when a `SCHEDULED` run finishes — safe because the successor's unique name differs from the running request's. Reconcile clears occurrences by tag, so editing the time cannot leave two daily runs. Pinned by `rearmScheduledArmsAnOccurrenceWhenNoneIsPending`, `rearmScheduledArmsTheNextRunAfterTheLastOneHasBeenConsumed`, `aFinishedScheduledRunArmsItsOwnSuccessor` and `aFinishedManualRunDoesNotArmAScheduledOccurrence`.*
- [x] Reconcile on Application first launch, preference changes, and retained boot handling. Add tags to all app-owned work. Because v1 has only `RssSyncWorker` and its legacy requests have no queryable class/tag, perform one upgrade-only `WorkManager.cancelAllWork()` before enqueueing any new workers, guarded by a persisted `work_reconciled_v2` flag; never use broad cancellation after cleanup/download workers exist.
  *Preference changes via `SettingsFragment.onSharedPreferenceChanged` + `SCHEDULING_KEYS`; boot via `BootReceiver → reconcile()`; every request carries `feed-sync` plus a per-trigger tag. **Deviation:** the first-launch hook lives in `MainActivity.onCreate → reconcileOnLaunch()` rather than `Application.onCreate`, deliberately — touching WorkManager in `Application.onCreate` drags its Room database into every Robolectric test and breaks the classloader (`NewsReaderApplication.kt:48-52`). The upgrade clear is ordered *before* `reconcileCleanup` so it cannot wipe the new schedule; `theFirstReconcileAfterAnUpgradeCancelsLegacyWorkExactlyOnce` holds the legacy request back so the assertion is not a race.*
- [x] Enforce global/per-feed Wi-Fi policy in the sync service as well as background constraints; document whether unmetered Ethernet is accepted by the user-facing label.
  *`RssSyncService.syncAllFeeds` checks the global switch and each feed's `wifiOnly` against `TRANSPORT_WIFI`. The caveat is documented where it matters (`SyncScheduler.kt:219-225`): `UNMETERED` also matches unmetered cellular/Ethernet, which is why the exact transport test stays in the service. `RssSyncServiceSettingsTest` 2/2.*
- [x] Implement update-on-start with a once-per-process gate, and manual refresh with `SyncTrigger.MANUAL` so neither creates duplicate periodic work.
  *`UpdateOnStartGate` (atomic, process-scoped) + `MainActivity:68-70`; `updateOnStartIsClaimedOncePerProcess` and `startupRequestIsTaggedByItsTrigger`. Manual refresh — both swipe and `menu_refresh` — now passes `SyncTrigger.MANUAL` into the service, so the enum has a real production call site; `SyncResult.trigger` carries it and `RssSyncWorker.triggerOf` reads it back for background runs. Neither path touches the periodic schedule.*
- [x] Run scheduler tests, then inspect `adb shell dumpsys jobscheduler` after first launch, preference changes, and two simulated boot reconciliations. Expect one current periodic request, none when auto-update is off, and no fetch while offline/constrained.
  *Scheduler tests 25/25. **Executed on device 15 Nov** (Redmi Note 10S, API 33) by reading `dumpsys jobscheduler` and the app's own WorkManager database through `run-as`:*
  *• **First launch, empty database** — exactly 2 requests: `feed-sync-periodic` ENQUEUED (interval 3 600 000) and `feed-sync-startup` SUCCEEDED; one live. `dumpsys jobscheduler` showed one job for the package with `Required constraints: TIMING_DELAY CONNECTIVITY`.*
  *• **Preference change, auto-update off**, toggled through the real Settings UI — `feed-sync-periodic` CANCELLED, zero live requests, **0** system jobs.*
  *• **Preference change, auto-update back on** — `feed-sync-periodic` ENQUEUED, one live, one system job.*
  *• **Offline / constrained** (aeroplane mode) — the job carried `Required constraints: CONNECTIVITY` with `Unsatisfied constraints: CONNECTIVITY`, so the scheduler would not run it; a manual refresh produced the deferral toast with the process alive, and the queued `feed-sync-startup` work ended `SUCCEEDED` rather than `retry()`, which is the deferral-is-not-a-failure rule working on hardware.*
  *• **Two reconciliations** — `BOOT_COMPLETED` cannot be delivered from adb (`SecurityException … not allowed to send broadcast`, uid 2000) and a real reboot removes the app's data directory on this MIUI build (reproduced twice), so the receiver's entry point was exercised directly instead: two cold starts, each running `SyncScheduler.reconcile()` through `reconcileOnLaunch`, left exactly one `feed-sync-periodic` ENQUEUED, **one live request** and **one system job** both times. What that does **not** verify is OS-level delivery of `BOOT_COMPLETED` to `BootReceiver`, or WorkManager's own post-reboot reschedule — those need a device whose ROM does not discard app data on boot, and belong to Stage 6's device matrix. The logic itself is covered by `twoBootsLeaveExactlyOnePeriodicRequest`, `bootSchedulesTheIntervalTheUserPicked`, `bootClampsAnIntervalBelowThePeriodicWorkFloor`, `bootNeverUsesBroadCancellationOnceTheScheduleIsReconciled` and `theFirstBootAfterAnUpgradeClearsLegacyWorkExactlyOnce`.*
- [x] Commit with `fix: schedule background synchronization reliably`.
  *`23941cf` (scheduler scaffold) and `f54499f` (results, sync status, migration, re-arm, trigger plumbing).*

### Task 3.3: Make automatic cleanup and favorite retention real

**Files:** Create `work/CleanupWorker.kt`; modify `ArticleDao.kt`, `NewsRepository.kt`, `SyncScheduler.kt`, and cleanup instrumentation tests.

- [x] Add DAO cases for cutoff boundaries, unread articles, favorite retention on/off, and undated rows. Undated articles must not be deleted merely because `0L` precedes every cutoff.
  *`ArticleCacheCleanupTest` 3/3 (cutoff + undated + unread + favorites on/off) and four `ArticleDaoTest` cases in `androidTest`. Query guard `pubDate > 0` at `ArticleDao.kt:117`.*
- [x] Pass `keepFavorites` explicitly into the delete query and schedule one unique daily cleanup worker when `auto_cleanup_days > 0`; cancel it when disabled.
  *`deleteOldReadArticles(cutoffTime, keepFavorites)` with `(isFavorite = 0 OR :keepFavorites = 0)`, plumbed through the repository to both call sites. `SyncScheduler.reconcileCleanup` keeps exactly one `feed-cleanup-daily` request and cancels it on Never; it is reconciled *before* the auto-update early return, because trimming the cache must survive turning background fetch off. `auto_cleanup_days` is in `SCHEDULING_KEYS`, so the switch takes effect immediately.*

```kotlin
@Query("""
    DELETE FROM articles
    WHERE isRead = 1 AND pubDate > 0 AND pubDate < :cutoffTime
      AND (:keepFavorites = 0 OR isFavorite = 0)
""")
suspend fun deleteOldReadArticles(cutoffTime: Long, keepFavorites: Boolean)
```

- [x] Run cleanup tests and verify manual and automatic cleanup produce the same retained IDs.
  *`CleanupWorkerTest` 4/4: the retention rule end to end, the Never case, the `keep_favorites` off case, and `manualAndAutomaticCleanupRetainTheSameArticles`, which seeds an identical fixture twice and asserts both paths keep the same guids. `SyncSchedulerTest` adds 4 cases for the cleanup schedule, including `cleanupStaysScheduledWhileAutoUpdateIsOff`.*
- [x] Commit with `feat: honor automatic cleanup and favorite retention settings`.
  *`34a7b5b`.*

**Stage 3 exit:** Every visible update/cache preference changes observed behavior; first launch and reboot are idempotent; auto-update-off performs no background fetch; scheduled time is approximate and documented; WorkManager retry is reachable.

> **VERIFIED 15 Nov — Stage 3 PASS on behaviour; one device evidence step outstanding.** The full JVM suite is **229 tests, 0 failures, 28 classes**; `lintDebug` and `assembleDebug` succeed. Stage 3's own suites account for 69 of those tests (`SettingsRepositoryTest` 14, `SyncSchedulerTest` 25, `RssSyncWorkerSyncResultTest` 12, `SyncResultTest` 6, `FeedSyncStatusTest` 5, `CleanupWorkerTest` 4, `NewsReaderDatabaseMigration5To6Test` 3).
>
> Exit-gate reading: every visible update/cache preference has a consumer and a test; first launch and reboot are idempotent (`launchReconcilesOncePerProcessButExplicitReconcileStillWorks`, `twoBootsLeaveExactlyOnePeriodicRequest`); auto-update off schedules nothing and boots schedule nothing; the scheduled time is documented as approximate and now self-rearms; `Result.retry()` with exponential backoff is reachable through `verdictFor`.
>
> What changed since the 14 Nov audit, all found by reading the code rather than the commits: `rearmScheduled()` existed with no caller, so a scheduled run fired once and never again — now called by the worker; `SyncTrigger` was written onto every request but read by nothing, and `MANUAL` had no production call site — the service and worker now both carry it; `CleanupWorker` had no test at all; and the Stage 1 assertion that `auto_cleanup_days` was hidden had gone red against Stage 3's deliberate un-hiding, which was the one failing test in the suite.
>
> **Stage 3 is closed, with one caveat worth carrying forward.** All five `dumpsys jobscheduler` readings were taken on 15 Nov. The two-reconciliation reading was obtained by exercising `SyncScheduler.reconcile()` through two cold starts rather than through a real `BOOT_COMPLETED`, because adb cannot send that protected broadcast and a real reboot makes this MIUI build discard the app's data directory. OS-level delivery of `BOOT_COMPLETED` to `BootReceiver`, and WorkManager's own post-reboot reschedule, are therefore **not verified on this handset** — they need a device whose ROM keeps app data across a reboot, and belong to Stage 6's device matrix. See [`2026-11-13-release-readiness-stage3-status.md`](./2026-11-13-release-readiness-stage3-status.md) §6.
>
> **Two further defects were found by that device pass and are fixed** (`e7ece00`): `renderSyncStatus` crashed the app on *every* launch with an empty database (`List.maxOf` on an empty list), and `arrays.xml` used a plain `<array>`, so numeric list-preference values resolved to `null` and the Settings screen rendered "Not set" for both Update Interval and Keep Read Items. Neither was reachable from the JVM tests as written; both now have tests that fail without the fix. Suite is **237 tests, 0 failures**; instrumentation **81/81**.

---

## Stage 4 — Notification delivery

### Task 4.1: Add foreground permission flow and stable channel settings

**Files:** `NotificationService.kt`, `SettingsFragment.kt`, `NewsReaderApplication.kt`, `preferences.xml`, `AndroidManifest.xml`, and new notification tests.

- [ ] Test granted, denied, and API-below-33 behavior. Request `POST_NOTIFICATIONS` only from foreground UI when the user enables notifications, using `ActivityResultContracts.RequestPermission`; denied permission leaves a clear disabled/explanatory state.
- [ ] Create one versioned stable channel and remove sound/vibrate switches in favor of an “Android notification settings” action. Do not try to mutate channel behavior after creation.
- [ ] Check both app preference and `NotificationManagerCompat.areNotificationsEnabled()` before posting.
- [ ] Run notification tests on API 33 and an API below 33; expect no SecurityException and no posts when disabled/denied.
- [ ] Commit with `fix: request notification permission and honor system settings`.

### Task 4.2: Notify only for meaningful background results

**Files:** `NotificationService.kt`, `RssSyncService.kt`, `RssSyncWorker.kt`, `MainActivity.kt`, and notification deep-link tests.

- [ ] Pass `SyncTrigger` through sync and return new article IDs/feed IDs. Assert manual refresh and a feed’s initial import never notify.
- [ ] Post one `InboxStyle` summary per background run with stable non-colliding IDs and a deep link to the filtered list, or to one article when exactly one arrived. Use immutable, unique `PendingIntent` request codes and validate that the destination restores the intended source.
- [ ] Device-test granted/denied permission, disabled preference, manual refresh, initial feed import, repeat sync with no new items, and background sync with multiple new items.
- [ ] Commit with `feat: deliver deep-linked background sync summaries`.

**Stage 4 exit:** API 33+ permission flows are safe; only background runs with genuinely new post-import articles notify; each alert opens the correct destination and respects app/system settings.

---

## Stage 5 — Security and storage boundaries

### Task 5.1: Bound and validate feed fetching

**Files:** Create `data/remote/FeedFetcher.kt`, `FeedResponse.kt`, `FeedUrlPolicy.kt`, and `FeedFetcherTest.kt`; refactor `RssParser.kt` and `RssSyncService.kt`.

- [ ] Add MockWebServer tests rejecting `file:`, `content:`, and `javascript:` URLs; tests for HTTPS/HTTP policy, redirects, timeouts, non-XML content types, responses over 2 MB, article pages over 5 MB, gzip, and truncated streams.
- [ ] Implement an injectable OkHttp fetcher with explicit connect/read timeouts, redirect limits, streaming byte caps, content-type checks, and bounded stored HTML. Return typed errors for user display; log host only, not full URLs.
- [ ] Require normalized `http`/`https` URLs for Add Feed, Edit Feed, and OPML import; check duplicates before insertion and surface validation inline.
- [ ] Run `.\gradlew.bat testDebugUnitTest --tests "*FeedFetcherTest"`; expect all bounds/policy tests to pass without real network access.
- [ ] Commit with `fix: validate and bound feed network input`.

### Task 5.2: Harden article rendering

**Files:** `ArticleDetailActivity.kt`, `activity_article_detail.xml`, `service/reader/HtmlSanitizer.kt`, and reader security instrumentation tests.

- [ ] Add malicious HTML fixtures containing scripts, event handlers, `javascript:` links, local-file/content links, iframes, forms, and relative image URLs. Assert scripts/event handlers/local access are removed and safe HTTP(S) links remain.
- [ ] Disable JavaScript, file access, and content access; enable Safe Browsing; use `loadDataWithBaseURL(article.link, sanitizedHtml, "text/html", "UTF-8", null)`; externalize navigation through an explicit browser/Custom Tab policy; destroy the WebView in `onDestroy`.
- [ ] Use `OnBackPressedDispatcher` for reader navigation and remove the nested-scroll/measurement combination that causes WebView jank. Remove the duplicated title and prevent the FAB from covering text.
- [ ] Run reader instrumentation tests and manually verify rotation, Back, external links, relative images, and no local-content access.
- [ ] Commit with `fix: sandbox untrusted article content`.

### Task 5.3: Move OPML to SAF and define data-exit policy

**Files:** `OpmlManager.kt`, `SettingsFragment.kt`, `AndroidManifest.xml`, `network_security_config.xml`, `backup_rules.xml`, `data_extraction_rules.xml`.

- [ ] Replace direct Downloads writes with `ACTION_CREATE_DOCUMENT` (`application/xml`, `.opml` filename) and write to the returned URI. Keep `ACTION_OPEN_DOCUMENT` for import; no broad storage permission is needed.
- [ ] Set cleartext traffic off in manifest/network security config; surface a useful error for legacy HTTP feeds rather than silently succeeding.
- [ ] Remove `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, and the explicit unnecessary `WAKE_LOCK`; set `BootReceiver exported=false` if retained. Keep `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, and boot permission only when their features remain.
- [ ] Define backup rules explicitly for subscriptions and reading history; document whether cloud backup is included. Remove the stray application-level `tools:targetApi`.
- [ ] Test OPML import/export on API 29 and 36, process recreation after SAF picker return, backup-rule lint, and rejection of cleartext/local URI schemes.
- [ ] Commit with `fix: secure storage, backup, and network defaults`.

**Stage 5 exit:** No unsafe URL schemes, unbounded feed reads, active WebView script/local access, broad storage permissions, or implicit backup policy remain; OPML works through SAF on API 29–36.

---

## Stage 6 — Target SDK and internal release

### Task 6.1: Upgrade Android target and modernize window behavior

**Files:** root/app Gradle files, wrapper properties, manifest, every Activity/layout.

- [ ] Upgrade as one verified compatibility matrix: `compileSdk = 36`, `targetSdk = 36`, AGP 8.13.x, Gradle 8.13.x, JDK 17. Keep Kotlin/kapt unless a separately verified KSP migration is needed; neither KSP nor JDK 21 is a target-SDK requirement.
- [ ] Run unit/instrumentation suites immediately after the toolchain change and resolve behavior/dependency regressions before UI work.
- [ ] Add `enableOnBackInvokedCallback="true"`, enable edge-to-edge, and apply system-bar/display-cutout/IME insets per screen. Verify app bars, lists, Settings headers, About text, dialogs, reader, and FAB without hard-coded toolbar offsets.
- [ ] Test gesture and three-button navigation plus predictive Back on API 35/36; smoke-test API 21/25/29/31/33 for retained compatibility.
- [ ] Commit with `build: target Android 16 and handle system window behavior`.

### Task 6.2: Gate and smoke-test the release artifact

**Files:** `app/build.gradle`, `proguard-rules.pro`, CI workflow, version/changelog files chosen by the release owner.

- [ ] Enable `abortOnError true`, `checkReleaseBuilds true`, and release shrinking/resource shrinking. Remove stale keep rules and add only rules demonstrated necessary by release smoke tests.
- [ ] Run `.\gradlew.bat lintRelease testDebugUnitTest bundleRelease`; expect `BUILD SUCCESSFUL` and an AAB under `app/build/outputs/bundle/release/`.
- [ ] Install/test an optimized release build through the chosen distribution path; smoke-test Room upgrade, sync, notifications, OPML, reader links, theme, and rotation because debug success does not validate R8 behavior.
- [ ] Configure upload signing through owner-held local/environment credentials and Play App Signing. Do not commit keystore passwords or keystores. Decide final `applicationId` before public registration; warn that changing it creates a new app identity.
- [ ] Commit with `build: produce a lint-gated optimized release bundle`.

### Task 6.3: Complete internal-release compliance and documentation

**Files:** `README.md`, `AboutActivity.kt`, `strings.xml`, privacy-policy/store-listing artifacts requested by the release owner, RepoWiki configuration/content.

- [ ] Add a privacy-policy link matching actual behavior: no developer-operated collection, direct feed-host connections, explicit sharing, defined OS backup, no ads/analytics.
- [ ] Prepare Data safety, ads declaration, app access, content rating, target audience, support contact, and feed-reader/news-policy positioning. Do not claim offline support before Stage 8.
- [ ] Regenerate RepoWiki after Stages 0–6 and add known limitations for offline/full text/search; remove stale claims and invalid line references.
- [ ] Produce versioned changelog, screenshots, and internal-testing notes; upload the signed AAB to Play internal testing only with owner approval.
- [ ] Commit documentation changes with `docs: align release materials with implemented behavior`.

**Stage 6 exit / internal-release go-no-go:** Signed AAB passes lint/R8 smoke tests; target 36 inset/back behavior is verified; privacy/store metadata matches behavior; the app is ready for internal testers without claiming unfinished features.

---

## Stage 7 — Parser and full-text pipeline

### Task 7.1: Make feed parsing fixture-driven and transport-independent

**Files:** Modify the root/app Gradle files; refactor `RssParser.kt`; create `JsonFeedParser.kt`, a shared parsed-feed model, parser fixtures under `app/src/test/resources/feeds/`, and tests under `app/src/test/java/com/newsreader/service/`.

- [ ] Add the Kotlin serialization plugin using the same version as `kotlin_version` and `org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3`; run the existing build before adding parser code to verify plugin/classpath compatibility.
- [ ] Add fixtures for RSS 2.0, Atom alternate links, `content:encoded`, `media:content`/`media:thumbnail`, enclosures, `dc:creator`, `dc:date`, RDF/RSS 1.0, JSON Feed 1.0/1.1, declared charsets, malformed input, and maximum article counts.
- [ ] Parse XML streams independently from Android/network classes; add a small kotlinx-serialization JSON Feed parser that returns the same normalized model. Populate link, description, content, author, image, GUID fallback, and exact publication date. Keep raw feed content distinct from future extracted reader content.
- [ ] Replace reflection/live-DNS parser tests with public-API fixture tests; cap articles per feed and stored field lengths.
- [ ] Run all parser tests offline; expect every fixture to pass and no real network requests.
- [ ] Commit with `feat: support modern RSS and Atom content fixtures`.

### Task 7.2: Add conditional requests and server-aware retry

**Files:** `FeedFetcher.kt`, `Feed.kt`, `NewsReaderDatabase.kt`, `FeedDao.kt`, migration test/schema files, `RssSyncService.kt`.

- [ ] Add consumed `etag`/`lastModified` columns in the next schema version and a tested migration from the preceding exported schema; do not add unused columns.
- [ ] Send `If-None-Match`/`If-Modified-Since`; verify 304 performs no article writes, 200 updates validators/content, redirects are bounded, and 429/503 uses bounded retry with `Retry-After` where supported.
- [ ] Run migration and MockWebServer tests; expect user data/read/favorite state to survive and 304 to leave database timestamps unchanged.
- [ ] Commit with `feat: avoid unchanged feed downloads and honor server backoff`.

### Task 7.3: Implement sanitized reader-mode extraction

**Files:** Create `service/reader/ReadabilityExtractor.kt` and tests; modify `Article.kt`, DAO/repository, database migration, `RssSyncService.kt`, and `ArticleDetailActivity.kt`.

- [ ] Add article fixtures with navigation, ads, scripts, forms, main content, relative media, and no-readable-content fallback. Assert extracted output keeps article text/media and removes boilerplate/active content.
- [ ] Store extracted reader HTML separately from feed description/content and raw fetch failures. Enable the per-feed full-text control only now; fetch when enabled even if a description exists.
- [ ] Render with the article link as base URL and offer “Load original page” when extraction fails; never dump the raw document into storage/WebView.
- [ ] Run extractor, migration, sync, and reader tests; verify the flag changes behavior on a description-only feed.
- [ ] Commit with `feat: retrieve sanitized full article text`.

**Stage 7 exit:** Parser fixtures pass offline; conditional requests avoid unnecessary writes; full-text preference is reachable and produces sanitized readable content with a safe fallback.

---

## Stage 8 — Offline reading and cache lifecycle

### Task 8.1: Download bounded article assets with explicit ownership

**Files:** Create `work/DownloadWorker.kt` and `data/local/DownloadStore.kt`; modify entities/DAOs/database/repository and add migration/tests.

- [ ] Add download status/content path/error fields only as consumed, with a tested migration. Model per-article owned image files so two articles sharing an image do not delete each other’s asset.
- [ ] Enqueue bounded downloads after eligible background syncs, respecting per-feed download/full-text flags, global/per-feed network policy, retry limits, and maximum response/image sizes.
- [ ] Record bytes actually stored and expose storage used by articles/images. Do not count OkHttp’s internal cache as downloaded offline content.
- [ ] Run download tests with MockWebServer and temporary storage; verify retries, partial-failure cleanup, duplicate images, and byte accounting.
- [ ] Commit with `feat: download bounded article content for offline use`.

### Task 8.2: Make offline state, image limits, and removal truthful

**Files:** `ArticleDetailActivity.kt`, `SettingsFragment.kt`, `preferences.xml`, image-loading integration, cleanup/download workers, UI/instrumentation tests.

- [ ] Introduce the chosen image loader and enforce `image_cache_size` with an explicit disk-cache bound; restore the preference only after its value is observed by the loader.
- [ ] In airplane mode, open downloaded text/images without network and label unavailable assets/articles. Do not claim that feed descriptions alone constitute downloaded full articles.
- [ ] Add “Remove downloads” and automatic cleanup interactions. Retain subscriptions/read/favorite state; enforce `keep_favorites`; reconcile reference counts and storage totals after deletion.
- [ ] Device-test offline launch/process death, Wi-Fi-only downloads, cache limit eviction, favorite protection, and removal/re-download.
- [ ] Restore offline/image-cache claims in About/README only after these checks pass.
- [ ] Commit with `feat: complete offline reading and storage controls`.

**Stage 8 exit:** Airplane-mode reading works for explicitly downloaded content; network/storage limits are enforced; deletion is safe and accounting is accurate; product claims now match tested behavior.

---

## Stage 9 — Product parity and public-release gate

### Task 9.1: Complete navigation, search, and reading-list actions

**Files:** `MainActivity.kt`, `ArticleListViewModel.kt`, `ArticleDao.kt`, `NewsRepository.kt`, main/navigation layouts, adapter, and tests.

- [ ] Implement the specified compact-screen drawer with categories/feeds/uncategorized items and accessible labels; use the same `ArticleQuery` source state as the rest of the UI. Remove decorative ASCII glyphs and dead drawer code.
- [ ] Combine source + unread/favorite + newest/oldest + text query in one state model. Add indexed search over title/description/author, unread counts, mark-all-read, read visual state, deterministic empty states, and article thumbnails with placeholders/error states.
- [ ] Expose the existing `Feed.isFavorite` field through a feed-favorite action and favorite-feeds filter; test that feed favorites survive sync and category edits. Keep this local-only state out of standard OPML unless a namespaced extension is separately specified.
- [ ] Add DAO/ViewModel tests for every filter combination and UI tests for drawer selection, search, mark-all-read, rotation, and process restoration.
- [ ] Commit with `feat: complete source navigation and article discovery`.

### Task 9.2: Accessibility, localization, and reading polish

**Files:** Layouts, themes, `strings.xml`, plurals/resources, adapter/reader/settings activities, accessibility tests.

- [ ] Extract user-facing Kotlin/layout strings, add plurals and locale-aware dates, and add one translated locale to prove resource coverage. Test RTL and 200% font scale.
- [ ] Ensure 48dp touch targets, at least 4.5:1 text contrast, non-color-only favorite/read states, meaningful content descriptions, and logical TalkBack traversal.
- [ ] Add reader typography controls and follow-system theme; unify app bar/FAB/chip colors and remove hard-coded theme-breaking colors.
- [ ] Replace the legacy launcher PNGs with a safe-zone-verified adaptive foreground/background, monochrome/themed layer, and round variant; use one consistent app name and remove the launcher logo from ordinary toolbars. Verify the icon at multiple launcher sizes in a separate commit.
- [ ] Run accessibility/UI tests and a manual TalkBack pass over main list, drawer, dialogs, reader, settings, and manage screens.
- [ ] Commit with `feat: meet accessibility and localization launch baseline`.

### Task 9.3: Expand release verification and run closed testing

**Files:** CI workflow, test suites, release checklist/store assets.

- [ ] CI must run `testDebugUnitTest`, `lintDebug`, and `assembleDebug`; add managed-emulator instrumentation for critical DAO/migration/UI flows and a release job for `lintRelease bundleRelease` without signing secrets.
- [ ] Run the manual matrix on API 21/25/29/31/33/35/36, covering cold start, process death, rotation, background constraints, notification permission, OPML SAF, offline reading, dark mode, accessibility, and release shrinking.
- [ ] Triage closed-beta crashes/ANRs/sync failures and regressions. Establish a feedback channel and opt-in diagnostics only if separately disclosed; do not add silent analytics.
- [ ] Require at least 99% crash-free internal/closed sessions or an equivalent documented manual quality gate before production approval.
- [ ] Obtain owner approval for production, store listing, final signing, news-policy declaration, and any public GitHub/F-Droid release.

**Final public go/no-go checklist**

- [ ] Fresh first launch renders content/empty state and schedules only the intended work.
- [ ] Every visible setting has a test proving its effect; no hidden inert controls remain.
- [ ] Rotation/process death does not crash or lose filters/dialog/reader state.
- [ ] Dates, sync upserts, migrations, and OPML preserve user data and special characters.
- [ ] Notifications are permission-aware, background-only, and deep-linked.
- [ ] Cleartext is off by default; network reads are bounded; reader content is sanitized.
- [ ] API 36 edge-to-edge/predictive Back and API 21 compatibility are verified.
- [ ] Offline reading works where claimed; airplane mode and cache eviction are tested.
- [ ] Accessibility, localization, RTL, and 200% font checks pass.
- [ ] Signed AAB, R8/lint, privacy/Data safety, store policy, support channel, and closed-beta triage are complete.

## Execution notes

Work in stage order because later tasks depend on earlier boundaries: notifications need structured sync results; offline downloads need safe fetching and full-text extraction; release R8 tests need stable migrations and workers; search/accessibility should not be layered over the old duplicate collectors. Keep each task’s commit focused, reverse tests that currently enshrine defects rather than preserving those assertions, and never use destructive migration or skipped verification to make a stage appear complete.
