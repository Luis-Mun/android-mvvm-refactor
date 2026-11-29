package com.example.firstapp_luismunoz.ui;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.example.firstapp_luismunoz.data.database.AppDatabase;
import com.example.firstapp_luismunoz.data.repository.RoomItemRepository;
import com.example.firstapp_luismunoz.data.repository.RoomUserRepository;
import com.example.firstapp_luismunoz.ui.login.LoginViewModel;
import com.example.firstapp_luismunoz.ui.main.MainViewModel;

/** Wires ViewModels to their repositories (manual dependency injection). */
public class ViewModelFactory implements ViewModelProvider.Factory {

    /** Used where no user is signed in yet (the login screen). */
    public static final long NO_USER = -1;

    private final Application application;
    private final long userId;

    public ViewModelFactory(Application application) {
        this(application, NO_USER);
    }

    /** @param userId the signed-in user; the inventory screen only ever sees this user's items. */
    public ViewModelFactory(Application application, long userId) {
        this.application = application;
        this.userId = userId;
    }

    @NonNull
    @Override
    @SuppressWarnings("unchecked")
    public <T extends ViewModel> T create(@NonNull Class<T> modelClass) {
        AppDatabase db = AppDatabase.getInstance(application);
        if (modelClass.isAssignableFrom(MainViewModel.class)) {
            if (userId == NO_USER) throw new IllegalStateException("MainViewModel needs a signed-in user");
            return (T) new MainViewModel(new RoomItemRepository(db.itemDao(), userId, AppDatabase.IO_EXECUTOR));
        }
        if (modelClass.isAssignableFrom(LoginViewModel.class)) {
            return (T) new LoginViewModel(new RoomUserRepository(db.userDao(), AppDatabase.IO_EXECUTOR));
        }
        throw new IllegalArgumentException("Unknown ViewModel class: " + modelClass.getName());
    }
}
