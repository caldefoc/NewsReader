---
kind: build_system
name: Gradle-based Android Build with CI Pipeline
category: build_system
scope:
    - '**'
source_files:
    - build.gradle
    - settings.gradle
    - gradle.properties
    - app/build.gradle
    - .github/workflows/android.yml
---

## Build System Overview

This is a single-module Android project built entirely with **Gradle** (AGP 8.13, Kotlin 2.0.21). There are no Makefiles, Dockerfiles, or shell build scripts — the only automation surface is the Gradle wrapper plus GitHub Actions.

## Key Files and Configuration

- `build.gradle` (root): Declares AGP (`com.android.tools.build:gradle:8.13.0`) and Kotlin/serialization plugins on the root `buildscript` classpath so plugin resolution stays offline-friendly; defines a `clean` task that deletes `rootProject.buildDir`.
- `settings.gradle`: Centralizes repository declarations via `dependencyResolutionManagement` with `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, forcing all modules to use the root's `google()` + `mavenCentral()` repos. Only one module is included: `:app`.
- `gradle.properties`: Sets `org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8`, enables AndroidX (`android.useAndroidX=true`), disables Jetifier (`android.enableJetifier=false`), and sets `kotlin.code.style=official`.
- `app/build.gradle`: The app module build script — namespace `com.newsreader`, `compileSdk/targetSdk 36`, `minSdk 21`, `versionCode 1` / `versionName "1.0"`. Enables ViewBinding, DataBinding (disabled), BuildConfig. Room schema generation is directed to `$projectDir/schemas` via kapt args; those JSON schemas live under `app/schemas/com.newsreader.data.database.NewsReaderDatabase/` and are also added as an androidTest assets source.
- `.github/workflows/android.yml`: Two-job CI pipeline.

## CI Pipeline (GitHub Actions)

Two jobs run on every push and pull request:

1. **`build`** (runs on `windows-latest`):
   - Sets up Temurin JDK 21 (required because Robolectric needs Java 21 to run against the API 36 image selected by `targetSdk 36`).
   - Uses the pre-installed Android SDK on the Windows runner (no `setup-android` step); the workflow explicitly documents why the old `android-actions/setup-android` was removed — it called the deprecated `sdkmanager tools` package).
   - Runs `./gradlew.bat testDebugUnitTest --stacktrace` (all JVM unit tests, including Robolectric suites for Stages 7–9).
   - Runs `./gradlew.bat lintDebug`.
   - Assembles `assembleDebug`.

2. **`release-build`** (runs on `ubuntu-latest`, depends on `build`):
   - Also uses Temurin JDK 21.
   - Runs `./gradlew bundleRelease --no-daemon --stacktrace` to validate R8/resource shrinking configuration. No signing keys are provided in CI; the job exists purely to catch release-bundle configuration errors.

No artifacts are uploaded and nothing is published from CI.

## Signing and Release Artifacts

Release signing is configured in `app/build.gradle` but is conditional:

- Keystore credentials are read from `keystore.properties` at the repo root (documented as untracked) **or** from environment variables `NEWSREADER_KEYSTORE_FILE`, `NEWSREADER_KEYSTORE_PASSWORD`, `NEWSREADER_KEY_ALIAS`, `NEWSREADER_KEY_PASSWORD`.
- If any of the four values is missing, `hasReleaseSigning` is false and the release build proceeds unsigned — this allows CI to exercise `bundleRelease` without secrets.
- When present, `signingConfigs.release` is applied to the `release` build type, which also has `minifyEnabled true`, `shrinkResources true`, and `proguardFiles getDefaultProguardFile('proguard-android-optimize.txt'), 'proguard-rules.pro'`.

The `lint` block enforces `abortOnError true` and `checkReleaseBuilds true`, using `app/lint-baseline.xml` to suppress known issues.

## Test Configuration

- Unit tests: JUnit 4.13.2, MockK 1.13.17, Coroutines Test, Arch Testing, Robolectric 4.16.1 (pinned because 4.15 stops at API 35), OkHttp MockWebServer.
- Instrumented tests: Espresso 3.5.1, JUnit Ext 1.1.5, Room testing, MockK Android.
- Robolectric runs with `unitTests.includeAndroidResources = true` and a 2 GB heap (`maxHeapSize = '2g'`) because loading API 25–36 `android-all` images side-by-side exceeds Gradle's 512 MB default. It also passes `--add-opens` flags for `java.base` internals that Robolectric's interceptors reflect into.
- `testOptions.unitTests.returnDefaultValues = true` is set globally.

## Versioning Strategy

Version numbers are hardcoded in `app/build.gradle` (`versionCode 1`, `versionName "1.0"`). There is no dynamic versioning script, changelog-driven bump, or semantic-version tooling visible in the build files. The `CHANGELOG.md` file exists at the repo root but is not wired into the build.

## Constraints and Conventions

- All dependency repositories must go through the root `dependencyResolutionManagement`; per-module `repositories { ... }` blocks are rejected by `RepositoriesMode.FAIL_ON_PROJECT_REPOS`.
- Kotlin code targets JVM 1.8 (`jvmTarget = '1.8'`, `sourceCompatibility`/`targetCompatibility = VERSION_1_8`) while the Gradle daemon itself runs on JDK 21.
- AndroidX is mandatory (`android.useAndroidX=true`) and Jetifier is disabled.
- Room database schemas are generated into `app/schemas/...` and committed alongside the code; they are also exposed to instrumented tests via `androidTest.assets.srcDirs += files("$projectDir/schemas")`.
- Lint failures abort the build (`abortOnError true`), and release builds are lint-checked too (`checkReleaseBuilds true`).
- CI intentionally never runs connected/instrumented tests — the workflow comment states they need a device/emulator and are excluded.