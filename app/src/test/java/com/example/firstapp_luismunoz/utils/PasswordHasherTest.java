package com.example.firstapp_luismunoz.utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PasswordHasherTest {

    @Test
    public void verify_acceptsCorrectPassword() {
        String stored = PasswordHasher.hash("correct horse");
        assertTrue(PasswordHasher.verify("correct horse", stored));
    }

    @Test
    public void verify_rejectsWrongPassword() {
        String stored = PasswordHasher.hash("correct horse");
        assertFalse(PasswordHasher.verify("wrong horse", stored));
    }

    @Test
    public void hash_isSaltedAndNeverContainsPlaintext() {
        String a = PasswordHasher.hash("same");
        String b = PasswordHasher.hash("same");
        assertNotEquals(a, b);
        assertFalse(a.contains("same"));
    }

    @Test
    public void verify_rejectsMalformedStoredValue() {
        assertFalse(PasswordHasher.verify("x", "plaintext"));
        assertFalse(PasswordHasher.verify("x", "pbkdf2$abc$!!$!!"));
        assertFalse(PasswordHasher.verify("x", null));
    }

    @Test
    public void newHash_usesCurrentIterationsAndDoesNotNeedRehash() {
        String stored = PasswordHasher.hash("secret1");
        org.junit.Assert.assertTrue(stored.startsWith(PasswordHasher.SCHEME + "$" + PasswordHasher.ITERATIONS + "$"));
        org.junit.Assert.assertFalse(PasswordHasher.needsRehash(stored));
    }

    @Test
    public void olderLowerIterationHash_stillVerifiesButNeedsRehash() {
        // A hash in the Milestone Two format: PBKDF2-HMAC-SHA256, 120,000 iterations, "pbkdf2" scheme.
        String old = PasswordHasherTestSupport.hashWithIterations("secret1", 120_000);
        org.junit.Assert.assertTrue(PasswordHasher.verify("secret1", old));
        org.junit.Assert.assertTrue(PasswordHasher.needsRehash(old));
        org.junit.Assert.assertTrue(PasswordHasher.needsRehash("not-a-hash"));
        org.junit.Assert.assertTrue(PasswordHasher.needsRehash(null));
    }
}
