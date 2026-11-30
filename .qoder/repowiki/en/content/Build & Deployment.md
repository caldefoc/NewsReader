# Build & Deployment

<cite>
**Referenced Files in This Document**
- [build.gradle](file://build.gradle)
- [app/build.gradle](file://app/build.gradle)
- [gradle.properties](file://gradle.properties)
- [settings.gradle](file://settings.gradle)
- [.github/workflows/android.yml](file://.github/workflows/android.yml)
- [app/proguard-rules.pro](file://app/proguard-rules.pro)
</cite>

## Table of Contents
1. [Introduction](#introduction)
2. [Project Structure](#project-structure)
3. [Core Components](#core-components)
4. [Architecture Overview](#architecture-overview)
5. [Detailed Component Analysis](#detailed-component-analysis)
6. [Dependency Analysis](#dependency-analysis)
7. [Performance Considerations](#performance-considerations)
8. [Troubleshooting Guide](#troubleshooting-guide)
9. [Conclusion](#conclusion)
10. [Appendices](#appendices)

## Introduction
This document explains how NewsReader is built, optimized, signed, and deployed. It covers Gradle configuration, signing with keystores, ProGuard/R8 rules, CI/CD setup, release build behavior, environment variables, Play Store deployment procedures, and common troubleshooting steps. The goal is to help developers and maintainers produce reproducible debug and release artifacts while keeping secrets safe and builds fast.

## Project Structure
NewsReader is a single-module Android application under the `app` directory. The root project configures shared Gradle plugins and repositories, while the module defines application-specific settings such as SDK versions, signing, build types, linting, and dependencies. A GitHub Actions workflow runs unit tests, lint, debug assembly, and a release bundle verification job.

```mermaid
graph TB
Root["Root Project<br/>build.gradle"] --> Settings["Settings<br/>settings.gradle"]
Root --> AppModule["App Module<br/>app/build.gradle"]
AppModule --> ProGuard["ProGuard Rules<br/>app/proguard-rules.pro"]
Root --> GradleProps["Gradle Properties<br/>gradle.properties"]
CI[".github/workflows/android.yml"] --> AppModule
```

**Diagram sources**
- [build.gradle:1-19](file://build.gradle#L1-L19)
- [settings.gradle:1-18](file://settings.gradle#L1-L18)
- [app/build.gradle:1-179](file://app/build.gradle#L1-L179)
- [app/proguard-rules.pro:1-19](file://app/proguard-rules.pro#L1-L19)
- [.github/workflows/android.yml:1-73](file://.github/workflows/android.yml#L1-L73)

**Section sources**
- [build.gradle:1-19](file://build.gradle#L1-L19)
- [settings.gradle:1-18](file://settings.gradle#L1-L18)
- [app/build.gradle:1-179](file://app/build.gradle#L1-L179)

## Core Components
- Top-level Gradle script: Declares Android Gradle Plugin, Kotlin, and serialization plugin classpaths, plus a clean task.
- App module Gradle script: Defines namespace, SDK targets, default config, test options, signing, build types (release), lint, Java/Kotlin compatibility, build features, Room schema generation, and dependencies.
- Gradle properties: JVM arguments, AndroidX flags, Jetifier setting, and Kotlin code style.
- Settings script: Centralizes repository resolution and includes only the `:app` module.
- CI workflow: Runs Windows-based unit tests and lint for PRs/pushes, then an Ubuntu-based release bundle verification job.
- ProGuard rules: Keeps data model fields and constructors for reflection-based deserialization and preserves OkHttp platform/TLS classes.

Key responsibilities:
- Reproducible builds via centralized repositories and pinned plugin versions.
- Secure signing using environment variables or local untracked keystore properties.
- Optimized release builds with minification and resource shrinking.
- Automated testing and lint checks in CI.

**Section sources**
- [build.gradle:1-19](file://build.gradle#L1-L19)
- [app/build.gradle:1-179](file://app/build.gradle#L1-L179)
- [gradle.properties:1-6](file://gradle.properties#L1-L6)
- [settings.gradle:1-18](file://settings.gradle#L1-L18)
- [.github/workflows/android.yml:1-73](file://.github/workflows/android.yml#L1-L73)
- [app/proguard-rules.pro:1-19](file://app/proguard-rules.pro#L1-L19)

## Architecture Overview
The build pipeline consists of three layers:
- Configuration layer: Root and module Gradle scripts define plugins, repositories, SDKs, and build behaviors.
- Signing and optimization layer: Release builds optionally sign the artifact and run R8/ProGuard with custom rules.
- CI layer: GitHub Actions validates unit tests, lint, debug APK assembly, and release bundle creation.

```mermaid
flowchart TD
Dev["Developer Machine"] --> DebugBuild["Debug Build<br/>assembleDebug"]
Dev --> ReleaseBuild["Release Build<br/>bundleRelease"]
ReleaseBuild --> Sign["Sign with Keystore<br/>Environment or keystore.properties"]
Sign --> Optimize["Minify + Shrink Resources<br/>R8/ProGuard"]
Optimize --> Artifact["Signed Bundle/APK"]
CI["GitHub Actions"] --> UnitTests["testDebugUnitTest"]
CI --> Lint["lintDebug"]
CI --> DebugArtifact["assembleDebug"]
CI --> ReleaseVerify["bundleRelease (no signing)"]
```

**Diagram sources**
- [app/build.gradle:53-73](file://app/build.gradle#L53-L73)
- [.github/workflows/android.yml:41-72](file://.github/workflows/android.yml#L41-L72)

## Detailed Component Analysis

### Gradle Configuration
- Root build script:
  - Declares Android Gradle Plugin and Kotlin/serialization plugins.
  - Uses Google and Maven Central repositories.
  - Provides a clean task that deletes the root build directory.
- Settings script:
  - Restricts dependency resolution to central repositories.
  - Includes only the `:app` module.
- Gradle properties:
  - Sets JVM heap size and encoding.
  - Enables AndroidX and disables Jetifier.
  - Enforces official Kotlin code style.

Best practices:
- Keep plugin versions pinned at the root to ensure consistent builds across environments.
- Avoid adding extra repositories per project; rely on centralized resolution.

**Section sources**
- [build.gradle:1-19](file://build.gradle#L1-L19)
- [settings.gradle:1-18](file://settings.gradle#L1-L18)
- [gradle.properties:1-6](file://gradle.properties#L1-L6)

### Signing Configuration and Keystore Management
Signing is optional and driven by either:
- Environment variables: `NEWSREADER_KEYSTORE_FILE`, `NEWSREADER_KEYSTORE_PASSWORD`, `NEWSREADER_KEY_ALIAS`, `NEWSREADER_KEY_PASSWORD`.
- An untracked `keystore.properties` file at the repository root containing `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`.

Behavior:
- If all four values are present, a `signingConfigs.release` block is created and applied to the release build type.
- If any value is missing, the release build remains unsigned but still compiles successfully.

Security guidance:
- Never commit keystores or passwords.
- Prefer CI secret management for environment variables.
- Use a dedicated keystore for production releases.

```mermaid
flowchart TD
Start(["Start Release Build"]) --> CheckEnv["Check Environment Variables"]
CheckEnv --> HasAll{"All 4 Values Present?"}
HasAll --> |No| NoSign["Skip Signing Config"]
HasAll --> |Yes| LoadProps["Load keystore.properties if Exists"]
LoadProps --> ApplyConfig["Apply signingConfigs.release"]
ApplyConfig --> SignBuild["Sign Release Artifact"]
NoSign --> SkipSign["Proceed Without Signature"]
SignBuild --> End(["Release Artifact Signed"])
SkipSign --> End
```

**Diagram sources**
- [app/build.gradle:9-23](file://app/build.gradle#L9-L23)
- [app/build.gradle:53-73](file://app/build.gradle#L53-L73)

**Section sources**
- [app/build.gradle:9-23](file://app/build.gradle#L9-L23)
- [app/build.gradle:53-73](file://app/build.gradle#L53-L73)

### Release Build Configuration and Optimizations
Release build characteristics:
- Minification enabled.
- Resource shrinking enabled.
- ProGuard/R8 rules applied from the default optimize file and `app/proguard-rules.pro`.
- Lint configured to abort on errors and check release builds, with a baseline file.

Build features:
- View binding enabled.
- Data binding disabled.
- BuildConfig generated.

Compatibility:
- Java 1.8 source/target compatibility.
- Kotlin JVM target set to 1.8.
- Desugaring enabled for modern library APIs.

Room schema generation:
- Schema files are generated into `app/schemas` and included in androidTest assets.

```mermaid
flowchart TD
Start(["Configure Release Build Type"]) --> Minify["Enable Minification"]
Minify --> Shrink["Enable Resource Shrinking"]
Shrink --> ProGuard["Apply ProGuard Rules"]
ProGuard --> Lint["Run Lint on Release Builds"]
Lint --> Features["Enable View Binding and BuildConfig"]
Features --> Compat["Set Java/Kotlin Compatibility"]
Compat --> RoomSchemas["Generate Room Schemas"]
RoomSchemas --> End(["Optimized Release Build"])
```

**Diagram sources**
- [app/build.gradle:64-79](file://app/build.gradle#L64-L79)
- [app/build.gradle:81-99](file://app/build.gradle#L81-L99)

**Section sources**
- [app/build.gradle:64-79](file://app/build.gradle#L64-L79)
- [app/build.gradle:81-99](file://app/build.gradle#L81-L99)

### ProGuard Rules
Rules focus on:
- Keeping data model fields and no-argument constructors for reflective access during deserialization.
- Preserving OkHttp platform adapter classes and suppressing warnings for optional TLS providers.

Guidelines:
- Keep rules narrow to avoid disabling shrinking broadly.
- Add new reflection-sensitive packages explicitly when introducing libraries that use runtime field access.

```mermaid
flowchart TD
Start(["R8/ProGuard Processing"]) --> ModelKeep["Keep com.newsreader.data.model fields and constructors"]
ModelKeep --> OkhttpKeep["Keep okhttp3.internal.platform and suppress TLS provider warnings"]
OkhttpKeep --> Shrink["Shrink Unused Code/Resources"]
Shrink --> Output["Optimized Release Artifact"]
```

**Diagram sources**
- [app/proguard-rules.pro:1-19](file://app/proguard-rules.pro#L1-L19)

**Section sources**
- [app/proguard-rules.pro:1-19](file://app/proguard-rules.pro#L1-L19)

### CI/CD Pipeline Setup
GitHub Actions workflow:
- Triggers on pull requests and pushes.
- Windows job:
  - Checks out code.
  - Sets up JDK 21.
  - Prints Android SDK paths.
  - Runs full unit tests (`testDebugUnitTest`).
  - Runs lint (`lintDebug`).
  - Assembles debug APK (`assembleDebug`).
- Ubuntu job:
  - Depends on the Windows job.
  - Sets up JDK 21.
  - Assembles release bundle (`bundleRelease`) without signing.

Notes:
- Instrumented tests are intentionally not executed in CI because they require a device/emulator.
- The release job verifies configuration and R8 behavior but does not upload artifacts.

```mermaid
sequenceDiagram
participant GH as "GitHub"
participant Win as "Windows Job"
participant Ubu as "Ubuntu Job"
participant Gradle as "Gradle"
GH->>Win : Trigger on PR/Push
Win->>Win : Checkout Repository
Win->>Win : Setup JDK 21
Win->>Gradle : testDebugUnitTest
Win->>Gradle : lintDebug
Win->>Gradle : assembleDebug
GH->>Ubu : Trigger after Windows Job
Ubu->>Ubu : Checkout Repository
Ubu->>Ubu : Setup JDK 21
Ubu->>Gradle : bundleRelease
```

**Diagram sources**
- [.github/workflows/android.yml:1-73](file://.github/workflows/android.yml#L1-L73)

**Section sources**
- [.github/workflows/android.yml:1-73](file://.github/workflows/android.yml#L1-L73)

### Play Store Deployment Procedures
Recommended process:
1. Prepare a production keystore securely.
2. Configure signing via environment variables in your CI secret store or locally via an untracked `keystore.properties`.
3. Generate the release bundle:
   - Locally: `./gradlew bundleRelease`
   - In CI: The workflow already verifies `bundleRelease`; extend it to publish when appropriate.
4. Validate the bundle:
   - Use Android Studio’s Bundle Explorer or `bundletool` to inspect outputs.
5. Upload to Google Play Console:
   - Create a release track.
   - Upload the `.aab` bundle produced by `bundleRelease`.
6. Manage rollout:
   - Use staged rollouts and monitor crash reports and user feedback.

Important:
- Do not commit keystores or passwords.
- Ensure versionCode/versionName are updated before release.
- Confirm lint passes and release optimizations succeed before publishing.

**Section sources**
- [app/build.gradle:28-36](file://app/build.gradle#L28-L36)
- [app/build.gradle:64-73](file://app/build.gradle#L64-L73)
- [.github/workflows/android.yml:55-72](file://.github/workflows/android.yml#L55-L72)

## Dependency Analysis
The build depends on:
- Android Gradle Plugin and Kotlin/serialization plugins declared at the root.
- Central repositories for resolving dependencies.
- CI environment variables for signing (optional).
- Local untracked `keystore.properties` for local development signing.

```mermaid
graph LR
Plugins["Root Plugins<br/>Android Gradle + Kotlin"] --> App["App Module Build"]
Repos["Repositories<br/>Google + Maven Central"] --> App
EnvVars["Environment Variables<br/>Signing Secrets"] --> App
Props["Local keystore.properties<br/>(untracked)"] --> App
CI[".github/workflows/android.yml"] --> App
```

**Diagram sources**
- [build.gradle:1-19](file://build.gradle#L1-L19)
- [settings.gradle:1-18](file://settings.gradle#L1-L18)
- [app/build.gradle:9-23](file://app/build.gradle#L9-L23)
- [.github/workflows/android.yml:1-73](file://.github/workflows/android.yml#L1-L73)

**Section sources**
- [build.gradle:1-19](file://build.gradle#L1-L19)
- [settings.gradle:1-18](file://settings.gradle#L1-L18)
- [app/build.gradle:9-23](file://app/build.gradle#L9-L23)
- [.github/workflows/android.yml:1-73](file://.github/workflows/android.yml#L1-L73)

## Performance Considerations
- JVM memory:
  - Gradle daemon uses 2 GB heap by default; increase if needed for large projects.
  - Robolectric tests allocate up to 2 GB per test JVM due to multiple API images.
- Test configuration:
  - Unit tests include Android resources and return default values where possible.
  - Additional JVM args open internal modules required by Robolectric on JDK 17+.
- Release optimizations:
  - Minification and resource shrinking reduce artifact size.
  - Narrow ProGuard keep rules preserve functionality while maximizing shrinkage.
- Desugaring:
  - Enabled to support newer APIs on older platforms.

Recommendations:
- Run tests with `--stacktrace` in CI to capture detailed failures.
- Cache Gradle dependencies in CI to speed up subsequent runs.
- Monitor R8 logs to refine ProGuard rules and reduce false positives.

**Section sources**
- [gradle.properties:1-6](file://gradle.properties#L1-L6)
- [app/build.gradle:38-51](file://app/build.gradle#L38-L51)
- [app/build.gradle:64-73](file://app/build.gradle#L64-L73)
- [app/build.gradle:81-89](file://app/build.gradle#L81-L89)

## Troubleshooting Guide
Common issues and resolutions:
- Missing signing configuration:
  - Symptom: Release build proceeds without signature.
  - Resolution: Provide all four environment variables or populate `keystore.properties`.
- Robolectric OutOfMemoryError:
  - Symptom: Tests fail with insufficient memory loading API images.
  - Resolution: Increase test JVM heap to 2 GB and ensure JDK 21 is used.
- JDK compatibility:
  - Symptom: AGP or Robolectric fails on older JDKs.
  - Resolution: Use JDK 21 in both local and CI environments.
- Lint failures:
  - Symptom: Build aborts due to lint errors.
  - Resolution: Fix reported issues or update the lint baseline carefully.
- R8/ProGuard crashes:
  - Symptom: Runtime reflection or TLS provider issues in release builds.
  - Resolution: Extend keep rules narrowly for affected packages and add targeted `dontwarn` entries.

CI-specific notes:
- The Windows job runs unit tests and lint; instrumented tests are excluded.
- The Ubuntu job verifies release bundle creation but does not sign or publish.

**Section sources**
- [app/build.gradle:38-51](file://app/build.gradle#L38-L51)
- [app/build.gradle:64-79](file://app/build.gradle#L64-L79)
- [app/proguard-rules.pro:1-19](file://app/proguard-rules.pro#L1-L19)
- [.github/workflows/android.yml:41-72](file://.github/workflows/android.yml#L41-L72)

## Conclusion
NewsReader’s build system emphasizes security, reproducibility, and performance. Signing is decoupled from the repository via environment variables or an untracked properties file. Release builds apply minification and resource shrinking with focused ProGuard rules. CI validates tests, lint, and release bundle creation. Following this guide ensures reliable local and automated builds and smooth Play Store deployments.

## Appendices

### Build Commands Reference
- Clean build artifacts:
  - `./gradlew clean`
- Assemble debug APK:
  - `./gradlew assembleDebug`
- Run unit tests:
  - `./gradlew testDebugUnitTest`
- Run lint:
  - `./gradlew lintDebug`
- Assemble release bundle:
  - `./gradlew bundleRelease`

**Section sources**
- [build.gradle:16-18](file://build.gradle#L16-L18)
- [.github/workflows/android.yml:41-72](file://.github/workflows/android.yml#L41-L72)

### Environment Variables Reference
- `NEWSREADER_KEYSTORE_FILE`: Path to the keystore file.
- `NEWSREADER_KEYSTORE_PASSWORD`: Keystore password.
- `NEWSREADER_KEY_ALIAS`: Key alias inside the keystore.
- `NEWSREADER_KEY_PASSWORD`: Key password.

Fallback:
- Untracked `keystore.properties` with keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.

**Section sources**
- [app/build.gradle:9-23](file://app/build.gradle#L9-L23)