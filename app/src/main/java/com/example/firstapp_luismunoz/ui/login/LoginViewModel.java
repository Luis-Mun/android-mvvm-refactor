package com.example.firstapp_luismunoz.ui.login;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.example.firstapp_luismunoz.data.repository.RepositoryCallback;
import com.example.firstapp_luismunoz.data.repository.UserRepository;
import com.example.firstapp_luismunoz.utils.Event;
import com.example.firstapp_luismunoz.utils.Validator;

import java.util.function.LongSupplier;

public class LoginViewModel extends ViewModel {

    /** Failed logins in a row before the form is locked. */
    public static final int MAX_FAILED_ATTEMPTS = 5;

    /** How long the form stays locked after too many failures. */
    public static final long LOCKOUT_MILLIS = 30_000;

    private final UserRepository repository;
    private final LongSupplier clock;
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    private final MutableLiveData<Event<String>> messages = new MutableLiveData<>();
    private final MutableLiveData<Event<Long>> loginSuccess = new MutableLiveData<>();

    private int failedAttempts = 0;
    private long lockedUntil = 0;

    public LoginViewModel(UserRepository repository) {
        this(repository, System::currentTimeMillis);
    }

    /** @param clock current time in milliseconds; replaceable in tests. */
    public LoginViewModel(UserRepository repository, LongSupplier clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public LiveData<Boolean> isBusy() { return busy; }

    public LiveData<Event<String>> getMessages() { return messages; }

    /** Fires once with the user's id after a successful login. */
    public LiveData<Event<Long>> getLoginSuccess() { return loginSuccess; }

    /**
     * Slows down password guessing through the app: after {@value #MAX_FAILED_ATTEMPTS} failures in
     * a row, the form refuses attempts for 30 seconds. This only protects the app's own screen.
     * Someone with a copy of the database file could guess offline, which is why the passwords are
     * also stored as slow, salted hashes.
     */
    public void login(String rawUsername, String password) {
        long now = clock.getAsLong();
        if (now < lockedUntil) {
            long seconds = (lockedUntil - now + 999) / 1000;
            messages.setValue(new Event<>("Too many failed attempts. Try again in " + seconds + " seconds."));
            return;
        }
        String username = rawUsername == null ? "" : rawUsername.trim();
        if (username.isEmpty() || password == null || password.isEmpty()) {
            messages.setValue(new Event<>("Please enter all fields"));
            return;
        }
        busy.setValue(true);
        repository.login(username, password, new RepositoryCallback<Long>() {
            @Override
            public void onSuccess(Long userId) {
                busy.postValue(false);
                if (userId != null) {
                    failedAttempts = 0;
                    loginSuccess.postValue(new Event<>(userId));
                } else {
                    recordFailure();
                }
            }

            @Override
            public void onError(Exception e) {
                busy.postValue(false);
                messages.postValue(new Event<>("Login failed. Please try again."));
            }
        });
    }

    public void register(String rawUsername, String password) {
        String username = rawUsername == null ? "" : rawUsername.trim();
        if (username.isEmpty() || password == null || password.isEmpty()) {
            messages.setValue(new Event<>("Please enter all fields"));
            return;
        }
        String error = Validator.validateUsername(username);
        if (error == null) error = Validator.validatePassword(password);
        if (error != null) {
            messages.setValue(new Event<>(error));
            return;
        }
        busy.setValue(true);
        repository.register(username, password, new RepositoryCallback<Boolean>() {
            @Override
            public void onSuccess(Boolean created) {
                busy.postValue(false);
                messages.postValue(new Event<>(created ? "Registration successful" : "User already exists"));
            }

            @Override
            public void onError(Exception e) {
                busy.postValue(false);
                messages.postValue(new Event<>("Registration failed. Please try again."));
            }
        });
    }

    private synchronized void recordFailure() {
        failedAttempts++;
        if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
            failedAttempts = 0;
            lockedUntil = clock.getAsLong() + LOCKOUT_MILLIS;
            messages.postValue(new Event<>("Too many failed attempts. Try again in " + (LOCKOUT_MILLIS / 1000) + " seconds."));
        } else {
            messages.postValue(new Event<>("Invalid credentials"));
        }
    }
}
