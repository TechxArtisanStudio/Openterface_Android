package com.openterface.AOS.rustdesk;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Access-password verification for the RustDesk-compatible server.
 *
 * Mirrors the official RustDesk model: the controlled side may have a permanent
 * (user-configured) password and always has a one-time/temporary password.
 * A client login succeeds when its password hash matches either one. A login
 * that matches the one-time password immediately rotates it, so the same
 * one-time password cannot be reused for a second session.
 *
 * Password hash on the wire (see RustDesk connection.rs validate_one_password):
 *   h1   = SHA-256(password UTF-8 || salt UTF-8)
 *   hash = SHA-256(h1 || challenge UTF-8)
 */
public final class RdPasswordAuth {
    public static final int MATCH_NONE = 0;
    public static final int MATCH_PERMANENT = 1;
    public static final int MATCH_TEMPORARY = 2;

    private static final int TEMPORARY_LENGTH = 6;

    private final SecureRandom random;
    private String permanentPassword = "";
    private String temporaryPassword = "";

    public RdPasswordAuth() {
        this(new SecureRandom());
    }

    public RdPasswordAuth(SecureRandom random) {
        this.random = random;
    }

    /**
     * Sets the permanent password (empty = disabled) and generates a fresh
     * one-time password. Called whenever the server starts.
     */
    public synchronized void configure(String permanentPassword) {
        this.permanentPassword = permanentPassword == null ? "" : permanentPassword;
        rotateTemporaryLocked();
    }

    /** Generates a new 6-digit numeric one-time password. */
    public synchronized String rotateTemporary() {
        return rotateTemporaryLocked();
    }

    private String rotateTemporaryLocked() {
        StringBuilder sb = new StringBuilder(TEMPORARY_LENGTH);
        for (int i = 0; i < TEMPORARY_LENGTH; i++) {
            sb.append((char) ('0' + random.nextInt(10)));
        }
        temporaryPassword = sb.toString();
        return temporaryPassword;
    }

    /** Forgets both passwords (called when the server stops). */
    public synchronized void clear() {
        permanentPassword = "";
        temporaryPassword = "";
    }

    public synchronized String getTemporaryPassword() {
        return temporaryPassword;
    }

    public synchronized String getPermanentPassword() {
        return permanentPassword;
    }

    public synchronized boolean hasPermanentPassword() {
        return !permanentPassword.isEmpty();
    }

    /**
     * Verifies a LoginRequest password hash against the one-time password first,
     * then the permanent password.
     *
     * @param received  32-byte password hash from LoginRequest.password
     * @param salt      per-session salt from Hash
     * @param challenge per-session challenge from Hash
     * @return {@link #MATCH_TEMPORARY} (and rotates the one-time password),
     *         {@link #MATCH_PERMANENT}, or {@link #MATCH_NONE}
     */
    public synchronized int verify(byte[] received, String salt, String challenge) {
        if (received == null || received.length != 32) return MATCH_NONE;
        if (!temporaryPassword.isEmpty()
                && hashEquals(temporaryPassword, salt, challenge, received)) {
            rotateTemporaryLocked();
            return MATCH_TEMPORARY;
        }
        if (!permanentPassword.isEmpty()
                && hashEquals(permanentPassword, salt, challenge, received)) {
            return MATCH_PERMANENT;
        }
        return MATCH_NONE;
    }

    /**
     * Computes the RustDesk LoginRequest password hash.
     */
    public static byte[] hashPassword(String password, String salt, String challenge) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            byte[] h1 = sha.digest((password + salt).getBytes(StandardCharsets.UTF_8));
            sha.reset();
            sha.update(h1);
            sha.update(challenge.getBytes(StandardCharsets.UTF_8));
            return sha.digest();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean hashEquals(String password, String salt, String challenge,
                                      byte[] received) {
        return MessageDigest.isEqual(hashPassword(password, salt, challenge), received);
    }

    /**
     * True when the client has hashed an empty password (what RustDesk sends on
     * the first attempt before any password has been typed). The server uses
     * this to request the password via MessageBox "input-password" instead of
     * rejecting the connection as a wrong password.
     */
    public static boolean isEmptyPasswordHash(byte[] received, String salt, String challenge) {
        if (received == null || received.length != 32) return true;
        return MessageDigest.isEqual(hashPassword("", salt, challenge), received);
    }
}
