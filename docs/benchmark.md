# Benchmark: in-memory index vs. SQLite vs. linear scan

Milestone Three added `InventoryIndex` (a `HashMap`, a `TreeMap` and a min-heap). Those
structures cost O(n) extra memory and must be rebuilt when the data changes, so they are only
worth it if they beat what the database could already do. This benchmark checks that.

## Method

- Code: `app/src/androidTest/.../benchmark/InventoryBenchmarkTest.java`, run with
  `./gradlew connectedDebugAndroidTest`. Results go to logcat (tag `InventoryBenchmark`) as CSV.
- Device: Pixel 6 emulator, Android 14 (API 34), on the development PC. Absolute times on a real
  phone will differ; the comparison between approaches is what matters.
- Data: 1,000, 10,000 and 100,000 generated items with unique names such as
  `Mango Shelf 000412 Blue`, fixed random seed, so every approach answers identical queries.
- Each number is the median of 5 timed rounds after 2 warm-up rounds, plus one unreported
  warm-up pass over the whole benchmark so the runtime has compiled every path. The benchmark was
  run twice; the two runs agreed within a few percent ([run1.csv](benchmark/run1.csv),
  [run2.csv](benchmark/run2.csv)) and the table shows their average.
- Approaches:
  - **In-memory**: `InventoryIndex` (`HashMap` lookup, `TreeMap.subMap` prefix range, min-heap with lazy deletion).
  - **SQLite + index**: an in-memory SQLite table with B-tree indexes on the normalized name and on
    quantity, queried with compiled statements. This is the best case for SQLite; Room's on-disk
    file would be slower for updates.
  - **Linear scan**: an `ArrayList`, scanned with allocation-free case-insensitive comparisons.
    This is what the original app offered (a person scrolling the grid).
- Queries: 500 exact lookups (10% for names that do not exist), 100 prefix searches of about 15
  characters (around 40 matches each, all materialized into a list), and 300 rounds of "change
  one item's quantity, then find the lowest-stock item".

## Results (microseconds per operation, lower is better)

![Benchmark chart](benchmark/benchmark-results.png)

| Items | Operation | In-memory structure | SQLite + index | Linear scan |
| ---: | --- | ---: | ---: | ---: |
| 1,000 | exact lookup (HashMap) | 2.2 | 56.9 | 10.1 |
| 1,000 | prefix search (TreeMap) | 85.8 | 305.7 | 67.7 |
| 1,000 | update + lowest (Min-heap) | 44.8 | 105.0 | 9.2 |
| 1,000 | build (InventoryIndex) | 15,659.9 | 129,700.6 | n/a |
| 10,000 | exact lookup (HashMap) | 1.9 | 54.8 | 95.4 |
| 10,000 | prefix search (TreeMap) | 81.8 | 304.1 | 394.1 |
| 10,000 | update + lowest (Min-heap) | 37.0 | 101.3 | 67.9 |
| 10,000 | build (InventoryIndex) | 122,232.8 | 1,212,253.4 | n/a |
| 100,000 | exact lookup (HashMap) | 1.2 | 46.6 | 914.1 |
| 100,000 | prefix search (TreeMap) | 83.3 | 263.3 | 3,602.4 |
| 100,000 | update + lowest (Min-heap) | 19.5 | 84.5 | 651.2 |
| 100,000 | build (InventoryIndex) | 260,747.0 | 8,982,388.1 | n/a |

`build` is the time to load all items into the structure once (for SQLite: inserting the rows in
one transaction and creating both indexes).

## What the numbers say

- **Exact lookup**: the `HashMap` stays at 1 to 2 µs regardless of size, which is O(1) in practice.
  SQLite is flat too (O(log n) plus a fixed cost of about 50 µs per query to cross into native
  code), and the linear scan grows in step with n: about 9 µs per 1,000 items.
- **Prefix search**: the `TreeMap` and SQLite are both flat because they jump to the start of the
  range and read about 40 matches (O(log n + k)). The `TreeMap` is about 3x faster. The linear
  scan is actually fastest at 1,000 items, overtaken at 10,000, and 43x slower at 100,000.
- **Update + lowest**: the heap costs O(log n) per update and the lowest item is at the top. At
  1,000 items a plain scan is faster (9 µs vs. 45 µs) because a small array fits in cache and
  the heap pays for object allocation and occasional compaction. At 100,000 items the heap is 33x
  faster than the scan and 4x faster than an indexed SQLite update and query.
- **The cost of the index**: rebuilding it takes about 16 ms at 1,000 items and about 260 ms at
  100,000. The app rebuilds it each time Room publishes a new list, on the main thread. That is
  fine for an inventory of hundreds or a few thousand items, where a search keystroke then costs
  microseconds instead of a full scan. For very large inventories the next step would be to apply
  changes incrementally (`put`/`remove` already support that) or rebuild on a background thread.

## Conclusion

For the sizes this app is realistically used at (hundreds to low thousands of items), every
approach is fast enough for a person, and a linear scan is competitive. The in-memory structures
win clearly from about 10,000 items up, and they also give features the scan alone does not:
duplicate detection by name, results already in alphabetical order, and an always-ready
lowest-stock list. The database stays the source of truth; the index is a read-side cache.
