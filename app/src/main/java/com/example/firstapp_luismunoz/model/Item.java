package com.example.firstapp_luismunoz.model;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Ignore;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import java.util.Objects;

/**
 * An inventory item that belongs to one user.
 *
 * <p>Database rules (schema version 2):
 * <ul>
 *   <li>{@code owner_id} references {@code users(id)}; deleting a user deletes their items.</li>
 *   <li>{@code UNIQUE(owner_id, name)} with a case-insensitive name: one "Apples" per user.</li>
 *   <li>Quantity is an INTEGER that can never be negative. Room cannot declare CHECK constraints,
 *       so {@code AppDatabase} adds triggers that reject negative values on insert and update.</li>
 *   <li>An index on {@code (owner_id, quantity)} serves "lowest stock first" queries.</li>
 * </ul>
 */
@Entity(
        tableName = "items",
        foreignKeys = @ForeignKey(
                entity = User.class,
                parentColumns = "id",
                childColumns = "owner_id",
                onDelete = ForeignKey.CASCADE),
        indices = {
                @Index(value = {"owner_id", "name"}, unique = true),
                @Index(value = {"owner_id", "quantity"})
        })
public class Item {

    @PrimaryKey(autoGenerate = true)
    private final long id;

    @ColumnInfo(name = "owner_id")
    private final long ownerId;

    @NonNull
    @ColumnInfo(collate = ColumnInfo.NOCASE)
    private final String name;

    private final int quantity;

    /** Used by Room. */
    public Item(long id, long ownerId, @NonNull String name, int quantity) {
        this.id = id;
        this.ownerId = ownerId;
        this.name = name;
        this.quantity = quantity;
    }

    /** For code that does not care about the owner, such as in-memory tests and benchmarks. */
    @Ignore
    public Item(long id, @NonNull String name, int quantity) {
        this(id, 0, name, quantity);
    }

    /** Convenience constructor for new, not-yet-saved items. */
    @Ignore
    public Item(@NonNull String name, int quantity) {
        this(0, 0, name, quantity);
    }

    public long getId() { return id; }

    public long getOwnerId() { return ownerId; }

    @NonNull
    public String getName() { return name; }

    public int getQuantity() { return quantity; }

    public Item withQuantity(int newQuantity) {
        return new Item(id, ownerId, name, newQuantity);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Item)) return false;
        Item other = (Item) o;
        return id == other.id && ownerId == other.ownerId && quantity == other.quantity && name.equals(other.name);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, ownerId, name, quantity);
    }
}
