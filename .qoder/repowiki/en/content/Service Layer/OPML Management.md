# OPML Management

<cite>
**Referenced Files in This Document**   
- [OpmlManager.kt](file://app/src/main/java/com/newsreader/service/OpmlManager.kt)
- [RssSyncService.kt](file://app/src/main/java/com/newsreader/service/RssSyncService.kt)
- [OpmlManagerExportTest.kt](file://app/src/test/java/com/newsreader/service/OpmlManagerExportTest.kt)
- [OpmlManagerTest.kt](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt)
- [RssSyncServiceImportTest.kt](file://app/src/test/java/com/newsreader/service/RssSyncServiceImportTest.kt)
- [FileDocumentsProvider.kt](file://app/src/test/java/com/newsreader/service/FileDocumentsProvider.kt)
- [OpmlSafDeviceTest.kt](file://app/src/androidTest/java/com/newsreader/ui/OpmlSafDeviceTest.kt)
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
This document explains the OPML import and export functionality in NewsReader. It covers XML parsing, category hierarchy preservation, feed validation, export file generation, Storage Access Framework integration, error recovery for malformed documents, progress reporting, security considerations, and performance optimization for bulk operations. The implementation is centered around a single manager that parses and writes OPML, while tests validate round-trip behavior, SAF usage, and transactional import semantics.

## Project Structure
The OPML feature spans one core service class and several test layers:

- Core logic: `OpmlManager` handles parsing, importing, exporting, and formatting import summaries.
- Sync integration: `RssSyncService` coordinates network sync and uses repository transactions; it is not an OPML importer but provides context for how imported feeds are later synchronized.
- Tests:
  - Unit tests verify OPML parsing, writing, deduplication, validation, truncation, and summary formatting.
  - Export tests verify SAF write semantics, resolver failure propagation, and round-trip import.
  - Device tests verify system picker intents and cross-process provider access.
  - A minimal `ContentProvider` backs resolver tests without requiring a real device.

```mermaid
graph TB
OpmlManager["OpmlManager<br/>parse / import / export"] --> Repository["NewsRepository<br/>feeds, categories, transactions"]
RssSyncService["RssSyncService<br/>syncAllFeeds / syncFeed"] --> Repository
OpmlManagerExportTest["OpmlManagerExportTest<br/>resolver + round trip"] --> OpmlManager
OpmlManagerTest["OpmlManagerTest<br/>parsing, escaping, import rules"] --> OpmlManager
FileDocumentsProvider["FileDocumentsProvider<br/>test ContentProvider"] --> OpmlManagerExportTest
OpmlSafDeviceTest["OpmlSafDeviceTest<br/>system picker + provider"] --> OpmlManager
```

**Diagram sources**
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [OpmlManagerExportTest.kt:34-163](file://app/src/test/java/com/newsreader/service/OpmlManagerExportTest.kt#L34-L163)
- [OpmlManagerTest.kt:28-800](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L28-L800)
- [FileDocumentsProvider.kt:10-74](file://app/src/test/java/com/newsreader/service/FileDocumentsProvider.kt#L10-L74)
- [OpmlSafDeviceTest.kt:28-194](file://app/src/androidTest/java/com/newsreader/ui/OpmlSafDeviceTest.kt#L28-L194)

**Section sources**
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)
- [OpmlManagerExportTest.kt:34-163](file://app/src/test/java/com/newsreader/service/OpmlManagerExportTest.kt#L34-L163)
- [OpmlManagerTest.kt:28-800](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L28-L800)
- [FileDocumentsProvider.kt:10-74](file://app/src/test/java/com/newsreader/service/FileDocumentsProvider.kt#L10-L74)
- [OpmlSafDeviceTest.kt:28-194](file://app/src/androidTest/java/com/newsreader/ui/OpmlSafDeviceTest.kt#L28-L194)

## Core Components
- `OpmlManager`: Pure OPML parser/writer plus import/export orchestration. It exposes:
  - `parseOpml(inputStream)` for namespace-aware XML parsing.
  - `importOpml(context, uri, repository)` to open a content URI stream and apply parsed data.
  - `importOpml(parsed, repository)` to apply an already-parsed document inside a repository transaction.
  - `writeOpml(outputStream, feeds, categories)` to generate OPML 2.0.
  - `exportOpml(context, uri, feeds, categories)` to write through the user-selected document.
  - `formatImportSummary(result)` for human-readable results.
- Data models used by OPML handling:
  - `OpmlFeed`: one outline with an `xmlUrl`, including its category ancestry.
  - `OpmlCategory`: one grouping level with its path.
  - `OpmlImport`: parsed result containing feeds, categories, and truncation flag.
  - `OpmlImportResult`: outcome with imported/skipped/failed counts, failure reasons, and truncation.
- `RssSyncService`: Not an OPML importer, but relevant because imported feeds are later synchronized using this service. It demonstrates transactional persistence, conditional requests, and error classification.

**Section sources**
- [OpmlManager.kt:22-53](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L22-L53)
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)
- [RssSyncService.kt:19-210](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L19-L210)

## Architecture Overview
OPML handling follows a layered flow:

1. UI or settings action selects a document via Android’s system picker.
2. For import, `OpmlManager.importOpml(context, uri, repository)` opens the input stream on an IO dispatcher and delegates to pure parsing.
3. Parsing produces `OpmlImport`, which contains normalized feeds and declared categories.
4. Import applies entries in one repository transaction:
   - Reuses existing categories by name.
   - Creates standalone categories declared by the document.
   - Normalizes and validates URLs.
   - Deduplicates against existing and intra-document URLs.
   - Inserts feeds under the innermost category path.
5. For export, `OpmlManager.exportOpml(context, uri, feeds, categories)` opens the output stream with mode `"wt"` and writes a well-formed OPML 2.0 document.

```mermaid
sequenceDiagram
participant User as "User"
participant Settings as "Settings UI"
participant SAF as "System Picker"
participant Resolver as "ContentResolver"
participant Manager as "OpmlManager"
participant Repo as "NewsRepository"
User->>Settings : "Import OPML"
Settings->>SAF : ACTION_OPEN_DOCUMENT
SAF-->>Settings : Uri
Settings->>Manager : importOpml(context, uri, repository)
Manager->>Resolver : openInputStream(uri)
Resolver-->>Manager : InputStream
Manager->>Manager : parseOpml(inputStream)
Manager->>Repo : withTransaction { applyImport }
Repo-->>Manager : OpmlImportResult
Manager-->>Settings : Result summary
User->>Settings : "Export OPML"
Settings->>SAF : ACTION_CREATE_DOCUMENT
SAF-->>Settings : Uri
Settings->>Manager : exportOpml(context, uri, feeds, categories)
Manager->>Resolver : openOutputStream(uri, "wt")
Resolver-->>Manager : OutputStream
Manager->>Manager : writeOpml(OutputStream, feeds, categories)
Manager-->>Settings : Success or throws
```

**Diagram sources**
- [OpmlManager.kt:72-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L72-L95)
- [OpmlManager.kt:178-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L178-L244)
- [OpmlManager.kt:246-302](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L246-L302)
- [OpmlManager.kt:315-338](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L315-L338)
- [OpmlSafDeviceTest.kt:72-126](file://app/src/androidTest/java/com/newsreader/ui/OpmlSafDeviceTest.kt#L72-L126)

## Detailed Component Analysis

### OPML Parsing and Category Hierarchy Preservation
`OpmlManager.parseOpml` uses a namespace-aware `XmlPullParser`. It maintains an `openOutlines` stack so that closing tags pop only the matching depth. An outline is treated as:

- A feed if it has a non-blank `xmlUrl`.
- A category if it lacks `xmlUrl` and has a non-blank display name.
- A container when exporters include a blank `xmlUrl`; such outlines keep their children categorized.

The parser records:
- Feed metadata: display name, stable title, site URL, feed type, and full category path.
- Declared categories: unique per path, even when repeated at the same nesting level.
- Truncation: stops reading after `MAX_FEEDS` feeds and marks the document truncated.

```mermaid
flowchart TD
Start(["Start parseOpml"]) --> Init["Create namespace-aware XmlPullParser"]
Init --> Loop{"Next event"}
Loop --> |START_TAG outline| ReadAttrs["Read text/title/xmlUrl/htmlUrl/type"]
ReadAttrs --> Classify{"Has non-blank xmlUrl?"}
Classify --> |Yes| AddFeed["Add OpmlFeed with categoryPath"]
Classify --> |No| IsCategory{"Name non-blank?"}
IsCategory --> |Yes| RecordCat["Record OpmlCategory by path"]
IsCategory --> |No| SkipNode["Skip as empty container"]
AddFeed --> Push["Push OutlineLevel"]
RecordCat --> Push
SkipNode --> Push
Push --> NextEvent["Advance parser"]
Loop --> |END_TAG outline| Pop["Pop last OutlineLevel"]
Pop --> Loop
Loop --> |END_DOCUMENT| Build["Build OpmlImport(feeds, categories, truncated)"]
Build --> End(["Return parsed result"])
```

**Diagram sources**
- [OpmlManager.kt:178-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L178-L244)

Key behaviors validated by tests:
- Nested outlines preserve full category paths.
- Sibling feeds after closed feed outlines retain correct parent categories.
- Category stack pops at its own depth only.
- Blank `xmlUrl` on containers is treated as a category.
- Atom and untyped outlines with `xmlUrl` are accepted as feeds.
- Namespace-aware documents are supported.
- Duplicate category names at the same path are deduplicated.
- Truncation occurs exactly at `MAX_FEEDS`.

**Section sources**
- [OpmlManager.kt:178-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L178-L244)
- [OpmlManagerTest.kt:70-295](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L70-L295)

### Import Validation, Deduplication, and Transactional Persistence
`OpmlManager.importOpml` wraps application of parsed data in a repository transaction. Before inserting:

- Existing categories are loaded into a name-to-ID map.
- Existing feed URLs are converted to deduplication keys; legacy/malformed rows are tolerated so they do not block valid imports.
- Standalone categories declared by the document are created first, bounded by `MAX_FEEDS`.
- Each feed is normalized and validated:
  - Invalid URLs produce a failure reason.
  - Duplicate URLs (existing or within the document) are skipped.
  - Valid feeds are inserted under the innermost category path.
- Stable feed names and display names are separated.

```mermaid
flowchart TD
Start(["applyImport(parsed, repository)"]) --> LoadState["Load existing categories and feed dedup keys"]
LoadState --> CreateCats["Create standalone categories up to MAX_FEEDS"]
CreateCats --> IterateFeeds["Iterate parsed feeds"]
IterateFeeds --> Normalize["Normalize URL"]
Normalize --> Valid{"URL valid?"}
Valid --> |No| Fail["Record failure reason"]
Valid --> |Yes| Dup{"Already known?"}
Dup --> |Yes| Skip["Increment skipped count"]
Dup --> |No| ResolveCat["Resolve or create category by innermost path"]
ResolveCat --> Insert["Insert Feed with stable name and optional displayName"]
Insert --> Count["Increment imported count"]
Fail --> IterateFeeds
Skip --> IterateFeeds
Count --> IterateFeeds
IterateFeeds --> Done(["Return OpmlImportResult"])
```

**Diagram sources**
- [OpmlManager.kt:92-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L92-L176)

Important properties verified by tests:
- Normalization ignores case, port normalization, trailing slashes, and fragments for deduplication.
- Query parameter order and fetch-slash identity are preserved where meaningful.
- Hostless, unsafe, and malformed addresses fail without leaking secrets from the original URL.
- Duplicates across existing database rows and within one document are both handled.
- Credentialed endpoints remain distinct feeds.
- Existing categories are reused rather than duplicated.
- Empty categories declared by the document survive import.
- Truncation is reported when either feeds or categories hit the bound.

**Section sources**
- [OpmlManager.kt:92-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L92-L176)
- [OpmlManagerTest.kt:433-727](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L433-L727)

### OPML Export and SAF Integration
Export writes OPML 2.0 through `XmlSerializer`. It:

- Starts a UTF-8 document with version `2.0`.
- Writes a `<head>` section with title and creation date.
- Writes a `<body>` section with category outlines.
- Emits uncategorized feeds directly under `<body>`.
- Escapes all attribute values safely.
- Uses `openOutputStream(uri, "wt")` so the system picker controls the destination.

```mermaid
classDiagram
class OpmlManager {
+parseOpml(inputStream) OpmlImport
+importOpml(context, uri, repository) OpmlImportResult
+importOpml(parsed, repository) OpmlImportResult
+writeOpml(outputStream, feeds, categories) void
+exportOpml(context, uri, feeds, categories) void
+formatImportSummary(result) String
}
class OpmlFeed {
+String name
+String url
+String? title
+String? siteUrl
+String? feedType
+String[] categoryPath
}
class OpmlCategory {
+String name
+String[] path
}
class OpmlImport {
+OpmlFeed[] feeds
+OpmlCategory[] categories
+Boolean truncated
}
class OpmlImportResult {
+Int imported
+Int skipped
+Int failed
+String[] failures
+Boolean truncated
}
OpmlManager --> OpmlFeed : "parses / exports"
OpmlManager --> OpmlCategory : "parses / exports"
OpmlManager --> OpmlImport : "produces"
OpmlManager --> OpmlImportResult : "returns"
```

**Diagram sources**
- [OpmlManager.kt:22-53](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L22-L53)
- [OpmlManager.kt:246-338](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L246-L338)

SAF behavior validated by tests:
- Export writes through the resolver and can be re-imported.
- Null streams and open/write/close failures propagate as exceptions.
- No documents are deleted during export failures.
- Cancellation propagates as `CancellationException`.
- Device tests confirm that export/import open the system pickers and work with a real cross-process provider.

**Section sources**
- [OpmlManager.kt:246-338](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L246-L338)
- [OpmlManagerExportTest.kt:34-163](file://app/src/test/java/com/newsreader/service/OpmlManagerExportTest.kt#L34-L163)
- [FileDocumentsProvider.kt:10-74](file://app/src/test/java/com/newsreader/service/FileDocumentsProvider.kt#L10-L74)
- [OpmlSafDeviceTest.kt:40-126](file://app/src/androidTest/java/com/newsreader/ui/OpmlSafDeviceTest.kt#L40-L126)

### XML Escaping and Round-Trip Safety
The serializer escapes every attribute value, preventing raw markup or unescaped ampersands from corrupting the document. Tests assert:

- Ampersands become `&amp;`.
- Quotes and angle brackets do not leak raw.
- Special characters and non-ASCII names round-trip correctly.
- The exported document remains parseable and preserves feed names and URLs.

**Section sources**
- [OpmlManager.kt:246-313](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L246-L313)
- [OpmlManagerTest.kt:297-348](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L297-L348)

### Error Recovery and Progress Reporting
- Malformed or invalid URLs are recorded as failures without creating categories or feeds.
- Legacy/malformed stored URLs are ignored during dedup key computation so they do not block valid imports.
- Truncation is reported when either feeds or categories exceed `MAX_FEEDS`.
- `formatImportSummary` returns a concise message including imported/skipped/failed counts, truncation note, and the first failure reason.

For large operations:
- Parsing and I/O run on `Dispatchers.IO`.
- Import applies changes in one repository transaction.
- The parser stops early once the cap is reached, avoiding unnecessary work.
- The caller receives a structured result instead of swallowing errors.

**Section sources**
- [OpmlManager.kt:55-62](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L62)
- [OpmlManager.kt:92-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L92-L176)
- [OpmlManager.kt:178-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L178-L244)
- [OpmlManager.kt:315-324](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L315-L324)
- [OpmlManagerTest.kt:271-295](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L271-L295)
- [OpmlManagerTest.kt:497-527](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L497-L527)
- [OpmlManagerTest.kt:701-727](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L701-L727)

### Security Considerations for File Operations
- Export never chooses a path or deletes files; it relies entirely on the URI provided by the system picker.
- Open/write/close failures are thrown so callers cannot report success for a failed export.
- Import rejects unsafe or malformed URLs and avoids leaking secret query parameters in failure messages.
- Export attributes are escaped by the serializer, preventing XML injection.
- SAF mode `"wt"` truncates the target document atomically through the provider, and tests verify no unintended deletions occur.

**Section sources**
- [OpmlManager.kt:315-338](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L315-L338)
- [OpmlManagerTest.kt:497-508](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L497-L508)
- [OpmlManagerExportTest.kt:88-151](file://app/src/test/java/com/newsreader/service/OpmlManagerExportTest.kt#L88-L151)
- [FileDocumentsProvider.kt:33-49](file://app/src/test/java/com/newsreader/service/FileDocumentsProvider.kt#L33-L49)

### Performance Optimization for Bulk Feed Imports
- Hard cap `MAX_FEEDS` prevents unbounded growth from a single document.
- Parsing stops early after the cap and sets `truncated`.
- Category creation and feed insertion share a reuse map, reducing redundant inserts.
- All import mutations happen in one repository transaction, minimizing commit overhead.
- Import does not perform network fetches; validation is limited to URL normalization/deduplication.

For subsequent synchronization of imported feeds, `RssSyncService` uses conditional requests and batch tracking:

- Network availability and Wi-Fi-only restrictions are checked before syncing.
- Per-feed sync updates validators, persists articles, and records sync metadata inside transactions.
- Failures are classified as transient or permanent and recorded separately.

```mermaid
sequenceDiagram
participant Service as "RssSyncService"
participant Parser as "RssParser"
participant Repo as "NewsRepository"
Service->>Service : check network and Wi-Fi policy
Service->>Repo : getAllFeedsSync()
loop For each feed
Service->>Parser : parseFeed(url, id)
alt 304 Not Modified
Parser-->>Service : lastFetch with notModified
Service->>Repo : updateFeedValidators(id, etag, lastModified)
else New or changed document
Parser-->>Service : parsedFeed + articles
Service->>Repo : withTransaction { upsert articles + update metadata }
end
end
Service-->>Caller : SyncResult with inserted IDs, failures, attempted count
```

**Diagram sources**
- [RssSyncService.kt:34-80](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L80)
- [RssSyncService.kt:87-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L87-L157)

**Section sources**
- [OpmlManager.kt:55-62](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L62)
- [OpmlManager.kt:92-176](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L92-L176)
- [OpmlManager.kt:178-244](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L178-L244)
- [RssSyncService.kt:34-157](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L34-L157)
- [RssSyncServiceImportTest.kt:78-233](file://app/src/test/java/com/newsreader/service/RssSyncServiceImportTest.kt#L78-L233)

## Dependency Analysis
- `OpmlManager` depends on:
  - Android `Context` and `Uri` for SAF I/O.
  - `NewsRepository` for categories, feeds, and transactions.
  - `FeedUrlPolicy` for normalization and deduplication.
  - `XmlPullParserFactory` and `XmlSerializer` for safe XML processing.
- `RssSyncService` depends on:
  - `RssParser` for feed fetching and parsing.
  - `NewsRepository` for article and feed persistence.
  - `ConnectivityManager` for network checks.
- Tests depend on:
  - Robolectric and Room for in-memory testing.
  - `FileDocumentsProvider` for resolver-backed file semantics.
  - Instrumentation-based device tests for system picker behavior.

```mermaid
graph LR
OpmlManager --> NewsRepository
OpmlManager --> FeedUrlPolicy
OpmlManager --> XmlPull
OpmlManager --> XmlSerializer
RssSyncService --> RssParser
RssSyncService --> NewsRepository
RssSyncService --> ConnectivityManager
OpmlManagerExportTest --> FileDocumentsProvider
OpmlSafDeviceTest --> SystemPicker["Android System Picker"]
```

**Diagram sources**
- [OpmlManager.kt:1-21](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L1-L21)
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)
- [RssSyncService.kt:1-18](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L1-L18)
- [RssSyncService.kt:180-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L180-L209)
- [OpmlManagerExportTest.kt:34-163](file://app/src/test/java/com/newsreader/service/OpmlManagerExportTest.kt#L34-L163)
- [FileDocumentsProvider.kt:10-74](file://app/src/test/java/com/newsreader/service/FileDocumentsProvider.kt#L10-L74)
- [OpmlSafDeviceTest.kt:72-126](file://app/src/androidTest/java/com/newsreader/ui/OpmlSafDeviceTest.kt#L72-L126)

**Section sources**
- [OpmlManager.kt:1-21](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L1-L21)
- [OpmlManager.kt:55-342](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L55-L342)
- [RssSyncService.kt:1-18](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L1-L18)
- [RssSyncService.kt:180-209](file://app/src/main/java/com/newsreader/service/RssSyncService.kt#L180-L209)
- [OpmlManagerExportTest.kt:34-163](file://app/src/test/java/com/newsreader/service/OpmlManagerExportTest.kt#L34-L163)
- [FileDocumentsProvider.kt:10-74](file://app/src/test/java/com/newsreader/service/FileDocumentsProvider.kt#L10-L74)
- [OpmlSafDeviceTest.kt:72-126](file://app/src/androidTest/java/com/newsreader/ui/OpmlSafDeviceTest.kt#L72-L126)

## Performance Considerations
- Use the hard cap `MAX_FEEDS` to prevent memory and database pressure from malicious or oversized OPML files.
- Prefer `parseOpml` followed by `importOpml(parsed, repository)` when you already have an `InputStream`, to separate I/O from business logic.
- Batch multiple imports into one repository transaction when possible; the current design already wraps a single document import in a transaction.
- Avoid synchronous blocking calls on the main thread; the manager runs parsing and I/O on `Dispatchers.IO`.
- For large feed collections, rely on deduplication and category reuse to minimize redundant inserts.
- When synchronizing imported feeds, use `RssSyncService.syncAllFeeds` to benefit from conditional requests and per-feed error classification.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and their expected behavior:

- Cannot open selected OPML file:
  - Import throws an exception when the content resolver cannot open the input stream.
  - Verify the URI is valid and the user granted access.
- Export fails:
  - Null stream, open failure, write failure, or close failure all propagate as exceptions.
  - No documents are deleted during these failures.
- Imported feed URL rejected:
  - Invalid, hostless, unsafe, or malformed URLs are counted as failures.
  - Failure messages avoid leaking sensitive query parameters.
- Duplicate feeds:
  - Existing or repeated URLs are skipped; check the skipped count in the result.
- Categories not created:
  - Only non-blank category names without `xmlUrl` are treated as categories.
  - Standalone categories are created before feeds; ensure the document declares them.
- Truncation warning:
  - If more than `MAX_FEEDS` feeds or categories exist, the operation stops early and reports truncation.
- First import silence:
  - During sync, initial periodic imports may not post notifications; this is controlled by sync logic, not OPML import.

**Section sources**
- [OpmlManager.kt:72-95](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L72-L95)
- [OpmlManager.kt:315-338](file://app/src/main/java/com/newsreader/service/OpmlManager.kt#L315-L338)
- [OpmlManagerTest.kt:497-527](file://app/src/test/java/com/newsreader/service/OpmlManagerTest.kt#L497-L527)
- [OpmlManagerExportTest.kt:88-151](file://app/src/test/java/com/newsreader/service/OpmlManagerExportTest.kt#L88-L151)
- [RssSyncServiceImportTest.kt:112-158](file://app/src/test/java/com/newsreader/service/RssSyncServiceImportTest.kt#L112-L158)

## Conclusion
NewsReader’s OPML management provides a robust, secure, and test-covered pipeline for importing and exporting feed subscriptions. Parsing preserves category hierarchy and tolerates real-world exporter quirks. Import validates and normalizes URLs, deduplicates entries, and persists everything in a single transaction. Export generates well-formed OPML 2.0 through SAF, ensuring the app never chooses or deletes files on its own. Tests cover edge cases, error propagation, truncation, escaping, and system picker behavior, making the feature suitable for bulk operations while remaining safe and predictable.

[No sources needed since this section summarizes without analyzing specific files]