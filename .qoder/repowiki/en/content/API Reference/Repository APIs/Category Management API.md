# Category Management API

<cite>
**Referenced Files in This Document**
- [NewsRepository.kt](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt)
- [CategoryDao.kt](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt)
- [Category.kt](file://app/src/main/java/com/newsreader/data/model/Category.kt)
- [Feed.kt](file://app/src/main/java/com/newsreader/data/model/Feed.kt)
- [CategoryDaoTest.kt](file://app/src/androidTest/java/com/newsreader/data/dao/CategoryDaoTest.kt)
- [AddCategoryDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt)
- [EditCategoryDialog.kt](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt)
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
This document provides detailed API documentation for category management operations exposed by the NewsRepository in the RSS feed reader application. It focuses on the following methods:

- `getAllCategories()`
- `insertCategory()`
- `updateCategory()`
- `deleteCategory()`
- `getCategoryById()`
- `getCategoryCount()`

It also explains:

- Flow-based reactive programming patterns used for category streams
- Transaction boundaries through `withTransaction()`
- Error handling strategies
- Method signatures, parameters, return types, and usage examples
- The relationship between categories and feeds
- Category hierarchy support
- Best practices for category operations

The repository acts as a single integration point between UI components and Room DAOs, while DAOs encapsulate SQL queries and persistence behavior.

## Project Structure
Category-related code is organized into three main layers:

- **Model layer**: Defines the `Category` entity persisted to the `categories` table.
- **DAO layer**: Provides reactive and synchronous access to categories via `CategoryDao`.
- **Repository layer**: Exposes high-level category operations through `NewsRepository`, including transactional helpers and stream passthrough.

```mermaid
graph TB
UI["UI Dialogs<br/>AddCategoryDialog / EditCategoryDialog"] --> Repo["NewsRepository"]
Repo --> Dao["CategoryDao"]
Dao --> Model["Category Entity"]
Repo --> FeedModel["Feed Entity"]
FeedModel --> |Foreign Key categoryId| Model
```

**Diagram sources**
- [NewsRepository.kt:18-47](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L47)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-30](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L30)

**Section sources**
- [NewsRepository.kt:18-47](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L47)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-30](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L30)

## Core Components
The core category management API is implemented in `NewsRepository`, which delegates persistence to `CategoryDao`. The `Category` model defines the persisted fields, including an auto-generated primary key, name, ordering field, and optional request identifier used during import or recovery flows.

Key responsibilities:

- `NewsRepository`:
  - Exposes category CRUD operations
  - Wraps database transactions using `withTransaction()` when available
  - Passes through reactive category streams from DAOs
- `CategoryDao`:
  - Implements Room queries for category retrieval, insertion, update, deletion, and counting
  - Provides both reactive `Flow` and synchronous APIs
- `Category`:
  - Represents a category row with identity, display name, order, and optional add-request tracking

**Section sources**
- [NewsRepository.kt:18-47](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L47)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)

## Architecture Overview
The category management architecture follows a layered pattern:

- UI dialogs initiate category mutations through shared mutation state.
- Repository methods coordinate DAO calls and optional transaction boundaries.
- DAOs execute Room queries and emit reactive streams where appropriate.
- Models define schema and relationships, including foreign keys from feeds to categories.

```mermaid
sequenceDiagram
participant UI as "UI Dialog"
participant Repo as "NewsRepository"
participant Dao as "CategoryDao"
participant DB as "Room Database"
UI->>Repo : insertCategory(category)
Repo->>Dao : insertCategory(category)
Dao->>DB : INSERT INTO categories
DB-->>Dao : Long id
Dao-->>Repo : Long id
Repo-->>UI : Long id
UI->>Repo : getAllCategories()
Repo->>Dao : getAllCategories()
Dao-->>Repo : Flow<List<Category>>
Repo-->>UI : Flow<List<Category>>
```

**Diagram sources**
- [NewsRepository.kt:35-47](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L47)
- [CategoryDao.kt:9-22](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L9-L22)

## Detailed Component Analysis

### Category Data Model
The `Category` entity maps to the `categories` table and includes:

- `id`: Auto-generated primary key
- `name`: Display name of the category
- `order`: Sorting position used to order categories
- `addRequestId`: Optional unique identifier used for import/retry scenarios

```mermaid
classDiagram
class Category {
+Long id
+String name
+Int order
+String addRequestId
}
```

**Diagram sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)

**Section sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)

### Category DAO Layer
`CategoryDao` provides:

- Reactive listing: `getAllCategories(): Flow<List<Category>>`
- Synchronous listing: `getAllCategoriesSync(): List<Category>`
- Lookup by ID: `getCategoryById(id: Long): Category?`
- Lookup by add request ID: `getCategoryByAddRequestId(addRequestId: String): Category?`
- Insertion:
  - `insertCategory(category: Category): Long` with replace conflict strategy
  - `insertNewCategory(category: Category): Long` with abort conflict strategy
  - `insertCategoryForAddRequest(category: Category): Long` transactional retry-safe insertion
- Update: `updateCategory(category: Category)`
- Delete: `deleteCategory(category: Category)`
- Count: `getCategoryCount(): Int`

All list queries order categories by ascending `order`.

```mermaid
flowchart TD
Start(["DAO Operation"]) --> CheckType{"Operation Type?"}
CheckType --> |Insert Replace| InsertReplace["insertCategory(category)"]
CheckType --> |Insert New| InsertNew["insertNewCategory(category)"]
CheckType --> |Insert For Add Request| InsertAddReq["insertCategoryForAddRequest(category)"]
CheckType --> |Update| UpdateCat["updateCategory(category)"]
CheckType --> |Delete| DeleteCat["deleteCategory(category)"]
CheckType --> |Count| CountCat["getCategoryCount()"]
InsertReplace --> End(["Result"])
InsertNew --> End
InsertAddReq --> End
UpdateCat --> End
DeleteCat --> End
CountCat --> End
```

**Diagram sources**
- [CategoryDao.kt:9-41](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L9-L41)

**Section sources**
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)

### Repository Layer: Category Operations
`NewsRepository` exposes the following category-related methods:

#### `getAllCategories()`
- **Signature**: `fun getAllCategories(): Flow<List<Category>>`
- **Parameters**: None
- **Return type**: `Flow<List<Category>>`
- **Behavior**: Delegates to `CategoryDao.getAllCategories()`, returning a reactive stream of ordered categories.
- **Usage example**: Observe the flow in UI to automatically refresh category lists when categories change.

#### `getAllCategoriesSync()`
- **Signature**: `suspend fun getAllCategoriesSync(): List<Category>`
- **Parameters**: None
- **Return type**: `List<Category>`
- **Behavior**: Returns a snapshot of all categories. Useful for one-off reads outside reactive flows.

#### `getCategoryById()`
- **Signature**: `suspend fun getCategoryById(id: Long): Category?`
- **Parameters**:
  - `id`: Primary key of the category
- **Return type**: `Category?`
- **Behavior**: Retrieves a single category by ID; returns null if not found.

#### `insertCategory()`
- **Signature**: `suspend fun insertCategory(category: Category): Long`
- **Parameters**:
  - `category`: Category object containing name, order, and optional addRequestId
- **Return type**: `Long` (new or existing category ID)
- **Behavior**: Inserts or replaces a category using Room’s replace conflict strategy.

#### `insertCategoryForAddRequest()`
- **Signature**: `suspend fun insertCategoryForAddRequest(category: Category): Long`
- **Parameters**:
  - `category`: Category with non-null `addRequestId`
- **Return type**: `Long`
- **Behavior**: Ensures idempotent insertion based on `addRequestId`; returns existing ID if already present.

#### `updateCategory()`
- **Signature**: `suspend fun updateCategory(category: Category)`
- **Parameters**:
  - `category`: Fully populated category with existing ID
- **Return type**: `Unit`
- **Behavior**: Updates category fields such as name and order.

#### `deleteCategory()`
- **Signature**: `suspend fun deleteCategory(category: Category)`
- **Parameters**:
  - `category`: Category to delete
- **Return type**: `Unit`
- **Behavior**: Deletes the category from the database.

#### `getCategoryCount()`
- **Signature**: `suspend fun getCategoryCount(): Int`
- **Parameters**: None
- **Return type**: `Int`
- **Behavior**: Returns the total number of categories.

**Section sources**
- [NewsRepository.kt:35-47](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L35-L47)
- [CategoryDao.kt:9-41](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L9-L41)

### Flow-Based Reactive Programming Patterns
Category listing uses Kotlin Flows to provide reactive updates:

- `getAllCategories()` returns `Flow<List<Category>>`
- UI components can collect this flow to reflect changes without manual refresh
- Ordering is handled by Room (`ORDER BY order ASC`)

```mermaid
sequenceDiagram
participant UI as "UI Collector"
participant Repo as "NewsRepository"
participant Dao as "CategoryDao"
participant DB as "Room Database"
UI->>Repo : collect(getAllCategories())
Repo->>Dao : getAllCategories()
Dao->>DB : SELECT * FROM categories ORDER BY order ASC
DB-->>Dao : Flow<List<Category>>
Dao-->>Repo : Flow<List<Category>>
Repo-->>UI : Flow<List<Category>>
Note over UI,DB : Subsequent inserts/updates/deletes trigger new emissions
```

**Diagram sources**
- [NewsRepository.kt:39-40](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L39-L40)
- [CategoryDao.kt:9-13](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L9-L13)

**Section sources**
- [NewsRepository.kt:39-40](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L39-L40)
- [CategoryDao.kt:9-13](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L9-L13)

### Transaction Boundaries with `withTransaction()`
`NewsRepository.withTransaction()` wraps a block in a single database transaction when a Room database handle is available; otherwise, it executes the block directly. While category CRUD methods do not explicitly use `withTransaction()`, the helper is available for grouping multiple writes atomically.

```mermaid
flowchart TD
Start(["withTransaction(block)"]) --> HasDb{"Database Handle Available?"}
HasDb --> |Yes| Tx["database.withTransaction(block)"]
HasDb --> |No| Direct["block()"]
Tx --> Result["Return result"]
Direct --> Result
```

**Diagram sources**
- [NewsRepository.kt:31-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L31-L36)

**Section sources**
- [NewsRepository.kt:31-36](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L31-L36)

### Error Handling Strategies
Error handling for category operations spans UI and DAO layers:

- UI dialogs catch exceptions during asynchronous operations and show user-facing messages.
- DAO-level insertions use conflict strategies:
  - `REPLACE` for general insertions
  - `ABORT` for strict new-category insertions
- Retry-safe insertion for add requests avoids duplicates by checking existing rows before inserting.

```mermaid
flowchart TD
Start(["Category Mutation"]) --> TryOp["Execute DAO Operation"]
TryOp --> Success{"Success?"}
Success --> |Yes| Complete["Complete Operation"]
Success --> |No| CatchErr["Catch Exception"]
CatchErr --> ShowToast["Show User-Friendly Toast"]
ShowToast --> ReenableButtons["Re-enable Dialog Buttons"]
Complete --> End(["End"])
ReenableButtons --> End
```

**Diagram sources**
- [AddCategoryDialog.kt:95-108](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L95-L108)
- [EditCategoryDialog.kt:168-181](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L168-L181)
- [CategoryDao.kt:21-32](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L21-L32)

**Section sources**
- [AddCategoryDialog.kt:95-108](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L95-L108)
- [EditCategoryDialog.kt:168-181](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L168-L181)
- [CategoryDao.kt:21-32](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L21-L32)

### Relationship Between Categories and Feeds
Feeds reference categories through a foreign key:

- `Feed.categoryId` references `Category.id`
- Deleting a category sets the feed’s `categoryId` to null (`SET_NULL`)
- Indexes exist on `categoryId` for efficient querying

```mermaid
erDiagram
CATEGORY {
long id PK
string name
int order
string addRequestId
}
FEED {
long id PK
string name
string url
long categoryId FK
boolean isFavorite
string addRequestId
}
CATEGORY ||--o{ FEED : "referenced by"
```

**Diagram sources**
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-30](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L30)

**Section sources**
- [Feed.kt:9-30](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L30)

### Category Hierarchy Support
The current `Category` model does not include parent-child relationships or hierarchical fields. Categories are flat entities with a sorting order. If hierarchy is required in the future, additional fields such as `parentId` would be needed, along with corresponding DAO queries and repository methods.

[No sources needed since this section describes conceptual limitations rather than analyzing specific files]

### Usage Examples
Below are practical usage examples demonstrating how to manage categories in the RSS feed reader application.

#### Example 1: Observe Categories Reactively
- Collect `NewsRepository.getAllCategories()` in a lifecycle-aware coroutine scope
- Update UI whenever the list changes
- Use the returned `Flow<List<Category>>` to populate a RecyclerView

#### Example 2: Insert a New Category
- Create a `Category` with a name and optional order
- Call `NewsRepository.insertCategory(category)`
- Use the returned ID to confirm insertion or link feeds later

#### Example 3: Update a Category Name
- Load the existing category via `NewsRepository.getCategoryById(id)`
- Modify its properties (e.g., name)
- Call `NewsRepository.updateCategory(updatedCategory)`

#### Example 4: Delete a Category
- Load the category via `NewsRepository.getCategoryById(id)`
- Call `NewsRepository.deleteCategory(category)`
- Verify removal by observing the reactive list or calling `getCategoryCount()`

#### Example 5: Count Categories
- Call `NewsRepository.getCategoryCount()` to get the total number of categories
- Use this value for empty-state checks or analytics

**Section sources**
- [CategoryDaoTest.kt:39-98](file://app/src/androidTest/java/com/newsreader/data/dao/CategoryDaoTest.kt#L39-L98)
- [AddCategoryDialog.kt:72-93](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L72-L93)
- [EditCategoryDialog.kt:121-139](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L121-L139)

## Dependency Analysis
The category management dependencies are straightforward:

- `NewsRepository` depends on `CategoryDao` for persistence
- `CategoryDao` depends on `Category` entity
- `Feed` depends on `Category` via foreign key
- UI dialogs depend on `NewsRepository` indirectly through shared mutation state

```mermaid
graph LR
AddDialog["AddCategoryDialog"] --> Repo["NewsRepository"]
EditDialog["EditCategoryDialog"] --> Repo
Repo --> Dao["CategoryDao"]
Dao --> Model["Category"]
FeedModel["Feed"] --> Model
```

**Diagram sources**
- [AddCategoryDialog.kt:21-93](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L21-L93)
- [EditCategoryDialog.kt:25-139](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L25-L139)
- [NewsRepository.kt:18-47](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L47)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-30](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L30)

**Section sources**
- [NewsRepository.kt:18-47](file://app/src/main/java/com/newsreader/data/repository/NewsRepository.kt#L18-L47)
- [CategoryDao.kt:7-42](file://app/src/main/java/com/newsreader/data/dao/CategoryDao.kt#L7-L42)
- [Category.kt:7-17](file://app/src/main/java/com/newsreader/data/model/Category.kt#L7-L17)
- [Feed.kt:9-30](file://app/src/main/java/com/newsreader/data/model/Feed.kt#L9-L30)

## Performance Considerations
- Prefer reactive flows for UI-bound category lists to avoid unnecessary polling
- Use `getAllCategoriesSync()` only when a one-time snapshot is needed
- Keep category names short and meaningful to reduce UI rendering overhead
- Avoid excessive category creation; prefer reusing existing categories when possible
- Leverage Room’s built-in ordering to minimize in-memory sorting

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:

- **Empty category list**: Ensure categories have been inserted; verify `getAllCategories()` emits an empty list initially
- **Duplicate category names**: Allowed by default; enforce uniqueness at the UI or repository layer if required
- **Missing category after deletion**: Confirm that the correct category instance was passed to `deleteCategory()`
- **Retry failures for add requests**: Use `insertCategoryForAddRequest()` to ensure idempotency based on `addRequestId`
- **UI not updating**: Verify that the UI collects the reactive flow and handles configuration changes properly

**Section sources**
- [CategoryDaoTest.kt:102-139](file://app/src/androidTest/java/com/newsreader/data/dao/CategoryDaoTest.kt#L102-L139)
- [AddCategoryDialog.kt:125-139](file://app/src/main/java/com/newsreader/ui/dialog/AddCategoryDialog.kt#L125-L139)
- [EditCategoryDialog.kt:200-216](file://app/src/main/java/com/newsreader/ui/dialog/EditCategoryDialog.kt#L200-L216)

## Conclusion
The category management API in NewsRepository provides a clean, reactive interface for managing categories in the RSS feed reader. It leverages Room DAOs for persistence, supports reactive streams for UI updates, and offers transactional helpers for atomic operations. Categories are flat entities linked to feeds via foreign keys, with robust error handling and testing coverage. For advanced features like hierarchy, additional model and query changes would be required.

[No sources needed since this section summarizes without analyzing specific files]