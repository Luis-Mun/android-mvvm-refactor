package com.example.firstapp_luismunoz.data.database;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.example.firstapp_luismunoz.data.dao.ItemDao;
import com.example.firstapp_luismunoz.data.dao.UserDao;
import com.example.firstapp_luismunoz.model.Item;
import com.example.firstapp_luismunoz.model.User;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Room database ("inventory.db").
 *
 * <p>Version history:
 * <ol>
 *   <li>Refactor draft: users keyed by username, items shared by everyone.</li>
 *   <li>Milestone Four: numeric user ids, case-insensitive unique usernames, items owned by a
 *       user with UNIQUE(owner_id, name), and triggers that reject negative quantities.
 *       {@link Migrations#MIGRATION_1_2} upgrades version 1 without losing data.</li>
 * </ol>
 *
 * <p>The original app's hand-written "AppDatabase.db" file (plain-text passwords) is imported
 * once and then deleted by {@link LegacyDatabaseImporter}.
 */
@Database(entities = {Item.class, User.class}, version = 2, exportSchema = true)
public abstract class AppDatabase extends RoomDatabase {

    private static final String TAG = "AppDatabase";
    public static final String DATABASE_NAME = "inventory.db";

    /** Single thread keeps writes ordered and off the main thread. */
    public static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor();

    private static volatile AppDatabase instance;

    public abstract ItemDao itemDao();

    public abstract UserDao userDao();

    public static AppDatabase getInstance(Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    Context app = context.getApplicationContext();
                    instance = configure(Room.databaseBuilder(app, AppDatabase.class, DATABASE_NAME)).build();
                    // Runs before any login or item query, because they share this single thread.
                    IO_EXECUTOR.execute(() -> {
                        LegacyDatabaseImporter.Result result = new LegacyDatabaseImporter(app, instance).importIfPresent();
                        Log.i(TAG, "Legacy import: " + result);
                    });
                }
            }
        }
        return instance;
    }

    /**
     * Applies the migrations and integrity rules every builder needs, including the in-memory
     * builders used by tests, so tests exercise the same rules as the app.
     */
    public static <T extends RoomDatabase> Builder<T> configure(Builder<T> builder) {
        return builder
                .addMigrations(Migrations.MIGRATION_1_2)
                .addCallback(new Callback() {
                    @Override
                    public void onCreate(@NonNull SupportSQLiteDatabase db) {
                        Migrations.createQuantityTriggers(db);
                    }

                    @Override
                    public void onOpen(@NonNull SupportSQLiteDatabase db) {
                        // Make sure ON DELETE CASCADE and REFERENCES are enforced.
                        db.execSQL("PRAGMA foreign_keys = ON");
                    }
                });
    }
}
