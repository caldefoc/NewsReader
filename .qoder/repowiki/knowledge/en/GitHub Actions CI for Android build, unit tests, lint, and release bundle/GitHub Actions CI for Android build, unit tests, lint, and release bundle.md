---
kind: external_dependency
name: GitHub Actions CI for Android build, unit tests, lint, and release bundle
slug: github-actions
category: external_dependency
category_hints:
    - vendor_identity
scope:
    - '**'
---

### GitHub Actions
- Hosted CI platform used by this repo; workflow `.github/workflows/android.yml` runs on `windows-latest` (build + unit-test + lint + debug assemble) and `ubuntu-latest` (release bundle).
- Uses `actions/checkout@v4`, `actions/setup-java@v4` with Temurin JDK 21; no `setup-android` step — relies on the pre-installed Android SDK on the runner image.
- Runs `testDebugUnitTest` (JVM-only; instrumented tests are intentionally excluded), `lintDebug`, `assembleDebug`, and `bundleRelease`.
- Release signing is not performed in CI: keystore properties come from environment variables (`NEWSREADER_KEYSTORE_FILE`, `NEWSREADER_KEY_ALIAS`, etc.) or an untracked `keystore.properties`; missing credentials leave the bundle unsigned but still buildable.