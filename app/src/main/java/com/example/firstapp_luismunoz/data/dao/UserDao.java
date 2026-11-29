package com.example.firstapp_luismunoz.data.dao;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.example.firstapp_luismunoz.model.User;

@Dao
public interface UserDao {

    /** @return the new row id, or -1 if the username (ignoring case) is already taken. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    long insert(User user);

    /** Case-insensitive because the column is declared COLLATE NOCASE. */
    @Query("SELECT * FROM users WHERE username = :username LIMIT 1")
    User findByUsername(String username);

    /** Used to upgrade an old hash to the current iteration count after a successful login. */
    @Query("UPDATE users SET password_hash = :passwordHash WHERE id = :id")
    int updatePasswordHash(long id, String passwordHash);

    /** The first account ever registered; legacy items with no owner are assigned to it. */
    @Query("SELECT * FROM users ORDER BY id ASC LIMIT 1")
    User findFirstUser();
}
