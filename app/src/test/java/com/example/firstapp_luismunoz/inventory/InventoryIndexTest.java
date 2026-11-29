package com.example.firstapp_luismunoz.inventory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.example.firstapp_luismunoz.inventory.InventoryIndex.SortOrder;
import com.example.firstapp_luismunoz.model.Item;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

public class InventoryIndexTest {

    private InventoryIndex index;

    @Before
    public void setUp() {
        index = new InventoryIndex();
        index.rebuild(Arrays.asList(
                new Item(1, "Apples", 12),
                new Item(2, "Bananas", 0),
                new Item(3, "apricots", 4),
                new Item(4, "Cherries", 30),
                new Item(5, "Avocados", 4)));
    }

    // --- empty inventory ---

    @Test
    public void emptyIndex_answersEveryQuerySafely() {
        InventoryIndex empty = new InventoryIndex();
        empty.rebuild(new ArrayList<>());

        assertEquals(0, empty.size());
        assertNull(empty.findByName("Apples"));
        assertTrue(empty.searchPrefix("a").isEmpty());
        assertTrue(empty.searchPrefix("").isEmpty());
        assertNull(empty.peekLowestStock());
        assertTrue(empty.lowestStock(3).isEmpty());
    }

    // --- exact lookup / duplicate detection ---

    @Test
    public void findByName_ignoresCaseAndSurroundingSpaces() {
        assertEquals(1, index.findByName("APPLES").getId());
        assertEquals(1, index.findByName("  apples ").getId());
        assertNull(index.findByName("Apple"));
    }

    @Test
    public void normalize_treatsCaseVariantsAsOneName() {
        assertEquals(InventoryIndex.normalize("Apples"), InventoryIndex.normalize(" APPLES "));
        assertEquals("", InventoryIndex.normalize(null));
    }

    @Test
    public void legacyDuplicates_lookupFallsBackWhenOneIsRemoved() {
        InventoryIndex withDupes = new InventoryIndex();
        withDupes.rebuild(Arrays.asList(new Item(1, "Apples", 0), new Item(2, "apples", 5)));

        assertEquals(2, withDupes.searchPrefix("app").size()); // both rows stay visible
        assertEquals(1, withDupes.findByName("APPLES").getId());

        withDupes.remove(1);
        assertEquals(2, withDupes.findByName("apples").getId());
    }

    // --- prefix search ---

    @Test
    public void searchPrefix_returnsMatchesInAlphabeticalOrderIgnoringCase() {
        assertEquals(Arrays.asList(1L, 3L, 5L), ids(index.searchPrefix("A")));
        assertEquals(Arrays.asList(1L, 3L), ids(index.searchPrefix("ap")));
        assertEquals(Arrays.asList(3L), ids(index.searchPrefix("APR")));
    }

    @Test
    public void searchPrefix_noMatch_returnsEmpty() {
        assertTrue(index.searchPrefix("zz").isEmpty());
        assertTrue(index.searchPrefix("applesauce").isEmpty());
    }

    @Test
    public void searchPrefix_blank_returnsEverythingSortedByName() {
        assertEquals(Arrays.asList(1L, 3L, 5L, 2L, 4L), ids(index.searchPrefix("  ")));
    }

    // --- sorting ---

    @Test
    public void sort_byQuantity_bothDirections_breakTiesByName() {
        List<Item> all = index.searchPrefix("");
        assertEquals(Arrays.asList(2L, 3L, 5L, 1L, 4L), ids(InventoryIndex.sort(all, SortOrder.QUANTITY_LOW_FIRST)));
        assertEquals(Arrays.asList(4L, 1L, 5L, 3L, 2L), ids(InventoryIndex.sort(all, SortOrder.QUANTITY_HIGH_FIRST)));
    }

    @Test
    public void sort_doesNotChangeTheInputList() {
        List<Item> all = index.searchPrefix("");
        List<Item> copy = new ArrayList<>(all);
        InventoryIndex.sort(all, SortOrder.QUANTITY_HIGH_FIRST);
        assertEquals(copy, all);
    }

    // --- min-heap with lazy deletion ---

    @Test
    public void peekLowestStock_returnsSmallestQuantity() {
        assertEquals(2, index.peekLowestStock().getId());
        assertEquals(Arrays.asList(2L, 3L, 5L), ids(index.lowestStock(3)));
    }

    @Test
    public void staleHeapEntry_isSkippedAfterQuantityChanges() {
        index.put(new Item(2, "Bananas", 50)); // old entry (quantity 0) is now stale

        assertEquals(3, index.peekLowestStock().getId());
        assertEquals(50, index.findByName("bananas").getQuantity());
        assertEquals(Arrays.asList(3L, 5L, 1L), ids(index.lowestStock(3)));
    }

    @Test
    public void staleHeapEntry_isSkippedAfterRemove() {
        index.remove(2);

        assertNull(index.findByName("Bananas"));
        assertEquals(3, index.peekLowestStock().getId());
    }

    @Test
    public void lowestStock_neverListsAnItemTwice() {
        index.put(new Item(3, "apricots", 9));
        index.put(new Item(3, "apricots", 4)); // back to the old quantity: two entries look alike

        List<Long> lowest = ids(index.lowestStock(5));
        assertEquals(5, lowest.size());
        assertEquals(5, lowest.stream().distinct().count());
    }

    @Test
    public void lowestStock_doesNotModifyTheIndex() {
        index.lowestStock(5);
        assertEquals(2, index.peekLowestStock().getId());
        assertEquals(5, index.size());
    }

    @Test
    public void manyUpdates_heapIsCompactedAndStaysCorrect() {
        Random random = new Random(42);
        int[] quantities = {12, 0, 4, 30, 4};
        for (int i = 0; i < 1000; i++) {
            int slot = random.nextInt(5);
            quantities[slot] = random.nextInt(100);
            Item current = index.searchPrefix("").stream()
                    .filter(item -> item.getId() == slotId(slot)).findFirst().get();
            index.put(current.withQuantity(quantities[slot]));
        }
        int min = Arrays.stream(quantities).min().getAsInt();
        assertEquals(min, index.peekLowestStock().getQuantity());
        assertTrue("heap should be compacted, was " + index.heapSizeForTesting(),
                index.heapSizeForTesting() <= 2 * index.size() + 17);
    }

    private static long slotId(int slot) {
        return slot + 1;
    }

    private static List<Long> ids(List<Item> items) {
        List<Long> ids = new ArrayList<>();
        for (Item item : items) ids.add(item.getId());
        return ids;
    }
}
