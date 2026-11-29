package com.example.firstapp_luismunoz.inventory;

import com.example.firstapp_luismunoz.model.Item;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;

/**
 * In-memory index over the inventory that answers the questions the original app could not:
 * "do I already have this item?", "which items start with these letters?", "what is sorted by
 * quantity?" and "what is running lowest?".
 *
 * <p>Each question gets the structure that suits it:
 * <ul>
 *   <li>{@link HashMap} by normalized name for exact lookups and duplicate detection: O(1) average.</li>
 *   <li>{@link TreeMap} keyed by normalized name for prefix search: O(log n + k) for k matches,
 *       and names come out already in alphabetical order, so sorting by name is an O(n) walk.</li>
 *   <li>{@link PriorityQueue} (a binary min-heap) ordered by quantity for the lowest-stock items:
 *       O(log n) to insert, and the lowest item is at the top.</li>
 * </ul>
 *
 * <p>Java's PriorityQueue needs O(n) to remove an arbitrary entry, so when an item's quantity
 * changes or it is deleted, the old heap entry is left in place and marked stale through a version
 * number. Stale entries are thrown away when they reach the top ("lazy deletion"). This keeps every
 * update at O(log n) at the cost of some extra entries in the heap, which {@link #compactHeap()}
 * clears out when they outnumber the live ones.
 *
 * <p>Not thread-safe; the ViewModel uses it from the main thread only.
 */
public final class InventoryIndex {

    /** Orders the grid can be sorted by. */
    public enum SortOrder { NAME, QUANTITY_LOW_FIRST, QUANTITY_HIGH_FIRST }

    /** Separates a name from its id in TreeMap keys, so two rows with the same name never collide. */
    private static final char KEY_SEPARATOR = '\u0000';

    /** Sorts after every character a name can contain, used to close a prefix range. */
    private static final char RANGE_END = '￿';

    private static final Comparator<Item> BY_QUANTITY_THEN_NAME = Comparator
            .comparingInt(Item::getQuantity)
            .thenComparing(item -> normalize(item.getName()))
            .thenComparingLong(Item::getId);

    private final Map<Long, Item> byId = new HashMap<>();
    private final Map<String, Item> byName = new HashMap<>();
    private final TreeMap<String, Item> sortedNames = new TreeMap<>();
    private final Map<Long, Integer> versions = new HashMap<>();
    private final PriorityQueue<StockEntry> lowStockHeap = new PriorityQueue<>();
    private int nextVersion = 0;

    /** Trims and lowercases a name so "Apples", " apples " and "APPLES" are one item. */
    public static String normalize(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    /** Replaces the contents with a fresh snapshot from the database. O(n log n). */
    public void rebuild(Collection<Item> items) {
        byId.clear();
        byName.clear();
        sortedNames.clear();
        versions.clear();
        lowStockHeap.clear();
        List<StockEntry> entries = new ArrayList<>(items.size());
        for (Item item : items) {
            entries.add(index(item));
        }
        lowStockHeap.addAll(entries);
    }

    /** Adds an item or replaces the stored version of it (same id). O(log n). */
    public void put(Item item) {
        removeFromMaps(item.getId());
        lowStockHeap.add(index(item));
        compactHeapIfMostlyStale();
    }

    /** Removes an item by id. O(log n); its heap entry becomes stale and is dropped lazily. */
    public void remove(long id) {
        removeFromMaps(id);
        versions.remove(id);
        compactHeapIfMostlyStale();
    }

    public int size() {
        return byId.size();
    }

    /** Exact, case-insensitive lookup. O(1) average. Returns null if there is no such item. */
    public Item findByName(String name) {
        return byName.get(normalize(name));
    }

    /**
     * Items whose name starts with {@code prefix}, ignoring case, in alphabetical order.
     * O(log n + k). A blank prefix returns every item.
     */
    public List<Item> searchPrefix(String prefix) {
        String p = normalize(prefix);
        if (p.isEmpty()) return new ArrayList<>(sortedNames.values());
        return new ArrayList<>(sortedNames.subMap(p, true, p + RANGE_END, false).values());
    }

    /** Returns {@code items} in the requested order without changing the input list. */
    public static List<Item> sort(List<Item> items, SortOrder order) {
        List<Item> sorted = new ArrayList<>(items);
        switch (order) {
            case QUANTITY_LOW_FIRST:
                sorted.sort(BY_QUANTITY_THEN_NAME); // O(n log n)
                break;
            case QUANTITY_HIGH_FIRST:
                sorted.sort(BY_QUANTITY_THEN_NAME.reversed());
                break;
            case NAME:
            default:
                sorted.sort(Comparator.comparing((Item item) -> normalize(item.getName()))
                        .thenComparingLong(Item::getId));
                break;
        }
        return sorted;
    }

    /** The item with the lowest quantity, or null when empty. Amortized O(log n). */
    public Item peekLowestStock() {
        discardStaleTop();
        StockEntry top = lowStockHeap.peek();
        return top == null ? null : byId.get(top.id);
    }

    /**
     * Up to {@code count} items with the lowest quantities, lowest first. Works on a copy of the
     * heap so the index is unchanged: O(m) to copy a heap of m entries, then O(log m) per item
     * taken, which is why the ViewModel only asks for a handful.
     */
    public List<Item> lowestStock(int count) {
        discardStaleTop();
        List<Item> result = new ArrayList<>(Math.min(count, byId.size()));
        PriorityQueue<StockEntry> copy = new PriorityQueue<>(lowStockHeap);
        Set<Long> seen = new HashSet<>();
        while (result.size() < count && !copy.isEmpty()) {
            StockEntry entry = copy.poll();
            if (isCurrent(entry) && seen.add(entry.id)) result.add(byId.get(entry.id));
        }
        return result;
    }

    /** Number of entries in the heap, including stale ones. Exposed for tests. */
    int heapSizeForTesting() {
        return lowStockHeap.size();
    }

    /** Rebuilds the heap from live items only. O(n). */
    void compactHeap() {
        List<StockEntry> live = new ArrayList<>(byId.size());
        for (StockEntry entry : lowStockHeap) {
            if (isCurrent(entry)) live.add(entry);
        }
        lowStockHeap.clear();
        lowStockHeap.addAll(live);
    }

    // --- internals ---

    private StockEntry index(Item item) {
        String key = normalize(item.getName());
        byId.put(item.getId(), item);
        // Keep the first item seen for a name, so exact lookups are stable if old duplicates exist.
        byName.putIfAbsent(key, item);
        sortedNames.put(key + KEY_SEPARATOR + item.getId(), item);
        int version = nextVersion++;
        versions.put(item.getId(), version);
        return new StockEntry(item.getQuantity(), key, item.getId(), version);
    }

    private void removeFromMaps(long id) {
        Item old = byId.remove(id);
        if (old == null) return;
        String key = normalize(old.getName());
        sortedNames.remove(key + KEY_SEPARATOR + id);
        if (byName.get(key) != null && byName.get(key).getId() == id) {
            byName.remove(key);
            // Another row with the same name (left over from before duplicates were blocked) takes over.
            Map.Entry<String, Item> next = sortedNames.ceilingEntry(key + KEY_SEPARATOR);
            if (next != null && next.getKey().startsWith(key + KEY_SEPARATOR)) byName.put(key, next.getValue());
        }
    }

    private boolean isCurrent(StockEntry entry) {
        Integer current = versions.get(entry.id);
        return current != null && current == entry.version;
    }

    private void discardStaleTop() {
        while (!lowStockHeap.isEmpty() && !isCurrent(lowStockHeap.peek())) {
            lowStockHeap.poll();
        }
    }

    private void compactHeapIfMostlyStale() {
        if (lowStockHeap.size() > 2 * byId.size() + 16) compactHeap();
    }

    /** Heap entry: a snapshot of one item's quantity at one version. */
    private static final class StockEntry implements Comparable<StockEntry> {
        final int quantity;
        final String key;
        final long id;
        final int version;

        StockEntry(int quantity, String key, long id, int version) {
            this.quantity = quantity;
            this.key = key;
            this.id = id;
            this.version = version;
        }

        @Override
        public int compareTo(StockEntry other) {
            if (quantity != other.quantity) return Integer.compare(quantity, other.quantity);
            int byKey = key.compareTo(other.key);
            return byKey != 0 ? byKey : Long.compare(id, other.id);
        }
    }
}
