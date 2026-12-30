package com.openterface.AOS.rustdesk;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;

/**
 * Persistent RustDesk relay identity (device ID, registration UUID and the
 * Ed25519 signing key registered at hbbs via RegisterPk).
 */
public final class RdRelayIdentity {
    private static final String PREFS = "rustdesk_relay_identity";
    private static final String K_ID = "device_id";
    private static final String K_UUID = "uuid_hex";
    private static final String K_SEED = "sign_seed_hex";

    public static final class Identity {
        public final String id;
        public final byte[] uuid;
        public final byte[] signSeed;
        public final byte[] signPk;

        Identity(String id, byte[] uuid, byte[] signSeed, byte[] signPk) {
            this.id = id;
            this.uuid = uuid;
            this.signSeed = signSeed;
            this.signPk = signPk;
        }
    }

    private RdRelayIdentity() {}

    public static synchronized Identity ensure(Context ctx, String requestedId) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String id = prefs.getString(K_ID, "");
        String req = requestedId == null ? "" : requestedId.trim();
        if (req.length() >= 6) {
            if (!req.equals(id)) {
                prefs.edit().putString(K_ID, req).apply();
            }
            id = req;
        }
        if (id == null || id.length() < 6) {
            id = randomNumericId();
            prefs.edit().putString(K_ID, id).apply();
        }
        byte[] uuid = fromHex(prefs.getString(K_UUID, ""));
        if (uuid == null || uuid.length != 16) {
            uuid = RdCrypto.randomBytes(16);
            prefs.edit().putString(K_UUID, toHex(uuid)).apply();
        }
        byte[] seed = fromHex(prefs.getString(K_SEED, ""));
        if (seed == null || seed.length != 32) {
            seed = RdCrypto.randomBytes(32);
            prefs.edit().putString(K_SEED, toHex(seed)).apply();
        }
        byte[] pk = RdCrypto.ed25519PublicKey(seed);
        return new Identity(id, uuid, seed, pk);
    }

    /** Return the persisted device ID without generating a new one. */
    public static synchronized String peekId(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_ID, "");
    }

    public static synchronized byte[] regenerateUuid(Context ctx) {
        byte[] uuid = RdCrypto.randomBytes(16);
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(K_UUID, toHex(uuid)).apply();
        return uuid;
    }

    public static synchronized String regenerateId(Context ctx) {
        String id = randomNumericId();
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(K_ID, id).apply();
        return id;
    }

    private static String randomNumericId() {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder(9);
        sb.append((char) ('1' + r.nextInt(9)));
        for (int i = 1; i < 9; i++) sb.append((char) ('0' + r.nextInt(10)));
        return sb.toString();
    }

    static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x & 0xFF));
        return sb.toString();
    }

    static byte[] fromHex(String s) {
        if (s == null) return null;
        s = s.trim();
        if (s.isEmpty() || (s.length() & 1) != 0) return null;
        byte[] out = new byte[s.length() / 2];
        try {
            for (int i = 0; i < out.length; i++) {
                out[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }
}
