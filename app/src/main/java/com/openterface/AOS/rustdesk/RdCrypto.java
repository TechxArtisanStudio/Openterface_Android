package com.openterface.AOS.rustdesk;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Pure-Java NaCl subset needed by the RustDesk secure (relay) channel.
 *
 * <p>RustDesk's relay mode always runs the session over an end-to-end encrypted
 * transport: the peer being controlled signs an ephemeral Curve25519 key with
 * its Ed25519 identity key ({@code SignedId}), receives a symmetric key sealed
 * with {@code crypto_box} ({@code PublicKey}), and from then on every frame is
 * encrypted with {@code secretbox} (XSalsa20-Poly1305). The same primitives are
 * also used to derive the session key (HSalsa20 over an X25519 shared secret).
 *
 * <p>All primitives are implemented here with the standard JDK so the app gains
 * relay support without pulling in a native crypto library. Test vectors:
 * RFC 7748 (X25519), RFC 8032 (Ed25519) and NaCl/libsodium (secretbox/box).
 */
public final class RdCrypto {
    private RdCrypto() {}

    private static final SecureRandom RNG = new SecureRandom();

    // ------------------------------------------------------------------
    // Random helpers
    // ------------------------------------------------------------------

    public static byte[] randomBytes(int n) {
        byte[] out = new byte[n];
        RNG.nextBytes(out);
        return out;
    }

    public static boolean constantTimeEquals(byte[] a, byte[] b) {
        if (a == null || b == null || a.length != b.length) return false;
        int diff = 0;
        for (int i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
        return diff == 0;
    }

    // ------------------------------------------------------------------
    // Salsa20 / HSalsa20 / XSalsa20
    // ------------------------------------------------------------------

    private static final int[][] SIGMA = {
            {'e', 'x', 'p', 'a'},
            {'n', 'd', ' ', '3'},
            {'2', '-', 'b', 'y'},
            {'t', 'e', ' ', 'k'},
    };

    private static int sigmaWord(int row) {
        return (SIGMA[row][0]) | (SIGMA[row][1] << 8) | (SIGMA[row][2] << 16) | (SIGMA[row][3] << 24);
    }

    private static int rotl(int x, int n) {
        return (x << n) | (x >>> (32 - n));
    }

    private static int le32(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    private static void putLe32(byte[] out, int off, int v) {
        out[off] = (byte) v;
        out[off + 1] = (byte) (v >>> 8);
        out[off + 2] = (byte) (v >>> 16);
        out[off + 3] = (byte) (v >>> 24);
    }

    private static void salsaRounds(int[] x) {
        for (int i = 0; i < 10; i++) {
            // column round
            x[4] ^= rotl(x[0] + x[12], 7);
            x[8] ^= rotl(x[4] + x[0], 9);
            x[12] ^= rotl(x[8] + x[4], 13);
            x[0] ^= rotl(x[12] + x[8], 18);

            x[9] ^= rotl(x[5] + x[1], 7);
            x[13] ^= rotl(x[9] + x[5], 9);
            x[1] ^= rotl(x[13] + x[9], 13);
            x[5] ^= rotl(x[1] + x[13], 18);

            x[14] ^= rotl(x[10] + x[6], 7);
            x[2] ^= rotl(x[14] + x[10], 9);
            x[6] ^= rotl(x[2] + x[14], 13);
            x[10] ^= rotl(x[6] + x[2], 18);

            x[3] ^= rotl(x[15] + x[11], 7);
            x[7] ^= rotl(x[3] + x[15], 9);
            x[11] ^= rotl(x[7] + x[3], 13);
            x[15] ^= rotl(x[11] + x[7], 18);

            // row round
            x[1] ^= rotl(x[0] + x[3], 7);
            x[2] ^= rotl(x[1] + x[0], 9);
            x[3] ^= rotl(x[2] + x[1], 13);
            x[0] ^= rotl(x[3] + x[2], 18);

            x[6] ^= rotl(x[5] + x[4], 7);
            x[7] ^= rotl(x[6] + x[5], 9);
            x[4] ^= rotl(x[7] + x[6], 13);
            x[5] ^= rotl(x[4] + x[7], 18);

            x[11] ^= rotl(x[10] + x[9], 7);
            x[8] ^= rotl(x[11] + x[10], 9);
            x[9] ^= rotl(x[8] + x[11], 13);
            x[10] ^= rotl(x[9] + x[8], 18);

            x[12] ^= rotl(x[15] + x[14], 7);
            x[13] ^= rotl(x[12] + x[15], 9);
            x[14] ^= rotl(x[13] + x[12], 13);
            x[15] ^= rotl(x[14] + x[13], 18);
        }
    }

    /** HSalsa20(key32, in16) -> 32-byte subkey (used by XSalsa20 and crypto_box). */
    public static byte[] hsalsa20(byte[] key, byte[] in16) {
        int[] st = new int[16];
        st[0] = sigmaWord(0);
        st[5] = sigmaWord(1);
        st[10] = sigmaWord(2);
        st[15] = sigmaWord(3);
        for (int i = 0; i < 4; i++) st[1 + i] = le32(key, i * 4);
        for (int i = 0; i < 4; i++) st[11 + i] = le32(key, 16 + i * 4);
        for (int i = 0; i < 4; i++) st[6 + i] = le32(in16, i * 4);
        int[] x = st.clone();
        salsaRounds(x);
        byte[] out = new byte[32];
        putLe32(out, 0, x[0]);
        putLe32(out, 4, x[5]);
        putLe32(out,8, x[10]);
        putLe32(out, 12, x[15]);
        putLe32(out, 16, x[6]);
        putLe32(out, 20, x[7]);
        putLe32(out, 24, x[8]);
        putLe32(out, 28, x[9]);
        return out;
    }

    /** One 64-byte Salsa20 keystream block for the given 32-byte key, 8-byte nonce and counter. */
    private static byte[] salsa20Block(byte[] key, byte[] nonce8, long counter) {
        int[] st = new int[16];
        st[0] = sigmaWord(0);
        st[5] = sigmaWord(1);
        st[10] = sigmaWord(2);
        st[15] = sigmaWord(3);
        for (int i = 0; i < 4; i++) st[1 + i] = le32(key, i * 4);
        for (int i = 0; i < 4; i++) st[11 + i] = le32(key, 16 + i * 4);
        st[6] = le32(nonce8, 0);
        st[7] = le32(nonce8, 4);
        st[8] = (int) counter;
        st[9] = (int) (counter >>> 32);
        int[] x = st.clone();
        salsaRounds(x);
        byte[] out = new byte[64];
        for (int i = 0; i < 16; i++) putLe32(out, i * 4, x[i] + st[i]);
        return out;
    }

    private static void xorSalsa20Stream(byte[] subkey, byte[] nonce8, byte[] in, int inOff,
                                         byte[] out, int outOff, int len, long firstBlock,
                                         int firstBlockOffset) {
        long blockIdx = firstBlock;
        int blockOff = firstBlockOffset;
        int pos = 0;
        while (pos < len) {
            byte[] block = salsa20Block(subkey, nonce8, blockIdx++);
            int n = Math.min(len - pos, 64 - blockOff);
            for (int i = 0; i < n; i++) out[outOff + pos + i] = (byte) (in[inOff + pos + i] ^ block[blockOff + i]);
            pos += n;
            blockOff = 0;
        }
    }

    // ------------------------------------------------------------------
    // Poly1305
    // ------------------------------------------------------------------

    private static final long MASK26 = 0x3FFFFFFL;

    private static long poly1305Load32(byte[] m, int off) {
        if (off + 4 <= m.length) return le32(m, off) & 0xFFFFFFFFL;
        long v = 0;
        for (int i = 0; i < 4 && off + i < m.length; i++) v |= (long) (m[off + i] & 0xFF) << (8 * i);
        return v;
    }

    /** Poly1305 MAC (16 bytes) over data[off .. off+len) with a 32-byte one-time key. */
    public static byte[] poly1305(byte[] key, byte[] data, int off, int len) {
        // clamp r
        long r0 = (le32(key, 0) & 0x3FFFFFFL);
        long r1 = ((le32(key, 3) >>> 2) & 0x3FFFF03L);
        long r2 = ((le32(key, 6) >>> 4) & 0x3FFC0FFL);
        long r3 = ((le32(key, 9) >>> 6) & 0x3F03FFFL);
        long r4 = ((le32(key, 12) >>> 8) & 0x00FFFFFL);

        long s1 = r1 * 5, s2 = r2 * 5, s3 = r3 * 5, s4 = r4 * 5;

        long h0 = 0, h1 = 0, h2 = 0, h3 = 0, h4 = 0;

        int pos = 0;
        while (pos < len) {
            int remaining = len - pos;
            boolean full = remaining >= 16;
            byte[] block = new byte[16];
            System.arraycopy(data, off + pos, block, 0, Math.min(remaining, 16));
            if (!full) block[remaining] = 1;
            pos += Math.min(remaining, 16);

            long t0 = (le32(block, 0) & 0x3FFFFFFL);
            long t1 = ((le32(block, 3) >>> 2) & 0x3FFFFFFL);
            long t2 = ((le32(block, 6) >>> 4) & 0x3FFFFFFL);
            long t3 = ((le32(block, 9) >>> 6) & 0x3FFFFFFL);
            long t4 = ((le32(block, 12) >>> 8) & 0x3FFFFFFL);
            if (full) t4 += (1L << 24);

            h0 += t0;
            h1 += t1;
            h2 += t2;
            h3 += t3;
            h4 += t4;

            // h *= r (mod 2^130 - 5)
            long d0 = h0 * r0 + h1 * s4 + h2 * s3 + h3 * s2 + h4 * s1;
            long d1 = h0 * r1 + h1 * r0 + h2 * s4 + h3 * s3 + h4 * s2;
            long d2 = h0 * r2 + h1 * r1 + h2 * r0 + h3 * s4 + h4 * s3;
            long d3 = h0 * r3 + h1 * r2 + h2 * r1 + h3 * r0 + h4 * s4;
            long d4 = h0 * r4 + h1 * r3 + h2 * r2 + h3 * r1 + h4 * r0;

            long c;
            c = d0 >>> 26; h0 = d0 & MASK26; d1 += c;
            c = d1 >>> 26; h1 = d1 & MASK26; d2 += c;
            c = d2 >>> 26; h2 = d2 & MASK26; d3 += c;
            c = d3 >>> 26; h3 = d3 & MASK26; d4 += c;
            c = d4 >>> 26; h4 = d4 & MASK26;
            h0 += c * 5;
            c = h0 >>> 26; h0 &= MASK26; h1 += c;
        }

        // final carry
        long c;
        c = h1 >>> 26; h1 &= MASK26; h2 += c;
        c = h2 >>> 26; h2 &= MASK26; h3 += c;
        c = h3 >>> 26; h3 &= MASK26; h4 += c;
        c = h4 >>> 26; h4 &= MASK26; h0 += c * 5;
        c = h0 >>> 26; h0 &= MASK26; h1 += c;

        // compute h + 5 (candidate for h - p)
        long g0 = h0 + 5; c = g0 >>> 26; g0 &= MASK26;
        long g1 = h1 + c; c = g1 >>> 26; g1 &= MASK26;
        long g2 = h2 + c; c = g2 >>> 26; g2 &= MASK26;
        long g3 = h3 + c; c = g3 >>> 26; g3 &= MASK26;
        long g4 = h4 + c - (1L << 26);

        // select g if g4 did not underflow (i.e. h >= p), else keep h
        long useG = ~(g4 >> 63); // all ones when g4 >= 0, 0 when g4 < 0
        g0 &= useG; g1 &= useG; g2 &= useG; g3 &= useG; g4 &= useG;
        long keepH = ~useG;
        h0 = (h0 & keepH) | g0;
        h1 = (h1 & keepH) | g1;
        h2 = (h2 & keepH) | g2;
        h3 = (h3 & keepH) | g3;
        h4 = (h4 & keepH) | g4;

        // h = h mod 2^128 (drop carry of limb 4), then add pad s
        long f0 = (h0 | (h1 << 26)) & 0xFFFFFFFFL;
        long f1 = ((h1 >>> 6) | (h2 << 20)) & 0xFFFFFFFFL;
        long f2 = ((h2 >>> 12) | (h3 << 14)) & 0xFFFFFFFFL;
        long f3 = ((h3 >>> 18) | (h4 << 8)) & 0xFFFFFFFFL;

        f0 += le32(key, 16) & 0xFFFFFFFFL;
        f1 += (le32(key, 20) & 0xFFFFFFFFL) + (f0 >>> 32);
        f2 += (le32(key, 24) & 0xFFFFFFFFL) + (f1 >>> 32);
        f3 += (le32(key, 28) & 0xFFFFFFFFL) + (f2 >>> 32);

        byte[] tag = new byte[16];
        putLe32(tag, 0, (int) f0);
        putLe32(tag, 4, (int) f1);
        putLe32(tag, 8, (int) f2);
        putLe32(tag, 12, (int) f3);
        return tag;
    }

    // ------------------------------------------------------------------
    // secretbox (XSalsa20-Poly1305)
    // ------------------------------------------------------------------

    /** secretbox_seal: returns 16-byte MAC followed by ciphertext. */
    public static byte[] secretboxSeal(byte[] key, byte[] nonce, byte[] plaintext) {
        byte[] subkey = hsalsa20(key, Arrays.copyOfRange(nonce, 0, 16));
        byte[] n8 = Arrays.copyOfRange(nonce, 16, 24);
        byte[] block0 = salsa20Block(subkey, n8, 0);
        byte[] polyKey = Arrays.copyOfRange(block0, 0, 32);

        byte[] out = new byte[16 + plaintext.length];
        int first = Math.min(plaintext.length, 32);
        for (int i = 0; i < first; i++) out[16 + i] = (byte) (plaintext[i] ^ block0[32 + i]);
        if (plaintext.length > 32) {
            int rest = plaintext.length - 32;
            xorSalsa20Stream(subkey, n8, plaintext, 32, out, 16 + 32, rest, 1, 0);
        }
        byte[] tag = poly1305(polyKey, out, 16, plaintext.length);
        System.arraycopy(tag, 0, out, 0, 16);
        return out;
    }

    /** secretbox_open: returns plaintext or null when the MAC does not verify. */
    public static byte[] secretboxOpen(byte[] key, byte[] nonce, byte[] sealed) {
        if (sealed == null || sealed.length < 16) return null;
        byte[] subkey = hsalsa20(key, Arrays.copyOfRange(nonce, 0, 16));
        byte[] n8 = Arrays.copyOfRange(nonce, 16, 24);
        byte[] block0 = salsa20Block(subkey, n8, 0);
        byte[] polyKey = Arrays.copyOfRange(block0, 0, 32);
        int ctLen = sealed.length - 16;
        byte[] tag = poly1305(polyKey, sealed, 16, ctLen);
        if (!constantTimeEquals(tag, Arrays.copyOfRange(sealed, 0, 16))) return null;
        byte[] out = new byte[ctLen];
        int first = Math.min(ctLen, 32);
        for (int i = 0; i < first; i++) out[i] = (byte) (sealed[16 + i] ^ block0[32 + i]);
        if (ctLen > 32) {
            xorSalsa20Stream(subkey, n8, sealed, 16 + 32, out, 32, ctLen - 32, 1, 0);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Curve25519 / crypto_box
    // ------------------------------------------------------------------

    // TWO is a Java 9 API missing on older Android runtimes
    // (NoSuchFieldError on API < 36), so define our own constant.
    private static final BigInteger TWO = BigInteger.valueOf(2);

    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));

    private static byte[] toLe32Fixed(BigInteger v) {
        byte[] out = new byte[32];
        BigInteger x = v.mod(P);
        for (int i = 0; i < 32; i++) {
            out[i] = (byte) (x.intValue() & 0xFF);
            x = x.shiftRight(8);
        }
        return out;
    }

    private static BigInteger fromLe(byte[] in, int off, int len) {
        byte[] be = new byte[len];
        for (int i = 0; i < len; i++) be[len - 1 - i] = in[off + i];
        return new BigInteger(1, be);
    }

    /** RFC 7748 X25519 scalar multiplication. */
    public static byte[] x25519(byte[] scalar32, byte[] u32) {
        byte[] k = scalar32.clone();
        k[0] &= (byte) 248;
        k[31] &= (byte) 127;
        k[31] |= (byte) 64;
        BigInteger kk = fromLe(k, 0, 32);
        // RFC 7748: X25519 masks the most significant bit of the u-coordinate.
        byte[] u = u32.clone();
        u[31] &= (byte) 127;
        BigInteger x1 = fromLe(u, 0, 32).mod(P);
        BigInteger x2 = BigInteger.ONE;
        BigInteger z2 = BigInteger.ZERO;
        BigInteger x3 = x1;
        BigInteger z3 = BigInteger.ONE;
        BigInteger a24 = BigInteger.valueOf(121665);
        int swap = 0;
        for (int t = 254; t >= 0; t--) {
            int kt = kk.shiftRight(t).testBit(0) ? 1 : 0;
            swap ^= kt;
            if (swap != 0) {
                BigInteger tmp = x2; x2 = x3; x3 = tmp;
                tmp = z2; z2 = z3; z3 = tmp;
            }
            swap = kt;
            BigInteger A = x2.add(z2).mod(P);
            BigInteger AA = A.multiply(A).mod(P);
            BigInteger B = x2.subtract(z2).mod(P);
            BigInteger BB = B.multiply(B).mod(P);
            BigInteger E = AA.subtract(BB).mod(P);
            BigInteger C = x3.add(z3).mod(P);
            BigInteger D = x3.subtract(z3).mod(P);
            BigInteger DA = D.multiply(A).mod(P);
            BigInteger CB = C.multiply(B).mod(P);
            x3 = DA.add(CB).mod(P); x3 = x3.multiply(x3).mod(P);
            z3 = DA.subtract(CB).mod(P); z3 = x1.multiply(z3).mod(P).multiply(z3).mod(P);
            x2 = AA.multiply(BB).mod(P);
            z2 = E.multiply(AA.add(a24.multiply(E))).mod(P);
        }
        if (swap != 0) {
            BigInteger tmp = x2; x2 = x3; x3 = tmp;
            tmp = z2; z2 = z3; z3 = tmp;
        }
        BigInteger res = x2.multiply(z2.modPow(P.subtract(TWO), P)).mod(P);
        byte[] out = toLe32Fixed(res);
        return out;
    }

    public static byte[][] boxKeypair() {
        byte[] sk = randomBytes(32);
        byte[] base = new byte[32];
        base[0] = 9;
        byte[] pk = x25519(sk, base);
        return new byte[][] { pk, sk };
    }

    public static byte[] boxPublicFromSecret(byte[] sk32) {
        byte[] base = new byte[32];
        base[0] = 9;
        return x25519(sk32, base);
    }

    /** NaCl crypto_box_beforenm: HSalsa20(X25519(sk, pk), 0). */
    public static byte[] boxBeforenm(byte[] pk32, byte[] sk32) {
        byte[] shared = x25519(sk32, pk32);
        return hsalsa20(shared, new byte[16]);
    }

    public static byte[] boxSeal(byte[] pk32, byte[] nonce24, byte[] plaintext, byte[] sk32) {
        return secretboxSeal(boxBeforenm(pk32, sk32), nonce24, plaintext);
    }

    public static byte[] boxOpen(byte[] pk32, byte[] nonce24, byte[] ciphertext, byte[] sk32) {
        return secretboxOpen(boxBeforenm(pk32, sk32), nonce24, ciphertext);
    }

    // ------------------------------------------------------------------
    // Ed25519 signing (RFC 8032)
    // ------------------------------------------------------------------

    private static final BigInteger L = BigInteger.ONE.shiftLeft(252)
            .add(new BigInteger("27742317777372353535851937790883648493"));
    private static final BigInteger ED_P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger ED_D = BigInteger.valueOf(-121665)
            .multiply(BigInteger.valueOf(121666).modInverse(ED_P)).mod(ED_P);
    private static final BigInteger ED_2D = ED_D.multiply(TWO).mod(ED_P);
    private static final BigInteger ED_SQRT_M1 = TWO.modPow(
            ED_P.subtract(BigInteger.ONE).shiftRight(2), ED_P);

    /** Extended twisted Edwards point (X:Y:Z:T), x = X/Z, y = Y/Z, x*y = T/Z. */
    private static final class Point {
        final BigInteger x, y, z, t;
        Point(BigInteger x, BigInteger y, BigInteger z, BigInteger t) {
            this.x = x; this.y = y; this.z = z; this.t = t;
        }
    }

    private static final Point IDENTITY = new Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO);

    private static final Point BASE = basePoint();

    private static Point basePoint() {
        BigInteger by = BigInteger.valueOf(4)
                .multiply(BigInteger.valueOf(5).modInverse(ED_P)).mod(ED_P);
        BigInteger bx = recoverX(by, false);
        return new Point(bx, by, BigInteger.ONE, bx.multiply(by).mod(ED_P));
    }

    private static BigInteger recoverX(BigInteger y, boolean sign) {
        BigInteger y2 = y.multiply(y).mod(ED_P);
        BigInteger x2 = y2.subtract(BigInteger.ONE)
                .multiply(ED_D.multiply(y2).add(BigInteger.ONE).mod(ED_P).modInverse(ED_P)).mod(ED_P);
        BigInteger x = x2.modPow(ED_P.add(BigInteger.valueOf(3)).shiftRight(3), ED_P);
        if (!x.multiply(x).mod(ED_P).equals(x2)) {
            x = x.multiply(ED_SQRT_M1).mod(ED_P);
        }
        if (x.testBit(0) != sign) x = ED_P.subtract(x);
        return x;
    }

    private static Point pointAdd(Point p, Point q) {
        BigInteger a = p.y.subtract(p.x).multiply(q.y.subtract(q.x)).mod(ED_P);
        BigInteger b = p.y.add(p.x).multiply(q.y.add(q.x)).mod(ED_P);
        BigInteger c = p.t.multiply(ED_2D).mod(ED_P).multiply(q.t).mod(ED_P);
        BigInteger d = p.z.multiply(TWO).mod(ED_P).multiply(q.z).mod(ED_P);
        BigInteger e = b.subtract(a).mod(ED_P);
        BigInteger f = d.subtract(c).mod(ED_P);
        BigInteger g = d.add(c).mod(ED_P);
        BigInteger h = b.add(a).mod(ED_P);
        return new Point(e.multiply(f).mod(ED_P), g.multiply(h).mod(ED_P),
                f.multiply(g).mod(ED_P), e.multiply(h).mod(ED_P));
    }

    private static Point pointDouble(Point p) {
        BigInteger a = p.x.multiply(p.x).mod(ED_P);
        BigInteger b = p.y.multiply(p.y).mod(ED_P);
        BigInteger c = p.z.multiply(p.z).mod(ED_P).multiply(TWO).mod(ED_P);
        BigInteger h = a.add(b).mod(ED_P);
        BigInteger s = p.x.add(p.y).mod(ED_P);
        BigInteger e = h.subtract(s.multiply(s).mod(ED_P)).mod(ED_P);
        BigInteger g = a.subtract(b).mod(ED_P);
        BigInteger f = c.add(g).mod(ED_P);
        return new Point(e.multiply(f).mod(ED_P), g.multiply(h).mod(ED_P),
                f.multiply(g).mod(ED_P), e.multiply(h).mod(ED_P));
    }

    private static Point scalarMult(Point p, BigInteger scalar) {
        Point r = IDENTITY;
        for (int i = scalar.bitLength() - 1; i >= 0; i--) {
            r = pointDouble(r);
            if (scalar.testBit(i)) r = pointAdd(r, p);
        }
        return r;
    }

    private static byte[] encodePoint(Point p) {
        BigInteger zinv = p.z.modInverse(ED_P);
        BigInteger x = p.x.multiply(zinv).mod(ED_P);
        BigInteger y = p.y.multiply(zinv).mod(ED_P);
        byte[] out = toLe32Fixed(y);
        if (x.testBit(0)) out[31] |= (byte) 0x80;
        return out;
    }

    private static BigInteger clampScalar(byte[] h32) {
        byte[] a = h32.clone();
        a[0] &= (byte) 248;
        a[31] &= (byte) 127;
        a[31] |= (byte) 64;
        return fromLe(a, 0, 32);
    }

    /** Ed25519 public key (32 bytes) derived from a 32-byte seed. */
    public static byte[] ed25519PublicKey(byte[] seed32) {
        byte[] h = sha512(seed32);
        BigInteger a = clampScalar(Arrays.copyOfRange(h, 0, 32));
        return encodePoint(scalarMult(BASE, a));
    }

    /** RFC 8032 Ed25519 signature (64 bytes). */
    public static byte[] ed25519Sign(byte[] seed32, byte[] message) {
        byte[] h = sha512(seed32);
        BigInteger a = clampScalar(Arrays.copyOfRange(h, 0, 32));
        byte[] prefix = Arrays.copyOfRange(h, 32, 64);
        byte[] publicKey = encodePoint(scalarMult(BASE, a));

        byte[] rHash = sha512(concat(prefix, message));
        BigInteger r = fromLe(rHash, 0, 64).mod(L);
        byte[] rEnc = encodePoint(scalarMult(BASE, r));

        byte[] kHash = sha512(concat(concat(rEnc, publicKey), message));
        BigInteger k = fromLe(kHash, 0, 64).mod(L);
        BigInteger s = r.add(k.multiply(a)).mod(L);

        byte[] sig = new byte[64];
        System.arraycopy(rEnc, 0, sig, 0, 32);
        byte[] sLe = new byte[32];
        BigInteger tmp = s;
        for (int i = 0; i < 32; i++) {
            sLe[i] = (byte) (tmp.intValue() & 0xFF);
            tmp = tmp.shiftRight(8);
        }
        System.arraycopy(sLe, 0, sig, 32, 32);
        return sig;
    }

    // ------------------------------------------------------------------
    // Digest / encoding helpers
    // ------------------------------------------------------------------

    public static byte[] sha512(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-512");
            return md.digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(data);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
}
