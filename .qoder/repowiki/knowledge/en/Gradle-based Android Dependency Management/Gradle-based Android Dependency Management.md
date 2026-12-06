---
kind: dependency_management
name: Gradle-based Android Dependency Management
category: dependency_management
scope:
    - '**'
source_files:
    - build.gradle
    - settings.gradle
    - app/build.gradle
    - gradle.properties
    - gradle/wrapper/gradle-wrapper.properties
---

## System / Approach

The project is a single-module Android app built with **Gradle** (AGP + Kotlin). There are no language-specific package managers (no `package.json`, `go.mod`, etc.); all third-party libraries are declared as Gradle dependencies.

## Key Files

- `build.gradle` (root) — declares the AGP plugin (`com.android.tools.build:gradle:8.13.0`) and Kotlin compiler/plugin versions centrally via an `ext.kotlin_version = "2.0.21"` variable, plus the `kotlin-serialization` compiler plugin pinned to that same version.
- `settings.gradle` — centralizes repository declarations through `dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS) }`, restricting every subproject to only `google()` and `mavenCentral()`. Plugin resolution additionally includes `gradlePluginPortal()` under `pluginManagement`.
- `app/build.gradle` — the sole module; all runtime/test dependencies live here.
- `gradle/wrapper/gradle-wrapper.properties` — pins Gradle distribution to `gradle-8.13-bin.zip`.
- `gradle.properties` — project-wide flags (`android.useAndroidX=true`, `android.enableJetifier=false`, JVM args).

## Architecture and Conventions

- **Single source of truth for build toolchain**: The root `buildscript` block owns AGP and Kotlin versions; `app/build.gradle` references them via `$kotlin_version` rather than hardcoding the Kotlin version in its own dependency lines.
- **Repository policy enforced at settings level**: `FAIL_ON_PROJECT_REPOS` means any attempt to add a `repositories { ... }` block inside `app/build.gradle` will fail the build. All artifact sources must go through the centralized `google()` + `mavenCentral()` list in `settings.gradle`.
- **No private registry or proxy**: Only public Maven Central and Google Maven are configured. No `.gradle/init.gradle`, no `~/.gradle/init.d/`, no `GRADLE_OPTS` overrides visible in the repo.
- **No vendoring**: Dependencies are resolved from remote repositories at build time; there is no `vendor/` directory or checked-in JARs.
- **Lockfile not committed**: The `.gradle/` directory is gitignored; there is no `gradle.lockfile` or equivalent committed to the repo.
- **Version pinning style**: Every dependency in `app/build.gradle` uses an explicit, fixed version string (e.g. `androidx.core:core-ktx:1.10.1`, `com.squareup.okhttp3:okhttp:4.12.0`, `org.jsoup:jsoup:1.16.1`). No dynamic versions like `+` or ranges are used.
- **Serialization plugin loaded via classpath**: The comment in `app/build.gradle` states the serialization plugin is applied through the root `buildscript` classpath so the plugin resolver stays offline-friendly — the plugin ID is still declared in the module's `plugins {}` block, but the actual binary comes from the root classpath.
- **Signing keys externalized**: Release keystore credentials are read from environment variables (`NEWSREADER_KEYSTORE_FILE`, `NEWSREADER_KEYSTORE_PASSWORD`, `NEWSREADER_KEY_ALIAS`, `NEWSREADER_KEY_PASSWORD`) or an untracked `keystore.properties`; neither file is committed.

## Observed Constraints

- `settings.gradle` enforces `RepositoriesMode.FAIL_ON_PROJECT_REPOS`, which causes the build to abort if any module tries to declare its own `repositories { ... }` block — this is the mechanism that keeps repository configuration centralized.
- The root `buildscript` pins AGP to `8.13.0` and Kotlin to `2.0.21`; the serialization compiler plugin is explicitly tied to the same Kotlin version via `$kotlin_version`.
- `compileSdk` and `targetSdk` are both set to `36` in `app/build.gradle`, and `minSdk` is `21`.
- Test JVM heap is raised to `2g` and `--add-opens` flags are added for Robolectric compatibility on JDK 17+ (see `testOptions.unitTests.all` block).
- Lint is configured to abort on error (`abortOnError true`) with a baseline file (`lint-baseline.xml`) and runs against release builds (`checkReleaseBuilds true`).
- ProGuard/R8 is enabled for the release build type with `proguard-rules.pro`.