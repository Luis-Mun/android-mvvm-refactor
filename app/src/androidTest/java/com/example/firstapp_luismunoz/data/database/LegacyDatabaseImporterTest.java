package com.example.firstapp_luismunoz.data.database;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.firstapp_luismunoz.model.Item;
import com.example.firstapp_luismunoz.model.User;
import com.example.firstapp_luismunoz.utils.PasswordHasher;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

/** Imports a database in the original CS 360 app's exact format (plain-text passwords, TEXT quantities). */
@RunWith(AndroidJUnit4.class)
public class LegacyDatabaseImporterTest {

    private Context context;
    private AppDatabase db;
    private File legacyFile;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        db = AppDatabase.configure(Room.inMemoryDatabaseBuilder(context, AppDatabase.class))
                .allowMainThreadQueries().build();
        legacyFile = new File(context.getCacheDir(), "legacy-test-AppDatabase.db");
        SQLiteDatabase.deleteDatabase(legacyFile);
        createLegacyDatabase(legacyFile);
    }

    @After
    public void tearDown() {
        db.close();
        SQLiteDatabase.deleteDatabase(legacyFile);
    }

    @Test
    public void import_hashesPasswordsConvertsQuantitiesAndDeletesTheOldFile() {
        LegacyDatabaseImporter importer = new LegacyDatabaseImporter(context, db, legacyFile, PasswordHasher::hash);

        assertEquals(LegacyDatabaseImporter.Result.IMPORTED, importer.importIfPresent());

        User luis = db.userDao().findByUsername("luis");
        assertNotEquals("secret1", luis.getPasswordHash());           // no plain text in the new database
        assertTrue(PasswordHasher.verify("secret1", luis.getPasswordHash()));
        assertTrue(PasswordHasher.verify("pw", db.userDao().findByUsername("maria").getPasswordHash()));
        assertNull(db.userDao().findByUsername(""));                  // blank legacy row skipped

        long owner = db.userDao().findFirstUser().getId();
        assertEquals(luis.getId(), owner);
        assertEquals(15, db.itemDao().findByName(owner, "apples").getQuantity()); // "12" + " 3 " merged
        assertEquals(0, db.itemDao().findByName(owner, "Pears").getQuantity());   // "abc" -> 0
        assertEquals(0, db.itemDao().findByName(owner, "Plums").getQuantity());   // "-4" -> 0
        Item injection = db.itemDao().findByName(owner, "x'); DROP TABLE items;--");
        assertEquals(1, injection.getQuantity());
        assertEquals(4, db.itemDao().countForOwner(owner));

        assertFalse("plain-text database must be removed", legacyFile.exists());
        assertEquals(LegacyDatabaseImporter.Result.NO_LEGACY_DATABASE, importer.importIfPresent());
    }

    @Test
    public void failureHalfway_rollsBackAndKeepsTheLegacyFile() {
        AtomicInteger calls = new AtomicInteger();
        UnaryOperator<String> failsOnSecondUser = password -> {
            if (calls.incrementAndGet() == 2) throw new IllegalStateException("simulated failure");
            return PasswordHasher.hash(password);
        };
        LegacyDatabaseImporter importer = new LegacyDatabaseImporter(context, db, legacyFile, failsOnSecondUser);

        assertEquals(LegacyDatabaseImporter.Result.FAILED_KEPT_LEGACY_FILE, importer.importIfPresent());

        assertNull("first user's insert must be rolled back", db.userDao().findByUsername("luis"));
        assertNull(db.userDao().findFirstUser());
        assertTrue("legacy file is kept for a later attempt", legacyFile.exists());

        // The next start retries, and this time it succeeds.
        LegacyDatabaseImporter retry = new LegacyDatabaseImporter(context, db, legacyFile, PasswordHasher::hash);
        assertEquals(LegacyDatabaseImporter.Result.IMPORTED, retry.importIfPresent());
    }

    @Test
    public void parseQuantity_handlesAnythingTheTextColumnHeld() {
        assertEquals(7, LegacyDatabaseImporter.parseQuantity(" 7 "));
        assertEquals(0, LegacyDatabaseImporter.parseQuantity("-3"));
        assertEquals(0, LegacyDatabaseImporter.parseQuantity("abc"));
        assertEquals(0, LegacyDatabaseImporter.parseQuantity(null));
        assertEquals(999_999, LegacyDatabaseImporter.parseQuantity("99999999999"));
    }

    /** The original DatabaseHelper's exact schema (copied from its column constants) and the kind of data it allowed. */
    private static void createLegacyDatabase(File file) {
        try (SQLiteDatabase legacy = SQLiteDatabase.openOrCreateDatabase(file, null)) {
            legacy.execSQL("CREATE TABLE users (username TEXT PRIMARY KEY, password TEXT)");
            legacy.execSQL("CREATE TABLE items (id INTEGER PRIMARY KEY AUTOINCREMENT, itemName TEXT, itemQuantity TEXT)");
            legacy.execSQL("INSERT INTO users VALUES ('luis', 'secret1')");
            legacy.execSQL("INSERT INTO users VALUES ('maria', 'pw')");
            legacy.execSQL("INSERT INTO users VALUES ('', 'nobody')");
            legacy.execSQL("INSERT INTO items (itemName, itemQuantity) VALUES ('Apples', '12')");
            legacy.execSQL("INSERT INTO items (itemName, itemQuantity) VALUES ('Pears', 'abc')");
            legacy.execSQL("INSERT INTO items (itemName, itemQuantity) VALUES ('apples', ' 3 ')");
            legacy.execSQL("INSERT INTO items (itemName, itemQuantity) VALUES ('Plums', '-4')");
            legacy.execSQL("INSERT INTO items (itemName, itemQuantity) VALUES (?, '1')",
                    new Object[]{"x'); DROP TABLE items;--"});
            legacy.execSQL("INSERT INTO items (itemName, itemQuantity) VALUES ('   ', '5')");
        }
    }
}
