# Getting Started

<cite>
**Referenced Files in This Document**
- [README.md](file://README.md)
- [app/build.gradle](file://app/build.gradle)
- [build.gradle](file://build.gradle)
- [settings.gradle](file://settings.gradle)
- [gradle.properties](file://gradle.properties)
- [gradle-wrapper.properties](file://gradle/wrapper/gradle-wrapper.properties)
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [ManageFeedsActivity.kt](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt)
- [network_security_config.xml](file://app/src/main/res/xml/network_security_config.xml)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [System Requirements](#system-requirements)
3. [Installation and Environment Setup](#installation-and-environment-setup)
4. [First-Time Gradle Sync and Build](#first-time-gradle-sync-and-build)
5. [Project Structure Navigation](#project-structure-navigation)
6. [Running the App for the First Time](#running-the-app-for-the-first-time)
7. [Adding Your First Feed](#adding-your-first-feed)
8. [Basic Usage Tutorial](#basic-usage-tutorial)
9. [Verification Steps](#verification-steps)
10. [Troubleshooting Guide](#troubleshooting-guide)
11. [Conclusion](#conclusion)

## Introduction
This guide helps you set up NewsReader, an Android RSS reader, on your development machine and run it for the first time. It covers system requirements, Android Studio setup with JDK 21, Gradle synchronization, initial build configuration, project structure navigation, running the app, adding your first feed, basic usage, verification steps, and common troubleshooting tips.

The project targets modern Android tooling:
- Kotlin 2.0.21
- AGP 8.13.0
- Gradle 8.13
- compileSdk/targetSdk 36
- minSdk 21 (Android 5.0+)

**Section sources**
- [README.md:54-70](file://README.md#L54-L70)
- [build.gradle:1-14](file://build.gradle#L1-L14)
- [app/build.gradle:24-36](file://app/build.gradle#L24-L36)

## System Requirements
Before starting, ensure your environment meets these requirements:

- **Operating System**: Windows, macOS, or Linux suitable for Android Studio.
- **Android Studio**: Latest stable version recommended.
- **JDK**: Java Development Kit 21. The unit tests require a Java 21 test JVM to run against API 36 images.
- **Android SDK**:
  - Minimum SDK level 21 (Android 5.0).
  - Target SDK level 36.
  - Compile SDK level 36.
- **Internet Access**: Required for downloading dependencies from Maven Central and Google repositories.
- **Device or Emulator**: An Android device or emulator with API 21+ is needed to install and run the app.

Why JDK 21 matters:
- The repository explicitly requires JDK 21 for running unit tests against the API 36 image.
- The Gradle wrapper uses Gradle 8.13, which works best with a recent JDK such as JDK 21.

**Section sources**
- [README.md:59-70](file://README.md#L59-L70)
- [app/build.gradle:38-50](file://app/build.gradle#L38-L50)
- [gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7)

## Installation and Environment Setup
Follow these steps to prepare your development environment:

1. **Install Android Studio**
   - Download Android Studio from the official website.
   - Install it using the default installer options.

2. **Configure JDK 21**
   - Open Android Studio.
   - Go to Settings or Preferences.
   - Navigate to Build, Execution, Deployment → Build Tools → Gradle.
   - Set the Gradle JDK to JDK 21.
   - If JDK 21 is not installed, Android Studio can download it when prompted.

3. **Install Android SDK Components**
   - Open SDK Manager.
   - Ensure the following are installed:
     - Android SDK Platform for API 36.
     - Android SDK Build-Tools for API 36.
     - Android Emulator if you plan to use an emulator.
     - A system image for API 21 or higher for testing minimum compatibility.

4. **Enable Required Android Studio Features**
   - Make sure Kotlin support is enabled by default.
   - Enable View Binding and Data Binding where required; this project uses View Binding.

5. **Verify Network Access**
   - Confirm that Android Studio can reach Google and Maven Central repositories.
   - If you are behind a corporate proxy, configure Android Studio’s HTTP/HTTPS proxy settings.

6. **Clone the Repository**
   - Clone the NewsReader repository into a local directory.
   - Open the project root in Android Studio.

```mermaid
flowchart TD
Start["Start"] --> InstallStudio["Install Android Studio"]
InstallStudio --> ConfigureJDK["Configure JDK 21"]
ConfigureJDK --> InstallSDK["Install Android SDK API 36 and API 21+"]
InstallSDK --> OpenProject["Open NewsReader in Android Studio"]
OpenProject --> VerifyNetwork["Verify network access to repositories"]
VerifyNetwork --> Ready["Environment ready for sync"]
```

[No sources needed since this diagram shows conceptual workflow, not actual code structure]

**Section sources**
- [README.md:65-70](file://README.md#L65-L70)
- [settings.gradle:1-14](file://settings.gradle#L1-L14)

## First-Time Gradle Sync and Build
After opening the project in Android Studio:

1. **Sync Gradle Files**
   - Click the Sync Project button in Android Studio.
   - Wait for dependency resolution to complete.
   - The project uses centralized plugin management and repository configuration.

2. **Understand Key Build Configuration**
   - Root build script defines Kotlin and AGP versions.
   - Module-level build script defines application ID, SDK levels, signing, lint, and dependencies.
   - Gradle wrapper pins Gradle 8.13.

3. **Run a Debug Build**
   - Use Android Studio’s Run action.
   - Alternatively, run the debug build from the command line:
     - `./gradlew assembleDebug`
     - On Windows: `.\gradlew.bat assembleDebug`

4. **Run Unit Tests**
   - Unit tests require JDK 21 because Robolectric runs against API 36 images.
   - Run tests through Android Studio or:
     - `./gradlew testDebugUnitTest`

5. **Build Release Bundle**
   - Release builds enable shrinking and resource shrinking.
   - Signing credentials come from environment variables or an untracked `keystore.properties`.
   - Without signing credentials, the release bundle is unsigned.

```mermaid
flowchart TD
OpenProject["Open Project in Android Studio"] --> SyncGradle["Sync Gradle"]
SyncGradle --> ResolveDeps["Resolve Dependencies"]
ResolveDeps --> BuildDebug["Build Debug APK"]
BuildDebug --> RunApp["Run on Device or Emulator"]
BuildDebug --> RunTests["Run Unit Tests"]
RunTests --> TestResult{"Tests Pass?"}
TestResult --> |Yes| Success["Development environment ready"]
TestResult --> |No| Troubleshoot["Check JDK 21 and SDK setup"]
```

**Diagram sources**
- [build.gradle:1-14](file://build.gradle#L1-L14)
- [app/build.gradle:24-73](file://app/build.gradle#L24-L73)
- [gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7)

**Section sources**
- [README.md:65-70](file://README.md#L65-L70)
- [build.gradle:1-19](file://build.gradle#L1-L19)
- [app/build.gradle:24-73](file://app/build.gradle#L24-L73)
- [gradle-wrapper.properties:1-7](file://gradle/wrapper/gradle-wrapper.properties#L1-L7)

## Project Structure Navigation
NewsReader follows a standard Android module layout under the `app` module.

Key directories:
- `app/src/main/java/com/newsreader/data`: Data layer including Room DAOs, database setup, models, preferences, remote transport, and repository logic.
- `app/src/main/java/com/newsreader/service`: Background parsing, syncing, notifications, and article reading utilities.
- `app/src/main/java/com/newsreader/ui`: User interface components including activities, dialogs, adapters, and view models.
- `app/src/main/java/com/newsreader/work`: WorkManager-based scheduling and cleanup tasks.
- `app/src/main/res`: Layouts, strings, themes, menus, icons, and XML resources.

High-level structure overview:

```mermaid
graph TB
subgraph "App Module"
Data["data<br/>DAOs, models, repository"]
Service["service<br/>RSS parsing, sync, notifications"]
UI["ui<br/>Activities, dialogs, adapters"]
Work["work<br/>WorkManager scheduling"]
Res["res<br/>Layouts, strings, themes"]
end
Data --> UI
Service --> UI
Work --> Service
Res --> UI
```

**Diagram sources**
- [README.md:86-104](file://README.md#L86-L104)

Navigation tips:
- Start at `MainActivity.kt` to understand the main screen and navigation drawer.
- Use `ManageFeedsActivity.kt` to manage feeds and categories.
- Explore `data/repository` for business logic coordination between data sources.
- Check `service/RssSyncService.kt` and related files for background sync behavior.
- Inspect `res/layout` for UI layouts and `res/values` for strings and themes.

**Section sources**
- [README.md:86-104](file://README.md#L86-L104)
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [ManageFeedsActivity.kt:29-70](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L29-L70)

## Running the App for the First Time
To run NewsReader:

1. Connect an Android device or start an emulator with API 21+.
2. In Android Studio, select the device from the device selector.
3. Click Run.
4. Android Studio will build the debug APK and install it on the selected device.
5. Launch the app from the device home screen.

What happens during launch:
- The main activity initializes the UI, toolbar, drawer, and article list.
- The app checks whether updates should run on startup based on user settings.
- The app displays offline status and sync status text.

```mermaid
sequenceDiagram
participant User as "User"
participant AndroidStudio as "Android Studio"
participant Device as "Android Device"
participant MainActivity as "MainActivity"
User->>AndroidStudio : Click Run
AndroidStudio->>Device : Build and install debug APK
AndroidStudio->>Device : Launch app
Device->>MainActivity : onCreate()
MainActivity->>MainActivity : Initialize UI and drawer
MainActivity->>MainActivity : Check update-on-start setting
MainActivity-->>User : Show main screen
```

**Diagram sources**
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)

**Section sources**
- [README.md:65-70](file://README.md#L65-L70)
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)

## Adding Your First Feed
You can add your first feed directly from the main screen or through the feed management screen.

### Option 1: Add from Main Screen
1. Open the app.
2. If no feeds exist, the empty state shows an action to add a feed.
3. Tap the floating action button or the empty-state action.
4. Enter a feed name and URL.
5. Save the feed.
6. The app will attempt to fetch articles from the feed.

### Option 2: Add from Manage Feeds
1. Open the overflow menu and go to Settings.
2. Navigate to Manage Feeds.
3. Tap the plus button.
4. Enter the feed name and URL.
5. Save the feed.
6. The app schedules a background fetch and shows sync progress.

Important notes:
- Feed URLs must be reachable over HTTPS.
- Cleartext HTTP traffic is blocked by the network security configuration.
- After saving, the app may show success or failure messages depending on network availability and feed validity.

```mermaid
flowchart TD
Start["Open App"] --> EmptyState{"No Feeds?"}
EmptyState --> |Yes| AddFromMain["Tap Add Feed Action"]
EmptyState --> |No| ManageFeeds["Open Manage Feeds"]
AddFromMain --> EnterDetails["Enter Feed Name and URL"]
ManageFeeds --> EnterDetails
EnterDetails --> SaveFeed["Save Feed"]
SaveFeed --> FetchAttempt["Fetch Articles"]
FetchAttempt --> Result{"Fetch Success?"}
Result --> |Yes| ArticlesLoaded["Articles Appear"]
Result --> |No| ShowError["Show Error Message"]
```

**Diagram sources**
- [MainActivity.kt:512-518](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L512-L518)
- [ManageFeedsActivity.kt:58-63](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L58-L63)
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)

**Section sources**
- [README.md:72-85](file://README.md#L72-L85)
- [MainActivity.kt:512-518](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L512-L518)
- [ManageFeedsActivity.kt:58-63](file://app/src/main/java/com/newsreader/ui/ManageFeedsActivity.kt#L58-L63)
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)

## Basic Usage Tutorial
Once you have added at least one feed, you can use the core features:

- **View Articles**: Tap an article to open its detail screen.
- **Mark as Read**: Articles are marked read when opened.
- **Favorite Articles**: Tap the star icon to favorite an article.
- **Navigate with Drawer**: Use the drawer to switch between All, Unread, Favorites, Favorite Feeds, categories, and individual feeds.
- **Search**: Use the toolbar search to filter by title and body text within the current selection.
- **Filter Articles**: Use filter chips for All, Unread, and Favorites.
- **Sort Articles**: Use the sort button to toggle newest-first or oldest-first.
- **Refresh**: Pull-to-refresh or use the refresh menu item to fetch new articles.
- **Manage Categories**: Create and assign categories to organize feeds.
- **Settings**: Adjust update intervals, notifications, cache retention, and other preferences.

Usage flow overview:

```mermaid
flowchart TD
OpenApp["Open App"] --> AddFeed["Add Feed"]
AddFeed --> Refresh["Refresh or Wait for Sync"]
Refresh --> Browse["Browse Articles"]
Browse --> ReadArticle["Read Article"]
ReadArticle --> MarkRead["Mark as Read"]
ReadArticle --> Favorite["Favorite Article"]
Browse --> Filter["Apply Filters"]
Browse --> Search["Search Articles"]
Browse --> Navigate["Use Drawer Navigation"]
```

[No sources needed since this diagram shows conceptual workflow, not actual code structure]

**Section sources**
- [README.md:72-85](file://README.md#L72-L85)
- [MainActivity.kt:445-510](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L445-L510)
- [MainActivity.kt:569-578](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L569-L578)

## Verification Steps
Use these steps to verify that your installation and first run are working correctly:

1. **Gradle Sync Completes Without Errors**
   - No unresolved dependencies.
   - No missing SDK or JDK warnings.

2. **Debug Build Succeeds**
   - `assembleDebug` completes successfully.
   - Lint passes or uses the provided baseline.

3. **App Installs and Launches**
   - The app opens without crashing.
   - The main screen loads.

4. **Empty State Shows Add Feed Option**
   - When no feeds exist, the app offers an action to add a feed.

5. **Adding a Feed Works**
   - You can save a valid RSS or JSON feed.
   - The app attempts to fetch articles.

6. **Network Security Is Enforced**
   - HTTPS feeds work.
   - Cleartext HTTP feeds are blocked.

7. **Basic UI Interactions Work**
   - Drawer navigation responds.
   - Filters and sorting change the article list.
   - Refresh triggers a sync attempt.

8. **Unit Tests Pass with JDK 21**
   - Run unit tests using JDK 21.
   - Robolectric tests run against API 36 images.

```mermaid
flowchart TD
Start["Start Verification"] --> SyncOK["Gradle Sync OK"]
SyncOK --> BuildOK["Debug Build OK"]
BuildOK --> LaunchOK["App Launches"]
LaunchOK --> EmptyStateOK["Empty State Shows Add Feed"]
EmptyStateOK --> AddFeedOK["Add Feed Works"]
AddFeedOK --> NetworkOK["HTTPS Works, HTTP Blocked"]
NetworkOK --> UIOK["UI Interactions Work"]
UIOK --> TestsOK["Unit Tests Pass with JDK 21"]
TestsOK --> Verified["Installation Verified"]
```

[No sources needed since this diagram shows conceptual workflow, not actual code structure]

**Section sources**
- [README.md:59-70](file://README.md#L59-L70)
- [app/build.gradle:38-50](file://app/build.gradle#L38-L50)
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)

## Troubleshooting Guide
Common setup issues and how to resolve them:

### JDK Version Mismatch
**Symptom**: Unit tests fail or cannot run against API 36 images.  
**Cause**: Tests require JDK 21.  
**Fix**:
- Configure Android Studio to use JDK 21 for Gradle.
- Ensure the test JVM is set to JDK 21.

**Section sources**
- [README.md:67-69](file://README.md#L67-L69)
- [app/build.gradle:38-50](file://app/build.gradle#L38-L50)

### Missing Android SDK or API Levels
**Symptom**: Build fails due to missing compileSdk or targetSdk.  
**Cause**: API 36 platform or build tools not installed.  
**Fix**:
- Install Android SDK Platform 36.
- Install Android SDK Build-Tools 36.
- Reopen the project and sync again.

**Section sources**
- [app/build.gradle:24-36](file://app/build.gradle#L24-L36)

### Dependency Resolution Failures
**Symptom**: Gradle cannot resolve dependencies.  
**Cause**: Network issues, proxy misconfiguration, or repository access problems.  
**Fix**:
- Check internet connectivity.
- Configure Android Studio proxy settings if required.
- Verify that Google and Maven Central repositories are accessible.

**Section sources**
- [settings.gradle:1-14](file://settings.gradle#L1-L14)

### Cleartext HTTP Blocked
**Symptom**: Feed fetch fails for HTTP URLs.  
**Cause**: Network security configuration blocks cleartext traffic.  
**Fix**:
- Use HTTPS feed URLs.
- Do not rely on cleartext HTTP for production feeds.

**Section sources**
- [network_security_config.xml:1-8](file://app/src/main/res/xml/network_security_config.xml#L1-L8)

### Release Build Fails Due to Missing Signing Credentials
**Symptom**: Release bundle build fails or produces an unsigned artifact.  
**Cause**: Missing keystore configuration.  
**Fix**:
- Provide signing credentials via environment variables or `keystore.properties`.
- For development, use debug builds instead of release builds.

**Section sources**
- [README.md:116-133](file://README.md#L116-L133)
- [app/build.gradle:9-23](file://app/build.gradle#L9-L23)

### Emulator or Device Not Detected
**Symptom**: Android Studio cannot install or run the app.  
**Cause**: Device not connected, USB debugging disabled, or emulator not started.  
**Fix**:
- Enable developer options and USB debugging on a physical device.
- Start an emulator from Android Studio.
- Select the correct device in the device selector.

[No sources needed since this section provides general guidance]

## Conclusion
You now have everything needed to set up NewsReader, sync Gradle, build the app, run it on a device or emulator, add your first feed, and explore basic usage. If you encounter setup issues, check the troubleshooting section for common causes and fixes. Once verified, you can continue exploring the codebase, contributing features, or adapting the app to your needs.

[No sources needed since this section summarizes without analyzing specific files]