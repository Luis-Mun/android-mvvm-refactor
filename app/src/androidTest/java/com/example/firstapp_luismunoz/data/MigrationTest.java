package com.example.firstapp_luismunoz.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.database.Cursor;
import android.database.sqlite.SQLiteConstraintException;

import androidx.room.testing.MigrationTestHelper;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.firstapp_luismunoz.data.database.AppDatabase;
import com.example.firstapp_luismunoz.data.database.Migrations;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Upgrades a real version 1 database to version 2. MigrationTestHelper also checks that the
 * migrated schema matches exactly what Room expects for version 2 (app/schemas/.../2.json).
 */
@RunWith(AndroidJUnit4.class)
public class MigrationTest {

    private static final String DB = "migration-test.db";

    @Rule
    public MigrationTestHelper helper = new MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(), AppDatabase.class.getCanonicalName(),
            new FrameworkSQLiteOpenHelperFactory());

    @Test
    public void migrate1To2_keepsAccountsAndItems() throws Exception {
        try (SupportSQLiteDatabase v1 = helper.createDatabase(DB, 1)) {
            // Version 1: usernames are case-sensitive keys, items are shared by everyone.
            v1.execSQL("INSERT INTO users (username, passwordHash) VALUES ('luis', 'hash-luis')");
            v1.execSQL("INSERT INTO users (username, passwordHash) VALUES ('maria', 'hash-maria')");
            v1.execSQL("INSERT INTO users (username, passwordHash) VALUES ('LUIS', 'hash-dup')");
            v1.execSQL("INSERT INTO items (name, quantity) VALUES ('Apples', 5)");
            v1.execSQL("INSERT INTO items (name, quantity) VALUES ('Pears', 2)");
            v1.execSQL("INSERT INTO items (name, quantity) VALUES ('apples', 3)");
            v1.execSQL("INSERT INTO items (name, quantity) VALUES ('Broken', -4)");
        }

        SupportSQLiteDatabase v2 = helper.runMigrationsAndValidate(DB, 2, true, Migrations.MIGRATION_1_2);

        // Users: numeric ids in registration order; "LUIS" collapsed into the first "luis".
        try (Cursor c = v2.query("SELECT id, username, password_hash FROM users ORDER BY id")) {
            assertEquals(2, c.getCount());
            c.moveToNext();
            assertEquals("luis", c.getString(1));
            assertEquals("hash-luis", c.getString(2));
            c.moveToNext();
            assertEquals("maria", c.getString(1));
        }

        // Items: owned by the first user, case duplicates merged, negative clamped to 0.
        try (Cursor c = v2.query("SELECT owner_id, name, quantity FROM items ORDER BY id")) {
            assertEquals(3, c.getCount());
            c.moveToNext();
            assertEquals(1, c.getLong(0));
            assertEquals("Apples", c.getString(1));
            assertEquals(8, c.getInt(2));
            c.moveToNext();
            assertEquals("Pears", c.getString(1));
            assertEquals(2, c.getInt(2));
            c.moveToNext();
            assertEquals("Broken", c.getString(1));
            assertEquals(0, c.getInt(2));
        }

        // The new rules are active on the migrated database.
        try {
            v2.execSQL("INSERT INTO items (owner_id, name, quantity) VALUES (1, 'PEARS', 1)");
            fail("UNIQUE(owner_id, name) should be enforced after migration");
        } catch (SQLiteConstraintException expected) { /* ok */ }
        try {
            v2.execSQL("UPDATE items SET quantity = -1 WHERE name = 'Pears'");
            fail("negative-quantity trigger should exist after migration");
        } catch (SQLiteConstraintException expected) { /* ok */ }
        v2.close();
    }

    @Test
    public void migrate1To2_withNoUsers_dropsUnreachableItems() throws Exception {
        try (SupportSQLiteDatabase v1 = helper.createDatabase(DB, 1)) {
            v1.execSQL("INSERT INTO items (name, quantity) VALUES ('Orphan', 1)");
        }
        SupportSQLiteDatabase v2 = helper.runMigrationsAndValidate(DB, 2, true, Migrations.MIGRATION_1_2);
        try (Cursor c = v2.query("SELECT COUNT(*) FROM items")) {
            c.moveToFirst();
            assertEquals(0, c.getInt(0));
        }
        v2.close();
    }

    @Test
    public void failedMigration_rollsBackAndKeepsVersion1Data() throws Exception {
        try (SupportSQLiteDatabase v1 = helper.createDatabase(DB, 1)) {
            v1.execSQL("INSERT INTO users (username, passwordHash) VALUES ('luis', 'hash-luis')");
            v1.execSQL("INSERT INTO items (name, quantity) VALUES ('Apples', 5)");
        }
        // A migration that does the real work and then fails part-way.
        androidx.room.migration.Migration broken = new androidx.room.migration.Migration(1, 2) {
            @Override
            public void migrate(SupportSQLiteDatabase db) {
                Migrations.MIGRATION_1_2.migrate(db);
                throw new IllegalStateException("simulated failure after the copy");
            }
        };
        try {
            helper.runMigrationsAndValidate(DB, 2, true, broken);
            fail("migration should have failed");
        } catch (RuntimeException expected) {
            Throwable root = expected;
            while (root.getCause() != null) root = root.getCause();
            assertEquals("simulated failure after the copy", root.getMessage());
        }

        // The upgrade ran in one transaction that rolled back: the file is still version 1 with its data.
        android.database.sqlite.SQLiteDatabase raw = android.database.sqlite.SQLiteDatabase.openDatabase(
                InstrumentationRegistry.getInstrumentation().getTargetContext().getDatabasePath(DB).getPath(),
                null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
        try (Cursor c = raw.rawQuery("SELECT passwordHash FROM users WHERE username = 'luis'", null)) {
            assertTrue(c.moveToFirst());
            assertEquals("hash-luis", c.getString(0));
        }
        try (Cursor c = raw.rawQuery("SELECT quantity FROM items WHERE name = 'Apples'", null)) {
            assertTrue(c.moveToFirst());
            assertEquals(5, c.getInt(0));
        }
        assertEquals(1, raw.getVersion());
        raw.close();
    }
}
