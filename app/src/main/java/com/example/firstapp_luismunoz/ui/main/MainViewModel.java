package com.example.firstapp_luismunoz.ui.main;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModel;

import com.example.firstapp_luismunoz.data.repository.DuplicateItemException;
import com.example.firstapp_luismunoz.data.repository.ItemRepository;
import com.example.firstapp_luismunoz.data.repository.RepositoryCallback;
import com.example.firstapp_luismunoz.inventory.InventoryIndex;
import com.example.firstapp_luismunoz.inventory.InventoryIndex.SortOrder;
import com.example.firstapp_luismunoz.model.Item;
import com.example.firstapp_luismunoz.utils.AppConfig;
import com.example.firstapp_luismunoz.utils.Event;
import com.example.firstapp_luismunoz.utils.Validator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * UI state and application logic for the inventory grid. Holds no Android framework references,
 * so it survives rotation and can be unit-tested on the JVM.
 *
 * <p>The database stays the source of truth. Every time it publishes a new list, the ViewModel
 * rebuilds an {@link InventoryIndex} once (O(n log n)); after that, each keystroke in the search
 * box, each sort change and each duplicate check is answered from the index instead of scanning
 * every row.
 */
public class MainViewModel extends ViewModel {

    /** How many items the "lowest stock" line shows. */
    public static final int LOWEST_STOCK_COUNT = 3;

    private final ItemRepository repository;
    private final LiveData<List<Item>> allItems;
    private final InventoryIndex index = new InventoryIndex();
    private final Observer<List<Item>> itemsObserver = this::onItemsChanged;

    private final MutableLiveData<List<Item>> visibleItems = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<List<Item>> lowestStock = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    private final MutableLiveData<Event<String>> messages = new MutableLiveData<>();
    private final MutableLiveData<Event<String>> errors = new MutableLiveData<>();
    private final MutableLiveData<Event<Boolean>> itemAdded = new MutableLiveData<>();
    private final MutableLiveData<Event<String>> lowStockAlerts = new MutableLiveData<>();

    private String searchQuery = "";
    private SortOrder sortOrder = SortOrder.NAME;

    public MainViewModel(ItemRepository repository) {
        this.repository = repository;
        this.allItems = repository.getItems();
        // Observed for the ViewModel's whole life so the index is current even before the grid
        // is on screen; removed in onCleared().
        allItems.observeForever(itemsObserver);
    }

    @Override
    protected void onCleared() {
        allItems.removeObserver(itemsObserver);
    }

    /** Items to show: filtered by the search prefix and in the chosen sort order. */
    public LiveData<List<Item>> getItems() { return visibleItems; }

    /** The few items with the lowest quantities, lowest first (from the min-heap). */
    public LiveData<List<Item>> getLowestStock() { return lowestStock; }

    /** True while a write is in flight. */
    public LiveData<Boolean> isBusy() { return busy; }

    /** One-shot success messages for the View to show. */
    public LiveData<Event<String>> getMessages() { return messages; }

    /** One-shot error messages (validation or storage failures). */
    public LiveData<Event<String>> getErrors() { return errors; }

    /** Fires once after an item is saved, so the View can clear its input fields. */
    public LiveData<Event<Boolean>> getItemAdded() { return itemAdded; }

    /** One-shot request to notify the owner; payload is the SMS text. The View sends it. */
    public LiveData<Event<String>> getLowStockAlerts() { return lowStockAlerts; }

    public SortOrder getSortOrder() { return sortOrder; }

    /** Filters the grid to names starting with {@code query} (case-insensitive). */
    public void setSearchQuery(String query) {
        String normalized = query == null ? "" : query;
        if (normalized.equals(searchQuery)) return;
        searchQuery = normalized;
        refreshVisibleItems();
    }

    public void setSortOrder(SortOrder order) {
        if (order == null || order == sortOrder) return;
        sortOrder = order;
        refreshVisibleItems();
    }

    /**
     * Adds a new item, or, if an item with the same name already exists (ignoring case and
     * spaces), adds the quantity to it. The original app created a new row on every tap.
     */
    public void addItem(String rawName, String rawQuantity) {
        String error = firstNonNull(Validator.validateItemName(rawName), Validator.validateQuantity(rawQuantity));
        if (error != null) {
            errors.setValue(new Event<>(error));
            return;
        }
        String name = rawName.trim();
        int quantity = Integer.parseInt(rawQuantity.trim());

        Item existing = index.findByName(name); // O(1) average
        if (existing != null) {
            restock(existing, quantity);
            return;
        }

        busy.setValue(true);
        repository.addItem(name, quantity, new RepositoryCallback<Item>() {
            @Override
            public void onSuccess(Item saved) {
                busy.postValue(false);
                messages.postValue(new Event<>("Item added"));
                itemAdded.postValue(new Event<>(true));
                if (quantity <= AppConfig.LOW_STOCK_THRESHOLD) postLowStock(name);
            }

            @Override
            public void onError(Exception e) {
                busy.postValue(false);
                errors.postValue(new Event<>(e instanceof DuplicateItemException
                        ? name + " already exists" : "Could not add item"));
            }
        });
    }

    /** Changes quantity by {@code delta}, never below zero. */
    public void adjustQuantity(Item item, int delta) {
        int newQuantity = Math.max(0, item.getQuantity() + delta);
        if (newQuantity == item.getQuantity()) return;
        saveQuantity(item, newQuantity, null);
    }

    public void deleteItem(Item item) {
        busy.setValue(true);
        repository.deleteItem(item.getId(), new RepositoryCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                busy.postValue(false);
                messages.postValue(new Event<>("Item deleted"));
            }

            @Override
            public void onError(Exception e) {
                busy.postValue(false);
                errors.postValue(new Event<>("Could not delete item"));
            }
        });
    }

    // --- internals ---

    private void restock(Item existing, int added) {
        long total = (long) existing.getQuantity() + added;
        if (total > Validator.MAX_QUANTITY) {
            errors.setValue(new Event<>(existing.getName() + " would go over " + Validator.MAX_QUANTITY));
            return;
        }
        String message = "Added " + added + " to " + existing.getName() + " (now " + total + ")";
        saveQuantity(existing, (int) total, message);
    }

    private void saveQuantity(Item item, int newQuantity, String successMessage) {
        int oldQuantity = item.getQuantity();
        busy.setValue(true);
        repository.updateQuantity(item.getId(), newQuantity, new RepositoryCallback<Item>() {
            @Override
            public void onSuccess(Item updated) {
                busy.postValue(false);
                if (successMessage != null) {
                    messages.postValue(new Event<>(successMessage));
                    itemAdded.postValue(new Event<>(true));
                }
                boolean crossedThreshold = newQuantity <= AppConfig.LOW_STOCK_THRESHOLD
                        && oldQuantity > AppConfig.LOW_STOCK_THRESHOLD;
                if (crossedThreshold) postLowStock(item.getName());
            }

            @Override
            public void onError(Exception e) {
                busy.postValue(false);
                errors.postValue(new Event<>("Could not update item"));
            }
        });
    }

    private void onItemsChanged(List<Item> items) {
        index.rebuild(items == null ? new ArrayList<>() : items);
        refreshVisibleItems();
        lowestStock.setValue(index.lowestStock(LOWEST_STOCK_COUNT));
    }

    private void refreshVisibleItems() {
        List<Item> matches = index.searchPrefix(searchQuery); // already in name order
        visibleItems.setValue(sortOrder == SortOrder.NAME ? matches : InventoryIndex.sort(matches, sortOrder));
    }

    private void postLowStock(String itemName) {
        lowStockAlerts.postValue(new Event<>("Alert: " + itemName + " is out of stock!"));
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
    }
}
