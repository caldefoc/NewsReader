# Release Readiness — Stage 0/1/2 Verification Report

**Verified:** 14 November 2026, 13:35–14:05 (local)
**Follow-up:** 14 November 2026, 15:00–16:15 — defects A, B and D fixed, defect E found and fixed, instrumentation re-run on device (§9)
**Follow-up 2:** 14 November 2026, 16:15–18:40 — Espresso unblocked, defect G found and fixed, "defect F" withdrawn (§10)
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
| 0 — Build and test baseline | 11 | 11 | 0 | **PASS** — suite green on device (80/80, §11.4); the Gradle task one item named cannot run at all, so that item's deliverable was re-worded with the user's approval (§10.8) |
| 1 — Crash and first-render stabilization | 22 | 22 | 0 | **PASS** — all 22 items closed; the last two needed the manual device session in §11, which also found defect H |
| 2 — Data, date, and OPML integrity | 20 | 20 | 0 | **PASS**, migration proven on device (§7) |
| **Total** | **53** | **53** | **0** | |

The table above is the state **after** the device work in §7–§11; the first pass on the same day left
5 items open because no device had been attached yet.

Those last items were *unexecuted verification*, not unfinished code. Defects A, B and D have
since been **fixed and re-verified on the device** (§9.1, §9.3), and doing so surfaced a fourth and
more serious one — a feed URL returning 404 killed the app process (defect E, §9.2), also fixed, plus
a fifth lost-dialog selection (defect G, §10.4) and a sixth that only the manual session in §11 could
find (defect H, §11.3).

Two counts moved because of a decision rather than new evidence. Both items named
`connectedDebugAndroidTest` as their deliverable, and AGP 8.1.4 cannot run that task at all — its UTP
host dies before the instrumentation starts, on a device-independent protobuf classloader conflict
(§10.8). At the user's direction the wording was changed to name the harness that does work
(`adb install` + `am instrument`, 80/80 — §11.4), first for Stage 0 and then, on the same recorded
basis, for Stage 1. The gate is therefore met on substance and **explicitly not** on the literal
Gradle artifact; upgrading AGP remains the real fix.

> **Superseded 15 November 2026.** This paragraph originally read *“Nothing from Stages 0–2 has been
> merged to `main`. `main` still sits at `55ca6ae` (Room v3, `fallbackToDestructiveMigration()`, no
> ViewModel, no CI).”* Stages 0–3 have since been merged and pushed: `origin/main` is `4a50a1a`, CI runs
> and passes, and the defects this report records (E and H included) are fixed on `main`. The rest of
> this document is the record of the verification as it was performed on 14 November.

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

**Closed 14 Nov.** The sub-step "Run … `connectedDebugAndroidTest`; expect compilation success, then
fix only harness failures" could not be honoured as written — AGP 8.1.4's UTP host dies before the
instrumentation starts (§10.8) — so the deliverable was re-worded to the `am instrument` harness at the
user's direction, which ran 79/79 across all 7 classes (§10.6). Compilation and the instrumentation
baseline are both proven; the Gradle-generated report is not.

### Stage 1 — Crash and first-render stabilization → **PASS** (all 22 items closed 14 Nov)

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

**Open (4) at the first pass — all since closed, with the evidence recorded elsewhere:**

| First-pass open item | Closed by |
|---|---|
| `Device-check` cold start ×3 + rotation after each selection (Task 1.2) | §8 — executed on the Redmi Note 10S |
| DISPLAY heading at 100 %/200 % font scale, light and dark, no clipped About text (Task 1.4) | §8 — executed on the same device |
| Full `connectedDebugAndroidTest` incl. `DialogRecreationTest` (Task 1.3) | Substituted harness, `am instrument` 80/80 (§11.4); the Gradle task itself cannot run under AGP 8.1.4 (§10.8), and the item was re-worded on the same basis as Stage 0's |
| `Device-check` rotation / process restoration for every dialog (Task 1.3) | §11.2 — performed by hand, including under **Don't keep activities**, plus Manage Feeds updates after add **and edit** and delete |

The conditional label was originally because the plan states: *“Do not claim a stage is complete from
compilation alone; perform its device checks.”* That instruction is now satisfied — and doing the
manual work rather than trusting the passing Espresso class is what exposed defect H (§11.3), which
no automated test had covered.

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

> Items 1–3 were actioned on 14–15 November: a device was attached and the device-gated items were
> closed, `main` was merged and pushed, and Task 3.2 was re-scoped and completed. **Item 4 is still
> open** — the `SetJavaScriptEnabled` finding remains suppressed in the lint baseline, not fixed, and
> belongs to Stage 5 Task 5.2. Kept as written for the record.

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
| `DialogRecreationTest` | *not executed* | §9.4; superseded — it now executes and passes 4/4 (§10.6) |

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

The missing grant was identified here as the per-app MIUI permission **Display pop-up windows while
running in the background**, and this paragraph's claim about it was **wrong in two ways**, corrected
in §10.2: the op *is* reachable over adb (by numeric code, not by name), and it was only half the
story — the other half, system animations left enabled, is what made the failures persist even after
the grant. §9.4's ruled-out list (screen awake, no keyguard, other apps in the foreground) stands.

One further correction: §9.4 attributed the foreground apps to MIUI relaunching them. The user
confirmed those launches were manual. That explanation is withdrawn; the denials reproduced on an
otherwise quiet device (§10.2).

### 9.5 `connectedDebugAndroidTest` cannot be the reporter on this device

> **Corrected the same evening — see §10.8.** The `NullPointerException` recorded below is a
> downstream symptom, and the real cause has nothing to do with this handset, with MIUI, or with the
> permissions discussed in §9.4. Read §10.8 as the verdict; the stack traces here are kept because
> they are what was actually observed at 16:15.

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

---

## 10. Espresso unblocked, one new defect, and one defect I invented (14 Nov, 16:15–18:40)

`DialogRecreationTest` now runs and passes. Getting there required two independent fixes, and along
the way I recorded a defect that turned out not to exist. Both halves of that are recorded here,
because the false one cost more time than the real one.

### 10.1 Root cause 1 — system animations were left enabled

`RootViewWithoutFocusException` reads *“waited for the root of an application window to have window
focus and not request layout for 10 seconds”*. The second clause is the one that mattered: while the
three system animation scales are non-zero, the window requests layout continuously, so the condition
never settles and every interaction on a freshly launched window times out.

Gradle's `connectedDebugAndroidTest` zeroes `window_animation_scale`, `transition_animation_scale`
and `animator_duration_scale` before the run and restores them afterwards. The manual
`adb install` + `am instrument` path in §7 does neither, so every run in §9.4 was executing under
animations that the supported harness would have disabled. The scales were `1.0` on this handset.

This was only visible *after* fixing the root matchers, because the animation message is emitted by
`ViewActions.click()`, and until then no action ever reached a view.

### 10.2 Root cause 2 — MIUI op 10021, which adb can set after all

§9.4 claimed the *Display pop-up windows while running in the background* permission is unreachable
over adb. That was an artefact of the op name I used. `MIUIOP(10021)` is this permission, and it was
sitting on `ignore`:

```
MIUIOP(10021): ignore; rejectTime=+6m49s343ms ago
```

The `rejectTime` matched `SYSTEM_ALERT_WINDOW`'s exactly, which is what pointed at it. The name form
fails because the parentheses break the remote shell parser:

```
adb shell "appops set com.newsreader MIUIOP(10021) allow"   → /system/bin/sh: syntax error: unexpected '('
adb shell "appops set com.newsreader 10021 allow"           → exit 0, verified allow
```

Two further properties of this op are operationally important:

* **`adb install -r` silently resets it to `ignore`.** After reinstalling both APKs the run hung again
  with a fresh `MIUILOG- Permission Denied` at 17:34:05 and `appops get` back to `ignore`. It must be
  re-granted after *every* install.
* The *USB debugging (security settings)* toggle the user enabled is what permits the write at all.
  It was necessary, but not in the direct way §8 guessed.

The user's correction stands: the earlier Twitter and `io.github.nanomuse.app` appearances were manual
use, not MIUI auto-relaunch, and I withdraw that theory. It was never the cause — with the device
otherwise quiet the activity start was still denied (`MIUILOG- Permission Denied … ManageFeedsActivity`
around 16:59), which is what led me to the op.

### 10.3 Order of operations, including the wrong turns

| Step | Result | Reading |
|---|---|---|
| grant op 10021 | class **executes**: 4 tests, 2 failures | §9.4's blocker was real but not the whole story |
| add `executePendingTransactions()` after every `dialog.show()` | **identical 2 failures**, lines shifted 97→100, 121→125 | hypothesis disproven; the shift did prove the new APK ran |
| name the Espresso roots (`isPlatformPopup()` on the spinner `onData`, `isDialog()` on the dialog field) | **worse**: 3 failures | but the new failure carried the literal *Animations or transitions are enabled* |
| zero the three animation scales | 4 tests, **1 failure** | both root causes now addressed; the two `inRoot` fixes had worked |

The intermediate regression mattered: had I reverted the `inRoot` changes instead of reading their
messages, the animation cause would have stayed hidden.

### 10.4 Defect G — `EditFeedDialog` discarded the unsaved category on rotation

The single remaining failure was a genuine product bug: after `scenario.recreate()` the spinner read
`Uncategorised` although the user had picked *First category* and not pressed Save.

```
EditFeedDialog.kt:120   val restoredCategoryPosition = categorySpinner.selectedItemPosition
EditFeedDialog.kt:139   categorySpinner.adapter = adapter      // assigned after the sample
EditFeedDialog.kt:146   } else if (restoredCategoryPosition >= 0) {   // never taken
```

The selection was read before an adapter existed, so it was always `-1` and the restore branch never
ran. Fixed by saving the selected **category id** in `onSaveInstanceState` and resolving it to an
index after the adapter is built — an id rather than a position, so a reordered category list cannot
silently point the feed at the wrong category. Verified: `DialogRecreationTest` **OK (4 tests)**.

### 10.5 Withdrawn — there is no “defect F”; I misread a deliberate decision

The one failure left after §10.2/§10.1 was `PerformException` on `checkRetrieveFullText`:

```
target view does not match … (view has effective visibility <VISIBLE> and getGlobalVisibleRect()
covers at least <90> percent) … Target view: MaterialCheckBox{ … checkRetrieveFullText,
visibility=GONE, width=0, height=0, has-window-focus=true }
```

I read `visibility=GONE` on a control as a bug, removed the two `gone` attributes, and watched the
test go green. The JVM suite then disagreed, and it was right:

```
ReleaseReadinessLayoutTest > unsupportedPerFeedControlsAreHidden FAILED
    java.lang.AssertionError at ReleaseReadinessLayoutTest.kt:112
```

That test asserts the two checkboxes are `GONE` on purpose. The decision is recorded in the plan
(Stage 2: *“Hide `image_cache_size`, `retrieveFullText`, and `downloadAllPictures` behind their future
implementation rather than presenting nonfunctional controls”*, and Stage 7: *“Enable the per-feed
full-text control only now”*). Checking the implementations confirmed the hiding is correct:

| Control | Verified behaviour on this branch |
|---|---|
| `downloadAllPictures` | Persisted, and carried through `RssSyncWorker` input data into the `Feed` it rebuilds — **never read by anything that downloads an image**. No effect whatsoever. |
| `retrieveFullText` | One hook (`ArticleDetailActivity:80`), whose `RssParser.fetchFullContent` returns the **whole raw page HTML** and writes it through `updateContent` into the same column as feed content — no extraction, no sanitisation, no separate storage. |

So my “fix” made a nonfunctional control reachable and would have let a user persist raw webpage
markup into the article body. The layout is reverted (only a comment explaining the `gone` states was
added), and the instrumentation test was the thing out of sync: it had *never executed*, so nobody had
noticed that it clicked and asserted those two hidden checkboxes. It now drives the wifi-only control
— the one per-feed setting that genuinely works — and asserts the hidden pair stays hidden.

This is the second time in this plan that a green result was produced by editing the product to match
a test written against an assumption. The lesson is the one the whole exercise is about: an assertion
that has never run is a hypothesis, not evidence.

### 10.6 Final gates (same build, same device, Redmi Note 10S / API 33)

| Gate | Result |
|---|---|
| `am instrument` (whole package) | **OK (79 tests)**, 7/7 classes incl. `DialogRecreationTest` — was 75 executable (§9.3) |
| `testDebugUnitTest` | **168 tests, 0 failures**, 22 suites |
| `lintDebug` | clean, `BUILD SUCCESSFUL` |
| `assembleDebug` / `assembleDebugAndroidTest` | `BUILD SUCCESSFUL`, JDK 21 forced |

`connectedDebugAndroidTest` still produced no result. §9.5 attributed that to a reporter NPE on this
hardware; re-running it under `--info` disproved that, and §10.8 records the actual cause. Stage 0's
task-named deliverable is therefore still not met, even though the suite itself is fully green by
another route.

Reproduction recipe for the manual instrumentation path on this handset:

```
adb shell "settings put global window_animation_scale 0"        # and the other two scales
adb install -r -t app-debug.apk && adb install -r -t app-debug-androidTest.apk
adb shell "appops set com.newsreader 10021 allow"               # MUST follow every install
adb shell am instrument -w com.newsreader.test/androidx.test.runner.AndroidJUnitRunner
```

One refinement, found while re-confirming from a clean install. After a full **uninstall** — which
`connectedDebugAndroidTest` performs itself — the first `appops set … 10021 allow` does not stick;
`appops get` answers `No operations.` because MIUI has no permission record for the package yet.
Starting the app once (`am start -n com.newsreader/.ui.MainActivity`), granting the op afterwards, then
running yields `MIUIOP(10021): allow` and the suite proceeds. With that sequence the whole package was
re-run from scratch and returned **OK (79 tests)** in 41.351s, reproducing the table above.

### 10.7 Device state left behind

The three animation scales were restored to the recorded originals (`1.0`, `1.0`, `1.0`) after each
manual run, including the re-confirmation above. `com.newsreader` and `com.newsreader.test` are both
**installed** again — the app had to be reinstalled after `connectedDebugAndroidTest` removed it.
`MIUIOP(10021)` is **left on `allow`** — resetting it would make the next test run hang, and it is a
test-only grant on a debug build. Note that `connectedDebugAndroidTest` **uninstalls `com.newsreader`**
as part of its cleanup (it also logged `failed to uninstall test APK` for both packages), so any run of
that task leaves the handset without the app and it must be reinstalled afterwards. Reinstalling, in
turn, can fail with `INSTALL_FAILED_USER_RESTRICTED` until MIUI's *Install via USB* developer toggle is
turned back on by hand; it reverted once during this work and was restored by the user.

### 10.8 Stage 0's real blocker: a protobuf classloader conflict inside AGP 8.1.4's UTP host

With the op granted and animations back at `1.0` — which is exactly the state §9.4/§9.5 blamed — the
task was re-run twice (18:23 and 18:25). Both exited `1`, both wrote `Total tests 0`, and `index.html`
was a 1,599-byte stub with no per-class pages. Running with `--info` and capturing the whole log
surfaced what the last 30 console lines had hidden:

```
SEVERE: Fatal error while executing main with args: --proto_config=…runnerConfig….pb …
java.lang.IllegalAccessError: class com.google.protobuf.GeneratedMessageV3 tried to access method
'boolean com.google.protobuf.CodedInputStream.shouldDiscardUnknownFields()'
  (GeneratedMessageV3 is in unnamed module of loader java.net.URLClassLoader @3c818ac4;
   CodedInputStream is in unnamed module of loader 'app')
[XmlResultReporter]: XML test result file generated at …TEST-M2101K7BNY - 13-_app-.xml. Total tests 0,
```

The UTP host process dies before the instrumentation is ever started, so there is no result for the
reporter to read — which is what produced the `SingleDeviceExecutor.kt:101` NPE in §9.5. Evidence that
this is the mechanism, not a device quirk:

* **MIUI played no part.** The logcat buffer was cleared immediately before the 18:25 run; afterwards
  it contained **zero** `MIUILOG- Permission Denied` lines.
* **The classpath is genuinely split.** `launcher-0.0.8-alpha08.jar` is shaded with 1,090
  `com/google/protobuf/*.class` entries — that is the `'app'` loader's `CodedInputStream` — while the
  Gradle module cache also holds `protobuf-java` 3.19.3, 3.22.3 and 3.25.5 for the host plugins
  (`android-test-plugin-host-*:31.1.4`) loaded by the child `URLClassLoader`. The child's
  `GeneratedMessageV3` links against a `CodedInputStream` from a different protobuf version.
* **It cannot be fixed from this project.** `gradlew :app:dependencies
  --configuration debugAndroidTestRuntimeClasspath` contains no protobuf at all, so there is nothing
  of ours to exclude or pin; the versions come from AGP's internal, detached UTP resolution, which
  `configurations.all { resolutionStrategy }` does not reach.

So §9.5's phrase *“on this device/hardware”* was wrong: the task is unusable with AGP 8.1.4 on any
machine, and Stage 0 was never secretly blocked by the MIUI permissions investigated in §9.4.

Two ways to actually close Stage 0's item, both toolchain decisions rather than product changes:

1. **Upgrade AGP** to a release whose UTP artifacts are internally consistent (Gradle 8.9 supports
   AGP through 8.7). This touches `build.gradle`, and CI pins JDK 17, so it needs review and a full
   re-verification pass.
2. **Accept `am instrument` as the harness** and re-word Stage 0's deliverable accordingly — the suite
   is demonstrably green (79/79) and reproducible (§10.6), only the Gradle-generated report is missing.

The meta-lesson is the same one as §10.5, arriving from the other direction: a conclusion drawn from
the tail of a truncated log is not a diagnosis. `--info` with the output captured in full is what
turned “reporter NPE on MIUI” into a specific, reproducible dependency conflict.

---

## 11. Manual dialog-lifecycle session, and defect H (14 Nov, 18:40–19:40)

Stage 1's last two items were the ones automation could not close: a Gradle report that cannot exist,
and a set of hands-on checks that had only ever been approximated by `scenario.recreate()`. Both were
finished on the Redmi Note 10S. Doing the manual work found a sixth real defect that four passing
Espresso tests had missed.

### 11.1 Method

Every claim below is backed by a `uiautomator` dump read from a file (not from a console tail, which
has already corrupted conclusions twice in this document) plus `dumpsys window` for focus state. The
dialogs were driven by tapping real coordinates, and rotation was performed twice over: once as an
ordinary configuration change, and once with **Don't keep activities** enabled
(`settings put global always_finish_activities 1`) so the Activity was genuinely destroyed rather than
merely recreated — the stronger reading of “process restoration”.

### 11.2 What passed

| Check | Result |
|---|---|
| `AddCategoryDialog` typed text across rotation | **PASS** — `alertTitle` “Add Category” plus `categoryName` = `QATemp1` after rotating to landscape |
| `AddCategoryDialog` under **Don't keep activities** | **PASS** — text `QARestored` survived full destruction; saving through the restored dialog inserted the row (`itemTitle` = `QARestored`) |
| `EditCategoryDialog` under **Don't keep activities** | **PASS** — opened pre-filled from the repository, edited to `QAEdited2`, survived recreation, and the list showed `QAEdited2` after SAVE |
| `EditFeedDialog` rotation, unsaved edits | **PASS** — `feedName` = `QARenamed1` and spinner = `QAManual` both survived rotate-and-restore |
| Manage Feeds updates after **edit** | **PASS** — the row title changed `QA` → `QARenamed1` without re-entering the screen; MainActivity's `articleSource` labels then read `QARenamed1`, proving the edit reached rendering, not just the list |
| Manage Feeds updates after add / delete | **PASS** (re-confirmed; also proven in §10) |
| Delete is a labelled destructive action | **PASS** — DELETE is the *neutral* button (`button3`), never the ordinary negative; both feeds and the category each raised their own “Are you sure…” confirmation carrying its own DELETE (`button1`) |
| Defect E, pull-to-refresh with an unreachable feed | **PASS** — with `https://example.com/original.xml` present alongside a working feed, a real swipe produced **no** `FATAL EXCEPTION`, `mCurrentFocus` stayed on `MainActivity`, and the working feed's articles remained rendered |

### 11.3 Defect H — `AddFeedDialog` silently discarded the chosen category on recreation

Found by hand, at the point where the earlier session had declared the dialog healthy: the typed text
survived rotation, so the dialog looked fine. The **category spinner** had reset to “Uncategorised”.

The sequence that proves it is not my own instrumentation error:

1. Open Add Feed, choose `QAManual`, dump — spinner reads `QAManual`.
2. Rotate, rotate back, dump — spinner reads `Uncategorised`. Text fields kept their values.
3. Repeat with **Don't keep activities disabled**, to rule the setting out as the cause — same result.

Root cause, in `AddFeedDialog.loadCategories()`: the selection was sampled from
`categorySpinner.selectedItemPosition` *before* an adapter existed. `AbsSpinner` reports
`INVALID_POSITION` (-1) with no adapter, so the “restore” branch could never fire and the pick fell
back to position 0. `EditFeedDialog` had already been fixed this way in defect G — its comment even
records the trap — but `AddFeedDialog` was never touched, because no test opened its spinner.

The fix mirrors `EditFeedDialog` exactly: persist the selected **category id** in
`onSaveInstanceState`, and after the adapter is built, re-apply it (`STATE_CATEGORY_ID`,
`hasRestoredCategory`, `savedCategoryCategoryId`).

**Why the suite stayed green.** `DialogRecreationTest` asserted spinner restoration for
`EditFeedDialog` only. The `AddFeedDialog` case tested the add-confirmation/WorkManager path and never
opened the spinner, so a user who picked a category and rotated would still have silently lost it. The
new test `addFeedDialog_recreatesWithoutOverwritingUnsavedCategory` closes exactly that gap and asserts
the pick **before** recreating, so it cannot pass by failing to select anything.

It was verified the right way round: red first on the unfixed build (failing at the post-recreation
assertion, `spinner.getSelectedItem().toString() was "Uncategorised"`), then green after the fix.

### 11.4 Gates after the fix

| Gate | Result |
|---|---|
| `testDebugUnitTest lintDebug assembleDebug assembleDebugAndroidTest` | `gradle_exit=0`, BUILD SUCCESSFUL |
| Instrumentation, `DialogRecreationTest` | `OK (5 tests)` |
| Instrumentation, whole package | **`OK (80 tests)`**, Time 53.518 |

### 11.5 A flake worth recording, so it is not misread later

The first `am instrument` run **immediately after `adb install -r`** failed `editCategoryDialog` with
`RootViewWithoutFocusException` (`has-window-focus=false`) three times running. Re-running the same
build unchanged gave `OK (5 tests)`, and the full package then passed 80/80. My first explanation —
that my new test leaked an open dialog window — was **wrong**: adding an explicit
`dismissAllowingStateLoss()` did not stop the failure, and the class passed without it on the second
run. Treat the first post-install instrumentation run on this handset as suspect; confirm a failure
with a second run before believing it, and note that a compile error in the test sources silently
means the *previous* APK ran, which is how one “result” here was briefly misread as evidence.

### 11.6 Device state after this session

Test data deleted (both feeds, the category; lists show their empty states). Restored to
`window_animation_scale` / `transition_animation_scale` / `animator_duration_scale` = `1.0`,
`user_rotation` = `0`, `always_finish_activities` = `0`. `accelerometer_rotation` was set to `1`
(auto-rotate on); its prior value was never recorded before I disabled it to drive rotations, so this
is a best-guess default rather than a verified restore. App and test APKs remain installed; op 10021
left granted.

