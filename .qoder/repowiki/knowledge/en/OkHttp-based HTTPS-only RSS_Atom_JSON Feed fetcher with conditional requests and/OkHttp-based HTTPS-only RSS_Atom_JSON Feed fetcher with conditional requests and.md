---
kind: external_dependency
name: OkHttp-based HTTPS-only RSS/Atom/JSON Feed fetcher with conditional requests and bounded retry
slug: okhttp
category: external_dependency
category_hints:
    - sdk_real_api
    - framework_behavior
scope:
    - '**'
---

- Conditional caching uses `If-None-Match` / `If-Modified-Since`; a 304 is surfaced as `FeedResponse.notModified = true` rather than an error.
- Retry policy is explicit: only 429/503 trigger one automatic retry, honouring `Retry-After` (RFC 7231 delta-seconds or HTTP-date) clamped to 10 s default backoff.
- Body reads are capped per content type (feed ≤ 2 MiB, article ≤ 5 MiB) with gzip overhead accounted for before decompression; unknown encodings are rejected.
- Cleartext (`http://`) is blocked in production; only test-injected clients allow it for local server tests.
- Verify exact header names and status-code sets against the current `FeedFetcher.kt` constants if integrating a new transport variant.