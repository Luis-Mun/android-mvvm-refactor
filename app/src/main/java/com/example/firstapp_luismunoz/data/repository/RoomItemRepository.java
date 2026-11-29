package com.example.firstapp_luismunoz.data.repository;

import android.database.sqlite.SQLiteConstraintException;

import androidx.lifecycle.LiveData;

import com.example.firstapp_luismunoz.data.dao.ItemDao;
import com.example.firstapp_luismunoz.model.Item;

import java.util.List;
import java.util.concurrent.Executor;

/** Items for one signed-in user. Every query passes that user's id. */
public class RoomItemRepository implements ItemRepository {

    private final ItemDao dao;
    private final long ownerId;
    private final Executor ioExecutor;

    public RoomItemRepository(ItemDao dao, long ownerId, Executor ioExecutor) {
        this.dao = dao;
        this.ownerId = ownerId;
        this.ioExecutor = ioExecutor;
    }

    @Override
    public LiveData<List<Item>> getItems() {
        return dao.observeAll(ownerId);
    }

    @Override
    public void addItem(String name, int quantity, RepositoryCallback<Item> callback) {
        ioExecutor.execute(() -> {
            try {
                long id = dao.insert(new Item(0, ownerId, name, quantity));
                callback.onSuccess(new Item(id, ownerId, name, quantity));
            } catch (SQLiteConstraintException e) {
                // UNIQUE(owner_id, name) caught a duplicate the in-memory check missed, for example
                // two very fast taps. Other constraint failures (such as the negative-quantity
                // trigger) are reported as they are.
                String message = String.valueOf(e.getMessage());
                callback.onError(message.contains("UNIQUE") ? new DuplicateItemException(name, e) : e);
            } catch (Exception e) {
                callback.onError(e);
            }
        });
    }

    @Override
    public void updateQuantity(long id, int newQuantity, RepositoryCallback<Item> callback) {
        ioExecutor.execute(() -> {
            try {
                if (dao.updateQuantity(id, ownerId, newQuantity) == 0) {
                    callback.onError(new IllegalStateException("Item no longer exists"));
                    return;
                }
                callback.onSuccess(dao.findById(id, ownerId));
            } catch (Exception e) {
                callback.onError(e);
            }
        });
    }

    @Override
    public void deleteItem(long id, RepositoryCallback<Void> callback) {
        ioExecutor.execute(() -> {
            try {
                if (dao.deleteById(id, ownerId) == 0) {
                    callback.onError(new IllegalStateException("Item no longer exists"));
                    return;
                }
                callback.onSuccess(null);
            } catch (Exception e) {
                callback.onError(e);
            }
        });
    }
}
