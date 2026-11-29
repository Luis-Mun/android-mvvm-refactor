package com.example.firstapp_luismunoz.benchmark;

import static org.junit.Assert.assertEquals;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDoneException;
import android.database.sqlite.SQLiteStatement;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.firstapp_luismunoz.inventory.InventoryIndex;
import com.example.firstapp_luismunoz.model.Item;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Measures whether the in-memory structures in {@link InventoryIndex} are worth their extra
 * memory, compared with (a) an indexed SQLite table, which is what Room would query, and (b) a
 * plain linear scan of a list, which is what the original app effectively offered.
 *
 * <p>Runs on a device or emulator: {@code ./gradlew connectedDebugAndroidTest}. Results are
 * written to logcat under the tag {@value #TAG} as CSV lines:
 * {@code size,operation,approach,microsPerOp}. Each number is the median of {@value #ROUNDS}
 * timed rounds after {@value #WARMUP_ROUNDS} warm-up rounds, with the same random seed for every
 * approach so they answer identical queries.
 */
@RunWith(AndroidJUnit4.class)
public class InventoryBenchmarkTest {

    private static final String TAG = "InventoryBenchmark";
    private static final int[] SIZES = {1_000, 10_000, 100_000};
    private static final int LOOKUPS = 500;
    private static final int PREFIXES = 100;
    private static final int UPDATES = 300;
    private static final int WARMUP_ROUNDS = 2;
    private static final int ROUNDS = 5;
    private static final long SEED = 499;

    @Test
    public void benchmark() {
        // One unreported pass so the runtime has compiled every code path before timing starts.
        reporting = false;
        runSize(SIZES[0]);
        reporting = true;

        Log.i(TAG, "size,operation,approach,microsPerOp");
        for (int size : SIZES) {
            runSize(size);
        }
    }

    private void runSize(int n) {
        List<Item> items = generate(n);

        // --- build costs ---
        InventoryIndex index = new InventoryIndex();
        report(n, "build", "InventoryIndex", median(() -> index.rebuild(items), 1), 1);

        SQLiteDatabase db = SQLiteDatabase.create(null);
        long dbBuildNanos = time(() -> buildTable(db, items));
        report(n, "build", "SQLite+index", dbBuildNanos, 1);

        List<Item> list = new ArrayList<>(items);
        List<String> lookupNames = sampleNames(items, LOOKUPS, new Random(SEED));
        List<String> prefixes = samplePrefixes(items, PREFIXES, new Random(SEED + 1));

        // --- exact lookup by name ---
        report(n, "exact lookup", "HashMap", median(() -> {
            for (String name : lookupNames) index.findByName(name);
        }, LOOKUPS), LOOKUPS);
        SQLiteStatement byName = db.compileStatement("SELECT quantity FROM items WHERE name_key = ?");
        report(n, "exact lookup", "SQLite+index", median(() -> {
            for (String name : lookupNames) {
                byName.bindString(1, InventoryIndex.normalize(name));
                try {
                    byName.simpleQueryForLong();
                } catch (SQLiteDoneException notFound) {
                    // a missing name: the same "not found" answer the other approaches return
                }
            }
        }, LOOKUPS), LOOKUPS);
        report(n, "exact lookup", "Linear scan", median(() -> {
            for (String name : lookupNames) linearFind(list, name);
        }, LOOKUPS), LOOKUPS);

        // --- prefix search (materialize all matches) ---
        assertEquals(linearPrefix(list, prefixes.get(0)).size(), index.searchPrefix(prefixes.get(0)).size());
        report(n, "prefix search", "TreeMap", median(() -> {
            for (String p : prefixes) index.searchPrefix(p);
        }, PREFIXES), PREFIXES);
        report(n, "prefix search", "SQLite+index", median(() -> {
            for (String p : prefixes) sqlPrefix(db, p);
        }, PREFIXES), PREFIXES);
        report(n, "prefix search", "Linear scan", median(() -> {
            for (String p : prefixes) linearPrefix(list, p);
        }, PREFIXES), PREFIXES);

        // --- change a quantity, then ask for the lowest-stock item ---
        // Each approach gets its own copy of the data and the same sequence of changes.
        report(n, "update + lowest", "Min-heap", median(() -> {
            Random r = new Random(SEED + 2);
            for (int i = 0; i < UPDATES; i++) {
                Item item = items.get(r.nextInt(n));
                index.put(item.withQuantity(r.nextInt(1000)));
                index.peekLowestStock();
            }
        }, UPDATES), UPDATES);
        SQLiteStatement update = db.compileStatement("UPDATE items SET quantity = ? WHERE id = ?");
        SQLiteStatement lowest = db.compileStatement("SELECT id FROM items ORDER BY quantity, name_key LIMIT 1");
        report(n, "update + lowest", "SQLite+index", median(() -> {
            Random r = new Random(SEED + 2);
            for (int i = 0; i < UPDATES; i++) {
                Item item = items.get(r.nextInt(n));
                update.bindLong(1, r.nextInt(1000));
                update.bindLong(2, item.getId());
                update.executeUpdateDelete();
                lowest.simpleQueryForLong();
            }
        }, UPDATES), UPDATES);
        report(n, "update + lowest", "Linear scan", median(() -> {
            Random r = new Random(SEED + 2);
            for (int i = 0; i < UPDATES; i++) {
                int slot = r.nextInt(n);
                list.set(slot, list.get(slot).withQuantity(r.nextInt(1000)));
                linearLowest(list);
            }
        }, UPDATES), UPDATES);

        db.close();
    }

    // --- data ---

    private static final String[] WORDS = {
            "apple", "apricot", "avocado", "banana", "blueberry", "cherry", "coconut", "date",
            "fig", "grape", "guava", "kiwi", "lemon", "lime", "mango", "melon", "nectarine",
            "olive", "orange", "papaya", "peach", "pear", "plum", "quince", "raspberry"};

    /** n items with unique names such as "Mango Shelf 0412 Blue". */
    private static List<Item> generate(int n) {
        Random r = new Random(SEED);
        String[] colors = {"Red", "Blue", "Green", "Gold", "Gray"};
        List<Item> items = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String word = WORDS[r.nextInt(WORDS.length)];
            String name = Character.toUpperCase(word.charAt(0)) + word.substring(1)
                    + String.format(Locale.ROOT, " Shelf %06d ", i) + colors[r.nextInt(colors.length)];
            items.add(new Item(i + 1, name, r.nextInt(1000)));
        }
        return items;
    }

    private static List<String> sampleNames(List<Item> items, int count, Random r) {
        List<String> names = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            // One in ten lookups is for a name that does not exist.
            names.add(i % 10 == 0 ? "missing item " + i : items.get(r.nextInt(items.size())).getName().toUpperCase(Locale.ROOT));
        }
        return names;
    }

    /** Prefixes long enough to be selective, like a user who has typed a word and a shelf digit. */
    private static List<String> samplePrefixes(List<Item> items, int count, Random r) {
        List<String> prefixes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String name = items.get(r.nextInt(items.size())).getName();
            int cut = name.indexOf("Shelf") + "Shelf ".length() + 3; // e.g. "Mango Shelf 041"
            prefixes.add(name.substring(0, Math.min(cut, name.length())));
        }
        return prefixes;
    }

    private static void buildTable(SQLiteDatabase db, List<Item> items) {
        db.execSQL("CREATE TABLE items (id INTEGER PRIMARY KEY, name TEXT NOT NULL, "
                + "name_key TEXT NOT NULL, quantity INTEGER NOT NULL)");
        db.beginTransaction();
        try {
            ContentValues values = new ContentValues();
            for (Item item : items) {
                values.put("id", item.getId());
                values.put("name", item.getName());
                values.put("name_key", InventoryIndex.normalize(item.getName()));
                values.put("quantity", item.getQuantity());
                db.insert("items", null, values);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        db.execSQL("CREATE INDEX idx_items_name_key ON items(name_key)");
        db.execSQL("CREATE INDEX idx_items_quantity ON items(quantity, name_key)");
    }

    // --- the approaches being compared ---

    /** Case-insensitive comparison without allocating, so the scan is not slowed by garbage. */
    private static Item linearFind(List<Item> list, String name) {
        String key = name.trim();
        for (Item item : list) {
            if (item.getName().equalsIgnoreCase(key)) return item;
        }
        return null;
    }

    private static List<Item> linearPrefix(List<Item> list, String prefix) {
        String p = prefix.trim();
        List<Item> matches = new ArrayList<>();
        for (Item item : list) {
            if (item.getName().regionMatches(true, 0, p, 0, p.length())) matches.add(item);
        }
        matches.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return matches;
    }

    /** Range query on the indexed key, the usual way to make a prefix search use a B-tree index. */
    private static List<Item> sqlPrefix(SQLiteDatabase db, String prefix) {
        String p = InventoryIndex.normalize(prefix);
        List<Item> matches = new ArrayList<>();
        try (Cursor c = db.rawQuery(
                "SELECT id, name, quantity FROM items WHERE name_key >= ? AND name_key < ? ORDER BY name_key",
                new String[]{p, p + '￿'})) {
            while (c.moveToNext()) matches.add(new Item(c.getLong(0), c.getString(1), c.getInt(2)));
        }
        return matches;
    }

    private static Item linearLowest(List<Item> list) {
        Item lowest = null;
        for (Item item : list) {
            if (lowest == null || item.getQuantity() < lowest.getQuantity()) lowest = item;
        }
        return lowest;
    }

    // --- timing ---

    private static long time(Runnable work) {
        long start = System.nanoTime();
        work.run();
        return System.nanoTime() - start;
    }

    /** Median wall time of one round, in nanoseconds. */
    private static long median(Runnable round, int opsPerRound) {
        for (int i = 0; i < WARMUP_ROUNDS; i++) round.run();
        long[] samples = new long[ROUNDS];
        for (int i = 0; i < ROUNDS; i++) samples[i] = time(round);
        Arrays.sort(samples);
        return samples[ROUNDS / 2];
    }

    private static boolean reporting = true;

    private static void report(int size, String operation, String approach, long nanosPerRound, int ops) {
        if (!reporting) return;
        double microsPerOp = nanosPerRound / 1000.0 / ops;
        Log.i(TAG, String.format(Locale.ROOT, "%d,%s,%s,%.3f", size, operation, approach, microsPerOp));
    }
}
