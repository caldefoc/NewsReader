# Release Readiness — Stage 0/1/2 Verification Report

**Verified:** 14 November 2026, 13:35–14:05 (local)
**Follow-up:** 14 November 2026, 15:00–16:15 — defects A, B and D fixed, defect E found and fixed, instrumentation re-run on device (§9)
**Target:** branch `release-readiness`, commit `368ce5b` (clean worktree, 19 commits ahead of `main`)
**Workspace:** `d:\programming\AndroidStudioProjects\NewsReader\.worktrees\release-readiness`
**Plan:** [`2026-11-13-release-readiness.md`](./2026-11-13-release-readiness.md)
**Prior status:** unverified (the plan's checkboxes were never updated; 0 of 165 items were marked)

This report records which plan items were **actually re-executed on 14 Nov** rather than
assumed from commit messages. Each verdict names the evidence behind it.

---

## 1. Verdict

| Stage | Items | Verified complete | Still open | Exit gate |
|---|---:|---:|---:|---|
| 0 — Build and test baseline | 11 | 10 | 1 | **PASS** — suite green on device (75/75, §9.3); Gradle's own reporter is broken (§9.5) |
| 1 — Crash and first-render stabilization | 22 | 20 | 2 | **PASS on code + manual device checks** (§8); `DialogRecreationTest` still blocked (§9.4) |
| 2 — Data, date, and OPML integrity | 20 | 20 | 0 | **PASS**, migration proven on device (§7) |
| **Total** | **53** | **50** | **3** | |

The table above is the state **after** the device work in §7–§8; the first pass on the same day left
5 items open because no device had been attached yet.

The 3 remaining items are *unexecuted verification*, not unfinished code. Defects A, B and D have
since been **fixed and re-verified on the device** (§9.1, §9.3), and doing so surfaced a fourth and
more serious one — a feed URL returning 404 killed the app process (defect E, §9.2), also fixed.

The counts are deliberately unchanged. One Espresso class and its per-dialog rotation check are the
only thing still open, and their blocker is now named precisely: MIUI refuses the instrumentation's
Activity start outright (§9.4). Separately, the plan's literal `connectedDebugAndroidTest` gate
cannot be closed on this hardware at all, because AGP 8.1.4's test reporter crashes before emitting
a result (§9.5) — the suite therefore runs, and is green, through `am instrument` instead.

Nothing from Stages 0–2 has been merged to `main`. `main` still sits at `55ca6ae`
(Room v3, `fallbackToDestructiveMigration()`, no ViewModel, no CI).

---

## 2. Commands executed (real, not cached)

Run from the worktree root with `JAVA_HOME` set to
`C:\Program Files\Eclipse Adoptium\jdk-21.0.9.10-hotspot`.

| # | Command | Duration | Result |
|---|---|---:|---|
| 1 | `gradlew.bat testDebugUnitTest` | — | `UP-TO-DATE` — **rejected as evidence** |
| 2 | `gradlew.bat testDebugUnitTest --rerun-tasks` | 5m 20s | `BUILD SUCCESSFUL` |
| 3 | `gradlew.bat lintDebug assembleDebug` | 56s | `BUILD SUCCESSFUL` |
| 4 | `gradlew.bat lintDebug --rerun` | 44s | `BUILD SUCCESSFUL` |
| 5 | `gradlew.bat testDebugUnitTest --tests "*FeedDateParserTest" --tests "*OpmlManagerTest" --tests "*ArticleListViewModelTest" assembleDebugAndroidTest` | 2m 27s | `BUILD SUCCESSFUL` |

**Note on run #1:** the first invocation reported `BUILD SUCCESSFUL` with every task
`UP-TO-DATE`. That is Gradle cache, not proof. It was discarded and re-executed from
scratch with `--rerun-tasks`, which recompiled all main sources, all unit-test sources,
and re-ran the suite.

### Test results (from `app/build/test-results/testDebugUnitTest/*.xml`, 14 Nov)

**163 tests, 0 failures, 0 errors, 0 skipped, across 21 suites.**

| Suite | Tests | Fail | Err |
|---|---:|---:|---:|
| `service.OpmlManagerTest` | 46 | 0 | 0 |
| `data.repository.NewsRepositoryTest` | 33 | 0 | 0 |
| `data.prefs.SettingsRepositoryTest` | 14 | 0 | 0 |
| `service.FeedDateParserTest` | 14 | 0 | 0 |
| `ui.ReleaseReadinessLayoutTest` | 8 | 0 | 0 |
| `data.dao.ArticleSyncUpsertTest` | 6 | 0 | 0 |
| `service.RssSyncServiceStatePreservationTest` | 6 | 0 | 0 |
| `service.RssSyncWorkerTest` | 5 | 0 | 0 |
| `ui.main.ArticleListViewModelTest` | 5 | 0 | 0 |
| `ui.dialog.DialogMutationViewModelTest` | 4 | 0 | 0 |
| `data.dao.FeedSyncMetadataTest` | 3 | 0 | 0 |
| `receiver.BootReceiverSettingsTest` | 3 | 0 | 0 |
| `service.RssParserTest` | 3 | 0 | 0 |
| `ui.dialog.AddFeedDialogTest` | 2 | 0 | 0 |
| `ui.dialog.DialogLifecycleTest` | 2 | 0 | 0 |
| `service.NotificationServiceSettingsTest` | 2 | 0 | 0 |
| `service.RssSyncServiceErrorTest` | 2 | 0 | 0 |
| `service.RssSyncServiceSettingsTest` | 2 | 0 | 0 |
| `data.dao.ArticleCacheCleanupTest` | 1 | 0 | 0 |
| `service.RssParserNetworkTest` | 1 | 0 | 0 |
| `ui.dialog.CategoryRecoveryTest` | 1 | 0 | 0 |

`service.RssParserNetworkTest` was checked for real-network use: it uses `MockWebServer`
with `SocketPolicy.DISCONNECT_AT_START`, so the suite is fully offline.

### Lint

`app/build/reports/lint-results-debug.txt` (generated 14 Nov 05:16; Gradle confirmed its
inputs are unchanged at current HEAD):

```
0 errors, 3 warnings
(3 errors and 101 warnings filtered by baseline lint-baseline.xml)
```

`lint { abortOnError true }` is set, so CI genuinely fails on new findings.

**Caveat worth tracking:** the 3 baselined errors include `SetJavaScriptEnabled`
(the WebView JS vulnerability flagged as defect #10 in the analysis) and 2 × `NewApi`.
The JavaScript issue is **suppressed, not fixed** — it is Stage 5 Task 5.2's responsibility.
The baseline is also partly stale: 7 entries no longer match any finding
(`NotSibling` ×2, `SetTextI18n`, `UnusedResources` ×4).

### Artifacts

| Artifact | Timestamp | Size |
|---|---|---:|
| `app/build/outputs/apk/debug/app-debug.apk` | 11-14 05:14 | 9,033 KB |
| `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk` | 11-14 13:58 | 4,264 KB |

The instrumentation APK builds and packages, so all `androidTest` sources compile. They
have **never been executed** (see §4).

---

## 3. Item-by-item verdicts

### Stage 0 — Build and test baseline → **PASS**

| Item | Evidence |
|---|---|
| Remove `org.gradle.java.home` | Absent from worktree `gradle.properties` (still present in `main`'s) |
| MockK-android + test libraries | `mockk-android:1.12.5`, `work-testing:2.8.1` (android), `robolectric:4.14.1`, `mockwebserver:4.12.0` all present in `app/build.gradle` |
| Core-library desugaring | `coreLibraryDesugaringEnabled true`, Java 1.8 source/target, `desugar_jdk_libs:2.1.4` |
| `testDebugUnitTest` / `lintDebug` / `assembleDebug` | Runs #2–#5 all `BUILD SUCCESSFUL` |
| `exportSchema = true` + schema dir | `NewsReaderDatabase.kt:19`; `kapt` arg → `app/schemas` |
| v3 schema contains the three tables | Parsed `3.json` → `categories`, `feeds`, `articles` |
| CI: JDK 17, wrapper, 3 commands, PR + main push, no signing cache | `.github/workflows/android.yml`, 37 lines, `permissions: contents: read` |
| Commit `build: make local and instrumentation builds reproducible` | `8164ad4` |
| Commit `test: archive database schema and add CI baseline` | `a2ca063` |
| *(bonus, beyond plan)* CI fails on new lint findings | `098893d` + `lint-baseline.xml` |

**Open:** the sub-step "Run … `connectedDebugAndroidTest`; expect compilation success, then
fix only harness failures" — compilation is proven, execution is not (no device).

### Stage 1 — Crash and first-render stabilization → **CONDITIONAL PASS**

| Item | Evidence |
|---|---|
| Task 1.1 required test names | All four present in `ArticleListViewModelTest`: `articlesEmitBeforeFeedNames`, `rapidSourceChangesOnlyEmitLatestSelection`, `emptyDatabaseEmitsEmptyState`, `processRestorationRestoresQuery`, plus `sortingUsesArticleIdTieBreakerAndStableUndatedPlacement` |
| `StandardTestDispatcher` + fake repository flows | `ArticleListViewModelTest.kt:30` |
| ViewModel tests now pass | 5/5 in run #5 (the "expect failure" TDD step is historically satisfied) |
| `ArticleQuery` / `ArticleListUiState` match the plan spec verbatim | `ui/main/ArticleListUiState.kt:5-20` — `Source.All/Uncategorized/Feed/Category`, `Filter.ALL/UNREAD/FAVORITES`, `Loading/Empty/Content` |
| `flatMapLatest` + `SavedStateHandle` + `stateIn(WhileSubscribed(5_000))` | `ArticleListViewModel.kt:27, 58-60, 78-108` |
| `ArticleAdapter` constructed exactly once | Single assignment at `MainActivity.kt:192` inside `setupRecyclerView()`, called once from `onCreate` (`:73`). No `if (adapter == null)` early return remains |
| `repeatOnLifecycle(Lifecycle.State.STARTED)` | `MainActivity.kt:210, 233, 375` |
| One source-selection owner for All / category / feed / uncategorized, with toolbar subtitle | `setSource(...)` / `selectSource(...)` + `supportActionBar?.subtitle` at `MainActivity.kt:85, 149-177, 242-250` |
| Dialogs have no-arg constructors | All four `DialogFragment`s: no primary constructor parameters |
| IDs via `arguments`, results via `setFragmentResult` | `EditFeedDialog` / `EditCategoryDialog` use `newInstance` + `arguments` + `setFragmentResult`; all four call `setFragmentResult` |
| Add-feed work on a one-time WorkManager request keyed by feed | `AddFeedDialog.kt:195, 226-234, 266-268, 299` — `getWorkInfoById`, result posted only on completion, cancellable |
| Delete is a labelled destructive action with a second confirmation | `EditCategoryDialog.kt:50` `setNeutralButton("Delete")` → `:63` `showDeleteConfirmation()` |
| Settings content constrained below the app bar; 44dp hack removed | `activity_settings.xml:36` `layout_constraintTop_toBottomOf="@id/appBarLayout"`; no `44dp` remains in About layouts |
| About derives version from `BuildConfig` | `AboutActivity.kt:17` `"Version ${BuildConfig.VERSION_NAME}"` |
| About no longer claims offline / image cache | `AboutActivity.kt:18-30` lists only feeds, categories, read/unread, favorites, dark mode, OPML; © 2026 CaldeFoc at `:29` |
| `image_cache_size` hidden | `preferences.xml:97` `app:isPreferenceVisible="false"` (also `auto_cleanup_days:83`, correctly hidden until Stage 3) |
| `retrieveFullText` / `downloadAllPictures` hidden | `dialog_add_feed.xml:64,72` both `android:visibility="gone"`, asserted by the passing `ReleaseReadinessLayoutTest.unsupportedPerFeedControlsAreHidden` |
| Undated rendering in both displays | `ArticleAdapter.kt:85`, `ArticleDetailActivity.kt:132` — `if (timestamp == 0L) return "Undated"` |
| Commits | `4c0a154`, `9d48b52`, `58385a9`, `6160202`, `12697d9`, `389cecc` |

**Open (4):** `Device-check` cold-start ×3 + rotation-after-each-selection (Task 1.2);
full `connectedDebugAndroidTest` incl. `DialogRecreationTest` (Task 1.3);
`Device-check` rotation/process restoration per dialog (Task 1.3);
DISPLAY heading at 100 %/200 % font scale in light **and** dark with no clipped About
text (Task 1.4).

The conditional label is because the plan states: *"Do not claim a stage is complete from
compilation alone; perform its device checks."*

### Stage 2 — Data, date, and OPML integrity → **PASS**

| Item | Evidence |
|---|---|
| Exact-epoch date fixtures; invalid → `null`, never now | `FeedDateParserTest` 14/14 pass |
| `java.time` implementation | `FeedDateParser.kt` imports `Instant`, `LocalDateTime`, `OffsetDateTime`, `ZoneOffset`, `DateTimeFormatterBuilder`, `ResolverStyle`; `parseToEpochMillis(String?): Long?` returns `null` for blank input |
| `0L` undated sentinel at the entity boundary; deterministic ordering | Rendering verified above; ID tie-breaker asserted by `sortingUsesArticleIdTieBreakerAndStableUndatedPlacement` |
| `--tests "*FeedDateParserTest"` | Re-run 14 Nov: 14 tests, 0 fail |
| Tests no longer bless replacement / name overwrite | `ArticleSyncUpsertTest` (6), `FeedSyncMetadataTest` (3), `RssSyncServiceStatePreservationTest` (6) — all pass |
| `REPLACE` → `IGNORE` + metadata-only update, in a Room transaction | `ArticleDao.kt:47` `@Insert(onConflict = IGNORE)` on the sync path; `:59` `updateFetchedMetadata(...)`; `:73-74` `@Transaction suspend fun upsertArticleFromFetch(...)`; `:69-82` handles the lost-insert race by returning `-1L` and still repairing fields |
| Channel title no longer overwrites `Feed.name` | No `.name =` assignment in `RssSyncService.kt`; only `updateFeedSyncMetadata` (`:59`) and `updateFeedLastUpdate` (`:65`) |
| Existing articles repaired through the metadata branch | `ArticleDao.kt:76-82` |
| `fallbackToDestructiveMigration()` removed; migrations required | Absent from `NewsReaderDatabase.kt`; `MIGRATION_3_4` (`:27`), `MIGRATION_4_5` (`:37`), registered via `addMigrations` (`:57`); `version = 5`; schemas `3.json`, `4.json`, `5.json` all committed |
| OPML round-trip fixtures (nested, uncategorized, empty, `Tom & Jerry`, quotes/non-ASCII, dupes, Atom) | `OpmlManagerTest` 46/46 pass |
| Pure `parseOpml` / `writeOpml` separated from URI/repository effects | `OpmlManager.kt:177` `parseOpml(InputStream): OpmlImport`, `:243` `writeOpml(OutputStream, feeds, categories)`, `:76` comment; depth-based outline ancestry (`:175`) |
| `XmlSerializer`; namespace-aware; input/feed cap | `:13` import; `:179, 245` `isNamespaceAware = true`; `:63` `MAX_FEEDS = 2000` with truncation flags at `:121, 203` and an honest report at `:314` |
| URL validation, normalized dedupe, single transaction, reuse, imported/skipped/failed counts | `:96` `repository.withTransaction { applyImport(...) }`; `:102, 138` `normalizeUrl` dedupe set; `:353-362` absolute `http`/`https` only, rejecting `ftp:`, `file:`, `javascript:`; `:370-376` scheme/port-normalization (`:17` `OpmlImportResult`) |
| Counts surfaced in Settings; no success toast after an exception | `SettingsFragment.kt:212` result summary; `:219` `"Failed to import OPML: …"` on exception; `:172/176` export failure branches |
| `--tests "*OpmlManagerTest"` | Re-run 14 Nov: 46 tests, 0 fail |
| Commits | `8199ae8`, `d9005bc`, `ac2f2a9`, `5e4c5a6`, `662688f`, `0bcbb61`, `e7c2073`, `f28890b` |

**Annotated pass:** the plan's phrase "Run DAO and sync **instrumentation** tests" was
satisfied by executed **JVM** equivalents. The `androidTest` DAO/sync classes exist and
compile but have never run. Likewise `NewsReaderDatabaseMigrationTest` is authored and
compiles but **has not been executed**, so "existing v3 data remains intact" rests on
schema/migration code review rather than a run migration test. This is the single
highest-value item to execute once a device is available.

---

## 4. Blocking constraint: no Android device or emulator

> **SUPERSEDED 14 Nov (later in the same day).** A Redmi Note 10S was attached and instrumentation
> was executed; see §7. The findings below are preserved because they explain why the first pass
> left 5 items open, and because **no emulator exists yet**, so device-farm and API-matrix
> work is still blocked.

```
> adb devices
List of devices attached
                          <- empty
```

* `C:\Users\MY PC\AppData\Local\Android\Sdk\emulator\emulator.exe` — **not present**
* `C:\Users\MY PC\AppData\Local\Android\Sdk\system-images\` — **empty** (no AVD can be created)
* No physical device connected

This is why exactly the device-gated items are open. It also explains why no amount of
re-running Gradle will close them. To unblock: install an emulator system image + AVD via
SDK Manager, or connect a device with USB debugging.

---

## 5. Why the autonomous run made no visible progress

Filesystem and git evidence, independent of any agent's self-report:

| Signal | Value |
|---|---|
| Last commit on `release-readiness` | `368ce5b` — **14 Nov 05:16** |
| Last modified source file | `RssSyncServiceTest.kt` — **14 Nov 05:13** |
| `git status` in the worktree | **clean** (no uncommitted work in progress) |
| Wall clock at verification start | ~13:35 |

**Nothing was written to the repository for roughly 8 hours 20 minutes.** This is not slow
progress or a stall in the middle of an edit — the branch reached a *complete, committed*
state (Task 3.1) and then produced nothing further.

The most likely explanation, offered as a hypothesis rather than a proven cause:
Task 3.1 committed cleanly at 05:16 and Task 3.2 (`SyncScheduler`) is the next item.
Task 3.2's own verification step is *"inspect `adb shell dumpsys jobscheduler` after first
launch, preference changes, and two simulated boot reconciliations"* — which cannot be
satisfied with no device and no emulator installed. If the agent honoured the plan's rule
*"never use destructive migration or skipped verification to make a stage appear complete"*,
it would have had no legal way to mark the task done, and could idle or loop indefinitely
while reporting a count it had already reached.

Note also that the plan's checklist was never updated by that run (0 of 165 marked), so any
"52 of 72" counter was held in the agent's own session state, not in the repository. No such
state file exists under `.qoder/` or Qoder's project cache. For reference, Stages 0–2 contain
**53 checklist items**, which is a plausible mapping for a counter reading ~52.

---

## 6. Recommended next actions

1. **Provision an emulator or device**, then run `gradlew.bat connectedDebugAndroidTest` and
   close the 5 device-gated items. Prioritize `NewsReaderDatabaseMigrationTest` — it is the
   only real proof that v3 user data survives to v5.
2. **Decide about `main`.** The work is verified but entirely unmerged, so the app a user can
   build from `main` still has every defect the analysis lists (blank cold start, rotation
   crash, inert settings, Room v3 with destructive migration).
3. **Re-scope Task 3.2** before restarting an autonomous run on it, since it is both the
   largest single task in the plan and the one requiring device evidence.
4. **Budget for the lint baseline's hidden errors.** `SetJavaScriptEnabled` remains a live
   security issue that CI currently does not report.
5. If autonomous execution is resumed, have it **commit the checkbox updates** as it goes —
   repository-visible progress tracking is the only durable kind.

---

## 7. Device verification (added 14 Nov, after a device was connected)

The blocking constraint in §4 was lifted: device **M2101K7BNY (Redmi Note 10S), Android 13 / API 33**,
serial `95A6MFAY9D7P8X5H`, 13 GB free, screen awake.

### Gradle `connectedDebugAndroidTest` aborts; `adb install` + `am instrument` works

`gradlew connectedDebugAndroidTest` reported `FAILED` in 1m16s while writing
`tests="0" failures="0" errors="0"` and `test_status: ABORTED`.
`adb shell pm list packages | grep newsreader` returned **nothing** — Gradle never installed either APK.

Installing manually succeeded immediately:

```
adb install -r -t app-debug.apk              → Success
adb install -r -t app-debug-androidTest.apk  → Success
```

So the abort is an **AGP/MIUI device-administration problem, not a code problem**. Running classes via
`am instrument` works and is the reliable path on this handset.

### Results

Executed with `adb shell am instrument -w -e class <classes> com.newsreader.test/androidx.test.runner.AndroidJUnitRunner`.

| Class | Result | Detail |
|---|---|---|
| `data.database.NewsReaderDatabaseMigrationTest` | **OK (2)** | v3→v4→v5 migration executes and passes on real Room |
| `data.dao.ArticleDaoTest` + `CategoryDaoTest` + `FeedDaoTest` | **OK (47)** | all DAO behaviour green on device |
| `service.RssParserTest` | **15 run, 1 FAILURE** | see defect A |
| `service.RssSyncServiceTest` | **1 run, 1 FAILURE** | see defect B — class body never executed |
| `ui.DialogRecreationTest` | **BLOCKED / hangs** | see constraint C |

65 of the 69 discovered tests were executed; 48 passed.

### Defect A — `RssParser` mis-routes feed-level vs item-level `<title>` and `<description>`

`app/src/main/java/com/newsreader/service/RssParser.kt:52-65` decides ownership by whether the
accumulated channel value is still empty, instead of by XML nesting depth:

```kotlin
"description" -> {
    if (feedDescription.isEmpty()) {
        feedDescription = parser.nextText().trim()      // <- steals the first ITEM's description
    } else {
        currentItem?.set("description", parser.nextText().trim())
    }
}
```

Any feed **without a channel `<description>`** therefore assigns its first item's description to the
feed, and that article is stored with an empty `description`. Because `RssParser.kt:121` also sets
`content = description`, the article loses its body text as well. The same pattern applies to
`<title>` at `:52-58`, so a feed with no channel title adopts its first item's title — which is
directly relevant to the Stage 2 work on preserving `Feed.name`.

Failing assertion: `RssParserTest.kt:186` — `assertTrue(articles[0].description.contains("HTML"))`.
The test fixture is a valid feed with `<title>Feed</title>` and no channel description, so this is a
**genuine product bug, not a test bug**. It was invisible until now because only the JVM copy of
`RssParserTest` was ever run; this `androidTest` copy had never executed.

### Defect B — `RssSyncServiceTest` has never been runnable

```
org.junit.runners.model.InvalidTestClassError: Invalid test class 'com.newsreader.service.RssSyncServiceTest':
  1. Method syncFeedHandlesParserException() should be void
```

A `@Test` method has a non-`void` return type, so JUnit refuses to construct the runner and **the whole
class is skipped**. Any sync-behaviour coverage believed to come from this file does not exist; Stage 2's
sync guarantees rest entirely on the JVM equivalents (`RssSyncServiceStatePreservationTest`, 6/6).

### Constraint C — Espresso UI tests cannot run on this MIUI handset

`DialogRecreationTest` started and hung: output stopped for over 4 minutes at
`current=66 numtests=69` with the test reporting only "started". Diagnosis:

```
mCurrentFocus=Window{… com.miui.home/com.miui.home.launcher.Launcher}
```

The app process existed but **no Activity ever reached the foreground**, so `ActivityScenario.launch`
never became visible. This is the well-known MIUI restriction requiring **Settings → Developer options
→ USB debugging (security settings)** (and "Disable HW overlays"-style permissions) before instrumentation
may start activities. It needs a physical tap on the handset, so it cannot be cleared from this session.

### Revised verdicts

| Item | Previous | Now |
|---|---|---|
| Stage 0 `connectedDebugAndroidTest` execution | not run | **ran via `am instrument`; suite not green** |
| Stage 2 "existing v3 data remains intact" | code-reviewed only | **PROVEN — migration test executed and passed** |
| Stage 2 "Run DAO and sync instrumentation tests" | JVM equivalents only | **DAO proven on device (47/47); sync class broken (defect B)** |
| Stage 1 `DialogRecreationTest` | not run | **still blocked — MIUI permission (constraint C)** |

Stage 2's exit gate is now the strongest of the three: its one previously-unproven clause is closed.
Stages 0 and 1 each gained a **real open defect** (A and B) that must be fixed before the plan's
"zero failed tests" instrumentation criterion can be claimed.

### Recommended immediate fixes (small, high value)

1. Rewrite `RssParser` tag handling to track an explicit `inItem` flag rather than emptiness, and add a
   JVM fixture for a channel with no `<description>` so the regression cannot return.
2. Change `RssSyncServiceTest.syncFeedHandlesParserException` to return `void` (or annotate it for
   coroutines) so the class executes at all.
3. Enable **USB debugging (security settings)** on the Redmi, then re-run
   `DialogRecreationTest` to close Stage 1's two remaining items.

---

## 8. Manual device verification (added 14 Nov, same session)

Because plain `am start` **does** bring Activities to the foreground (only Espresso's
`ActivityScenario` was blocked), the manual `Device-check` items were executable over adb with
`uiautomator dump` for geometry and `screencap` for visual confirmation.

### Task 1.2 — cold start, rotation, source/filter selection

| Scenario | Result |
|---|---|
| Empty DB, force-stop + cold launch ×3 | **3/3** rendered the toolbar, both chip rows and the labelled `No articles available` state with no chip tap |
| Populated DB (real BBC feed, 6 articles), cold launch ×3 | **3/3** rendered article titles; `am start -W` `TotalTime` = **1151 / 1033 / 1001 ms** |
| source = BBC, filter = Unread, sort = Oldest, then rotate to landscape | `Unread checked=true`, `Oldest checked=true`, `BBC` subtitle and content all survived the configuration change |

The feed was added through the app's own Add Feed dialog against `https://feeds.bbci.co.uk/news/rss.xml`
(real network, 64 ms RTT), so this exercised the genuine fetch-and-render path rather than seeded data.
The test feed was deleted afterwards; the pre-existing `https://example.com/original.xml` feed was left
untouched. All modified system settings were restored (`font_scale 1.0`, `user_rotation 0`,
`uimode_night` deleted, app Dark Mode switched back off).

**Defect #11 (blank first render) is therefore confirmed fixed on real hardware, with content.**

### Task 1.4 — font scale and theme matrix

Measured geometry, not impressions:

| Check | Measurement | Verdict |
|---|---|---|
| `DISPLAY` heading @100 %, light/dark | heading bounds start **y=250**; toolbar bottom **y=247** | PASS — below the app bar |
| `DISPLAY` heading @200 %, light/dark | same, 250 vs 247 | PASS |
| About @200 % | `ScrollView` top **247** = toolbar bottom **247**; `aboutText` scrolls fully | PASS |
| About @200 %, scrolled to end | `© 2026 CaldeFoc` fully visible, no clipped line | PASS |
| Hidden preferences @200 % | no `auto_cleanup_days` / `image_cache_size` rows anywhere in the scrolled tree | PASS |

An initial reading of the About title as “overlapping the app bar” was **wrong**: the clipping is the
scroll viewport cutting a partially scrolled-out line, and the bounds prove the container starts exactly
at the toolbar's bottom edge.

### Defect D — “Keep Favorites” is an inert control

`preferences.xml:91-92` declares `app:key="keep_favorites"` with the summary “Never delete favorited
articles”, and it is **visible** in Settings at every scale. `SettingsRepository.kt:40` exposes
`keepFavorites`, but nothing consumes it:

- `ArticleDao.kt:114` hard-codes the predicate — `DELETE FROM articles WHERE isRead = 1 AND isFavorite = 0 …`
- `SettingsFragment.cleanCache()` (line 181-191) reads only `cacheKeepDays` and passes a bare cutoff time.

The stored value therefore has no effect: the behaviour is permanently “keep favorites” and the switch
cannot turn it off. This is the same class of defect Task 1.4 exists to eliminate (“presenting
nonfunctional controls”), and it is exactly the parameter Stage 3 Task 3.3 was going to add. Note the
keys use `app:key`, not `android:key` — a grep for `android:key` finds nothing and can wrongly suggest
the preference does not exist.

### Observation — Add Feed validation is easy to mistake for a dead button

`AddFeedDialog.feedFromControls()` (`:150-158`) requires the field labelled **“Feed Name (from RSS)”**
to be non-empty and, on failure, only shows a short Toast. Because the dialog deliberately keeps its
positive button across attempts (`setPositiveButton("Add", null)` plus a re-attached listener in
`onStart()`, `:69` and `:79-82`), an invalid submission leaves the dialog open with no persistent error.
A first automation pass read exactly that: ADD appeared to do nothing while CANCEL worked. It was
**not** an app defect — the name field was empty — but the design is fragile for users too, and the
label contradicts the requirement, since the plan says the name is derived from the feed.

### Updated remaining blockers

| Item | Blocker |
|---|---|
| `DialogRecreationTest` + per-dialog rotation check | needs MIUI *Display pop-up windows while running in the background* for `com.newsreader`; the two USB-debugging toggles are on and not sufficient (§9.4) |
| Stage 0 `connectedDebugAndroidTest` as written | AGP 8.1.4 UTP reporter crashes on this device; suite is green via `am instrument` (§9.3, §9.5) |
| Device-farm / API-matrix work | still needs a provisioned emulator; none exists |

---

## 9. Defect fixes and second device pass (14 Nov, 15:00–16:15)

### 9.1 Fixes applied

| Defect | Fix | Location |
|---|---|---|
| A — channel vs. item `<title>`/`<description>` chosen by emptiness | ownership decided by nesting through `currentItem`, never by the accumulated channel value | `service/RssParser.kt` (`title`/`description` branches) |
| B — `RssSyncServiceTest` never executed | `fun syncFeedHandlesParserException(): Unit = runBlocking {` so the `@Test` method is void | `androidTest/…/service/RssSyncServiceTest.kt` |
| D — “Keep Favorites” was an inert control | `deleteOldReadArticles` takes `keepFavorites` and the setting is read at the call site | `data/dao/ArticleDao.kt`, `data/repository/NewsRepository.kt`, `ui/SettingsFragment.kt` |
| E — dead feed URL crashed the process | one feed's `IOException` no longer aborts the batch; UI call sites guard the rethrow | `service/RssSyncService.kt`, `ui/MainActivity.kt` (swipe listener + `refreshFeeds()`) |

D's predicate is `(isFavorite = 0 OR :keepFavorites = 0)`: a row is deletable when it is not
favorited, or when the user turned the setting off and asked for a full clear. Room binds `Boolean`
to `1`/`0`. The first attempt at this used `:keepFavorites = 1`, which deleted favorites precisely
when the user asked to keep them; the new JVM case caught it before it reached the device.

### 9.2 Defect E — found by accident, and the most severe of the four

While `DialogRecreationTest` was being chased, the app died on device with:

```
11-14 15:39:45.831 E AndroidRuntime: FATAL EXCEPTION: main
11-14 15:39:45.831 E AndroidRuntime: Process: com.newsreader, PID: 3955
11-14 15:39:45.831 E AndroidRuntime: java.io.FileNotFoundException: https://example.com/original.xml
11-14 15:39:45.831 E AndroidRuntime:   at com.newsreader.service.RssParser$parseFeed$2.invokeSuspend(RssParser.kt:21)
11-14 15:39:45.831 E AndroidRuntime:   at com.newsreader.service.RssSyncService.syncFeed(RssSyncService.kt:53)
11-14 15:39:45.831 E AndroidRuntime:   at com.newsreader.service.RssSyncService$syncAllFeeds$2.invokeSuspend(RssSyncService.kt:39)
```

The chain is deliberate at every layer except the last. `RssParser` rethrows `IOException` on
purpose, and `RssSyncWorker` needs it: `catch (error: IOException) -> Result.retry()`. So the
rethrow must stay. But `syncAllFeeds` rethrew *from inside the loop*, so one unreachable feed
silently skipped every feed after it, and both `MainActivity` entry points ran it in a bare
`lifecycleScope.launch` — an uncaught exception on the main thread. **Pull-to-refresh and the
overflow `menu_refresh` were therefore an instant crash whenever any saved feed was unreachable**,
and because `swipeRefreshLayout.isRefreshing = false` sat after the throwing call, the refresh
spinner could not have stopped either. Nothing invokes `refreshFeeds()` automatically — no code sets
`isRefreshing = true` — so the logged FATAL followed a deliberate user refresh on a handset that was
in active use at the time. That is the ordinary path, not an edge case.

Both halves are fixed: the first `IOException` is parked and rethrown after every feed has been
attempted, and the UI paths catch `IOException` (still rethrowing `CancellationException`) behind a
`finally` that ends the refresh.

`RssSyncServiceBatchTest.unreachableFeedDoesNotSkipLaterFeedsButStillReportsTheError` pins both
halves. It is a real guard, not a tautology: with the fix temporarily reverted the test fails on the
batch-continuation assertion.

### 9.3 Instrumentation re-run on the Redmi Note 10S (API 33), post-fix

| Class | Result | Note |
|---|---|---|
| `RssParserTest` | **OK (15)** | was 14/15 — defect A closed |
| `RssSyncServiceTest` | **OK (10)** | class previously refused to initialize — defect B closed |
| `ArticleDaoTest` | **OK (21)** | includes the new *Keep Favorites off* case |
| `NewsReaderDatabaseMigrationTest` | **OK (2)** | |
| `CategoryDaoTest` | **OK (11)** | |
| `FeedDaoTest` | **OK (16)** | |
| `DialogRecreationTest` | *not executed* | §9.4 |

**75 of 75 executable instrumentation tests pass.** JVM suite: **168 tests, 0 failures** (was 163).
`lintDebug`: **0 errors**; the same 3 warnings as before (`GradleDependency` ×2, `SetTextI18n` ×1).
`BUILD SUCCESSFUL` from a `clean` run, `JAVA_HOME` forced to JDK 21.

After installing the fixed APK the app process survived launch with the crash buffer empty — but
the explicit swipe-refresh could not be re-tested, because the phone locked behind its PIN. That
last gesture is worth one manual confirmation.

### 9.4 Why `DialogRecreationTest` still cannot run — and it is not the USB toggles

The user enabled *USB debugging* and *USB debugging (security settings)*, which is what §8 named as
the blocker. That was **wrong**, and the log says so:

```
15:36:22.990 ActivityTaskManager: START u0 {… cmp=com.newsreader/.ui.ManageFeedsActivity} from uid 10838 … callingPackage com.newsreader
15:36:22.999 ActivityStarterImpl: MIUILOG- Permission Denied Activity : Intent {… cmp=com.newsreader/.ui.ManageFeedsActivity } pkg : com.newsreader uid : 10838 tuid : 10689
```

MIUI rejects the Activity start, so `ActivityScenario.launch` waits forever for a `RESUME` that
never arrives; `am instrument` prints the class name and then nothing at all. Ruled out by check:
screen was `mWakefulness=Awake` with `isKeyguardShowing=false`, and the foreground belonged to other
apps (`io.github.nanomuse.app`, then `com.twitter.android`) — the phone was in active use.

The missing grant is the per-app MIUI permission **Display pop-up windows while running in the
background** (Settings → Apps → Manage apps → News Reader → Other permissions). It is not reachable
over adb: `appops set com.newsreader SYSTEM_ALERT_WINDOW allow` is silently discarded and `appops get`
keeps reporting `default`. Trying to make the process visible first (`am start MainActivity`, then
`am instrument`) was inconclusive for the reason above.

### 9.5 `connectedDebugAndroidTest` cannot be the reporter on this device

The task now gets past installation — progress in itself — but dies inside AGP 8.1.4's runner:

```
Unknown platform error occurred when running the UTP test suite.
java.lang.NullPointerException
    at com.google.testing.platform.executor.SingleDeviceExecutor$execute$3.invoke(SingleDeviceExecutor.kt:101)
    at com.google.testing.platform.result.TestResultListenerManager.afterTestSuite(TestResultListenerManager.kt:139)
> Task :app:connectedDebugAndroidTest FAILED
```

The emitted XML is `tests="0" failures="0"`, i.e. no result at all rather than a failing one. This is
a harness defect, not product behaviour, so the honest reading is: the *suite* is green (§9.3) and the
*Gradle task* is unusable on this hardware. Stage 0's item stays unticked because it names that
task and its report as the deliverable.
