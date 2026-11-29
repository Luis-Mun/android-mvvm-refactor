package com.example.firstapp_luismunoz.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.firstapp_luismunoz.data.database.AppDatabase;
import com.example.firstapp_luismunoz.data.repository.RepositoryCallback;
import com.example.firstapp_luismunoz.data.repository.RoomUserRepository;
import com.example.firstapp_luismunoz.model.User;
import com.example.firstapp_luismunoz.utils.PasswordHasher;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Login against real Room, including the upgrade of an old Milestone Two hash. */
@RunWith(AndroidJUnit4.class)
public class UserRepositoryTest {

    private AppDatabase db;
    private RoomUserRepository repository;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        db = AppDatabase.configure(Room.inMemoryDatabaseBuilder(context, AppDatabase.class))
                .allowMainThreadQueries().build();
        repository = new RoomUserRepository(db.userDao(), Runnable::run); // run callbacks inline
    }

    @After
    public void tearDown() {
        db.close();
    }

    @Test
    public void login_withMilestoneTwoHash_succeedsAndUpgradesTheHash() throws Exception {
        long id = db.userDao().insert(new User("luis", sha256Hash("secret1", 120_000)));

        assertEquals(Long.valueOf(id), login("LUIS", "secret1")); // username is case-insensitive

        String upgraded = db.userDao().findByUsername("luis").getPasswordHash();
        assertTrue(upgraded, upgraded.startsWith(PasswordHasher.SCHEME + "$" + PasswordHasher.ITERATIONS + "$"));
        assertEquals(Long.valueOf(id), login("luis", "secret1")); // still works after the upgrade
    }

    @Test
    public void login_wrongPasswordOrUnknownUser_returnsNull() {
        db.userDao().insert(new User("luis", PasswordHasher.hash("secret1")));
        assertNull(login("luis", "wrong"));
        assertNull(login("nobody", "secret1"));
    }

    private Long login(String username, String password) {
        AtomicReference<Long> result = new AtomicReference<>();
        repository.login(username, password, new RepositoryCallback<Long>() {
            @Override public void onSuccess(Long userId) { result.set(userId); }
            @Override public void onError(Exception e) { throw new AssertionError(e); }
        });
        return result.get();
    }

    /** The Milestone Two format: scheme "pbkdf2" = PBKDF2-HMAC-SHA256. */
    private static String sha256Hash(String password, int iterations) throws Exception {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(new PBEKeySpec(password.toCharArray(), salt, iterations, 256)).getEncoded();
        return "pbkdf2$" + iterations + "$" + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(hash);
    }
}
