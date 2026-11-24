# NewsReader Release Readiness — Stages 6-9 (Cloud Coding Plan)

**Goal:** Take NewsReader from a stable API 34 build to a release-ready app: Android 16 target, modern feed parsing, bounded offline content, and feature parity.
**Architecture:** Kotlin, Android Views (XML), Room, coroutines/Flow, WorkManager, OkHttp, Jsoup. Package root `com.newsreader`. Min SDK 21, Java 17.
**Verification stack (owner's machine only):** local Gradle, `adb install -r -t` + `am instrument -w -e class ...` (AGP 8.1.4 cannot run `connectedDebugAndroidTest`), MIUI test device.

> **For cloud agentic workers:** Execute one stage at a time, in this loop:
> 1. Code the stage's tasks — edits only. Do **not** run Gradle, tests, emulators, or `adb`; the cloud environment cannot build or test this app.
> 2. Commit at each checkpoint with the message given, and push the branch before ending the turn. The workspace must be committed and pushed on every turn.
> 3. The owner pulls the branch, builds, tests, and verifies on device **locally**, then reports pass or the failing output.
> 4. Only after the owner's pass does the next stage begin. Failures return to the same branch for fixes.
>
> Branch per stage: `cloud/stage6` … `cloud/stage9`. Do not merge to `main` yourself.

## Completed work (Stages 0-5)

Stages 0-5 (CI baseline, crash stabilization, data/date/OPML integrity, preferences & background work, notifications, security & storage) are complete and merged to `main`. Evidence: [Stage 3 status](./2026-11-13-release-readiness-stage3-status.md), [Stage 5 status](./2026-11-13-release-readiness-stage5-status.md), [full verification record](./2026-11-13-release-readiness-verification.md), and this file's git history for the original Stage 0-5 task detail.

## Carried-forward constraints

- `connectedDebugAndroidTest` is broken by an AGP 8.1.4 / UTP protobuf conflict — never add it to CI; the local harness is manual `adb install` + `am instrument`. (Stage 6's AGP upgrade is the real fix; update the harness docs once it works.)
- The test device is MIUI: after each install, `appops set com.newsreader.android 10021 allow` must be re-granted before UI instrumentation. Emulators are banned on the owner's machine.
- OS-level `BOOT_COMPLETED` delivery was never device-verified — it is an explicit Stage 6 local-gate item.
- Secrets (signing keys, GitHub PATs, store credentials) never enter source control, the repo, or this plan.
- The cloud worker never marks a task complete with a build-or-test claim; verification claims come only from owner-reported results.

## Locked implementation decisions

- No `FeedItem.imageUrl` migration; Stage 8 adds a separate `DownloadStore`.
- Preserve `RssParser`'s existing Atom/dublin-core/enclosure behavior; do not rewrite the SAX state machine wholesale.
- Room schema export stays disabled; the database is versioned with explicit hand-written migrations only — no destructive fallback.
- No `BOOT_COMPLETED` receiver promotion until implemented and device-tested (Stage 6 device matrix).
- Stage 7 passes before reader-mode claims are enabled; Stage 8 passes before restore/download claims appear.
- Preserve minSdk 21 with core library desugaring; no API requiring `desugar_jdk_libs` 2.0.4+ without toolchain verification.
- Missing dates use the no-`Z` sentinel `9999-12-31T23:59:59.999` for sort/firstSeen ordering and UI suppression only — never shown to the user.
- Stage 6 keeps `versionName` 1.0; version bump and signing store are owner actions at publish time.
- Edge-to-edge is the target state for every screen; no `windowOptOutEdgeToEdgeEnforcement` long-term.
- `MockWebServer` and `androidx.arch.core:core-testing` are added with Stage 7 if not already present.

## File map (current, stages 0-5 applied)

```
app/build.gradle                          app/src/main/AndroidManifest.xml
app/src/main/java/com/newsreader/
├── NewsReaderApp.java                    ├── model/{Article, Feed, FeedItem, ChannelInfo}.java
├── data/{FeedDao, ArticleDao, AppDatabase, Converters}.java
├── network/{FeedFetcher, RssParser}.java
├── notification/{UpdateService, BootReceiver, NotificationHelper}.java
├── ui/{MainActivity, ArticleDetailActivity, SettingsActivity, AboutActivity}.java
└── util/{DateUtils, NetworkUtils}.java
app/src/main/res/{layout, values, ...}    app/src/test/...   app/src/androidTest/...
```
Some classes were renamed during Stages 0-5 — verify paths with `git ls-files app/src` before editing.

---

# Stage 6 — Target SDK & internal release

**Objective:** Compile and target API 36 without behavioral regressions, produce a lint-gated release bundle, align release materials.

### Cloud coding tasks

**Task 6.1 — API 36 toolchain & system windows**
- [ ] Upgrade matrix in `build.gradle` files: `compileSdk = 36`, `targetSdk = 36`, AGP 8.13.x, Gradle wrapper 8.13.x, Kotlin plugin compatible with that AGP (keep `kotlin-kapt`).
- [ ] Manifest: add `android:enableOnBackInvokedCallback="true"`; audit permissions; register `RECEIVE_BOOT_COMPLETED` + `BootReceiver` only if still unregistered (receiver code exists; manifest entry was deferred).
- [ ] Edge-to-edge: every activity consumes system-bar and IME insets via `WindowInsetsCompat`; remove hardcoded status-bar offsets (e.g. About's 44dp header); check dialogs and `ArticleDetailActivity` bottom controls by inspection.
- Commit: `build: target Android 16 and handle system window behavior`

**Task 6.2 — Release build configuration**
- [ ] `lintOptions { abortOnError = true; checkReleaseBuilds = true }`.
- [ ] Release `buildType`: `minifyEnabled true`, `shrinkResources true`; signing config reads a local keystore path/password from environment/local properties — never committed.
- [ ] `proguard-rules.pro`: keep rules for Gson reflectively-populated models and OkHttp; no broad wildcard keeps.
- [ ] `.github/workflows/ci.yml`: keep unit test/lint/assemble steps; remove any `connectedDebugAndroidTest` step; add a `release-build` job running `bundleRelease` without publishing.
- Commit: `build: produce a lint-gated optimized release bundle`

**Task 6.3 — Release materials** (text/docs only; store uploads are owner actions)
- [ ] Finalize privacy-policy content reachable from About; confirm no analytics/collectors exist in code.
- [ ] Draft Play metadata (title, short/full descriptions, category, content-rating and data-safety answers) as a docs file; update README, in-app version notes, and `CHANGELOG.md` for 1.0; update RepoWiki content if present.
- Commit: `docs: align release materials with implemented behavior`

### Local gate (owner)

1. `./gradlew testDebugUnitTest lintDebug assembleDebug` — full JVM suite green, lint 0 errors.
2. Install on the MIUI device (re-grant op `10021`): status-bar spacing on all four screens, gesture back from detail/settings/about, search keyboard does not cover the input, notifications post correctly.
3. `./gradlew lintRelease bundleRelease`; install the AAB via the internal-testing track.
4. `BOOT_COMPLETED` device matrix (incl. one non-MIUI device) — close the Stage 3 gap.
5. Pass → owner merges `cloud/stage6`. Fail → failing output returns to the same branch.

---

# Stage 7 — Parser & full-text depth

**Objective:** JSON Feed 1.1, conditional requests with bounded retry, sanitized reader extraction.

### Cloud coding tasks

**Task 7.1 — JSON Feed & parser normalization**
- [ ] Add the `kotlinx-serialization` plugin and `kotlinx-serialization-json:1.6.3`.
- [ ] `JsonFeedParser.kt`: typed DTOs (`items`, `attachments`, `authors`); honor `expired`, top-level and item `attachments` (incl. YouTube), `external_url` with a clearly non-original destination; malformed item ⇒ skip item; malformed document ⇒ null ⇒ `ParseResult(success=false)`.
- [ ] Refactor `RssParser` transport-independent: `parseRss(byte[], String charset, long nowMillis)` + UTF-8 wrapper, behavior unchanged (absolute URL, sanitized title/author, `nowMillis` fallback, no-`Z` sentinel).
- [ ] Shared model additions for enclosure/attachment URL + duration; JSON Feed `feedUrl` resolves duplicate feeds; entry cap enforced on ingest.
- [ ] `FeedManager`/repository detects JSON by `application/json` or `{` probe before RSS parse; no double-parse.
- [ ] Fixtures under `app/src/test/resources/feeds/` (valid, expired, attachments, external URL, malformed item/document) + `JsonFeedParserTest.kt` asserting the table above. Write the tests; do not run them.
- Commit: `feat: support modern RSS and Atom content fixtures`

**Task 7.2 — Conditional requests & backoff**
- [ ] Room columns `etag`, `lastModified` on `feeds` + hand-written `@Migration`; values preserved across user edits.
- [ ] `FeedFetcher` stores validators on 200, sends `If-None-Match`/`If-Modified-Since`, maps 304 to a no-op success, updates only validator fields on 304.
- [ ] Bounded retry honoring `Retry-After` (delta-seconds and HTTP-date); one automatic retry on 429/503; persistent failure keeps the last good state.
- [ ] `MockWebServer` test for the 200/304/429/503 matrix (written, not run).
- Commit: `feat: avoid unchanged feed downloads and honor server backoff`

**Task 7.3 — Sanitized reader extraction**
- [ ] `ReadabilityExtractor.kt` (Jsoup): title/byline/content-root selection, script/style/iframe removal, attribute allowlist; sanitized HTML only — original HTML is never rendered.
- [ ] Reader content is used only when the feed enables full-text fetching; otherwise the existing summary shows.
- [ ] Fallback chain: no article HTML ⇒ summary; no summary ⇒ description; none ⇒ explicit "no article text available" + persistent "Open original page".
- [ ] Reader-only metadata in separate storage (own table/column — not the generic body field).
- Commit: `feat: retrieve sanitized full article text`

### Local gate (owner)

1. `./gradlew testDebugUnitTest` — JsonFeedParser, RssParser, conditional-request suites green.
2. Device: add a JSON Feed source; unchanged feed yields 304 no-op on next sync; forced 429/503 retries once with backoff; enabled full-text article renders sanitized HTML; fallback path shows the explicit message.
3. Pass → merge; reader-mode UI claims go live only now.

---

# Stage 8 — Offline & bounded content

**Objective:** Bounded, observable, privacy-respecting downloads for articles and images.

### Cloud coding tasks

**Task 8.1 — Explicit article/media downloads**
- [ ] `DownloadStore` (Room) + `DownloadWorker`: per-article fetch of linked images/media on an explicit user action; background sync continues to never download body media.
- [ ] Status/path/error fields + migration; bounded size per file and in total; byte accounting and current-usage statistics.
- [ ] Respects the user's network-type policy; honors an existing metered-network setting (no silent upgrade to paid networks); no auto-roaming.
- [ ] `DownloadStoreTest` for state transitions and quota enforcement (written, not run).
- Commit: `feat: store user-requested offline content within bounded quotas`

**Task 8.2 — Offline usability & removal**
- [ ] Image loader writes to a bounded app-owned disk cache (size-capped, LRU); images never hit the network when offline.
- [ ] Offline label; locally stored media plays from the download store.
- [ ] "Remove downloads" clears media, cache, and store rows without touching unread/read state.
- [ ] Re-enable Settings/download claims that were disabled pending this stage, only where behavior now matches.
- Commit: `feat: respect offline playback and storage preferences`

### Local gate (owner)

1. `./gradlew testDebugUnitTest` green.
2. Device: download one article with images → airplane mode → images render from cache with the offline label; exceed the quota → bounded behavior; "Remove downloads" frees storage and leaves read state intact.
3. Pass → merge; restore claims go live only now.

---

# Stage 9 — Feature parity & polish

**Objective:** Organize, search, accessibility, i18n/RTL, and release hardening.

### Cloud coding tasks

**Task 9.1 — Navigation, search & bulk actions**
- [ ] Drawer/bottom navigation across all-up feeds and favorites; unread counts per feed.
- [ ] Combined query model: feed ∪ tags ∪ search over title+body composed entirely in Room; list + detail share one state source; no in-memory filtering of a loaded page.
- [ ] Per-feed and global "mark all read" (existing global behavior preserved); favorites filter for feeds.
- [ ] DAO/query tests for combined ordering and counts (written, not run).
- Commit: `feat: organize, search, and act over the entire reading surface`

**Task 9.2 — Accessibility, internationalization & visual polish**
- [ ] All UI text in `strings.xml` with plurals; RTL pass (margins → start/end, icon mirroring); no hardcoded layout dimensions or colors.
- [ ] Every interactive control labeled/`contentDescription`; article metadata and full-text headings exposed to TalkBack; touch targets ≥ 48dp; no `tools:*` text.
- [ ] Adaptive icon with foreground/background layers; unify Material 3 theme and dark resources.
- Commit: `feat: ship accessible localized content with a polished adaptive icon`

**Task 9.3 — Release hardening** *(owner-led)*
- [ ] Cloud: extend CI with the Stage 8/9 suites (the `release-build` job already exists from Stage 6).
- [ ] Owner: device matrix (phone, tablet/foldable, API 21-24 minSdk, API 36 target, non-MIUI device), 14-day closed-test crash/ANR monitoring, and the go/no-go below.

```
Go/no-go (owner signs each):
- All unit + instrumentation suites green (local, post-merge)
- Clean lint + reproducible release build; signing store retained by owner
- No unresolved P0/P1 defects
- Crash-free-user rate within 2 pp of baseline
- Privacy policy + data-safety answers verified against actual code
- Store metadata, screenshots and changelog complete
- WorkManager, notifications and boot-receiver device matrix complete
- Accessibility audit (TalkBack + 200% font scale) signed off
- 14-day closed-test crash/ANR monitoring signed off
```

---

*Execution order is strictly Stage 6 → 7 → 8 → 9, one branch each: cloud codes → commits/pushes → owner builds/tests/verifies on device → merge or return for fixes. Amended 2026-11-22 for cloud-executed Stages 6-9; Stage 0-5 detail is preserved in the sibling status docs and this file's git history.*
