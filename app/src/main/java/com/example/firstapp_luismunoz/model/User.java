package com.example.firstapp_luismunoz.model;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * An app user. Only a salted password hash is stored, never the password itself.
 *
 * <p>Schema version 2 gives each user a numeric id, so items can reference their owner, and makes
 * the username unique without regard to case: "Luis" and "luis" are the same account.
 */
@Entity(tableName = "users", indices = {@Index(value = {"username"}, unique = true)})
public class User {

    @PrimaryKey(autoGenerate = true)
    private final long id;

    @NonNull
    @ColumnInfo(collate = ColumnInfo.NOCASE)
    private final String username;

    /** Format: {@code pbkdf2$iterations$salt$hash}, see {@code PasswordHasher}. */
    @NonNull
    @ColumnInfo(name = "password_hash")
    private final String passwordHash;

    /** Used by Room. */
    public User(long id, @NonNull String username, @NonNull String passwordHash) {
        this.id = id;
        this.username = username;
        this.passwordHash = passwordHash;
    }

    /** A new, not-yet-saved user. */
    @Ignore
    public User(@NonNull String username, @NonNull String passwordHash) {
        this(0, username, passwordHash);
    }

    public long getId() { return id; }

    @NonNull
    public String getUsername() { return username; }

    @NonNull
    public String getPasswordHash() { return passwordHash; }
}
