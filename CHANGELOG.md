# Changelog

All notable changes to NewsReader are recorded here. Versions follow the `versionName` in
`app/build.gradle`.

## 1.0 — 2026-11-22

First internal-release candidate: Android 16 target, lint-gated optimized bundle, and release
documentation aligned with the shipped behavior.

### Reading and subscriptions

- RSS 2.0, Atom, RDF, and JSON Feed 1.1 documents are parsed locally; article HTML is sanitized before
  it is shown, scripts and embedded frames are removed, and links open in the device browser. A JSON
  Feed item that points at someone else's page is labelled as an external destination instead of
  being presented as the article.
- When "Retrieve full article text" is on for a feed, the article page is fetched and the main text is
  extracted on the device, sanitized like feed HTML, and stored apart from the feed's own summary so
  the summary survives a later extraction failure.
- Feeds can be grouped into categories, filtered by all/unread/favorites and sorted newest or oldest.
- Articles can be marked read or unread, favorited, shared, and opened in the browser.
- OPML import and export go through Android's Storage Access Framework; no storage permission is
  required.

### Background work and notifications

- Feed refresh is scheduled with WorkManager, follows the chosen interval and Wi-Fi-only preference,
  and is reconciled on app start and after a reboot.
- Notifications are generated locally, ask for the Android 13+ notification permission, and deep-link
  to the feeds that produced them.
- Cleanup of old read articles runs on a daily worker and can also be triggered manually; favorites
  can be kept.

### Privacy and security

- HTTPS-only feed transport with redirect limits, response-size caps, and cleartext blocking. Feed
  refreshes revalidate with the stored `ETag`/`Last-Modified` validators, treat `304` as a successful
  no-change, and give `429`/`503` exactly one bounded retry that honours `Retry-After`.
- No analytics, advertising, crash-reporting, or attribution SDKs.
- Android Auto Backup and device transfer are documented; exported OPML contains feed URLs and can
  therefore contain credentials the user embedded in them.

### Platform and release

- compileSdk/targetSdk 36 with JDK 21, AGP 8.13.x, Gradle 8.13, and Kotlin 2.0.21. JDK 21 is required
  for the unit tests: Robolectric only runs the API 36 `android-all` image on a Java 21 test JVM.
- Edge-to-edge layout on every activity: system-bar, display-cutout, and IME insets are consumed
  instead of hardcoded offsets; predictive back is enabled.
- Release builds enable R8 code shrinking and resource shrinking; lint blocks release builds on
  errors.
- Release signing is read from environment variables or an untracked `keystore.properties`; no keys
  or passwords are committed.
- CI keeps unit-test, lint, and debug-assembly jobs and adds an unsigned `bundleRelease` check.

### Not included in 1.0

- Explicit offline downloads or a bounded image cache.
- In-app search.
- API 36 device verification: the owner performs the local build, device matrix, and boot-receiver
  checks after this branch is pulled. This changelog does not claim test results.
