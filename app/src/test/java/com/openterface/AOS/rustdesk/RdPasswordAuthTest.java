package com.openterface.AOS.rustdesk;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/**
 * Tests for the permanent + one-time (temporary) password model used by the
 * RustDesk-compatible server.
 */
public class RdPasswordAuthTest {
    private static final String SALT = "e2esalt";
    private static final String CHALLENGE = "e2echal";

    /** Deterministic digit source so generated one-time passwords are stable in tests. */
    private static final class CountingRandom extends SecureRandom {
        private int i;

        @Override
        public int nextInt(int bound) {
            return (i++) % bound;
        }
    }

    private static RdPasswordAuth newAuth() {
        return new RdPasswordAuth(new CountingRandom());
    }

    @Test
    public void temporaryPasswordMatchesAndRotatesImmediately() {
        RdPasswordAuth auth = newAuth();
        auth.configure("perm-secret");
        String firstTemp = auth.getTemporaryPassword();
        assertEquals(6, firstTemp.length());
        assertTrue(firstTemp.matches("\\d{6}"));

        byte[] hash = RdPasswordAuth.hashPassword(firstTemp, SALT, CHALLENGE);
        assertEquals(RdPasswordAuth.MATCH_TEMPORARY, auth.verify(hash, SALT, CHALLENGE));

        String secondTemp = auth.getTemporaryPassword();
        assertNotEquals("one-time password must rotate after a successful login", firstTemp, secondTemp);
        // The old one-time password (and its previous session hash) is no longer accepted.
        assertEquals(RdPasswordAuth.MATCH_NONE,
                auth.verify(hash, SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_NONE,
                auth.verify(RdPasswordAuth.hashPassword(firstTemp, "s2", "c2"), "s2", "c2"));
        // The new one-time password works.
        assertEquals(RdPasswordAuth.MATCH_TEMPORARY,
                auth.verify(RdPasswordAuth.hashPassword(secondTemp, "s2", "c2"), "s2", "c2"));
    }

    @Test
    public void permanentPasswordMatchesWithoutRotating() {
        RdPasswordAuth auth = newAuth();
        auth.configure("perm-secret");
        String temp = auth.getTemporaryPassword();

        byte[] hash = RdPasswordAuth.hashPassword("perm-secret", SALT, CHALLENGE);
        assertEquals(RdPasswordAuth.MATCH_PERMANENT, auth.verify(hash, SALT, CHALLENGE));
        // Permanent logins can repeat and never change the one-time password.
        assertEquals(RdPasswordAuth.MATCH_PERMANENT, auth.verify(hash, SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_PERMANENT,
                auth.verify(RdPasswordAuth.hashPassword("perm-secret", "s", "c"), "s", "c"));
        assertEquals(temp, auth.getTemporaryPassword());
    }

    @Test
    public void wrongEmptyAndMalformedPasswordsAreRejected() {
        RdPasswordAuth auth = newAuth();
        auth.configure("perm-secret");

        assertEquals(RdPasswordAuth.MATCH_NONE,
                auth.verify(RdPasswordAuth.hashPassword("wrong", SALT, CHALLENGE), SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_NONE,
                auth.verify(RdPasswordAuth.hashPassword("", SALT, CHALLENGE), SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_NONE, auth.verify(null, SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_NONE, auth.verify(new byte[0], SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_NONE, auth.verify(new byte[16], SALT, CHALLENGE));
        // Failed attempts must not rotate the one-time password.
        String temp = auth.getTemporaryPassword();
        assertEquals(RdPasswordAuth.MATCH_TEMPORARY,
                auth.verify(RdPasswordAuth.hashPassword(temp, SALT, CHALLENGE), SALT, CHALLENGE));
    }

    @Test
    public void emptyPermanentPasswordAllowsOnlyOneTimePassword() {
        RdPasswordAuth auth = newAuth();
        auth.configure("");
        assertFalse(auth.hasPermanentPassword());
        String temp = auth.getTemporaryPassword();

        assertEquals(RdPasswordAuth.MATCH_NONE,
                auth.verify(RdPasswordAuth.hashPassword("", SALT, CHALLENGE), SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_NONE, auth.verify(new byte[0], SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_TEMPORARY,
                auth.verify(RdPasswordAuth.hashPassword(temp, SALT, CHALLENGE), SALT, CHALLENGE));
    }

    @Test
    public void manualRotateInvalidatesPreviousTemporaryPassword() {
        RdPasswordAuth auth = newAuth();
        auth.configure("perm-secret");
        String before = auth.getTemporaryPassword();
        String after = auth.rotateTemporary();

        assertNotEquals(before, after);
        assertEquals(after, auth.getTemporaryPassword());
        assertEquals(RdPasswordAuth.MATCH_NONE,
                auth.verify(RdPasswordAuth.hashPassword(before, SALT, CHALLENGE), SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_TEMPORARY,
                auth.verify(RdPasswordAuth.hashPassword(after, SALT, CHALLENGE), SALT, CHALLENGE));
    }

    @Test
    public void configureAndClearResetState() {
        RdPasswordAuth auth = newAuth();
        auth.configure("perm-secret");
        String temp = auth.getTemporaryPassword();
        auth.clear();
        assertEquals("", auth.getTemporaryPassword());
        assertFalse(auth.hasPermanentPassword());
        assertEquals(RdPasswordAuth.MATCH_NONE,
                auth.verify(RdPasswordAuth.hashPassword(temp, SALT, CHALLENGE), SALT, CHALLENGE));
        assertEquals(RdPasswordAuth.MATCH_NONE,
                auth.verify(RdPasswordAuth.hashPassword("perm-secret", SALT, CHALLENGE), SALT, CHALLENGE));
    }

    @Test
    public void hashAlgorithmMatchesRustDeskVector() {
        // sha256(sha256("e2epass" + "e2esalt") || "e2echal"), computed independently in Python.
        assertEquals("fde61c0f4c7d9003a81595b9177eca7768c60a1dbd82cb1b03d045e0629d797d",
                toHex(RdPasswordAuth.hashPassword("e2epass", SALT, CHALLENGE)));
        // sha256(sha256("" + "abc") || "def")
        assertEquals("d9c44b16b77fde757bccb3df456dc7f44e3e067a88080f8d6c9434e8d4ffa071",
                toHex(RdPasswordAuth.hashPassword("", "abc", "def")));
    }

    @Test
    public void emptyPasswordHashDetectionMatchesClientFirstAttempt() {
        String salt = "abc";
        String challenge = "def";
        byte[] emptyHash = RdPasswordAuth.hashPassword("", salt, challenge);
        assertTrue(RdPasswordAuth.isEmptyPasswordHash(emptyHash, salt, challenge));
        assertTrue(RdPasswordAuth.isEmptyPasswordHash(null, salt, challenge));
        assertTrue(RdPasswordAuth.isEmptyPasswordHash(new byte[0], salt, challenge));
        assertFalse(RdPasswordAuth.isEmptyPasswordHash(
                RdPasswordAuth.hashPassword("e2epass", salt, challenge), salt, challenge));
    }

    private static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
