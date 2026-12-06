# News Reader

An RSS/Atom/JSON Feed reader for Android that keeps subscriptions, article history, and offline
reading on the device. No account, no server, no analytics.

- **Package:** `com.newsreader`
- **Version:** 1.0 (versionCode 1)
- **Android:** 5.0 (API 21) and up, built against API 36

## Install

### Download the APK

Grab the signed APK from the [latest release](../../releases/latest):

```
https://github.com/caldefoc/NewsReader/releases/latest
```

Download `NewsReader-v1.0.apk` and open it on the device. Android will ask you to allow installing
from this source the first time. Updates install over the top and keep your database, as long as the
APK is signed with the same key.

### Obtainium

The releases are laid out the way [Obtainium](https://github.com/ImranR98/Obtainium) expects:

1. In Obtainium, tap **Add App**.
2. Paste `https://github.com/caldefoc/NewsReader`.
3. Pick the `NewsReader-*.apk` asset when asked; leave the rest at the defaults.

Obtainium then polls the releases and offers each new version; no token or login is needed for a
public repository.

Because updates are matched by `versionCode`, every release has to raise it in `app/build.gradle`
before the build that ships.

### Build from source

```bash
git clone https://github.com/caldefoc/NewsReader.git
cd NewsReader
./gradlew assembleDebug        # debug APK, no signing keys needed
./gradlew assembleRelease      # signed release APK, needs keystore.properties (below)
```

JDK 21 is required (the unit tests need a Java 21 test JVM for the API 36 Robolectric image). An
untracked `keystore.properties` in the repository root supplies the release signing key:

```properties
storeFile=/absolute/path/to/release.jks
storePassword=…
keyAlias=…
keyPassword=…
```

The same values can come from `NEWSREADER_KEYSTORE_FILE`, `NEWSREADER_KEYSTORE_PASSWORD`,
`NEWSREADER_KEY_ALIAS`, and `NEWSREADER_KEY_PASSWORD`. Without them the release build type has an
empty signing config: Gradle still produces a bundle, but not an installable one. Neither the
keystore nor the properties file is committed.

## Features

### Feeds and categories

- RSS 2.0, Atom, RDF, and JSON Feed 1.1, including JSON Feed attachments and `external_url` items
  (labelled as external destinations rather than presented as the article itself)
- Per-feed conditional requests: `ETag` and `Last-Modified` are stored and re-sent, so an unchanged
  feed answers `304`; `429`/`503` wait for `Retry-After` and retry once
- Categories, feed favorites, per-feed Wi-Fi-only refresh
- OPML import and export through the system file picker (no storage permission)

### Reading

- Sanitized article HTML — scripts and embedded frames are stripped, links open in the device browser
- Optional full-text extraction: when a feed publishes only a summary, the article page is fetched,
  the main text extracted on device, sanitized, and stored separately from the feed's own summary
- Read/unread state, favorites, sharing, sorting newest/oldest, and combined filters
  (all / unread / favorites) that stay inside the current feed or category selection
- Title and body search evaluated as a single Room query
- Bulk actions: mark everything read, or just one feed from its drawer row
- Navigation drawer listing every feed with its unread count, plus All / Unread / Favorites /
  Favorite Feeds / categories / uncategorized

### Offline

- Explicit **Download for Offline** per article, for the images and playable media that article
  already links to — feed sync never queues a file on its own
- Bounded downloads: per-file ceiling, total ceiling, per-article file count. A file that would
  breach one is deleted and the reason recorded rather than truncated
- Size-capped image cache with a labelled placeholder for anything not cached
- Offline, the list and reader keep working from stored data; downloaded audio/video open in the
  device's own player through a `FileProvider` grant limited to that launch
- **Remove Downloads** clears files, records, and the image cache without touching read state

### Background work and notifications

- WorkManager refreshes on the chosen interval (15 min to 24 h), honours Wi-Fi-only, and is
  reconciled on app start and after reboot
- Local notifications, deep-linking to the feed that produced them, behind the Android 13+ permission
- Daily cleanup of old read articles, also runnable by hand; favorites can be kept

### Settings

- Light/dark theme, update interval, update on app start, Wi-Fi-only
- Cache retention (1 day to 4 weeks, or never), keep favorites, manual cleanup
- Per-feed full-text retrieval and Wi-Fi-only overrides

Not in 1.0: dedicated large-width tablet layouts.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Fetching feeds and, on request, article pages and offline media |
| `ACCESS_NETWORK_STATE` | Distinguishing "offline" from "fetch failed", and honouring Wi-Fi-only |
| `RECEIVE_BOOT_COMPLETED` | Re-arming the sync schedule after a reboot |
| `POST_NOTIFICATIONS` (API 33+) | The app's own new-article notifications |

Cleartext HTTP is blocked: feeds are fetched over HTTPS only, with redirect limits and
response-size caps.

## Privacy

- No analytics, advertising, crash-reporting, or attribution SDKs. Requests go straight to the
  addresses the user adds.
- OPML exports contain feed subscriptions only, never article history — but feed URLs can embed
  credentials or query tokens, and those appear verbatim in the exported file.
- Android cloud backup and device transfer include the app database (`newsreader_database`, article
  history included) and the settings files. Anything in them, including credential-bearing feed
  URLs, travels with the backup.
- The full policy shipped in the About screen is in [docs/privacy-policy.md](docs/privacy-policy.md).

## Project structure

```
app/src/main/java/com/newsreader/
├── data/
│   ├── dao/          # Room DAOs
│   ├── database/     # Database setup and migrations (schema v10)
│   ├── model/        # Entities
│   ├── prefs/        # Typed preference access
│   ├── remote/       # HTTPS feed transport
│   └── repository/   # Repository layer
├── receiver/         # Boot receiver that re-arms the schedule
├── service/          # Parsing, sync, notifications, reader extraction/sanitizing
├── ui/               # Activities, ViewModels, adapters, dialogs
└── work/             # WorkManager scheduling, cleanup, downloads
```

Kotlin + classic Views (no Compose), MVVM with a repository layer over Room. Toolchain: Gradle 8.13,
AGP 8.13.0, Kotlin 2.0.21, JDK 21, minSdk 21 with core library desugaring.

## Documentation

- [CHANGELOG.md](CHANGELOG.md) — release notes per version
- [.qoder/repowiki](.qoder/repowiki) — generated architecture/API reference for the whole app,
  entry point at [Project Overview](.qoder/repowiki/en/content/Project%20Overview.md)
- [docs/play-store-listing.md](docs/play-store-listing.md) — Play listing drafts
- [docs/privacy-policy.md](docs/privacy-policy.md) — privacy policy as shipped in the app

## Testing

```bash
./gradlew testDebugUnitTest    # JVM suites: parsing, sync, reader, downloads, navigation
./gradlew lintDebug            # lint; release builds abort on lint errors
```

Instrumented tests under `app/src/androidTest` need a device or emulator and are not run in CI. The
GitHub Actions workflow (`.github/workflows/android.yml`) runs the unit suites, lint, and
`assembleDebug` on every push and pull request, plus an unsigned `bundleRelease` configuration check.

## License

Copyright (C) 2026 CaldeFoc

This program is free software: you can redistribute it and/or modify it under the terms of the GNU
General Public License as published by the Free Software Foundation, **version 3 only** — not "or any
later version".

This program is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without
even the implied warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. The full text is in
[LICENSE](LICENSE).

The licence covers the source code. It grants no rights to the CaldeFoc name or marks.

## Contributing

Contributions are welcome — open an issue or send a pull request. Please keep the unit suites and
`lintDebug` green.
