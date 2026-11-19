# News Reader - Android RSS Reader

A comprehensive RSS feed reader for Android with support for categories, dark mode, and more.

## Features

### Main Features
- **Feed Management**: Add, edit, and delete RSS feeds
- **Categories**: Organize feeds into categories
- **Article List**: View articles sorted by date (newest/oldest)
- **Article Detail**: Full article view with images and hyperlinks
- **Read/Unread**: Mark articles as read or unread
- **Favorites**: Star articles and feeds for quick access
- **Sharing**: Share articles to social media, email, etc.
- **In-App Browser**: View articles within the app
- **External Browser**: Open articles in phone browser

### Settings & Preferences
- **Dark/Light Mode**: Toggle between themes
- **OPML Import/Export**: Import and export feed lists
- **Update Settings**: 
  - Update interval (15 min to 24 hours)
  - Update on app start
  - WiFi-only updates
- **Notifications**: 
  - Enable/disable notifications
  - Sound settings
  - Vibration settings
- **Cache Management**:
  - Keep read items (1 day to 4 weeks or never)
  - Keep favorited items
  - Manual cleanup of read articles
- **Feed Settings** (per feed):
  - WiFi-only update

### Technical Features
- **Database**: Room database for local storage
- **Material Design**: Modern UI following Material Design guidelines

## Requirements

- Android 5.0 (API 21) or higher
- Internet connection for fetching feeds
- No storage permission needed: OPML import/export goes through the system file picker (Storage Access Framework)

## Installation

1. Clone the repository
2. Open in Android Studio
3. Sync Gradle files
4. Build and run

## Usage

1. **Add Feeds**: Go to Settings → Add Feed, enter feed name and URL
2. **Create Categories**: Go to Settings → Add Category
3. **Assign Feeds to Categories**: Edit a feed and select a category
4. **Read Articles**: Tap on any article to view full content
5. **Mark as Read**: Articles are automatically marked as read when opened
6. **Favorite Articles**: Tap the star icon on any article
7. **Filter Articles**: Use the filter chips (All, Newest, Oldest, Favorites)
8. **Refresh**: Use the refresh button in the menu to fetch new articles

## Project Structure

```
app/
├── src/main/
│   ├── java/com/newsreader/
│   │   ├── data/
│   │   │   ├── dao/          # Room DAOs
│   │   │   ├── database/     # Database setup
│   │   │   ├── model/        # Data models
│   │   │   └── repository/   # Repository pattern
│   │   ├── receiver/         # Broadcast receivers
│   │   ├── service/          # Services (RSS parsing, sync, etc.)
│   │   └── ui/               # Activities, fragments, adapters
│   └── res/                  # Resources (layouts, strings, etc.)
```

## Dependencies

- AndroidX libraries
- Room Database
- Material Components
- RSS Parser
- Glide (image loading)
- WorkManager (feed operations)

## Privacy notes

- OPML exports contain your feed subscriptions only, never article history. Feed URLs can embed
  credentials or query tokens, and those appear verbatim in exported OPML files.
- Android cloud backup and device transfer include the app database (`newsreader_database`, article
  history included) and the settings files `com.newsreader_preferences.xml`, `sync_notifications.xml`,
  and the legacy `settings.xml`. Anything in those files, including credential-bearing feed URLs,
  travels with the backup.
- Backups are handled by Android's backup transport; the app does not add its own encryption.

## License

This project is open source and available for use.

## Contributing

Contributions are welcome! Please feel free to submit a Pull Request.
