---
kind: external_dependency
name: Room 2.6.1 database with v3→v5 migration and exported schema snapshots
slug: room
category: external_dependency
category_hints:
    - migration_status
scope:
    - '**'
---

- Database schema is exported to `app/schemas/{3,4,5}.json` via kapt arg `room.schemaLocation` and included in androidTest assets.
- Schema export happens at compile time; adding entities requires regenerating the snapshot files under `app/schemas/`.