package com.example.firstapp_luismunoz.benchmark;

import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.firstapp_luismunoz.utils.PasswordHasher;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Locale;

/**
 * Measures the cost of one login's password check for the Milestone Two setting and the current
 * one, and compares the two OWASP-recommended PBKDF2 settings. A slower hash makes offline guessing of a stolen database slower by
 * the same factor, but every legitimate login pays it too, so this number decides whether the
 * setting is acceptable on a phone. Results go to logcat under the tag PasswordHashing.
 */
@RunWith(AndroidJUnit4.class)
public class PasswordHashingBenchmarkTest {

    private static final String TAG = "PasswordHashing";

    @Test
    public void verifyTimeForOldAndCurrentSetting() {
        String atCurrent = PasswordHasher.hash("correct horse");
        String[] parts = atCurrent.split("\\$");
        // Milestone Two format: scheme "pbkdf2" (SHA-256), 120,000 iterations. The bytes need not
        // match for a timing test; verify does the full derivation either way.
        String atOld = "pbkdf2$120000$" + parts[2] + "$" + parts[3];

        PasswordHasher.verify("correct horse", atOld); // warm-up
        Log.i(TAG, "setting,medianMillisPerVerify");
        Log.i(TAG, String.format(Locale.ROOT, "pbkdf2-sha256 120000 (Milestone Two),%.0f",
                medianMillis(() -> PasswordHasher.verify("correct horse", atOld))));
        Log.i(TAG, String.format(Locale.ROOT, "%s %d (current),%.0f", PasswordHasher.SCHEME, PasswordHasher.ITERATIONS,
                medianMillis(() -> PasswordHasher.verify("correct horse", atCurrent))));
    }

    /** Raw PBKDF2 cost for each OWASP-recommended setting, independent of the app's stored format. */
    @Test
    public void owaspSettingsCompared() throws Exception {
        byte[] salt = new byte[16];
        Log.i(TAG, "algorithm,iterations,medianMillis");
        for (Object[] setting : new Object[][]{
                {"PBKDF2WithHmacSHA256", 600_000}, {"PBKDF2WithHmacSHA512", 220_000}}) {
            String algorithm = (String) setting[0];
            int iterations = (Integer) setting[1];
            javax.crypto.SecretKeyFactory factory = javax.crypto.SecretKeyFactory.getInstance(algorithm);
            Runnable derive = () -> {
                try {
                    factory.generateSecret(new javax.crypto.spec.PBEKeySpec("correct horse".toCharArray(), salt, iterations, 256));
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            };
            derive.run(); // warm-up
            Log.i(TAG, String.format(Locale.ROOT, "%s,%d,%.0f", algorithm, iterations, medianMillis(derive)));
        }
    }

    private static double medianMillis(Runnable work) {
        long[] samples = new long[5];
        for (int i = 0; i < samples.length; i++) {
            long start = System.nanoTime();
            work.run();
            samples[i] = System.nanoTime() - start;
        }
        Arrays.sort(samples);
        return samples[samples.length / 2] / 1_000_000.0;
    }
}
