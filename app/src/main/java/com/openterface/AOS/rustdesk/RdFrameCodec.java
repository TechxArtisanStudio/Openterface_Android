package com.openterface.AOS.rustdesk;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * RustDesk TCP length-prefixed framing (hbb_common::bytes_codec::BytesCodec).
 *
 * Header is 1..4 bytes little-endian: (payload_length << 2) | (header_length - 1).
 * Direct-IP connections (port 21118) carry plaintext protobuf frames with this header.
 */
public final class RdFrameCodec {
    private RdFrameCodec() {}

    public static byte[] readFrame(InputStream in) throws IOException {
        int b0 = in.read();
        if (b0 < 0) return null; // clean EOF
        int headerLen = (b0 & 0x03) + 1;
        long header = b0;
        for (int i = 1; i < headerLen; i++) {
            int b = in.read();
            if (b < 0) throw new IOException("truncated RustDesk frame header");
            header |= ((long) b) << (8 * i);
        }
        int length = (int) (header >>> 2);
        if (length == 0) return new byte[0];
        if (length > 16 * 1024 * 1024) throw new IOException("RustDesk frame too large: " + length);
        byte[] payload = new byte[length];
        int off = 0;
        while (off < length) {
            int n = in.read(payload, off, length - off);
            if (n < 0) throw new IOException("truncated RustDesk frame payload");
            off += n;
        }
        return payload;
    }

    public static void writeFrame(OutputStream out, byte[] payload) throws IOException {
        if (payload == null) return;
        byte[] header = buildHeader(payload.length);
        out.write(header);
        out.write(payload);
        out.flush();
    }

    private static byte[] buildHeader(int len) {
        int headerLen;
        long headerBits;
        if (len <= 0x3F) {
            headerLen = 1;
            headerBits = (len << 2L);
        } else if (len <= 0x3FFF) {
            headerLen = 2;
            headerBits = (len << 2L) | 1L;
        } else if (len <= 0x3FFFFF) {
            headerLen = 3;
            headerBits = (len << 2L) | 2L;
        } else {
            headerLen = 4;
            headerBits = (len << 2L) | 3L;
        }
        byte[] header = new byte[headerLen];
        for (int i = 0; i < headerLen; i++) {
            header[i] = (byte) ((headerBits >>> (8 * i)) & 0xFF);
        }
        return header;
    }
}
