package com.example.firstapp_luismunoz.data.database;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import androidx.annotation.VisibleForTesting;

import com.example.firstapp_luismunoz.data.dao.ItemDao;
import com.example.firstapp_luismunoz.data.dao.UserDao;
import com.example.firstapp_luismunoz.model.Item;
import com.example.firstapp_luismunoz.model.User;
import com.example.firstapp_luismunoz.utils.PasswordHasher;
import com.example.firstapp_luismunoz.utils.Validator;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * One-time import of the original app's database.
 *
 * <p>The CS 360 version stored everything in "AppDatabase.db" through a hand-written
 * SQLiteOpenHelper: usernames and <b>plain-text passwords</b>, and items with quantity stored as
 * TEXT. The refactored app uses a different file, so without this class that file, passwords and
 * all, would stay on the device forever and its data would be lost to the user.
 *
 * <p>The import:
 * <ul>
 *   <li>hashes every password with a new random salt on the way in (the plain text never reaches
 *       the new database),</li>
 *   <li>converts text quantities to whole numbers; anything unreadable or negative becomes 0,</li>
 *   <li>assigns the shared legacy items to the first imported account and merges names that
 *       differ only by case,</li>
 *   <li>runs inside one Room transaction, so it either completes or changes nothing,</li>
 *   <li>deletes the legacy file (and its journal) only after the transaction commits. If anything
 *       fails, the file is kept and the import is tried again on the next start.</li>
 * </ul>
 */
public class LegacyDatabaseImporter {

    private static final String TAG = "LegacyImport";

    /** File name used by the original app's DatabaseHelper. */
    public static final String LEGACY_DATABASE_NAME = "AppDatabase.db";

    public enum Result { NO_LEGACY_DATABASE, IMPORTED, FAILED_KEPT_LEGACY_FILE }

    private final AppDatabase database;
    private final File legacyFile;
    private final UnaryOperator<String> passwordHasher;

    public LegacyDatabaseImporter(Context context, AppDatabase database) {
        this(context, database, context.getDatabasePath(LEGACY_DATABASE_NAME), PasswordHasher::hash);
    }

    @VisibleForTesting
    LegacyDatabaseImporter(Context context, AppDatabase database, File legacyFile, UnaryOperator<String> passwordHasher) {
        this.database = database;
        this.legacyFile = legacyFile;
        this.passwordHasher = passwordHasher;
    }

    /** Must run off the main thread: it hashes passwords and writes to the database. */
    public Result importIfPresent() {
        if (!legacyFile.exists()) return Result.NO_LEGACY_DATABASE;

        List<String[]> legacyUsers = new ArrayList<>();
        List<String[]> legacyItems = new ArrayList<>();
        try (SQLiteDatabase legacy = SQLiteDatabase.openDatabase(legacyFile.getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
            readRows(legacy, "SELECT username, password FROM users ORDER BY rowid", legacyUsers);
            // Column names exactly as the original DatabaseHelper declared them.
            readRows(legacy, "SELECT itemName, itemQuantity FROM items ORDER BY id", legacyItems);
        } catch (RuntimeException e) {
            Log.w(TAG, "Could not read legacy database; keeping it for a later attempt", e);
            return Result.FAILED_KEPT_LEGACY_FILE;
        }

        try {
            database.runInTransaction(() -> copy(legacyUsers, legacyItems));
        } catch (RuntimeException e) {
            // runInTransaction has already rolled back: nothing was written.
            Log.w(TAG, "Legacy import failed and was rolled back; keeping the legacy file", e);
            return Result.FAILED_KEPT_LEGACY_FILE;
        }

        // Only now is it safe to remove the plain-text passwords from the device.
        if (!SQLiteDatabase.deleteDatabase(legacyFile)) {
            Log.w(TAG, "Imported, but the legacy file could not be deleted");
        }
        return Result.IMPORTED;
    }

    private void copy(List<String[]> legacyUsers, List<String[]> legacyItems) {
        UserDao users = database.userDao();
        ItemDao items = database.itemDao();

        for (String[] row : legacyUsers) {
            String username = row[0] == null ? "" : row[0].trim();
            String password = row[1];
            // Skip rows the new app could never log in with. Short legacy passwords are kept so
            // the owner can still sign in; the length rule applies to new registrations.
            if (username.isEmpty() || password == null || password.isEmpty()) continue;
            if (users.findByUsername(username) != null) continue; // already imported or registered
            users.insert(new User(username, passwordHasher.apply(password)));
        }

        User owner = users.findFirstUser();
        if (owner == null) return; // no account: the legacy items were never reachable

        for (String[] row : legacyItems) {
            String name = row[0] == null ? "" : row[0].trim();
            if (name.isEmpty()) continue;
            if (name.length() > Validator.MAX_ITEM_NAME_LENGTH) name = name.substring(0, Validator.MAX_ITEM_NAME_LENGTH);
            int quantity = parseQuantity(row[1]);

            Item existing = items.findByName(owner.getId(), name);
            if (existing == null) {
                items.insert(new Item(0, owner.getId(), name, quantity));
            } else {
                int total = (int) Math.min((long) existing.getQuantity() + quantity, Validator.MAX_QUANTITY);
                items.updateQuantity(existing.getId(), owner.getId(), total);
            }
        }
    }

    /** The legacy column was TEXT, so it may hold anything. Unreadable or negative values become 0. */
    @VisibleForTesting
    static int parseQuantity(String text) {
        if (text == null) return 0;
        try {
            long value = Long.parseLong(text.trim());
            return (int) Math.max(0, Math.min(value, Validator.MAX_QUANTITY));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void readRows(SQLiteDatabase db, String sql, List<String[]> out) {
        try (Cursor c = db.rawQuery(sql, null)) {
            while (c.moveToNext()) out.add(new String[]{c.getString(0), c.getString(1)});
        }
    }
}
