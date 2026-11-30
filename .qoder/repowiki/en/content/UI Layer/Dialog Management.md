# Dialog Management

<cite>
**Referenced Files in This Document**
- [DialogMutationViewModel.kt](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt)
- [AddFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt)
- [EditFeedDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt)
- [AddCategoryDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt)
- [EditCategoryDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt)
- [dialog_add_feed.xml](file://app/src/main/res/layout/dialog_add_feed.xml)
- [dialog_add_category.xml](file://app/src/main/res/layout/dialog_add_category.xml)
- [FeedUrlPolicy.kt](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt)
- [RssSyncWorker.kt](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt)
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
This document explains NewsReader’s dialog management system for feeds and categories. It focuses on:
- The shared `DialogMutationViewModel` architecture used to coordinate state across dialog lifecycles.
- Feed dialogs: `AddFeedDialog` and `EditFeedDialog`, including URL validation, feed type detection, per-feed settings, and background sync coordination.
- Category dialogs: `AddCategoryDialog` and `EditCategoryDialog`, including category creation, editing, and deletion.
- Input validation, error handling, data binding patterns, dialog recreation handling, keyboard management, and accessibility considerations.

The goal is to make the dialog layer understandable for both developers and maintainers while preserving implementation details that affect correctness during configuration changes and process death.

## Project Structure
The dialog-related code lives under `ui.dialog`. Each dialog is a `DialogFragment` backed by an XML layout. Shared mutation logic is centralized in `DialogMutationViewModel`. Feed URL normalization and validation are delegated to `FeedUrlPolicy`. Long-running feed addition flows use `RssSyncWorker` through WorkManager.

```mermaid
graph TB
subgraph "UI Layer"
AddFeed["AddFeedDialog"]
EditFeed["EditFeedDialog"]
AddCategory["AddCategoryDialog"]
EditCategory["EditCategoryDialog"]
end
subgraph "State Layer"
MutationVM["DialogMutationViewModel"]
end
subgraph "Data & Services"
Repo["Repository (injected via application)"]
Policy["FeedUrlPolicy"]
Worker["RssSyncWorker"]
end
AddFeed --> Policy
AddFeed --> Worker
EditFeed --> MutationVM
AddCategory --> MutationVM
EditCategory --> MutationVM
MutationVM --> Repo
Worker --> Repo
```

**Diagram sources**
- [AddFeedDialog.kt:36-376](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L376)
- [EditFeedDialog.kt:32-343](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L343)
- [AddCategoryDialog.kt:21-158](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L158)
- [EditCategoryDialog.kt:25-251](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L251)
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)
- [FeedUrlPolicy.kt:6-56](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L56)
- [RssSyncWorker.kt:35-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L228)

**Section sources**
- [AddFeedDialog.kt:36-376](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L376)
- [EditFeedDialog.kt:32-343](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L343)
- [AddCategoryDialog.kt:21-158](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L158)
- [EditCategoryDialog.kt:25-251](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L251)
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)
- [FeedUrlPolicy.kt:6-56](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L56)
- [RssSyncWorker.kt:35-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L228)

## Core Components
- `DialogMutationViewModel`: A lifecycle-aware view model that wraps repository mutations with operation IDs. It deduplicates concurrent operations using `Deferred` and exposes constants for operation types.
- `AddFeedDialog`: Adds a new feed, validates input, enqueues a WorkManager job, observes its progress, and returns the created feed ID to the parent fragment.
- `EditFeedDialog`: Edits or deletes an existing feed, reuses the same feed form as add, and reports success or failure back to the parent fragment.
- `AddCategoryDialog`: Creates a new category and returns its ID.
- `EditCategoryDialog`: Edits or deletes an existing category and returns the updated/deleted category ID.
- `FeedUrlPolicy`: Centralizes URL parsing, normalization, duplicate-key computation, and fetch policy checks.
- `RssSyncWorker`: Executes feed synchronization and adds new feeds; it persists the feed before fetching so UI can track completion even if parsing fails.

Key responsibilities:
- Validation: Name fields, URL format, and network constraints.
- State preservation: Pending work IDs, pending operations, selected category, and entity presence.
- Result delivery: Fragment result API with explicit keys and extras.
- Error presentation: Inline field errors for URL issues, toast messages for other failures.

**Section sources**
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)
- [AddFeedDialog.kt:36-376](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L376)
- [EditFeedDialog.kt:32-343](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L343)
- [AddCategoryDialog.kt:21-158](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L158)
- [EditCategoryDialog.kt:25-251](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L251)
- [FeedUrlPolicy.kt:6-56](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L56)
- [RssSyncWorker.kt:35-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L228)

## Architecture Overview
The dialog layer follows a layered approach:
- UI fragments own user interaction and local state.
- `DialogMutationViewModel` centralizes asynchronous repository mutations and deduplicates them by operation ID.
- Feed addition uses WorkManager to decouple UI from long-running network and parsing tasks.
- URL validation is centralized in `FeedUrlPolicy`, ensuring consistent behavior across add/edit flows.

```mermaid
sequenceDiagram
participant User as "User"
participant AddFeed as "AddFeedDialog"
participant Policy as "FeedUrlPolicy"
participant Repo as "Repository"
participant WM as "WorkManager"
participant Worker as "RssSyncWorker"
User->>AddFeed : Enter name, display name, URL, options
AddFeed->>Policy : Normalize URL
Policy-->>AddFeed : Normalized URL or invalid URL exception
AddFeed->>Repo : Validate feed URL
AddFeed->>WM : Enqueue unique work with request ID
WM->>Worker : Execute add-feed task
Worker->>Repo : Insert feed for add request
Worker-->>WM : Progress with feed ID
WM-->>AddFeed : WorkInfo updates
AddFeed->>AddFeed : Complete save and return feed ID
```

**Diagram sources**
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)
- [FeedUrlPolicy.kt:6-56](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L56)
- [RssSyncWorker.kt:171-207](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L207)

## Detailed Component Analysis

### DialogMutationViewModel
`DialogMutationViewModel` provides typed mutation methods wrapped in `Deferred<T>` and keyed by UUIDs. It maintains an internal map of active operations to prevent duplicate execution when the UI recreates. Methods include:
- `addCategory(operationId, name)`
- `updateCategory(operationId, category)`
- `deleteCategory(operationId, categoryId)`
- `updateFeed(operationId, feed)`
- `deleteFeed(operationId, feedId)`
- `clearOperation(operationId)`
- `cancelOperation(operationId)`

It also defines string constants for operation types used by dialogs to resume pending operations after recreation.

```mermaid
classDiagram
class DialogMutationViewModel {
-repository
-operations : Map<UUID, Deferred<*>>
+addCategory(operationId, name) Deferred<Long>
+updateCategory(operationId, category) Deferred<Unit>
+deleteCategory(operationId, categoryId) Deferred<Unit>
+updateFeed(operationId, feed) Deferred<Unit>
+deleteFeed(operationId, feedId) Deferred<Unit>
+clearOperation(operationId) void
+cancelOperation(operationId) void
<<constants>> ADD_CATEGORY
<<constants>> UPDATE_CATEGORY
<<constants>> DELETE_CATEGORY
<<constants>> UPDATE_FEED
<<constants>> DELETE_FEED
}
```

**Diagram sources**
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)

**Section sources**
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)

### AddFeedDialog
Responsibilities:
- Inflate the feed form layout and bind controls.
- Load categories into a spinner and preserve selection across recreation.
- Validate name and URL; show inline errors for invalid URLs and toasts for missing names.
- Enqueue a WorkManager job with a unique request ID.
- Observe WorkManager progress and handle completion, cancellation, or failure.
- Recover pruned work if the observer is lost.
- Return the created feed ID via fragment result.

Input validation and error handling:
- URL normalization via `FeedUrlPolicy.normalize`; exceptions set `urlEdit.error`.
- Name blank check shows a toast.
- Duplicate feed URL and fetch exceptions are surfaced as inline URL errors or toasts.

Per-feed settings:
- Retrieve full text, download all pictures, and Wi-Fi only flags are captured from checkboxes and persisted with the feed.

Keyboard and recreation handling:
- Soft input mode is set to adjust the dialog window around the IME.
- Pending work ID, enqueue completion flag, and selected category ID are saved/restored.
- Positive button is disabled while work is pending.

```mermaid
flowchart TD
Start(["Save Feed"]) --> ValidateName["Check name not blank"]
ValidateName --> |Blank| ToastName["Show 'name required' toast"]
ValidateName --> NormalizeURL["Normalize URL via FeedUrlPolicy"]
NormalizeURL --> URLValid{"URL valid?"}
URLValid --> |No| SetURLError["Set urlEdit.error"]
URLValid --> |Yes| EnqueueWork["Enqueue WorkManager job with request ID"]
EnqueueWork --> ObserveWork["Observe WorkInfo"]
ObserveWork --> WorkDone{"Work completed?"}
WorkDone --> |Yes| CompleteSave["Complete save and return feed ID"]
WorkDone --> |No| HandleError["Handle error or recovery"]
HandleError --> ShowToast["Show toast or inline error"]
ShowToast --> End(["End"])
CompleteSave --> End
```

**Diagram sources**
- [AddFeedDialog.kt:151-239](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L151-L239)
- [AddFeedDialog.kt:241-347](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L241-L347)
- [FeedUrlPolicy.kt:6-56](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L56)

**Section sources**
- [AddFeedDialog.kt:36-376](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L376)
- [dialog_add_feed.xml:1-108](file://app/src/main/res/layout/dialog_add_feed.xml#L1-L108)
- [FeedUrlPolicy.kt:6-56](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L56)
- [RssSyncWorker.kt:171-207](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L171-L207)

### EditFeedDialog
Responsibilities:
- Load the current feed and populate the form.
- Load categories and restore the selected category after recreation.
- Validate name and URL similarly to add flow.
- Update or delete the feed using `DialogMutationViewModel`.
- Report success or failure via fragment result.

Recreation handling:
- Saves pending operation type and operation ID.
- Resumes update or delete operation after restoration.
- Dismisses itself if the target feed is missing.

```mermaid
sequenceDiagram
participant UI as "EditFeedDialog"
participant VM as "DialogMutationViewModel"
participant Repo as "Repository"
UI->>Repo : Load feed by ID
Repo-->>UI : Feed or null
UI->>UI : Populate form and category spinner
UI->>VM : updateFeed(operationId, updatedFeed)
VM-->>UI : Deferred<Unit>
UI->>UI : Await completion or error
UI-->>Parent : Fragment result with feed ID and deleted flag
```

**Diagram sources**
- [EditFeedDialog.kt:124-178](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L124-L178)
- [EditFeedDialog.kt:188-226](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L188-L226)
- [DialogMutationViewModel.kt:32-34](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L32-L34)

**Section sources**
- [EditFeedDialog.kt:32-343](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L343)
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)

### AddCategoryDialog
Responsibilities:
- Validate category name is not empty.
- Create a category via `DialogMutationViewModel.addCategory`.
- Return the created category ID via fragment result.

Validation and error handling:
- Empty name shows a toast.
- Save failures show a toast with error message.

Recreation handling:
- Saves and restores pending operation ID.
- Re-enqueues the operation after restoration.

```mermaid
flowchart TD
Start(["Add Category"]) --> ValidateName["Check name not empty"]
ValidateName --> |Empty| ToastName["Show 'category name required' toast"]
ValidateName --> |Not Empty| Mutate["Call mutations.addCategory(operationId, name)"]
Mutate --> Success{"Success?"}
Success --> |Yes| Complete["Return category ID and dismiss"]
Success --> |No| ShowError["Show toast with error"]
ShowError --> End(["End"])
Complete --> End
```

**Diagram sources**
- [AddCategoryDialog.kt:72-108](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L72-L108)
- [DialogMutationViewModel.kt:18-22](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L18-L22)

**Section sources**
- [AddCategoryDialog.kt:21-158](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L158)
- [dialog_add_category.xml:1-22](file://app/src/main/res/layout/dialog_add_category.xml#L1-L22)
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)

### EditCategoryDialog
Responsibilities:
- Load the current category and populate the name field.
- Update or delete the category via `DialogMutationViewModel`.
- Report success or failure via fragment result.

Recreation handling:
- Saves pending operation type and ID.
- Resumes update or delete after restoration.
- Dismisses itself if the target category is missing.

```mermaid
sequenceDiagram
participant UI as "EditCategoryDialog"
participant VM as "DialogMutationViewModel"
participant Repo as "Repository"
UI->>Repo : Load category by ID
Repo-->>UI : Category or null
UI->>UI : Populate form
UI->>VM : updateCategory(operationId, updatedCategory)
VM-->>UI : Deferred<Unit>
UI->>UI : Await completion or error
UI-->>Parent : Fragment result with category ID and deleted flag
```

**Diagram sources**
- [EditCategoryDialog.kt:90-111](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L90-L111)
- [EditCategoryDialog.kt:121-140](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L121-L140)
- [DialogMutationViewModel.kt:24-30](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L24-L30)

**Section sources**
- [EditCategoryDialog.kt:25-251](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L251)
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)

### Feed URL Validation and Type Detection
`FeedUrlPolicy` centralizes:
- Normalization: canonical HTTP URL spelling.
- Deduplication key: removes trailing slash outside query parameters.
- Parsing: strict validation rejecting whitespace, control characters, backslashes, and malformed hosts.
- Fetch policy: ensures HTTPS for fetches unless explicitly allowed in tests.

In dialogs:
- `AddFeedDialog` and `EditFeedDialog` call `FeedUrlPolicy.normalize` and catch `FeedFetchException` to set inline URL errors.
- `AddFeedDialog` additionally calls repository-level URL validation before enqueueing work.

Note on feed type detection:
- The dialogs do not detect feed type directly; they persist per-feed settings such as retrieve full text, download all pictures, and Wi-Fi only. Actual parsing and type resolution occur later in the sync pipeline.

**Section sources**
- [FeedUrlPolicy.kt:6-56](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L56)
- [AddFeedDialog.kt:175-202](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L175-L202)
- [EditFeedDialog.kt:188-214](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L188-L214)

### Per-Feed Settings Configuration
The feed form includes:
- Name and display name.
- URL.
- Category selection.
- Retrieve full text checkbox.
- Download all pictures checkbox (hidden in UI but persisted).
- Wi-Fi only checkbox.

These values are captured from the UI and stored with the feed entity. The hidden picture download option remains part of the data model for future consumers.

**Section sources**
- [dialog_add_feed.xml:15-103](file://app/src/main/res/layout/dialog_add_feed.xml#L15-L103)
- [AddFeedDialog.kt:193-201](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L193-L201)
- [EditFeedDialog.kt:206-214](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L206-L214)

## Dependency Analysis
The dialog components depend on:
- Repository for reading categories and feeds, and writing mutations.
- `FeedUrlPolicy` for URL normalization and validation.
- `RssSyncWorker` for background feed addition and synchronization.
- `DialogMutationViewModel` for deduplicated asynchronous mutations.

```mermaid
graph LR
AddFeed["AddFeedDialog"] --> Policy["FeedUrlPolicy"]
AddFeed --> Worker["RssSyncWorker"]
EditFeed["EditFeedDialog"] --> MutationVM["DialogMutationViewModel"]
AddCategory["AddCategoryDialog"] --> MutationVM
EditCategory["EditCategoryDialog"] --> MutationVM
MutationVM --> Repo["Repository"]
Worker --> Repo
```

**Diagram sources**
- [AddFeedDialog.kt:36-376](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L376)
- [EditFeedDialog.kt:32-343](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L343)
- [AddCategoryDialog.kt:21-158](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L158)
- [EditCategoryDialog.kt:25-251](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L251)
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)
- [FeedUrlPolicy.kt:6-56](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L56)
- [RssSyncWorker.kt:35-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L228)

**Section sources**
- [AddFeedDialog.kt:36-376](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L36-L376)
- [EditFeedDialog.kt:32-343](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L32-L343)
- [AddCategoryDialog.kt:21-158](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L158)
- [EditCategoryDialog.kt:25-251](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L251)
- [DialogMutationViewModel.kt:13-64](file://app/src/main/java/com/newsreader/ui/dialog/DialogMutationViewModel.kt#L13-L64)
- [FeedUrlPolicy.kt:6-56](file://app/src/main/java/com/newsreader/data/remote/FeedUrlPolicy.kt#L6-L56)
- [RssSyncWorker.kt:35-228](file://app/src/main/java/com/newsreader/service/RssSyncWorker.kt#L35-L228)

## Performance Considerations
- Avoid redundant work: `DialogMutationViewModel` deduplicates operations by ID using `Deferred`.
- Background processing: Feed addition uses WorkManager to keep UI responsive and survive process death.
- Efficient UI updates: Category lists are loaded once and reused; spinner selection is restored without recomputation.
- Minimal blocking: Network and parsing work are offloaded; UI only observes results.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:
- Invalid URL:
  - Cause: Malformed host, whitespace, control characters, or non-HTTPS fetch policy.
  - Resolution: Use `FeedUrlPolicy.normalize`; set `urlEdit.error` with the exception message.
- Missing name:
  - Cause: Blank name field.
  - Resolution: Show a toast indicating required fields.
- Duplicate feed URL:
  - Cause: Same normalized URL already exists.
  - Resolution: Surface inline URL error or recover via add-request ID mapping.
- WorkManager observer lost:
  - Cause: Process death or fragment recreation.
  - Resolution: Recovery path queries WorkManager and repository to complete or report error.
- Missing entity:
  - Cause: Feed or category no longer exists.
  - Resolution: Dismiss dialog safely when fragment state allows.

Keyboard and accessibility:
- Keyboard: Dialog windows are resized to accommodate the IME using soft input adjust mode.
- Accessibility: Layouts use Material `TextInputLayout` with hints and labels; touch targets meet minimum sizes; spinners have label views for screen readers.

**Section sources**
- [AddFeedDialog.kt:86-96](file://app/src/main/java/com/newsreader/ui/dialog/AddFeedDialog.kt#L86-L96)
- [EditFeedDialog.kt:84-100](file://app/src/main/java/com/newsreader/ui/dialog/EditFeedDialog.kt#L84-L100)
- [AddCategoryDialog.kt:45-55](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L45-L55)
- [EditCategoryDialog.kt:55-71](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L55-L71)
- [dialog_add_feed.xml:15-103](file://app/src/main/res/layout/dialog_add_feed.xml#L15-L103)
- [dialog_add_category.xml:8-19](file://app/src/main/res/layout/dialog_add_category.xml#L8-L19)

## Conclusion
NewsReader’s dialog management system combines clear separation of concerns with robust lifecycle handling:
- `DialogMutationViewModel` centralizes asynchronous mutations and prevents duplicate work.
- Feed dialogs validate inputs, normalize URLs, configure per-feed settings, and coordinate with WorkManager for reliable background processing.
- Category dialogs provide straightforward create/update/delete flows with consistent error handling.
- Recreation-safe state preservation, keyboard-friendly layouts, and accessible UI elements ensure a resilient user experience across configuration changes and process restarts.

[No sources needed since this section summarizes without analyzing specific files]