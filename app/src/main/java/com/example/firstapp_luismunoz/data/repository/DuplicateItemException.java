package com.example.firstapp_luismunoz.data.repository;

/**
 * The database refused an item because its owner already has one with the same name (ignoring
 * case). Repositories translate the SQLite constraint error into this, so the ViewModel can show
 * an accurate message without depending on Android classes.
 */
public class DuplicateItemException extends Exception {

    public DuplicateItemException(String name, Throwable cause) {
        super("An item named \"" + name + "\" already exists", cause);
    }
}
