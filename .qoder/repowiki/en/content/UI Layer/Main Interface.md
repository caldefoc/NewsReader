# Main Interface

<cite>
**Referenced Files in This Document**
- [MainActivity.kt](file://app/src/main/java/com/newsreader/ui/MainActivity.kt)
- [BoundedScrollView.kt](file://app/src/main/java/com/newsreader/ui/BoundedScrollView.kt)
- [EdgeToEdge.kt](file://app/src/main/java/com/newsreader/ui/EdgeToEdge.kt)
- [activity_main.xml](file://app/src/main/res/layout/activity_main.xml)
- [main_menu.xml](file://app/src/main/res/menu/main_menu.xml)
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
This document explains the main interface of NewsReader, focusing on the primary activity, custom scroll behavior, and modern edge-to-edge display handling. It covers navigation drawer setup, fragment-free content management through a ViewModel-driven list, toolbar configuration, menu handling, responsive layout adaptation, Material Design compliance, accessibility considerations, and performance optimization for smooth scrolling.

## Project Structure
The main interface is centered around:
- A single activity that hosts the article list, filters, search, refresh controls, floating action button, and a data-driven navigation drawer.
- A custom bounded scroll view used to constrain content height in specific screens.
- An edge-to-edge helper that manages system bar insets consistently across Android versions.
- XML resources defining the main layout and toolbar menu.

```mermaid
graph TB
MainActivity["MainActivity<br/>Activity entry point"] --> Toolbar["Toolbar<br/>App bar with menu"]
MainActivity --> DrawerLayout["DrawerLayout<br/>Navigation drawer"]
MainActivity --> RecyclerView["RecyclerView<br/>Article list"]
MainActivity --> SwipeRefreshLayout["SwipeRefreshLayout<br/>Pull-to-refresh"]
MainActivity --> Filters["Filter Chips + Sort Button"]
MainActivity --> FAB["FloatingActionButton<br/>Add feed"]
MainActivity --> EdgeToEdge["EdgeToEdge helper<br/>System bar insets"]
MainActivity --> BoundedScrollView["BoundedScrollView<br/>Custom scroll view"]
```

**Diagram sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [activity_main.xml:1-249](file://app/src/main/res/layout/activity_main.xml#L1-L249)
- [EdgeToEdge.kt:23-51](file://app/src/main/java/com/newsreader/ui/EdgeToEdge.kt#L23-L51)
- [BoundedScrollView.kt:8-34](file://app/src/main/java/com/newsreader/ui/BoundedScrollView.kt#L8-L34)

**Section sources**
- [MainActivity.kt:60-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L60-L110)
- [activity_main.xml:1-249](file://app/src/main/res/layout/activity_main.xml#L1-L249)

## Core Components
- MainActivity: Orchestrates UI setup, navigation drawer, toolbar, list rendering, filtering, sorting, search, refresh, and navigation to detail screens.
- BoundedScrollView: Constrains ScrollView height based on a configurable ratio to prevent overly tall content.
- EdgeToEdge: Applies edge-to-edge window behavior and computes safe padding for root and app bar.

Key responsibilities:
- Navigation drawer: Data-driven rows built from repository flows; unread badges reflect live state.
- Toolbar: Set as ActionBar, configured for back navigation and title visibility.
- List management: ViewModel owns query state; Activity observes and updates RecyclerView and empty states.
- Menu handling: SearchView integration, refresh, mark all read, settings, and about actions.
- Responsive layout: System bar insets applied to root and drawer panel; IME height considered.

**Section sources**
- [MainActivity.kt:134-139](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L134-L139)
- [MainActivity.kt:146-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L146-L194)
- [MainActivity.kt:367-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L433)
- [MainActivity.kt:580-627](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L627)
- [EdgeToEdge.kt:23-51](file://app/src/main/java/com/newsreader/ui/EdgeToEdge.kt#L23-L51)
- [BoundedScrollView.kt:8-34](file://app/src/main/java/com/newsreader/ui/BoundedScrollView.kt#L8-L34)

## Architecture Overview
The main screen follows a simple MVVM-like pattern:
- Activity binds UI components to a ViewModel that exposes query state and UI state.
- Repository provides feeds, categories, unread counts, and article lists via flows.
- Sync operations are triggered by user actions or startup settings and report results without throwing exceptions into the UI thread.

```mermaid
sequenceDiagram
participant User as "User"
participant Activity as "MainActivity"
participant ViewModel as "ArticleListViewModel"
participant Repository as "NewsRepository"
participant Service as "RssSyncService"
User->>Activity : Open app
Activity->>Activity : applyEdgeToEdge()
Activity->>Activity : setupToolbar()
Activity->>Activity : setupDrawer()
Activity->>Activity : setupRecyclerView()
Activity->>Activity : observeArticles()
User->>Activity : Pull to refresh
Activity->>Service : syncAllFeeds(trigger=MANUAL)
Service-->>Activity : SyncResult
Activity->>Activity : Show error or success feedback
Activity->>Activity : Stop spinner
User->>Activity : Select drawer item
Activity->>ViewModel : setSource(source), setFilter(filter)
ViewModel-->>Activity : uiState changes
Activity->>Activity : Update RecyclerView and empty state
```

**Diagram sources**
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)
- [MainActivity.kt:405-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L433)
- [MainActivity.kt:520-552](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L520-L552)

## Detailed Component Analysis

### MainActivity Implementation
MainActivity sets up the core UI and integrates with the ViewModel and repository.

- Toolbar configuration:
  - Sets the Toolbar as ActionBar.
  - Enables back navigation and hides the default title.

- Navigation drawer:
  - Uses DrawerLayout and ActionBarDrawerToggle.
  - Builds drawer rows dynamically from repository flows (feeds, categories, unread counts).
  - Provides row actions such as marking feed read and toggling favorites.
  - Ensures drawer panel consumes system bar insets for proper spacing.

- Fragment management:
  - No fragments are used; the Activity directly manages RecyclerView and empty states.
  - ArticleDetailActivity is launched via Intent when an article is selected.

- Toolbar and menu handling:
  - Inflates main_menu.xml.
  - Integrates SearchView with ViewModel search state.
  - Handles refresh, mark all read, settings, and about options.

- Navigation state management:
  - Drawer selections update ViewModel source and filter.
  - Notification intents can pre-select feed(s) and reset filters/search.

- Responsive layout adaptation:
  - Applies edge-to-edge insets to root and app bar.
  - Drawer panel applies inset-based padding to avoid overlap with system bars.

```mermaid
flowchart TD
Start(["onCreate"]) --> ApplyInsets["applyEdgeToEdge(root, appBar)"]
ApplyInsets --> SetupRepo["Initialize repository and scheduler"]
SetupRepo --> SetupUI["setupToolbar(), setupDrawer(), setupRecyclerView()"]
SetupUI --> Observe["observeArticles()"]
Observe --> End(["Ready"])
```

**Diagram sources**
- [MainActivity.kt:71-110](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L71-L110)

**Section sources**
- [MainActivity.kt:134-139](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L134-L139)
- [MainActivity.kt:146-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L146-L194)
- [MainActivity.kt:196-256](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L196-L256)
- [MainActivity.kt:297-347](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L297-L347)
- [MainActivity.kt:367-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L367-L433)
- [MainActivity.kt:580-627](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L627)
- [MainActivity.kt:664-668](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L664-L668)

### BoundedScrollView Custom View
BoundedScrollView extends ScrollView to constrain its measured height based on a configurable ratio attribute.

- Behavior:
  - Reads maxHeightRatio from attributes, clamped between minimum and maximum bounds.
  - Overrides onMeasure to cap height when the mode allows it, ensuring content does not exceed the ratio of available space.

- Use cases:
  - Prevents excessively tall scrollable content in dialogs or constrained layouts.
  - Keeps important controls visible while allowing limited scrolling.

```mermaid
flowchart TD
MeasureStart["onMeasure(widthMeasureSpec, heightMeasureSpec)"] --> CheckMode{"Height mode UNSPECIFIED?"}
CheckMode --> |Yes| KeepSpec["Use original heightMeasureSpec"]
CheckMode --> |No| ComputeHeight["boundedHeight = min(size, size * maxHeightRatio)"]
ComputeHeight --> MakeSpec["Make AT_MOST spec with boundedHeight"]
KeepSpec --> SuperMeasure["super.onMeasure(...)"]
MakeSpec --> SuperMeasure
SuperMeasure --> MeasureEnd(["Done"])
```

**Diagram sources**
- [BoundedScrollView.kt:21-33](file://app/src/main/java/com/newsreader/ui/BoundedScrollView.kt#L21-L33)

**Section sources**
- [BoundedScrollView.kt:8-34](file://app/src/main/java/com/newsreader/ui/BoundedScrollView.kt#L8-L34)

### EdgeToEdge Layout Handling
EdgeToEdge provides a reusable extension function to enable edge-to-edge drawing and compute safe insets.

- Behavior:
  - Disables decor fitting so the window draws behind system bars.
  - Applies insets to the root view’s side and bottom padding.
  - Adds top padding to the app bar to align with status bar and cutout.
  - Considers IME height to ensure keyboard-open layouts remain usable.

- Integration:
  - Called during Activity creation to configure root and app bar insets.
  - Drawer panel also applies insets independently to avoid overlapping with system bars.

```mermaid
flowchart TD
Init["applyEdgeToEdge(rootId, appBarId)"] --> DecorFits["Set decor fits system windows false"]
DecorFits --> FindViews["Find root and app bar views"]
FindViews --> Listener["Attach WindowInsets listener"]
Listener --> ComputeBars["Compute system bars and cutout insets"]
ComputeBars --> ComputeIME["Compute IME insets"]
ComputeIME --> ApplyRoot["Update root padding (left/right/bottom)"]
ApplyRoot --> ApplyAppBar["Update app bar top padding"]
ApplyAppBar --> RequestInsets["Request insets application"]
```

**Diagram sources**
- [EdgeToEdge.kt:23-51](file://app/src/main/java/com/newsreader/ui/EdgeToEdge.kt#L23-L51)

**Section sources**
- [EdgeToEdge.kt:23-51](file://app/src/main/java/com/newsreader/ui/EdgeToEdge.kt#L23-L51)
- [MainActivity.kt:74-75](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L74-L75)
- [MainActivity.kt:160-178](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L160-L178)

### Navigation Drawer Setup and Data Binding
The drawer is built programmatically to keep menu content reactive to repository data.

- Data binding:
  - Combines feeds, categories, and unread counts flows.
  - Rebuilds drawer rows whenever data changes, ensuring unread badges stay consistent.

- Row types:
  - Global entries: All articles, Unread, Favorites, Favorite feeds.
  - Category sections with per-category rows.
  - Uncategorized section with uncategorized feeds.
  - Individual feed rows with optional menu actions.

- Accessibility:
  - Each row sets contentDescription combining label and unread count when present.
  - Feed action buttons include descriptive content descriptions.

```mermaid
flowchart TD
CombineFlows["Combine feeds, categories, unread counts"] --> ClearMap["Clear feed map"]
ClearMap --> BuildRows["Build drawer rows"]
BuildRows --> AddGlobal["Add global entries"]
BuildRows --> AddCategories["Add category sections and rows"]
BuildRows --> AddUncategorized["Add uncategorized section and rows"]
BuildRows --> AddFeeds["Add feed rows"]
AddGlobal --> ClickHandler["Click -> selectSource(source, filter)"]
AddCategories --> ClickHandler
AddUncategorized --> ClickHandler
AddFeeds --> ClickHandler
ClickHandler --> CloseDrawer["Close drawers"]
```

**Diagram sources**
- [MainActivity.kt:180-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L180-L194)
- [MainActivity.kt:196-256](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L196-L256)
- [MainActivity.kt:520-524](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L520-L524)

**Section sources**
- [MainActivity.kt:180-194](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L180-L194)
- [MainActivity.kt:196-256](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L196-L256)
- [MainActivity.kt:264-295](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L264-L295)
- [MainActivity.kt:297-347](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L297-L347)

### Toolbar Configuration and Menu Handling
MainActivity configures the toolbar and handles menu interactions.

- Toolbar:
  - Set as ActionBar with back navigation enabled and title hidden.

- Menu:
  - Inflates main_menu.xml.
  - Integrates SearchView with ViewModel search state.
  - Handles refresh, mark all read, settings, and about actions.

- Search flow:
  - Restores previous query before attaching listener to avoid echo.
  - Updates ViewModel on submit and change events.

```mermaid
sequenceDiagram
participant Activity as "MainActivity"
participant Menu as "Menu"
participant SearchView as "SearchView"
participant ViewModel as "ArticleListViewModel"
Activity->>Menu : Inflate main_menu.xml
Activity->>SearchView : Configure hint and content description
Activity->>SearchView : Restore query from ViewModel
SearchView->>ViewModel : setSearch(query)
ViewModel-->>Activity : uiState updated
Activity->>Activity : Update RecyclerView and empty state
```

**Diagram sources**
- [MainActivity.kt:580-602](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L602)
- [main_menu.xml:1-29](file://app/src/main/res/menu/main_menu.xml#L1-L29)

**Section sources**
- [MainActivity.kt:134-139](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L134-L139)
- [MainActivity.kt:580-627](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L580-L627)
- [main_menu.xml:1-29](file://app/src/main/res/menu/main_menu.xml#L1-L29)

### Responsive Layout Adaptation
Responsive behavior is achieved through edge-to-edge handling and inset-aware padding.

- Root and app bar:
  - Root receives left/right/bottom padding based on system bars and IME.
  - App bar receives top padding to align with status bar and cutout.

- Drawer panel:
  - Independently applies insets to avoid overlapping with system bars.

- Offline banner:
  - Visibility toggled based on network status to inform users without blocking content.

```mermaid
flowchart TD
InsetListener["WindowInsets listener"] --> GetBars["Get system bars and cutout"]
GetBars --> GetIME["Get IME insets"]
GetBars --> ApplyRoot["Apply root padding"]
GetBars --> ApplyAppBar["Apply app bar top padding"]
GetIME --> ApplyBottom["Ensure bottom padding >= max(bars.bottom, ime.bottom)"]
```

**Diagram sources**
- [EdgeToEdge.kt:36-50](file://app/src/main/java/com/newsreader/ui/EdgeToEdge.kt#L36-L50)
- [MainActivity.kt:160-178](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L160-L178)
- [MainActivity.kt:664-668](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L664-L668)

**Section sources**
- [EdgeToEdge.kt:36-50](file://app/src/main/java/com/newsreader/ui/EdgeToEdge.kt#L36-L50)
- [MainActivity.kt:160-178](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L160-L178)
- [MainActivity.kt:664-668](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L664-L668)

## Dependency Analysis
The main interface depends on several internal modules:

- ViewModel: Holds query state and exposes UI state to the Activity.
- Repository: Provides feeds, categories, unread counts, and article lists via flows.
- Sync service: Performs feed synchronization and returns structured results.
- Work manager: Schedules periodic sync tasks and reconciles on launch.

```mermaid
graph TB
Activity["MainActivity"] --> ViewModel["ArticleListViewModel"]
Activity --> Repository["NewsRepository"]
Activity --> SyncService["RssSyncService"]
Activity --> WorkManager["SyncScheduler / UpdateOnStartGate"]
ViewModel --> Repository
SyncService --> Repository
```

**Diagram sources**
- [MainActivity.kt:77-101](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L77-L101)
- [MainActivity.kt:405-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L433)
- [MainActivity.kt:635-653](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L635-L653)

**Section sources**
- [MainActivity.kt:77-101](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L77-L101)
- [MainActivity.kt:405-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L433)
- [MainActivity.kt:635-653](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L635-L653)

## Performance Considerations
- Smooth scrolling:
  - RecyclerView uses LinearLayoutManager and adapter updates via submitList for efficient diffing.
  - SwipeRefreshLayout ensures spinner stops regardless of success or failure paths.

- Efficient data binding:
  - Drawer rows rebuild only when repository flows emit new data.
  - Filter chips mirror ViewModel state to avoid inconsistent UI.

- Network and sync:
  - Manual refresh runs inline under MANUAL trigger, avoiding schedule interference.
  - Results are handled gracefully with user-visible feedback.

- Memory and lifecycle:
  - Coroutines use repeatOnLifecycle to collect flows safely.
  - Settings and scheduler reconcile on launch to maintain consistent sync state.

[No sources needed since this section provides general guidance]

## Troubleshooting Guide
Common issues and resolutions:

- Refresh failures:
  - The Activity catches exceptions and shows a generic failure message.
  - SyncResult includes userVisibleError for more precise feedback.

- Empty database crash prevention:
  - Sync status line computation avoids exceptions on empty feed lists.

- Offline banner:
  - Visibility toggles based on network status to inform users without blocking content.

- Drawer inset overlap:
  - Drawer panel applies insets independently to avoid overlapping with system bars.

**Section sources**
- [MainActivity.kt:405-433](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L405-L433)
- [MainActivity.kt:635-653](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L635-L653)
- [MainActivity.kt:684-712](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L684-L712)
- [MainActivity.kt:664-668](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L664-L668)
- [MainActivity.kt:160-178](file://app/src/main/java/com/newsreader/ui/MainActivity.kt#L160-L178)

## Conclusion
NewsReader’s main interface combines a data-driven navigation drawer, a ViewModel-managed article list, and robust edge-to-edge layout handling. The implementation emphasizes Material Design compliance, accessibility, and performance for smooth scrolling experiences. By keeping UI state synchronized with repository flows and handling system insets explicitly, the app delivers a responsive and accessible experience across modern Android displays.

[No sources needed since this section summarizes without analyzing specific files]