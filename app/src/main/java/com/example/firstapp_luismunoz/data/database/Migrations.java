package com.example.firstapp_luismunoz.data.database;

import androidx.annotation.NonNull;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

/**
 * Schema migrations. The original app's onUpgrade dropped both tables, so any schema change
 * erased every account and item. Room runs each migration inside one transaction: if any
 * statement fails, the whole upgrade rolls back and the old data is untouched.
 */
public final class Migrations {

    private Migrations() {}

    /** Matches {@code Validator.MAX_QUANTITY}; merged duplicate quantities are capped here. */
    static final int MAX_QUANTITY = 999_999;

    /**
     * Version 1 to 2:
     * <ol>
     *   <li>Users get a numeric id. Usernames become unique ignoring case; if version 1 held both
     *       "Luis" and "luis", the first registered account is kept.</li>
     *   <li>Items get an owner. Version 1 items were shared by everyone, so they are assigned to the
     *       first registered user, the account most likely to have created them.</li>
     *   <li>Items whose names differ only by case are merged into one row, adding the quantities,
     *       so the new UNIQUE(owner_id, name) rule holds.</li>
     *   <li>Negative quantities, which version 1 never allowed but did not forbid, become 0.</li>
     * </ol>
     * If there are no users, version 1 items could never have been seen (the app requires a login),
     * so they are not copied.
     */
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            // Move the old tables aside, so the new ones can be created under their final names and
            // the items foreign key points at the new users table from the start.
            db.execSQL("ALTER TABLE users RENAME TO users_v1");
            db.execSQL("ALTER TABLE items RENAME TO items_v1");

            // --- users ---
            db.execSQL("CREATE TABLE IF NOT EXISTS `users` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "`username` TEXT NOT NULL COLLATE NOCASE, `password_hash` TEXT NOT NULL)");
            db.execSQL("INSERT INTO users (username, password_hash) "
                    + "SELECT username, passwordHash FROM users_v1 "
                    + "WHERE rowid IN (SELECT MIN(rowid) FROM users_v1 GROUP BY username COLLATE NOCASE) "
                    + "ORDER BY rowid");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_users_username` ON `users` (`username`)");

            // --- items ---
            db.execSQL("CREATE TABLE IF NOT EXISTS `items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "`owner_id` INTEGER NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `quantity` INTEGER NOT NULL, "
                    + "FOREIGN KEY(`owner_id`) REFERENCES `users`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )");
            // One row per case-insensitive name. The first row's spelling wins; quantities are added
            // and clamped to 0..MAX_QUANTITY.
            db.execSQL("INSERT INTO items (owner_id, name, quantity) "
                    + "SELECT (SELECT MIN(id) FROM users), "
                    + "       (SELECT i2.name FROM items_v1 i2 WHERE i2.name = grp.name COLLATE NOCASE ORDER BY i2.id LIMIT 1), "
                    + "       MIN(" + MAX_QUANTITY + ", grp.total) "
                    + "FROM (SELECT name, SUM(MAX(0, quantity)) AS total, MIN(id) AS first_id "
                    + "      FROM items_v1 GROUP BY name COLLATE NOCASE) AS grp "
                    + "WHERE EXISTS (SELECT 1 FROM users) "
                    + "ORDER BY grp.first_id");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_items_owner_id_name` ON `items` (`owner_id`, `name`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_items_owner_id_quantity` ON `items` (`owner_id`, `quantity`)");

            db.execSQL("DROP TABLE items_v1");
            db.execSQL("DROP TABLE users_v1");
            createQuantityTriggers(db);
        }
    };

    /**
     * Room has no annotation for CHECK constraints, so these triggers give the same guarantee:
     * the database itself refuses a negative quantity, whatever code path tries to write one.
     */
    public static void createQuantityTriggers(SupportSQLiteDatabase db) {
        db.execSQL("CREATE TRIGGER IF NOT EXISTS items_quantity_not_negative_insert "
                + "BEFORE INSERT ON items WHEN NEW.quantity < 0 "
                + "BEGIN SELECT RAISE(ABORT, 'quantity must not be negative'); END");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS items_quantity_not_negative_update "
                + "BEFORE UPDATE OF quantity ON items WHEN NEW.quantity < 0 "
                + "BEGIN SELECT RAISE(ABORT, 'quantity must not be negative'); END");
    }
}
