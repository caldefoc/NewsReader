---
kind: business_term
name: Business Glossary
category: business_term
scope:
    - '**'
---

### release-readiness
- Definition：The branch name (`release-readiness`) and associated staged implementation plan (`docs/superpowers/plans/2026-11-13-release-readiness.md`) that tracks the 10-stage effort to bring NewsReader from its original Room v3 / blank-cold-start state to internal and public release readiness. Work accumulates here and is not merged to `main` until complete.
- Aliases：release readiness plan、readiness branch

### Stage 0–9
- Definition：The numbered stages of the release-readiness plan: Stages 0–6 form the internal-release milestone (build/test baseline, crash & first-render, data/date/OPML integrity, preferences & background, notifications, security & storage, target SDK); Stages 7–9 form the public-launch milestone (parser, offline downloads, navigation/search/bulk reading parity). Each stage contains a fixed set of checkbox items gated by both code review and device checks.
- Aliases：stages、milestone stages

### Device-check
- Definition：A verification gate at the end of many plan tasks requiring execution on a physical Android device (or emulator) — e.g. inspecting `adb shell dumpsys jobscheduler`, confirming cold-start rendering, rotation persistence, or dialog recreation. Compilation alone does not satisfy a Device-check; the plan forbids skipping it to make a stage look complete.
- Aliases：device check、device-gated

### MIUI restriction
- Definition：A vendor-specific Android behavior on Xiaomi's MIUI launcher that blocks Espresso's `ActivityScenario` from bringing an Activity to the foreground (the launcher holds focus), causing instrumentation tests to hang. Plain `am start` bypasses it, so manual adb-driven checks remain feasible even when automated UI tests cannot run.
- Aliases：MIUI launcher focus bug
