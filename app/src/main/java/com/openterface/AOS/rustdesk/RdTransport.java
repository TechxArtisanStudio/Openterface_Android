package com.openterface.AOS.rustdesk;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * RustDesk framed transport (hbb_common::tcp::FramedStream).
 *
 * BytesCodec length-prefixed protobuf frames, optionally wrapped with the
 * per-frame XSalsa20-Poly1305 secretbox encryption that RustDesk enables after
 * the signed-id handshake. The nonce of each frame is the little-endian frame
 * counter (tx and rx each start at 0 and are incremented before use, so the
 * first encrypted frame uses counter 1) in the first 8 bytes of a 24-byte
 * zero-filled nonce.
 */
public final class RdTransport {
    private static final byte[] ZERO_NONCE = new byte[24];

    private final Socket socket;
    private final InputStream in;
    private final OutputStream out;
    private final Object writeLock = new Object();
    private volatile byte[] key;
    private long txCounter;
    private long rxCounter;

    public RdTransport(Socket socket) throws IOException {
        this.socket = socket;
        try {
            // Keep the kernel send buffer small (~2 video frames) so a slow
            // relay/link backs up into the server's send queue immediately and
            // adaptive bitrate can react, instead of buffering seconds of video.
            socket.setSendBufferSize(64 * 1024);
        } catch (Exception ignored) {
        }
        this.in = socket.getInputStream();
        this.out = socket.getOutputStream();
    }

    public Socket getSocket() {
        return socket;
    }

    public boolean isEncrypted() {
        return key != null;
    }

    /** Enable secretbox encryption using the negotiated 32-byte session key. */
    public void enableEncryption(byte[] sessionKey) {
        if (sessionKey == null || sessionKey.length != 32) {
            throw new IllegalArgumentException("session key must be 32 bytes");
        }
        synchronized (writeLock) {
            this.key = sessionKey;
        }
    }

    public void setSoTimeout(int timeoutMs) throws IOException {
        socket.setSoTimeout(timeoutMs);
    }

    public void writeFrame(byte[] payload) throws IOException {
        if (payload == null) return;
        synchronized (writeLock) {
            byte[] frame = payload;
            byte[] k = key;
            if (k != null) {
                txCounter++;
                frame = RdCrypto.secretboxSeal(k, nonceFor(txCounter), payload);
            }
            RdFrameCodec.writeFrame(out, frame);
        }
    }

    /**
     * Read one frame; returns null on clean EOF. Encrypted frames are decrypted
     * transparently. Payloads of length <= 1 are passed through unchanged,
     * matching RustDesk's Encrypt::dec behavior.
     */
    public byte[] readFrame() throws IOException {
        byte[] raw = RdFrameCodec.readFrame(in);
        if (raw == null) return null;
        byte[] k = key;
        if (k != null && raw.length > 1) {
            rxCounter++;
            byte[] plain = RdCrypto.secretboxOpen(k, nonceFor(rxCounter), raw);
            if (plain == null) {
                throw new IOException("RustDesk frame decryption failed (counter " + rxCounter + ")");
            }
            return plain;
        }
        return raw;
    }

    public void close() {
        try {
            socket.close();
        } catch (Exception ignored) {}
    }

    private static byte[] nonceFor(long seq) {
        byte[] nonce = ZERO_NONCE.clone();
        for (int i = 0; i < 8; i++) {
            nonce[i] = (byte) ((seq >>> (8 * i)) & 0xFF);
        }
        return nonce;
    }
}
