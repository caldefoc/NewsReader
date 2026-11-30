# Contributing Guide

<cite>
**Referenced Files in This Document**
- [README.md](file://README.md)
- [build.gradle](file://build.gradle)
- [app/build.gradle](file://app/build.gradle)
- [gradle.properties](file://gradle.properties)
- [.github/workflows/android.yml](file://.github/workflows/android.yml)
- [NewsReaderApplication.kt](file://app/src/main/java/com/newsreader/NewsReaderApplication.kt)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
- [OpmlManager.kt](file://app/src/main/java/com/newsreader/service/OpmlManager.kt)
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)
- [SettingsActivity.kt](file://app/src/main/java/com/newsreader/ui/SettingsActivity.kt)
- [ManageFeedsActivity.kt](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt)
- [ManageCategoriesActivity.kt](file://app/src/main/java/com/newsreader/ui/ManageCategoriesActivity.kt)
- [ArticleDetailActivity.kt](file://app/src/main/java/com/newsreader/ui/ArticleDetailActivity.kt)
- [AddFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt)
- [EditFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt)
- [AddCategoryDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt)
- [EditCategoryDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt)
- [ArticleAdapter.kt](file://app/src/main/java/com/newsreader/ui/adapter/ArticleAdapter.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [DownloadDao.kt](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [NetworkStatus.kt](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt)
- [BootReceiver.kt](file://app/src/main/java/com/newsreader/receiver/BootReceiver.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [HtmlSanitizer.kt](file://app/src/main/java/com/newsreader/service/reader/HtmlSanitizer.kt)
- [ReadabilityExtractor.kt](file://app/src/main/java/com/newsreader/service/reader/ReadabilityExtractor.kt)
- [ArticleListUiState.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListUiState.kt)
- [DialogMutationViewModel.kt](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt)
- [ArticleQueryDaoTest.kt](file://app/src/test/java/com/newsreader/data/dao/ArticleQueryDaoTest.kt)
- [RssParserTest.kt](file://app/src/test/java/com/newsreader/service/RssParserTest.kt)
- [JsonFeedParserTest.kt](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt)
- [RssSyncServiceTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncServiceTest.kt)
- [RssSyncWorkerTest.kt](file://app/src/test/java/com/newsreader/work/RssSyncWorkerTest.kt)
- [ArticleListViewModelTest.kt](file://app/src/test/java/com/newsreader/ui/main/ArticleListViewModelTest.kt)
- [AddFeedDialogTest.kt](file://app/src/test/java/com/newsreader/ui/dialog/AddFeedDialogTest.kt)
- [ReleaseManifestPolicyTest.kt](file://app/src/test/java/com/newsreader/ReleaseManifestPolicyTest.kt)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Development Environment Setup](#development-environment-setup)
4. [Development Workflow](#development-workflow)
5. [Code Style Guidelines](#code-style-guidelines)
6. [Architecture and Component Conventions](#architecture-and-component-conventions)
7. [Testing Requirements](#testing-requirements)
8. [Pull Request Process](#pull-request-process)
9. [Review Procedures](#review-procedures)
10. [Bug Reports and Feature Requests](#bug-reports-and-feature-requests)
11. [Performance and Build Considerations](#performance-and-build-considerations)
12. [Troubleshooting Guide](#troubleshooting-guide)
13. [Conclusion](#conclusion)

## Introduction
This guide explains how to contribute to NewsReader, an Android RSS reader built with Kotlin, Room, WorkManager, OkHttp, and Material Design. It covers the development workflow, code style expectations, project structure conventions, testing requirements, pull request process, review procedures, commit message standards, environment setup, coding standards for Kotlin and Android development, and guidelines for submitting bug reports and feature requests.

The repository is a single Android application module under `app`, with unit tests under `app/src/test` and instrumented tests under `app/src/androidTest`. Continuous integration runs on GitHub Actions for both pull requests and pushes.

**Section sources**
- [README.md:1-160](file://README.md#L1-L160)

## Project Structure
NewsReader follows a layered Android architecture:

- `data`: Data layer with Room DAOs, database configuration, data models, preferences access, remote feed transport, and a repository abstraction.
- `service`: Background parsing, synchronization, notifications, OPML import/export, and article readability extraction.
- `ui`: Activities, fragments, adapters, dialogs, and UI state models.
- `work`: WorkManager scheduling and cleanup workers.
- `receiver`: Broadcast receivers such as boot-time triggers.
- `util`: Shared utilities like network status helpers.

```mermaid
graph TB
subgraph "UI Layer"
MainActivity["MainActivity"]
SettingsActivity["SettingsActivity"]
ManageFeedsActivity["ManageFeedsActivity"]
ManageCategoriesActivity["ManageCategoriesActivity"]
ArticleDetailActivity["ArticleDetailActivity"]
AddFeedDialog["AddFeedDialog"]
EditFeedDialog["EditFeedDialog"]
AddCategoryDialog["AddCategoryDialog"]
EditCategoryDialog["EditCategoryDialog"]
ArticleAdapter["ArticleAdapter"]
ArticleListViewModel["ArticleListViewModel"]
end
subgraph "Domain / Repository"
NewsRepository["NewsRepository"]
end
subgraph "Data Layer"
ArticleDao["ArticleDao"]
CategoryDao["CategoryDao"]
FeedDao["FeedDao"]
DownloadDao["DownloadDao"]
ReaderContentDao["ReaderContentDao"]
NewsReaderDatabase["NewsReaderDatabase"]
SettingsRepository["SettingsRepository"]
FeedFetcher["FeedFetcher"]
end
subgraph "Background Services"
RssSyncService["RssSyncService"]
RssParser["RssParser"]
JsonFeedParser["JsonFeedParser"]
OpmlManager["OpmlManager"]
NotificationService["NotificationService"]
DownloadWorker["DownloadWorker"]
CleanupWorker["CleanupWorker"]
end
MainActivity --> ArticleListViewModel
ArticleListViewModel --> NewsRepository
NewsRepository --> ArticleDao
NewsRepository --> CategoryDao
NewsRepository --> FeedDao
NewsRepository --> ReaderContentDao
NewsRepository --> DownloadDao
NewsRepository --> SettingsRepository
NewsRepository --> FeedFetcher
RssSyncService --> RssParser
RssSyncService --> JsonFeedParser
RssSyncService --> OpmlManager
RssSyncService --> NotificationService
DownloadWorker --> DownloadDao
CleanupWorker --> ReaderContentDao
```

**Diagram sources**
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ArticleListViewModel.kt](file://app/src/main/java/com/newsreader/ui/main/ArticleListViewModel.kt)
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [DownloadDao.kt](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [RssParser.kt](file://app/src/main/java/com/newsreader/service/RssParser.kt)
- [JsonFeedParser.kt](file://app/src/main/java/com/newsreader/service/JsonFeedParser.kt)
- [OpmlManager.kt](file://app/src/main/java/com/newsreader/service/OpmlManager.kt)
- [NotificationService.kt](file://app/src/main/java/com/newsreader/service/NotificationService.kt)
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
- [CleanupWorker.kt](file://app/src/main/java/com/newsreader/work/CleanupWorker.kt)

**Section sources**
- [README.md:86-104](file://README.md#L86-L104)

## Development Environment Setup
Use Android Studio with JDK 21. The project targets API 36 and requires a Java 21 test JVM because Robolectric needs it to run against the API 36 image.

Required steps:
1. Clone the repository.
2. Open the project in Android Studio.
3. Ensure JDK 21 is configured for the IDE and Gradle.
4. Sync Gradle files.
5. Build and run the debug variant.

Important toolchain details:
- Kotlin version: 2.0.21.
- Android Gradle Plugin: 8.13.0.
- compileSdk/targetSdk: 36.
- minSdk: 21.
- Unit tests use Robolectric with increased heap size and additional JVM opens.
- Instrumented tests require a device or emulator; they are not executed by CI.

**Section sources**
- [README.md:65-70](file://README.md#L65-L70)
- [build.gradle:1-14](file://build.gradle#L1-L14)
- [app/build.gradle:24-51](file://app/build.gradle#L24-L51)
- [.github/workflows/android.yml:21-27](file://.github/workflows/android.yml#L21-L27)

## Development Workflow
A typical contribution follows this flow:

1. Create a feature branch from the main branch.
2. Implement changes following the code style and architectural conventions.
3. Add or update unit tests and instrumented tests where appropriate.
4. Run local checks:
   - `./gradlew testDebugUnitTest`
   - `./gradlew lintDebug`
   - `./gradlew assembleDebug`
5. Commit changes using clear, descriptive commit messages.
6. Push the branch and open a pull request.
7. Address review feedback and ensure CI passes.

CI runs:
- Full unit test suite.
- Lint.
- Debug APK assembly.
- Release bundle build (unsigned when signing credentials are missing).

```mermaid
flowchart TD
Start["Start Contribution"] --> Branch["Create Feature Branch"]
Branch --> Implement["Implement Changes"]
Implement --> Test["Write Tests"]
Test --> LocalChecks["Run Local Checks"]
LocalChecks --> |Fail| Fix["Fix Issues"]
Fix --> LocalChecks
LocalChecks --> |Pass| Commit["Commit with Clear Message"]
Commit --> Push["Push Branch"]
Push --> PullRequest["Open Pull Request"]
PullRequest --> CI["GitHub Actions CI"]
CI --> Review["Code Review"]
Review --> Feedback{"Feedback?"}
Feedback --> |Yes| Update["Update PR"]
Update --> CI
Feedback --> |No| Merge["Merge"]
```

**Diagram sources**
- [.github/workflows/android.yml:1-73](file://.github/workflows/android.yml#L1-L73)

**Section sources**
- [.github/workflows/android.yml:1-73](file://.github/workflows/android.yml#L1-L73)

## Code Style Guidelines
Kotlin and Android code should follow these conventions:

- Use Kotlin official formatting and naming conventions.
- Prefer idiomatic Kotlin: properties over getters/setters, data classes for models, sealed interfaces/classes for state hierarchies, coroutines for asynchronous work.
- Keep UI logic in ViewModels; keep UI state immutable and observable.
- Use Room entities and DAOs for persistence; avoid direct SQL strings unless necessary.
- Use WorkManager for background tasks; do not rely on deprecated schedulers.
- Use OkHttp for HTTP operations; handle conditional requests and error responses consistently.
- Sanitize HTML content before rendering; never trust raw feed HTML.
- Keep resources organized under `res`; avoid hardcoding strings and dimensions.
- Follow Material Design guidelines for UI components and navigation.
- Avoid global mutable state; prefer dependency injection through constructors or explicit initialization in the application class.
- Keep logging minimal and non-sensitive; never log credentials or private user data.

These conventions are enforced by:
- Kotlin official code style flag.
- Lint rules with abort-on-error behavior.
- ProGuard/R8 shrinking and optimization for release builds.

**Section sources**
- [gradle.properties:1-6](file://gradle.properties#L1-L6)
- [app/build.gradle:64-89](file://app/build.gradle#L64-L89)
- [README.md:54-58](file://README.md#L54-L58)

## Architecture and Component Conventions
NewsReader uses a layered approach:

- UI layer: Activities, dialogs, adapters, and ViewModels manage user interactions and present UI state.
- Domain/repository layer: `NewsRepository` coordinates data sources and business rules.
- Data layer: Room DAOs and database configuration provide persistent storage; `SettingsRepository` provides typed preference access; `FeedFetcher` handles remote feed transport.
- Service layer: `RssSyncService`, parsers, OPML manager, and notification service coordinate background sync and processing.
- Worker layer: `DownloadWorker` and `CleanupWorker` perform scheduled background work.

```mermaid
classDiagram
class NewsRepository {
+fetchArticles()
+syncFeeds()
+manageCategories()
+manageFeeds()
+handleDownloads()
}
class ArticleDao {
+insertArticle()
+updateArticle()
+deleteArticle()
+queryArticles()
}
class CategoryDao {
+insertCategory()
+updateCategory()
+deleteCategory()
+queryCategories()
}
class FeedDao {
+insertFeed()
+updateFeed()
+deleteFeed()
+queryFeeds()
}
class DownloadDao {
+insertDownload()
+updateDownload()
+deleteDownload()
+queryDownloads()
}
class ReaderContentDao {
+insertReaderContent()
+updateReaderContent()
+deleteReaderContent()
+queryReaderContent()
}
class NewsReaderDatabase {
+articleDao()
+categoryDao()
+feedDao()
+downloadDao()
+readerContentDao()
}
class SettingsRepository {
+getSetting()
+setSetting()
}
class FeedFetcher {
+fetchFeed()
+handleConditionalRequests()
}
NewsRepository --> ArticleDao : "uses"
NewsRepository --> CategoryDao : "uses"
NewsRepository --> FeedDao : "uses"
NewsRepository --> DownloadDao : "uses"
NewsRepository --> ReaderContentDao : "uses"
NewsRepository --> SettingsRepository : "uses"
NewsRepository --> FeedFetcher : "uses"
NewsReaderDatabase --> ArticleDao : "provides"
NewsReaderDatabase --> CategoryDao : "provides"
NewsReaderDatabase --> FeedDao : "provides"
NewsReaderDatabase --> DownloadDao : "provides"
NewsReaderDatabase --> ReaderContentDao : "provides"
```

**Diagram sources**
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [ArticleDao.kt](file://app/src/main/java/com/newsreader/data/dao/ArticleDao.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [FeedDao.kt](file://app/src/main/java/com/newsreader/data/dao/FeedDao.kt)
- [DownloadDao.kt](file://app/src/main/java/com/newsreader/data/dao/DownloadDao.kt)
- [ReaderContentDao.kt](file://app/src/main/java/com/newsreader/data/dao/ReaderContentDao.kt)
- [NewsReaderDatabase.kt](file://app/src/main/java/com/newsreader/data/database/NewsReaderDatabase.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [FeedFetcher.kt](file://app/src/main/java/com/newsreader/data/remote/FeedFetcher.kt)

### Data Models
Core data models include articles, categories, feeds, downloads, and reader content. These models map to Room entities and are used across the repository, services, and UI layers.

```mermaid
erDiagram
ARTICLE {
int id PK
string title
string summary
string body
string link
datetime published_at
boolean is_read
boolean is_favorite
int feed_id FK
}
CATEGORY {
int id PK
string name
}
FEED {
int id PK
string name
string url
int category_id FK
boolean is_favorite
boolean wifi_only
}
DOWNLOAD_ITEM {
int id PK
string url
string file_path
long size_bytes
enum status
}
READER_CONTENT {
int id PK
string article_id
string body
datetime cached_at
}
ARTICLE ||--o{ READER_CONTENT : "has"
FEED ||--o{ ARTICLE : "publishes"
CATEGORY ||--o{ FEED : "organizes"
```

**Diagram sources**
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)

**Section sources**
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [Article.kt](file://app/src/main/java/com/newsreader/data/model/Article.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [DownloadItem.kt](file://app/src/main/java/com/newsreader/data/model/DownloadItem.kt)
- [ReaderContent.kt](file://app/src/main/java/com/newsreader/data/model/ReaderContent.kt)

## Testing Requirements
Tests are divided into two categories:

- Unit tests (`app/src/test`): JVM-based tests using JUnit, MockK, Coroutines test utilities, Robolectric, and OkHttp mock web server.
- Instrumented tests (`app/src/androidTest`): Device/emulator-based tests using Espresso, JUnit, Room testing utilities, and WorkManager testing utilities.

Key testing expectations:
- Every new feature should include unit tests covering core logic.
- Network-dependent logic should be tested with mock servers or stubbed dependencies.
- Background work should be verified using WorkManager test utilities.
- UI state transitions should be covered by ViewModel tests.
- Database migrations should be validated with migration tests.
- Security-sensitive flows should include dedicated security tests.

Examples of existing test coverage:
- DAO queries and upsert behavior.
- RSS and JSON feed parsing.
- Sync service behavior under connectivity and settings changes.
- Work scheduler and worker cancellation.
- Dialog lifecycle and mutation handling.
- Manifest policy and release readiness checks.

```mermaid
flowchart TD
Developer["Developer Change"] --> UnitTests["Write Unit Tests"]
UnitTests --> MockNetwork["Mock Network Responses"]
MockNetwork --> MockDb["Mock or In-Memory Database"]
MockDb --> ViewModelTests["Test ViewModel State"]
ViewModelTests --> BackgroundWork["Test Workers and Schedulers"]
BackgroundWork --> InstrumentedTests["Write Instrumented Tests"]
InstrumentedTests --> DeviceRun["Run on Device or Emulator"]
DeviceRun --> Report["Generate Test Report"]
```

**Diagram sources**
- [ArticleQueryDaoTest.kt](file://app/src/test/java/com/newsreader/data/dao/ArticleQueryDaoTest.kt)
- [RssParserTest.kt](file://app/src/test/java/com/newsreader/service/RssParserTest.kt)
- [JsonFeedParserTest.kt](file://app/src/test/java/com/newsreader/service/JsonFeedParserTest.kt)
- [RssSyncServiceTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncServiceTest.kt)
- [RssSyncWorkerTest.kt](file://app/src/test/java/com/newsreader/work/RssSyncWorkerTest.kt)
- [ArticleListViewModelTest.kt](file://app/src/test/java/com/newsreader/ui/main/ArticleListViewModelTest.kt)
- [AddFeedDialogTest.kt](file://app/src/test/java/com/newsreader/ui/dialog/AddFeedDialogTest.kt)
- [ReleaseManifestPolicyTest.kt](file://app/src/test/java/com/newsreader/ReleaseManifestPolicyTest.kt)

**Section sources**
- [app/build.gradle:38-51](file://app/build.gradle#L38-L51)
- [app/build.gradle:159-178](file://app/build.gradle#L159-L178)

## Pull Request Process
When opening a pull request:

- Use a descriptive branch name and pull request title.
- Include a clear description of the change, motivation, and affected areas.
- Link related issues or feature requests.
- Attach screenshots or screen recordings for UI changes.
- Confirm that all unit tests pass locally and in CI.
- Confirm that lint passes locally and in CI.
- Confirm that the debug APK builds successfully.
- If the change affects release configuration, confirm that the release bundle builds successfully.

CI will validate:
- Unit tests.
- Lint.
- Debug APK assembly.
- Release bundle build.

**Section sources**
- [.github/workflows/android.yml:1-73](file://.github/workflows/android.yml#L1-L73)

## Review Procedures
Reviewers should check for:

- Correctness: Does the change implement the intended behavior?
- Architecture: Is the change consistent with the layered design?
- Testing: Are there adequate tests for the change?
- Performance: Does the change introduce unnecessary allocations, blocking calls, or memory leaks?
- Security: Does the change expose sensitive data or weaken sanitization?
- Maintainability: Is the code readable, well-named, and modular?
- Documentation: Are user-facing changes reflected in documentation or comments where needed?

Review feedback should be actionable and specific. Contributors should respond promptly and update the pull request accordingly.

[No sources needed since this section provides general guidance]

## Bug Reports and Feature Requests
When reporting bugs:

- Describe the expected behavior and actual behavior.
- Include steps to reproduce.
- Include device model, Android version, and app version.
- Attach logs if available; remove sensitive information.
- Mention whether the issue occurs online, offline, or both.

When requesting features:

- Describe the user need and proposed solution.
- Explain how the feature fits into the current architecture.
- Identify potential risks, performance implications, and testing requirements.
- Provide examples of user flows or UI states.

For privacy-sensitive issues, refer to the privacy policy and avoid including credentials or personal data in reports.

**Section sources**
- [README.md:135-146](file://README.md#L135-L146)

## Performance and Build Considerations
Performance-related contributions should consider:

- Avoid heavy work on the main thread.
- Use coroutines and WorkManager appropriately.
- Minimize object allocations in hot paths.
- Use bounded caches and quotas for downloads and images.
- Avoid unnecessary network requests; leverage conditional requests.
- Profile memory usage for UI-heavy screens.

Build considerations:
- Lint is enabled with `abortOnError true`.
- Release builds enable minification and resource shrinking.
- Signing credentials are read from environment variables or an untracked `keystore.properties` file.
- Without signing credentials, the release bundle is unsigned.

**Section sources**
- [app/build.gradle:64-89](file://app/build.gradle#L64-L89)
- [app/build.gradle:9-22](file://app/build.gradle#L9-L22)
- [README.md:116-133](file://README.md#L116-L133)

## Troubleshooting Guide
Common development issues and resolutions:

- **Robolectric OutOfMemoryError**: Increase test JVM heap size; the project configures a larger heap for unit tests.
- **JDK compatibility**: Use JDK 21 for running tests against API 36; CI also uses JDK 21.
- **Instrumented tests failing on some devices**: Some devices have AGP/UTP host conflicts; manual instrumentation via ADB can help diagnose.
- **Lint failures**: Fix reported issues; the baseline file contains known suppressions.
- **Release build fails due to signing**: Provide keystore properties or environment variables; otherwise, the bundle is unsigned.

Recommended debugging steps:
- Run `./gradlew testDebugUnitTest --stacktrace` for detailed test failures.
- Run `./gradlew lintDebug` to identify code quality issues.
- Run `./gradlew assembleDebug` to verify the debug build.
- For device-specific issues, capture logs and device information.

**Section sources**
- [app/build.gradle:38-51](file://app/build.gradle#L38-L51)
- [.github/workflows/android.yml:21-27](file://.github/workflows/android.yml#L21-L27)
- [docs/superpowers/plans/2026-11-13-release-readiness-verification.md:301-315](file://docs/superpowers/plans/2026-11-13-release-readiness-verification.md#L301-L315)

## Conclusion
Contributing to NewsReader means writing clean, testable Kotlin code that respects the layered architecture, follows Android best practices, and integrates smoothly with the existing build and CI pipeline. By following this guide, contributors can deliver reliable features, improve stability, and maintain a high-quality codebase.

[No sources needed since this section summarizes without analyzing specific files]