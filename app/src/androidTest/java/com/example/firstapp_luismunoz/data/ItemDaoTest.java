package com.example.firstapp_luismunoz.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteConstraintException;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.firstapp_luismunoz.data.dao.ItemDao;
import com.example.firstapp_luismunoz.data.dao.UserDao;
import com.example.firstapp_luismunoz.data.database.AppDatabase;
import com.example.firstapp_luismunoz.model.Item;
import com.example.firstapp_luismunoz.model.User;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Runs the DAOs and the schema's integrity rules against a real (in-memory) SQLite database. */
@RunWith(AndroidJUnit4.class)
public class ItemDaoTest {

    private AppDatabase db;
    private ItemDao items;
    private UserDao users;
    private long luis;
    private long maria;

    @Before
    public void createDb() {
        Context context = ApplicationProvider.getApplicationContext();
        db = AppDatabase.configure(Room.inMemoryDatabaseBuilder(context, AppDatabase.class))
                .allowMainThreadQueries().build();
        items = db.itemDao();
        users = db.userDao();
        luis = users.insert(new User("luis", "pbkdf2$1$AA==$AA=="));
        maria = users.insert(new User("maria", "pbkdf2$1$AA==$AA=="));
    }

    @After
    public void closeDb() {
        db.close();
    }

    @Test
    public void insertUpdateDelete_forTheOwner() {
        long id = items.insert(new Item(0, luis, "Apples", 4));
        assertEquals(4, items.findById(id, luis).getQuantity());
        assertEquals(1, items.updateQuantity(id, luis, 9));
        assertEquals(9, items.findById(id, luis).getQuantity());
        assertEquals(1, items.deleteById(id, luis));
        assertNull(items.findById(id, luis));
    }

    @Test
    public void anotherUserCannotSeeUpdateOrDeleteMyItem() {
        long id = items.insert(new Item(0, luis, "Apples", 4));

        assertNull(items.findById(id, maria));
        assertEquals(0, items.updateQuantity(id, maria, 999));
        assertEquals(0, items.deleteById(id, maria));
        assertEquals(4, items.findById(id, luis).getQuantity());
        assertEquals(0, items.countForOwner(maria));
    }

    @Test
    public void sameNameIsAllowedForDifferentUsers() {
        items.insert(new Item(0, luis, "Apples", 4));
        items.insert(new Item(0, maria, "Apples", 7));
        assertEquals(1, items.countForOwner(luis));
        assertEquals(1, items.countForOwner(maria));
    }

    @Test
    public void duplicateNameForSameUser_ignoringCase_isRejected() {
        items.insert(new Item(0, luis, "Apples", 4));
        try {
            items.insert(new Item(0, luis, "APPLES", 1));
            fail("UNIQUE(owner_id, name) should reject a case-insensitive duplicate");
        } catch (SQLiteConstraintException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("UNIQUE"));
        }
        assertEquals("Apples", items.findByName(luis, "apples").getName());
    }

    @Test
    public void negativeQuantity_isRejectedOnInsertAndUpdate() {
        try {
            items.insert(new Item(0, luis, "Apples", -1));
            fail("trigger should reject a negative quantity");
        } catch (SQLiteConstraintException expected) {
            assertTrue(expected.getMessage().contains("quantity must not be negative"));
        }
        long id = items.insert(new Item(0, luis, "Pears", 2));
        try {
            items.updateQuantity(id, luis, -5);
            fail("trigger should reject a negative quantity");
        } catch (SQLiteConstraintException expected) {
            assertEquals(2, items.findById(id, luis).getQuantity());
        }
    }

    @Test
    public void itemForUnknownOwner_isRejectedByForeignKey() {
        try {
            items.insert(new Item(0, 12345, "Ghost", 1));
            fail("foreign key should reject an owner that does not exist");
        } catch (SQLiteConstraintException expected) {
            assertTrue(expected.getMessage().contains("FOREIGN KEY"));
        }
    }

    @Test
    public void deletingAUser_deletesTheirItems() {
        items.insert(new Item(0, luis, "Apples", 4));
        items.insert(new Item(0, maria, "Pears", 2));

        db.getOpenHelper().getWritableDatabase().execSQL("DELETE FROM users WHERE id = " + luis);

        assertEquals(0, items.countForOwner(luis));
        assertEquals(1, items.countForOwner(maria));
    }

    @Test
    public void injectionStyleText_isStoredAsPlainData() {
        String name = "Robert'); DROP TABLE items;--";
        long id = items.insert(new Item(0, luis, name, 1));

        assertEquals(name, items.findById(id, luis).getName());
        assertNotNull(items.findByName(luis, name));
        try (Cursor c = db.query("SELECT COUNT(*) FROM items", null)) {
            c.moveToFirst();
            assertEquals(1, c.getInt(0)); // the table is still there
        }
        assertNull(users.findByUsername("x' OR '1'='1"));
    }

    @Test
    public void usernamesAreUniqueIgnoringCase() {
        assertEquals(-1, users.insert(new User("LUIS", "pbkdf2$1$AA==$AA==")));
        assertEquals(luis, users.findByUsername("Luis").getId());
    }
}
