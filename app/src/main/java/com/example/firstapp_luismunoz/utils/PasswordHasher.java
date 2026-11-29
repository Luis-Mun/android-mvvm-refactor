package com.example.firstapp_luismunoz.utils;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Salted, slow password hashing. The original app stored passwords in plain text.
 *
 * <p>Stored format: {@code scheme$iterations$salt$hash} (salt and hash in Base64), where scheme is
 * <ul>
 *   <li>{@code pbkdf2-sha512}: PBKDF2-HMAC-SHA512, used for every new hash, or</li>
 *   <li>{@code pbkdf2}: PBKDF2-HMAC-SHA256, written by Milestone Two (120,000 iterations). Still
 *       accepted so existing users can sign in.</li>
 * </ul>
 *
 * <p>The setting follows the OWASP Password Storage Cheat Sheet, which treats PBKDF2-HMAC-SHA512
 * with 220,000 iterations and PBKDF2-HMAC-SHA256 with 600,000 as equivalent in the defense they
 * provide.
 * Measured on the Pixel 6 emulator over several runs, the SHA-512 setting took about 0.85 to 0.9 s
 * per login against about 1.9 to 3.2 s for SHA-256, so it gives the recommended protection with
 * less waiting (see PasswordHashingBenchmarkTest).
 *
 * <p>Because each hash records its own scheme and iteration count, the setting can be raised later
 * without breaking logins: {@link #needsRehash(String)} tells the login code to re-hash with the
 * current setting while it briefly has the correct password.
 */
public final class PasswordHasher {

    public static final String SCHEME = "pbkdf2-sha512";
    public static final int ITERATIONS = 220_000;

    private static final String LEGACY_SHA256_SCHEME = "pbkdf2";
    private static final int KEY_BITS = 256;
    private static final int SALT_BYTES = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private PasswordHasher() {}

    public static String hash(String password) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] hash = derive(algorithmFor(SCHEME), password, salt, ITERATIONS);
        return SCHEME + "$" + ITERATIONS + "$"
                + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(hash);
    }

    public static boolean verify(String password, String stored) {
        if (password == null || stored == null) return false;
        String[] parts = stored.split("\\$");
        if (parts.length != 4) return false;
        String algorithm = algorithmFor(parts[0]);
        if (algorithm == null) return false;
        try {
            int iterations = Integer.parseInt(parts[1]);
            if (iterations < 1) return false;
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            // Constant-time comparison, so timing does not reveal how many bytes matched.
            return MessageDigest.isEqual(expected, derive(algorithm, password, salt, iterations));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** True if {@code stored} uses an older scheme, fewer iterations than today's setting, or is unreadable. */
    public static boolean needsRehash(String stored) {
        if (stored == null) return true;
        String[] parts = stored.split("\\$");
        if (parts.length != 4 || !SCHEME.equals(parts[0])) return true;
        try {
            return Integer.parseInt(parts[1]) < ITERATIONS;
        } catch (NumberFormatException e) {
            return true;
        }
    }

    private static String algorithmFor(String scheme) {
        if (SCHEME.equals(scheme)) return "PBKDF2WithHmacSHA512";
        if (LEGACY_SHA256_SCHEME.equals(scheme)) return "PBKDF2WithHmacSHA256";
        return null;
    }

    private static byte[] derive(String algorithm, String password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(algorithm).generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Password hashing unavailable", e);
        } finally {
            spec.clearPassword();
        }
    }
}
