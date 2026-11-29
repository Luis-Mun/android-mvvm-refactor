package com.example.firstapp_luismunoz.data.dao;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.example.firstapp_luismunoz.model.Item;

import java.util.List;

/**
 * Every query is scoped to one owner. Updates and deletes match on both the item id and the
 * owner id, so a user can never change another user's row, even with a guessed id.
 */
@Dao
public interface ItemDao {

    @Query("SELECT * FROM items WHERE owner_id = :ownerId ORDER BY name COLLATE NOCASE ASC, id ASC")
    LiveData<List<Item>> observeAll(long ownerId);

    /** Throws SQLiteConstraintException if the owner already has an item with this name. */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    long insert(Item item);

    @Query("UPDATE items SET quantity = :quantity WHERE id = :id AND owner_id = :ownerId")
    int updateQuantity(long id, long ownerId, int quantity);

    @Query("DELETE FROM items WHERE id = :id AND owner_id = :ownerId")
    int deleteById(long id, long ownerId);

    @Query("SELECT * FROM items WHERE id = :id AND owner_id = :ownerId")
    Item findById(long id, long ownerId);

    /** Case-insensitive, uses the UNIQUE(owner_id, name) index. */
    @Query("SELECT * FROM items WHERE owner_id = :ownerId AND name = :name LIMIT 1")
    Item findByName(long ownerId, String name);

    @Query("SELECT COUNT(*) FROM items WHERE owner_id = :ownerId")
    int countForOwner(long ownerId);
}
