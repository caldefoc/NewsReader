# News Reader - Android RSS Reader

A comprehensive RSS feed reader for Android with support for categories, dark mode, and more.

## Features

### Main Features
- **Feed Management**: Add, edit, and delete RSS feeds
- **Feed Formats**: RSS 2.0, Atom, RDF and JSON Feed 1.1, including JSON Feed attachments and
  `external_url` items, which are labelled as external destinations rather than the article itself
- **Conditional Requests**: `ETag` and `Last-Modified` validators are stored per feed and re-sent, so an
  unchanged feed answers `304`; `429`/`503` wait for `Retry-After` and retry once
- **Full Article Text**: When a feed publishes only a summary, the reader extraction can pull the article
  body from the page, sanitize it, and store it separately for offline re-reading (per-feed option)
- **Categories**: Organize feeds into categories
- **Article List**: View articles sorted by date (newest/oldest)
- **Navigation drawer**: Every subscribed feed plus All, Unread, Favorites, Favorite Feeds, categories and uncategorized articles, each feed carrying its unread count
- **Search**: Title and body text search combined with the selected feed/category and read/favorite filter, evaluated in one Room query
- **Bulk actions**: Mark all articles read, or mark a single feed's articles read from its drawer row
- **Feed favorites**: Star feeds to build a Favorite Feeds view, separate from starred articles
- **Article Detail**: Sanitized article text with images and hyperlinks
- **Read/Unread**: Mark articles as read or unread
- **Favorites**: Star articles for quick access
- **Sharing**: Share article titles and links to other apps
- **External Browser**: Open article links in the device browser

### Settings & Preferences
- **Dark/Light Mode**: Toggle between themes
- **OPML Import/Export**: Import and export feed lists through the system file picker
- **Update Settings**: 
  - Update interval (15 min to 24 hours)
  - Update on app start
  - WiFi-only updates
- **Notifications**: 
  - Enable/disable local notifications
  - Sound and vibration are managed in Android's notification settings
- **Cache Management**:
  - Keep read items (1 day to 4 weeks or never)
  - Keep favorited items
  - Manual cleanup of read articles
- **Feed Settings** (per feed):
  - WiFi-only update
  - Retrieve full article text (used when the feed publishes no article body)
- **Offline reading**:
  - Explicit "Download for Offline" per article for its linked images and media
  - Bounded per-file and total download quotas with a visible usage statistic
  - Size-capped image cache with a clear placeholder for images that are not cached
  - "Remove Downloads" clears files, the image cache, and download records without touching read state

### Not in 1.0

Dedicated large-width tablet layouts are not part of 1.0.

### Technical Features
- **Database**: Room database for local storage
- **Material Design**: Modern UI following Material Design guidelines
- **Toolchain**: compileSdk/targetSdk 36, minSdk 21 with core library desugaring

## Requirements

- Android 5.0 (API 21) or higher
- Internet connection for fetching feeds
- No storage permission needed: OPML import/export goes through the system file picker (Storage Access Framework)

## Installation

1. Clone the repository
2. Open in Android Studio (JDK 21; the unit tests need a Java 21 test JVM to run the API 36 image)
3. Sync Gradle files
4. Build and run

## Usage

1. **Add Feeds**: Go to Settings → Manage Feeds, then tap + and enter the feed name and URL
2. **Create Categories**: Go to Settings → Manage Categories
3. **Assign Feeds to Categories**: Edit a feed and select a category
4. **Read Articles**: Tap on any article to view its content
5. **Mark as Read**: Articles are automatically marked as read when opened
6. **Favorite Articles**: Tap the star icon on any article
7. **Navigate**: Open the drawer to pick a feed, category, favorite feed, or the all/unread/favorites views
8. **Search**: Use the toolbar search to match titles and article text within the current selection
9. **Filter Articles**: Use the filter chips (All, Unread, Favorites, Newest, Oldest)
10. **Mark All Read**: Use the overflow menu for everything, or a feed's drawer row for just that feed
11. **Refresh**: Use the refresh button in the menu to fetch new articles

## Project Structure

```
app/
├── src/main/
│   ├── java/com/newsreader/
│   │   ├── data/
│   │   │   ├── dao/          # Room DAOs
│   │   │   ├── database/     # Database setup
│   │   │   ├── model/        # Data models
│   │   │   ├── prefs/        # Typed preference access
│   │   │   ├── remote/       # HTTPS feed transport
│   │   │   └── repository/   # Repository pattern
│   │   ├── receiver/         # Broadcast receivers
│   │   ├── service/          # RSS parsing, sync, notifications, reader sanitizing
│   │   ├── ui/               # Activities, fragments, adapters, dialogs
│   │   └── work/             # WorkManager scheduling and cleanup
│   └── res/                  # Resources (layouts, strings, etc.)
```

## Dependencies

- AndroidX libraries (AppCompat, Lifecycle, WorkManager, Room, RecyclerView)
- Material Components
- OkHttp (HTTPS transport, conditional requests)
- kotlinx-serialization (JSON Feed documents)
- Jsoup (reader extraction and HTML sanitizing)
- Room Database
- Glide (bounded, size-capped image loading)

## Building and releasing

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
./gradlew lintRelease bundleRelease
```

Release shrinking and resource shrinking are enabled for the release build type. Signing credentials
are read from environment variables or an untracked `keystore.properties` in the repository root:

- `NEWSREADER_KEYSTORE_FILE`
- `NEWSREADER_KEYSTORE_PASSWORD`
- `NEWSREADER_KEY_ALIAS`
- `NEWSREADER_KEY_PASSWORD`

The equivalent `keystore.properties` keys are `storeFile`, `storePassword`, `keyAlias`, and
`keyPassword`. Neither the keystore nor the properties file is committed. Without them, the release
bundle is produced unsigned; the owner signs it for Play upload.

## Privacy notes

- The app contains no analytics, advertising, crash-reporting, or attribution SDKs. Feed and article
  requests go directly to the addresses the user adds, over HTTPS; cleartext HTTP is blocked.
- OPML exports contain your feed subscriptions only, never article history. Feed URLs can embed
  credentials or query tokens, and those appear verbatim in exported OPML files.
- Android cloud backup and device transfer include the app database (`newsreader_database`, article
  history included) and the settings files `com.newsreader_preferences.xml`, `sync_notifications.xml`,
  and the legacy `settings.xml`. Anything in those files, including credential-bearing feed URLs,
  travels with the backup.
- Backups are handled by Android's backup transport; the app does not add its own encryption.
- The full policy shipped in the About screen is in [docs/privacy-policy.md](docs/privacy-policy.md).

## Changelog

See [CHANGELOG.md](CHANGELOG.md). Play listing drafts live in
[docs/play-store-listing.md](docs/play-store-listing.md).

## License

This project is open source and available for use.

## Contributing

Contributions are welcome! Please feel free to submit a Pull Request.
