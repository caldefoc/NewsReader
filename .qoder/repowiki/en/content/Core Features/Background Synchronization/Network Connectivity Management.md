# Network Connectivity Management

<cite>
**Referenced Files in This Document**
- [NetworkStatus.kt](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [DownloadWorker.kt](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt)
- [SettingsRepository.kt](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt)
- [RssSyncServiceConnectivityTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncServiceConnectivityTest.kt)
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

## Introduction
This document explains how the sync system manages network connectivity, enforces Wi-Fi-only behavior, checks network availability across Android API levels, and degrades gracefully when connectivity is unavailable. It covers:

- Wi-Fi-only mode enforcement at both global and per-feed levels.
- Network availability checks with backward compatibility for legacy Android APIs.
- Distinction between general connectivity and transport type (Wi-Fi vs mobile data).
- Graceful degradation through deferred syncs, retryable outcomes, and WorkManager constraints.
- Monitoring strategies used by UI and background workers.

## Project Structure
The relevant networking logic lives in three main layers:

- Utility layer: a simple online/offline check for UI use.
- Service layer: batch feed synchronization with policy checks.
- Worker layer: explicit article downloads with stricter transport and roaming handling.

```mermaid
graph TB
UI["UI Layer"] --> NetworkStatus["NetworkStatus<br/>Online/offline check"]
UI --> RssSyncService["RssSyncService<br/>Feed sync orchestration"]
UI --> DownloadWorker["DownloadWorker<br/>Article download worker"]
RssSyncService --> SettingsRepository["SettingsRepository<br/>wifiOnly preference"]
DownloadWorker --> SettingsRepository
RssSyncService --> ConnectivityManager["Android ConnectivityManager"]
DownloadWorker --> ConnectivityManager
NetworkStatus --> ConnectivityManager
```

**Diagram sources**
- [NetworkStatus.kt:17-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L17-L30)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [DownloadWorker.kt:53-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L75)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)

**Section sources**
- [NetworkStatus.kt:1-32](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L1-L32)
- [RssSyncService.kt:1-211](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L1-L211)
- [DownloadWorker.kt:1-332](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L1-L332)
- [SettingsRepository.kt:1-143](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L1-L143)

## Core Components
- **NetworkStatus**: Provides a single boolean answer to “is the device online right now.” It deliberately does not enforce Wi-Fi-only policy; it only reports whether a usable connection exists.
- **RssSyncService**: Orchestrates feed synchronization. It first checks general network availability, then applies Wi-Fi-only policy globally and per feed, and finally processes each feed while recording failures.
- **DownloadWorker**: Handles explicit article downloads. It uses WorkManager constraints plus runtime checks to enforce Wi-Fi-only behavior, avoid roaming, and handle transient or permanent errors.
- **SettingsRepository**: Centralizes user preferences, including the `wifiOnly` flag that controls whether background operations should be restricted to unmetered networks.

Key responsibilities:
- Distinguish connectivity from policy.
- Support legacy Android APIs without crashing on older devices.
- Defer work instead of failing loudly when connectivity is missing.
- Record failures so callers can decide retry behavior.

**Section sources**
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)
- [RssSyncService.kt:22-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L22-L80)
- [DownloadWorker.kt:37-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L37-L75)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)

## Architecture Overview
The connectivity architecture separates concerns into three layers:

1. **Policy layer**: Reads user settings (`wifiOnly`) and per-feed flags.
2. **Availability layer**: Checks whether any internet-capable network exists.
3. **Transport layer**: Determines whether the current transport is Wi-Fi, cellular, or roaming.

```mermaid
sequenceDiagram
participant Caller as "Caller"
participant Policy as "SettingsRepository"
participant Availability as "RssSyncService / NetworkStatus"
participant Transport as "ConnectivityManager"
participant Worker as "WorkManager / DownloadWorker"
Caller->>Policy : Read wifiOnly
Caller->>Availability : Check isOnline()
Availability->>Transport : Query active network
Transport-->>Availability : Internet capability result
Availability-->>Caller : Online or offline
alt Offline
Caller->>Worker : Defer or skip operation
else Online
Caller->>Transport : Check transport type
alt Not Wi-Fi and wifiOnly enabled
Caller->>Worker : Defer with Wi-Fi-only restriction
else Allowed
Caller->>Worker : Execute sync/download
end
end
```

**Diagram sources**
- [RssSyncService.kt:40-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L51)
- [DownloadWorker.kt:66-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L66-L75)
- [NetworkStatus.kt:17-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L17-L30)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)

## Detailed Component Analysis

### Wi-Fi-Only Mode Enforcement
Wi-Fi-only mode is enforced at two levels:

- Global setting: If `SettingsRepository.wifiOnly` is true, the entire sync run is skipped unless connected to Wi-Fi.
- Per-feed setting: Individual feeds may also be marked Wi-Fi-only; those feeds are skipped during the batch even if other feeds would proceed.

Behavior:
- If no internet is available, the whole sync is deferred.
- If Wi-Fi-only is enabled and the active transport is not Wi-Fi, the sync is deferred.
- During feed iteration, Wi-Fi-only feeds are skipped when not on Wi-Fi.

```mermaid
flowchart TD
Start(["Start Sync"]) --> CheckOnline["Check general network availability"]
CheckOnline --> |No| DeferNoNetwork["Defer with NO_NETWORK"]
CheckOnline --> |Yes| CheckGlobalWifiOnly["Read global wifiOnly setting"]
CheckGlobalWifiOnly --> |True and not Wi-Fi| DeferWifiOnly["Defer with WIFI_ONLY_RESTRICTED"]
CheckGlobalWifiOnly --> |False or Wi-Fi| IterateFeeds["Iterate feeds"]
IterateFeeds --> FeedWifiOnly{"Feed is Wi-Fi-only?"}
FeedWifiOnly --> |Yes and not Wi-Fi| SkipFeed["Skip this feed"]
FeedWifiOnly --> |No| ProcessFeed["Process feed"]
ProcessFeed --> NextFeed{"More feeds?"}
SkipFeed --> NextFeed
NextFeed --> |Yes| IterateFeeds
NextFeed --> |No| End(["Return sync result"])
```

**Diagram sources**
- [RssSyncService.kt:40-60](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L60)

**Section sources**
- [RssSyncService.kt:40-60](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L60)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)

### Network Availability Checks with API Compatibility Handling
The codebase implements two connectivity checks:

- `NetworkStatus.isOnline`: Used by UI to decide whether to request images or show an offline label. It returns false if the system service is unavailable or if the active network lacks internet capability.
- `RssSyncService.isNetworkAvailable`: Used before starting feed synchronization. It explicitly handles legacy APIs to avoid crashes on older devices.

API compatibility strategy:
- On Android M and above, use `activeNetwork` and `getNetworkCapabilities`.
- On older versions, fall back to deprecated `activeNetworkInfo` and `isConnected`.
- For Wi-Fi detection, modern APIs use `TRANSPORT_WIFI`; legacy APIs use `TYPE_WIFI`.

```mermaid
flowchart TD
Entry(["Connectivity Check"]) --> ApiLevel{"Android version >= M?"}
ApiLevel --> |No| Legacy["Use activeNetworkInfo<br/>and isConnected/isAvailable"]
ApiLevel --> |Yes| Modern["Use activeNetwork<br/>and getNetworkCapabilities"]
Legacy --> LegacyResult{"Connected and available?"}
Modern --> ModernResult{"Has NET_CAPABILITY_INTERNET?"}
LegacyResult --> |No| Offline["Return offline"]
LegacyResult --> |Yes| Online["Return online"]
ModernResult --> |No| Offline
ModernResult --> |Yes| Online
```

**Diagram sources**
- [NetworkStatus.kt:17-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L17-L30)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)

**Section sources**
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)
- [RssSyncService.kt:180-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L180-L209)
- [RssSyncServiceConnectivityTest.kt:22-115](file://app/src/test/java/com/newsreader/service/RssSyncServiceConnectivityTest.kt#L22-L115)

### Connectivity Monitoring Strategies
The repository uses different monitoring approaches depending on the component:

- **UI monitoring**: `NetworkStatus.isOnline` provides a lightweight online/offline signal. It does not register callbacks; it answers the current state when called.
- **Background sync monitoring**: `RssSyncService` checks connectivity synchronously before starting work. If unavailable, it defers rather than failing.
- **Download monitoring**: `DownloadWorker` combines WorkManager constraints with a runtime policy evaluation. It refuses roaming, requires Wi-Fi when configured, and retries when conditions change.

```mermaid
classDiagram
class NetworkStatus {
+isOnline(context) Boolean
}
class RssSyncService {
+syncAllFeeds(context, repository, trigger) SyncResult
-isNetworkAvailable(context) Boolean
-isWifiConnected(context) Boolean
}
class DownloadWorker {
+doWork() Result
-fetch(item, maxBytes) FetchOutcome
}
class DownloadNetworkPolicy {
+evaluate(context, wifiOnly) Decision
}
class SettingsRepository {
+wifiOnly Boolean
}
RssSyncService --> SettingsRepository : "reads wifiOnly"
DownloadWorker --> SettingsRepository : "reads wifiOnly"
DownloadWorker --> DownloadNetworkPolicy : "uses"
NetworkStatus --> RssSyncService : "conceptually similar pattern"
```

**Diagram sources**
- [NetworkStatus.kt:15-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L15-L30)
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [DownloadWorker.kt:53-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L53-L75)
- [DownloadWorker.kt:297-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L330)
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)

**Section sources**
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)
- [RssSyncService.kt:40-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L51)
- [DownloadWorker.kt:66-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L66-L75)
- [DownloadWorker.kt:297-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L330)

### Handling Different Network Types
The system distinguishes between:

- **General connectivity**: Whether the device has an internet-capable network.
- **Transport type**: Whether the active network is Wi-Fi or another transport such as mobile data.
- **Roaming state**: Explicitly rejected for downloads to avoid unexpected charges.

Implementation details:
- General connectivity uses `NET_CAPABILITY_INTERNET` on modern APIs and `isConnected` on legacy APIs.
- Wi-Fi detection uses `TRANSPORT_WIFI` on modern APIs and `TYPE_WIFI` on legacy APIs.
- Roaming is detected using `NET_CAPABILITY_NOT_ROAMING` when available; otherwise, the code avoids refusing all downloads on older devices.

```mermaid
flowchart TD
Start(["Evaluate Download Network"]) --> GetManager["Get ConnectivityManager"]
GetManager --> ApiLevel{"Android version >= M?"}
ApiLevel --> |No| LegacyPath["Legacy path:<br/>activeNetworkInfo.isConnected"]
ApiLevel --> |Yes| ModernPath["Modern path:<br/>activeNetwork + capabilities"]
LegacyPath --> LegacyWifi{"wifiOnly and not TYPE_WIFI?"}
ModernPath --> InternetCap{"has NET_CAPABILITY_INTERNET?"}
InternetCap --> |No| NoNetwork["Decision.NO_NETWORK"]
InternetCap --> |Yes| RoamingCheck{"API >= P and NOT roaming?"}
RoamingCheck --> |No| Roaming["Decision.ROAMING"]
RoamingCheck --> |Yes| WifiCheck{"wifiOnly and not TRANSPORT_WIFI?"}
WifiCheck --> |Yes| NeedsWifi["Decision.NEEDS_WIFI"]
WifiCheck --> |No| Allowed["Decision.ALLOWED"]
LegacyWifi --> |Yes| NeedsWifi
LegacyWifi --> |No| Allowed
```

**Diagram sources**
- [DownloadWorker.kt:300-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L300-L330)

**Section sources**
- [DownloadWorker.kt:297-330](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L297-L330)

### Connection State Changes
The analyzed code does not implement long-running network callback registration. Instead, it performs synchronous connectivity checks at decision points:

- Before starting a sync run.
- Before processing individual feeds.
- At the start of a download worker.

This approach avoids lifecycle complexity and keeps connectivity decisions close to where they matter.

```mermaid
stateDiagram-v2
[*] --> Idle
Idle --> CheckingNetwork : "start sync or download"
CheckingNetwork --> Deferred : "no internet"
CheckingNetwork --> DeferredWifiOnly : "internet but not Wi-Fi and wifiOnly enabled"
CheckingNetwork --> Executing : "allowed"
Deferred --> Idle : "retry later"
DeferredWifiOnly --> Idle : "retry later"
Executing --> Completed : "success"
Executing --> Failed : "error"
Completed --> Idle
Failed --> Idle
```

**Diagram sources**
- [RssSyncService.kt:40-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L51)
- [DownloadWorker.kt:70-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L70-L75)

**Section sources**
- [RssSyncService.kt:40-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L51)
- [DownloadWorker.kt:70-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L70-L75)

### Graceful Degradation When Connectivity Is Unavailable
Graceful degradation is implemented through deferral, retry, and outcome classification:

- **Sync deferral**: If no network is available, the sync returns a deferred result rather than throwing.
- **Wi-Fi-only deferral**: If Wi-Fi-only is enabled and the device is not on Wi-Fi, the sync returns a deferred result with a specific reason.
- **Per-feed skipping**: Wi-Fi-only feeds are skipped during iteration, allowing other feeds to proceed.
- **Download retry**: The worker returns retry results for transient conditions and marks terminal failures for permanent issues.
- **Error classification**: Network-related exceptions are treated as transient where appropriate, while invalid URLs or unsupported responses are permanent.

```mermaid
flowchart TD
Start(["Operation Starts"]) --> Connectivity{"Network available?"}
Connectivity --> |No| Defer["Defer operation"]
Connectivity --> |Yes| Policy{"Policy allows transport?"}
Policy --> |No| Defer
Policy --> |Yes| Execute["Execute operation"]
Execute --> Outcome{"Outcome"}
Outcome --> |Transient| Retry["Retry later"]
Outcome --> |Permanent| Fail["Mark as failed"]
Outcome --> |Success| Complete["Complete successfully"]
Defer --> End(["End"])
Retry --> End
Fail --> End
Complete --> End
```

**Diagram sources**
- [RssSyncService.kt:40-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L51)
- [RssSyncService.kt:140-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L140-L156)
- [DownloadWorker.kt:70-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L70-L75)
- [DownloadWorker.kt:101-117](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L101-L117)

**Section sources**
- [RssSyncService.kt:40-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L51)
- [RssSyncService.kt:140-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L140-L156)
- [DownloadWorker.kt:70-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L70-L75)
- [DownloadWorker.kt:101-117](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L101-L117)

## Dependency Analysis
The connectivity subsystem depends on Android’s `ConnectivityManager`, user preferences, and WorkManager constraints.

```mermaid
graph LR
SettingsRepository["SettingsRepository"] --> RssSyncService["RssSyncService"]
SettingsRepository --> DownloadWorker["DownloadWorker"]
ConnectivityManager["ConnectivityManager"] --> RssSyncService
ConnectivityManager --> DownloadWorker
ConnectivityManager --> NetworkStatus["NetworkStatus"]
WorkManager["WorkManager Constraints"] --> DownloadWorker
```

**Diagram sources**
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)
- [DownloadWorker.kt:272-284](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L272-L284)
- [NetworkStatus.kt:17-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L17-L30)

**Section sources**
- [SettingsRepository.kt:25-26](file://app/src/main/java/com/newsreader/data/prefs/SettingsRepository.kt#L25-L26)
- [RssSyncService.kt:185-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L185-L209)
- [DownloadWorker.kt:272-284](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L272-L284)
- [NetworkStatus.kt:17-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L17-L30)

## Performance Considerations
- Connectivity checks are lightweight and synchronous, avoiding unnecessary listeners.
- Background work uses WorkManager constraints to reduce wakeups on metered networks.
- Feed sync records failures instead of aborting the entire batch, improving resilience.
- Downloads stream content and enforce byte limits to prevent unbounded memory or disk usage.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common scenarios and their expected behavior:

- **Device offline**: Sync defers with a no-network reason; UI can show offline indicators via `NetworkStatus`.
- **Mobile data with Wi-Fi-only enabled**: Sync defers with a Wi-Fi-only restriction; downloads return a retry decision.
- **Roaming**: Downloads refuse to proceed to avoid unexpected charges.
- **Intermittent network errors**: Sync treats network I/O as transient; downloads retry up to a configured limit.
- **Invalid feed URL or unsupported response**: Marked as permanent failure; no retry loop.

Recommended debugging steps:
- Verify `SettingsRepository.wifiOnly` reflects the intended policy.
- Confirm `ConnectivityManager` returns internet capability on the active network.
- Check whether the device is roaming when downloads are refused.
- Inspect sync results for deferred reasons and per-feed failures.

**Section sources**
- [RssSyncService.kt:40-51](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L40-L51)
- [RssSyncService.kt:140-156](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L140-L156)
- [DownloadWorker.kt:70-75](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L70-L75)
- [DownloadWorker.kt:101-117](file://app/src/main/java/com/newsreader/work/DownloadWorker.kt#L101-L117)
- [NetworkStatus.kt:8-30](file://app/src/main/java/com/newsreader/util/NetworkStatus.kt#L8-L30)

## Conclusion
The sync system’s network connectivity management balances correctness, compatibility, and user control:

- Wi-Fi-only mode is enforced both globally and per feed.
- Network availability checks support legacy Android APIs without crashing.
- Connectivity monitoring is performed at decision points rather than through continuous listeners.
- Graceful degradation ensures that missing or restricted connectivity leads to deferral and retry rather than hard failures.
- Downloads add extra safeguards against roaming and metered costs.

This design makes the app resilient across diverse network environments while respecting user preferences and device capabilities.

[No sources needed since this section summarizes without analyzing specific files]