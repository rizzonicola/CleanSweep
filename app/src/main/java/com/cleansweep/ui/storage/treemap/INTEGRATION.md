# Storage treemap (read-only) — integration notes

Selective import from the Cleanify feature set, rewritten for this fork.
Cleanify (`mini-page/Cleanify`, GPL-3.0-or-later) is credited for the
feature idea; its engine in turn credits the Quarry app (Apache-2.0,
Tanvir). No code was copied. Per the feature-matrix audit this is the
Cleanify addition with the best value/risk ratio: it is almost entirely
read-only, and the only risky part (deletion from the analysis screen) is
deliberately **not** included here.

## What is in this package

| File | Role |
|---|---|
| `TreemapModel.kt` | `TreemapItem`, `TreemapRect`, `TreemapCell`, `TreemapLayout`, `TreemapOptions`. No Android, no `File`. |
| `TreemapEngine.kt` | Pure squarified layout: sizes → proportional rectangles, small/numerous items merged into one aggregate cell, degenerate input handled without crashes or NaN. |
| `StorageTree.kt` | Builds a folder hierarchy (`StorageNode`) from flat `StorageEntry(path, sizeBytes)` measurements; `levelItems()` gives one drill-down level as treemap items. |

Nothing here scans storage, requests permissions, or deletes anything.

## How a screen would use it

1. Scan (existing repository/MediaStore code) produces
   `List<StorageEntry>` with real paths and sizes, off the main thread.
2. `val root = StorageTree.build(entries)` once per scan; keep a
   breadcrumb stack of `StorageNode`s for drill-down/back.
3. In Compose, measure the canvas, then
   `TreemapEngine.layout(node.levelItems(), TreemapRect(0f, 0f, w, h), options)`
   inside `remember(node, size)`; draw each cell with `rect.insetBy(gap)`.
4. Tap: `layout.cellAt(x, y)` → if the id matches a child folder
   (`node.childNamed(...)` / `findByPath(id)`), descend; if it is a file,
   show details/preview; if `cell.isAggregate`, do nothing destructive —
   it represents many items, so at most offer "show as list".
5. Pass a localized `aggregateLabel` in `TreemapOptions` and colour by
   `item.group` (media category) if desired. Provide a list alternative
   for accessibility; a treemap alone is not TalkBack-friendly.

## Safety rules for whoever wires the UI

- Deletion from this screen, if ever added, must go through the single
  disposition gateway (trash-first, identity re-verified), never directly
  from a cell tap, and never for aggregate cells.
- Paths are identity strings here; do not resolve or canonicalize them in
  this package. Containment/symlink checks belong to the gateway.
- Keep scanning bounded (entry cap, background dispatcher, cancellation);
  the engine itself is O(n log n) and capped by `maxCells` for drawing,
  but `StorageTree.build` still walks every entry it is given.

## Suggested tests (not added: this import is new-files-only)

JVM unit tests fit naturally since the package is pure Kotlin:

- areas sum to bounds area and stay proportional for known inputs;
- single item fills bounds; empty/zero/negative input → empty layout;
- more items than `maxCells` → exactly one aggregate cell with the right
  `aggregatedCount` and combined size;
- `minShare` aggregation never swallows the largest item;
- `StorageTree.build` aggregates folder totals, sums duplicate paths,
  drops blank/non-positive entries, sorts largest-first;
- `cellAt` hit-testing and `findByPath` drill-down round-trip.
