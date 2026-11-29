package com.example.firstapp_luismunoz.data.repository;

import com.example.firstapp_luismunoz.data.dao.UserDao;
import com.example.firstapp_luismunoz.model.User;
import com.example.firstapp_luismunoz.utils.PasswordHasher;

import java.util.concurrent.Executor;

public class RoomUserRepository implements UserRepository {

    private final UserDao dao;
    private final Executor ioExecutor;

    public RoomUserRepository(UserDao dao, Executor ioExecutor) {
        this.dao = dao;
        this.ioExecutor = ioExecutor;
    }

    @Override
    public void register(String username, String password, RepositoryCallback<Boolean> callback) {
        ioExecutor.execute(() -> {
            try {
                // Hashing is deliberately slow (about a second on a phone), so it runs off the main thread.
                long rowId = dao.insert(new User(username, PasswordHasher.hash(password)));
                callback.onSuccess(rowId != -1);
            } catch (Exception e) {
                callback.onError(e);
            }
        });
    }

    @Override
    public void login(String username, String password, RepositoryCallback<Long> callback) {
        ioExecutor.execute(() -> {
            try {
                User user = dao.findByUsername(username);
                if (user == null || !PasswordHasher.verify(password, user.getPasswordHash())) {
                    callback.onSuccess(null);
                    return;
                }
                // Hashes from before the iteration increase are upgraded while the password is known.
                if (PasswordHasher.needsRehash(user.getPasswordHash())) {
                    dao.updatePasswordHash(user.getId(), PasswordHasher.hash(password));
                }
                callback.onSuccess(user.getId());
            } catch (Exception e) {
                callback.onError(e);
            }
        });
    }
}
