package com.openterface.AOS.rustdesk;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal protobuf wire codec for the subset of RustDesk's message.proto used by
 * a direct-IP RustDesk-compatible server.
 *
 * Field numbers match rustdesk/libs/base/protos/message.proto. Implementing the
 * wire format directly keeps the app free of an extra protobuf runtime dependency.
 */
public final class RdProtobuf {
    private RdProtobuf() {}

    public static final int WT_VARINT = 0;
    public static final int WT_FIXED64 = 1;
    public static final int WT_LEN = 2;
    public static final int WT_FIXED32 = 5;

    public static final class Field {
        public final int number;
        public final int wireType;
        public final long varint;
        public final byte[] bytes;

        Field(int number, int wireType, long varint, byte[] bytes) {
            this.number = number;
            this.wireType = wireType;
            this.varint = varint;
            this.bytes = bytes;
        }

        public String asString() {
            return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
        }
    }

    /** Parse all top-level fields of a protobuf message. */
    public static List<Field> parse(byte[] data) throws IOException {
        List<Field> out = new ArrayList<>();
        int pos = 0;
        while (pos < data.length) {
            long tag = readVarint(data, pos);
            pos = skipVarint(data, pos);
            int number = (int) (tag >>> 3);
            int wireType = (int) (tag & 7);
            if (number <= 0) throw new IOException("invalid protobuf field number " + number);
            long varint = 0;
            byte[] bytes = null;
            switch (wireType) {
                case WT_VARINT:
                    varint = readVarint(data, pos);
                    pos = skipVarint(data, pos);
                    break;
                case WT_LEN:
                    int len = (int) readVarint(data, pos);
                    pos = skipVarint(data, pos);
                    if (len < 0 || pos + len > data.length) {
                        throw new IOException("invalid protobuf length " + len);
                    }
                    bytes = new byte[len];
                    System.arraycopy(data, pos, bytes, 0, len);
                    pos += len;
                    break;
                case WT_FIXED64:
                    if (pos + 8 > data.length) throw new IOException("truncated fixed64");
                    bytes = new byte[8];
                    System.arraycopy(data, pos, bytes, 0, 8);
                    pos += 8;
                    break;
                case WT_FIXED32:
                    if (pos + 4 > data.length) throw new IOException("truncated fixed32");
                    bytes = new byte[4];
                    System.arraycopy(data, pos, bytes, 0, 4);
                    pos += 4;
                    break;
                default:
                    throw new IOException("unsupported protobuf wire type " + wireType);
            }
            out.add(new Field(number, wireType, varint, bytes));
        }
        return out;
    }

    /** ZigZag decode for sint32 fields (MouseEvent.x / MouseEvent.y). */
    public static int zigZag32(long v) {
        return (int) ((v >>> 1) ^ -(v & 1L));
    }

    /** ZigZag encode for sint32 fields. */
    public static long encodeZigZag32(int v) {
        return ((long) (v << 1)) ^ (v >> 31);
    }

    public static long readVarint(byte[] data, int pos) throws IOException {
        long result = 0;
        int shift = 0;
        for (int i = 0; i < 10; i++) {
            if (pos + i >= data.length) throw new IOException("truncated varint");
            int b = data[pos + i] & 0xFF;
            result |= ((long) (b & 0x7F)) << shift;
            if ((b & 0x80) == 0) return result;
            shift += 7;
        }
        throw new IOException("varint too long");
    }

    public static int skipVarint(byte[] data, int pos) throws IOException {
        for (int i = 0; i < 10; i++) {
            if (pos + i >= data.length) throw new IOException("truncated varint");
            if ((data[pos + i] & 0x80) == 0) return pos + i + 1;
        }
        throw new IOException("varint too long");
    }

    /** Writer for small protobuf messages. */
    public static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream(256);

        public Writer tag(int number, int wireType) {
            writeVarint(((long) number << 3) | wireType);
            return this;
        }

        public Writer varint(int number, long value) {
            return tag(number, WT_VARINT).writeVarint(value);
        }

        public Writer bool(int number, boolean value) {
            return varint(number, value ? 1 : 0);
        }

        public Writer string(int number, String value) {
            return bytes(number, value.getBytes(StandardCharsets.UTF_8));
        }

        public Writer bytes(int number, byte[] value) {
            tag(number, WT_LEN);
            writeVarint(value.length);
            out.write(value, 0, value.length);
            return this;
        }

        public Writer message(int number, Writer nested) {
            return bytes(number, nested.toByteArray());
        }

        public Writer writeVarint(long v) {
            while ((v & ~0x7FL) != 0) {
                out.write((int) ((v & 0x7F) | 0x80));
                v >>>= 7;
            }
            out.write((int) v);
            return this;
        }

        public byte[] toByteArray() {
            return out.toByteArray();
        }
    }
}
