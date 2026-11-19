# Release Readiness — Stage 5 Status

**Updated:** 19 November 2026 (local)
**Branch:** `release-readiness` (worktree `.worktrees/release-readiness`); Stage 5 committed as
`d0af606` and pushed to `origin/release-readiness`. Stage 6 not started (not authorized).
**Plan:** [`2026-11-13-release-readiness.md`](./2026-11-13-release-readiness.md), Stage 5 (lines 419–452).

## 1. Implementation state: complete

All Stage 5 code is written. No production or test code remains to be implemented.

### Task 5.1 — Bound and validate feed fetching
- `data/remote/FeedFetcher.kt`, `FeedResponse.kt`, `FeedUrlPolicy.kt` (new): injectable OkHttp
  fetcher, explicit timeouts, redirect limit, streaming byte caps (2 MB feed / 5 MB article page),
  content-type checks, typed errors with user-facing messages, host-only logging.
- `RssParser.kt` / `RssSyncService.kt` refactored onto the fetcher; Add Feed, Edit Feed, and OPML
  import all validate through `FeedUrlPolicy.normalize` with inline errors and pre-insert dedupe.
- `FeedFetcherTest.kt` (MockWebServer): scheme rejection, HTTPS/HTTP policy, redirects, timeouts,
  content types, size caps, gzip, truncated streams. No real network.

### Task 5.2 — Harden article rendering
- `service/reader/HtmlSanitizer.kt` (new) + `HtmlSanitizerTest.kt`, `ArticleDetailSecurityTest.kt`:
  scripts, event handlers, `javascript:`/local/content/data links, iframes, forms, injected bases
  removed; safe HTTP(S) links and relative images preserved.
- `ArticleDetailActivity.kt`: JS/file/content access off, Safe Browsing on where supported,
  `loadDataWithBaseURL(validatedArticleUrl(link), …)`, all navigation externalized through
  `openInBrowser` with scheme validation, WebView destroyed in `onDestroy`, Back via
  `onBackPressedDispatcher`. Layout: no NestedScrollView around the WebView, no duplicated title,
  no FAB.
- `ArticleReaderSecurityDeviceTest.kt` (androidTest): real-WebView MHTML assertions, installed
  production client denial checks, rendered-link touch activation, rotation/unread/Back.

### Task 5.3 — SAF and data-exit policy
- `SettingsFragment.kt`: `ActivityResultContracts.CreateDocument("application/xml")` with
  timestamped `.opml` name; `OpenDocument` with `*/*`; unconditional launcher registration after
  the notification-permission launcher (recreation-stable request codes); old `onActivityResult`
  path removed. `OpmlManager.exportOpml(context, uri, …)` writes via
  `contentResolver.openOutputStream(uri, "wt")`; no path choice, no deletion.
- Manifest: storage permissions and explicit `WAKE_LOCK` removed (WorkManager's merged WAKE_LOCK
  kept), `BootReceiver exported=false`, cleartext off, `network_security_config.xml`
  (system-trust-only), `backup_rules.xml` + `data_extraction_rules.xml` (database incl. WAL/journal
  + the three preference files), stray `tools:targetApi` removed.
- README privacy notes: OPML carries subscriptions (credential-bearing URLs verbatim); backup
  carries article history and preferences; no app-added encryption.
- Tests: `SettingsOpmlSafTest` (16, SDK 29/34), `OpmlManagerExportTest`, `ReleaseManifestPolicyTest`,
  `FileDocumentsProvider` (JVM), `SafDeviceTestProvider` + `OpmlSafDeviceTest` (device).

### Harness cleanup (this session)
- Removed all temporary diagnostic logging/dumps and the `com.newsreader.phase5test` package guards
  from `ArticleReaderSecurityDeviceTest` and `DialogRecreationTest`; no fixture-specific reference
  remains anywhere in `app/src`.
- `DialogRecreationTest` now swaps in an in-memory repository (restored in teardown) instead of
  clearing the real database — safe under any applicationId.
- `OpmlSafDeviceTest`: Back is injected only after the picker holds input focus
  (`rootInActiveWindow`), injection results asserted, intent-capture deadline raised to 20 s.

### Verification-driven harness fixes (19 Nov, phone-first runs)
- `OpmlSafDeviceTest`: the two-arg `KeyEvent` leaves `downTime/eventTime` at 0, which the MIUI
  input pipeline rejects (`injectInputEvent` returns false). Back events now carry real
  `SystemClock.uptimeMillis()` timestamps. 3/3 on phone and API 29 afterwards.
- `DialogRecreationTest`: the add-category test uses `replaceText` (the phone IME dropped the
  leading space of a typed " after", saving "Before recreationafter"); the edit-category
  post-recreate check names the dialog root (`inRoot(isDialog())`) to avoid the unfocused-root
  timeout. 5/5 on phone afterwards.

## 2. Verified evidence (fresh runs)

| Check | Result | Evidence (ignored `app/build/phase5-device-fixture/`) |
|---|---|---|
| Full JVM suite | 421 tests, 0 failures/errors/skips (18 Nov 23:38–23:42; re-aggregated 19 Nov) | `task53-jvm-rerun2.log`, `test-results/testDebugUnitTest/*.xml` |
| SAF-focused JVM (SDK 29/34) | 16/16 | `task53-saf-focused.log` |
| `assembleDebugAndroidTest` + `lintDebug` | BUILD SUCCESSFUL; lint 0 Error / 0 Fatal | `task53-compile-lint.log` |
| androidTest compile after harness cleanup + fixes | BUILD SUCCESSFUL (19 Nov) | `phase5-cleanup-verify.log`, `dialog-root-fix-build.log` |
| Phone (API 33, WebView 157) reader suite | OK (4 tests), real-WebView HTTPS image via fixture, rendered link opened by real touch | `phone-reader-touch.txt`, `phone-reader-2.txt`, `phone-reader-touch-*.png` |
| Phone dialog recreation suite (in-memory-swap harness) | 5/5 | `phone-dialogs-3.txt` |
| Phone SAF suite (timestamped Back fix) | 3/3 incl. resolver round trip + both picker cancel paths | `phone-saf-2.txt` |
| DocumentsUI golden path on phone (real export + import choices) | PASS — saved `.opml` verified, fixture imported, re-export contains both feeds + category | `golden-path-export.txt`, `golden-path-import.txt`, `golden-export*.opml` |
| API 29 SAF suite (focus-wait + timestamped Back) | 3/3 (34.1 s) | `api29-saf-final.txt` |
| API 29 boot delivery to `exported=false` BootReceiver | PASS — prefs set while stopped, reboot, exactly one ENQUEUED `feed-sync-scheduled-1795059000000` WorkSpec at the pref instant (03:30), absent pre-reboot, zero UI involvement | `boot-check-result.txt` (WorkManager DB forensics; jobscheduler grep unusable on API 29 — tags are binary extras) |

## 3. Known limitations (recorded, not hidden)

- **API 29 bundled WebView 74 Safe Browsing**: the compat getter reports false even after the
  setter (runtime consent gate in Chromium 74). The assertion is kept as a real failure on that
  environment; modern WebView (phone, 157) passes. Sources examined:
  `chromium74-AwSafeBrowsingConfigHelper.java` etc. in the fixture dir.
- **MIUI handset boot delivery**: shell cannot send the protected `BOOT_COMPLETED` broadcast and
  reboot wipes app data there, so real boot delivery is verified on emulator instead (script below).
- **API 29 emulator stability**: one `system_server` watchdog crash under post-boot GMS load
  (19 Nov ~00:05); environmental, not app code. Runs need a settle window after boot.
- **Emulators banned (19 Nov, user directive)**: the API 36 emulator caused a complete host
  lockup forcing a hard reboot; both AVDs were deleted and emulators must not be used again on
  this machine. Consequence: the plan's API 36 device runs (SAF + reader) cannot be performed.
  SAF is covered on API 29 (3/3) and the API 33 phone (3/3 + DocumentsUI golden path); the
  reader suite is covered on the phone's WebView 157. API 36 remains unverified on device;
  the owner will carry out API 36 testing separately at a later time.

## 4. Remaining verification (no coding left)

Done: phone SAF 3/3, phone dialogs 5/5, phone reader 4/4, DocumentsUI golden path PASS,
API 29 SAF 3/3, API 29 boot delivery PASS (all evidence in section 2).

Blocked (recorded, not hidden): API 36 SAF and reader runs — emulators banned after the
19 Nov host lockup; no other API 36 device is available. See section 3.

1. ~~Final review, exact staging, one Stage 5 commit, ordinary push of `release-readiness`.~~
   Done 19 Nov: review READY TO COMMIT; 43 files staged exactly (no `build/`,
   `local.properties`, `.idea`, keystores); commit `d0af606` pushed. Stopped before Stage 6.

## 5. Final review outcome (19 Nov)

Independent spec-compliance + code-quality review of the full working-tree diff: **READY TO
COMMIT**. All Stage 5 requirements verified with citations; no gaps, no scope creep, no Room
schema change; no Critical/High/Medium findings. Two Low notes carried as follow-ups (not
blockers, no code changed at commit time):

- `SafDeviceTestProvider` (androidTest-only, never ships): decoded `lastPathSegment` could
  theoretically escape the test-docs root via an encoded `..%2F`; confined to the test app's
  own sandbox. Harden if the provider is ever reused.
- `SettingsFragment` export/import run in fragment `lifecycleScope`: leaving Settings
  mid-write cancels the write and `"wt"` truncation could leave a partial document at the
  picked URI. Rare (fast writes); consider non-cancellable IO post-release.