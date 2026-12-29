package com.openterface.AOS.rustdesk;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * Pure-Java H.264/H.265 bitstream helpers used by the MediaCodec encoder.
 * RustDesk's H.264/H.265 frames are Annex-B byte streams with parameter sets
 * available to the decoder, so raw encoder output is normalised here before
 * it is wrapped into EncodedVideoFrame messages.
 */
public final class RdBitstream {
    private RdBitstream() {}

    /** True when a start code (00 00 01 or 00 00 00 01) begins at offset. */
    public static boolean hasStartCodeAt(byte[] data, int off) {
        if (data == null) return false;
        if (off >= 0 && off + 3 <= data.length
                && data[off] == 0 && data[off + 1] == 0 && data[off + 2] == 1) {
            return true;
        }
        if (off >= 0 && off + 4 <= data.length
                && data[off] == 0 && data[off + 1] == 0
                && data[off + 2] == 0 && data[off + 3] == 1) {
            return true;
        }
        return false;
    }

    /** True when the byte stream already starts with an Annex-B start code. */
    public static boolean isAnnexB(byte[] data) {
        return hasStartCodeAt(data, 0);
    }

    /**
     * Returns an Annex-B representation of the buffer. Annex-B input is returned
     * unchanged; otherwise the buffer is treated as AVCC (4-byte big-endian NAL
     * lengths) and converted to start-code framed NAL units. If the input cannot
     * be parsed as AVCC it is returned unchanged.
     */
    public static byte[] toAnnexB(byte[] data) {
        if (data == null || data.length == 0) return data;
        if (isAnnexB(data)) return data;
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + 16);
        int pos = 0;
        while (pos + 4 <= data.length) {
            int len = ((data[pos] & 0xFF) << 24) | ((data[pos + 1] & 0xFF) << 16)
                    | ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
            if (len <= 0 || pos + 4 + len > data.length) return data;
            out.write(0);
            out.write(0);
            out.write(0);
            out.write(1);
            out.write(data, pos + 4, len);
            pos += 4 + len;
        }
        if (pos != data.length || out.size() == 0) return data;
        return out.toByteArray();
    }

    public static byte[] concat(byte[] a, byte[] b) {
        if (a == null || a.length == 0) return b;
        if (b == null || b.length == 0) return a;
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    /** Iterate NAL units of an Annex-B stream, invoking the callback with (headerOffset, endOffset). */
    private interface NalVisitor {
        boolean onNal(byte[] data, int nalStart, int nalEnd);
    }

    private static void scanNals(byte[] data, NalVisitor visitor) {
        if (data == null || data.length < 4) return;
        int pos = 0;
        int nalStart = -1;
        while (pos + 3 < data.length) {
            int scLen = 0;
            if (data[pos] == 0 && data[pos + 1] == 0) {
                if (data[pos + 2] == 1) scLen = 3;
                else if (pos + 3 < data.length && data[pos + 2] == 0 && data[pos + 3] == 1) scLen = 4;
            }
            if (scLen > 0) {
                if (nalStart >= 0 && pos > nalStart) {
                    if (visitor.onNal(data, nalStart, pos)) return;
                }
                nalStart = pos + scLen;
                pos = nalStart;
            } else {
                pos++;
            }
        }
        if (nalStart >= 0 && nalStart < data.length) {
            visitor.onNal(data, nalStart, data.length);
        }
    }

    private static int h264Type(byte[] data, int nalStart) {
        return data[nalStart] & 0x1F;
    }

    private static int h265Type(byte[] data, int nalStart) {
        return (data[nalStart] >> 1) & 0x3F;
    }

    /** True when the stream contains the parameter sets needed to decode it. */
    public static boolean containsParameterSets(int codec, byte[] annexB) {
        if (annexB == null) return false;
        final boolean[] sps = new boolean[1];
        final boolean[] pps = new boolean[1];
        final boolean[] vps = new boolean[1];
        scanNals(annexB, (d, s, e) -> {
            int type = codec == RdCodecNegotiator.CODEC_H265 ? h265Type(d, s) : h264Type(d, s);
            if (codec == RdCodecNegotiator.CODEC_H265) {
                if (type == 32) vps[0] = true;
                else if (type == 33) sps[0] = true;
                else if (type == 34) pps[0] = true;
                return vps[0] && sps[0] && pps[0];
            }
            if (type == 7) sps[0] = true;
            else if (type == 8) pps[0] = true;
            return sps[0] && pps[0];
        });
        return sps[0] && pps[0] && (codec != RdCodecNegotiator.CODEC_H265 || vps[0]);
    }

    /** True when the stream contains an IDR (H.264 type 5, H.265 19/20/21). */
    public static boolean containsIdr(int codec, byte[] annexB) {
        if (annexB == null) return false;
        final boolean[] idr = new boolean[1];
        scanNals(annexB, (d, s, e) -> {
            int type = codec == RdCodecNegotiator.CODEC_H265 ? h265Type(d, s) : h264Type(d, s);
            if (codec == RdCodecNegotiator.CODEC_H265) {
                if (type == 19 || type == 20 || type == 21) idr[0] = true;
            } else if (type == 5) {
                idr[0] = true;
            }
            return idr[0];
        });
        return idr[0];
    }

    /** Test helper: build a single Annex-B NAL unit with a 4-byte start code. */
    static byte[] nal4(int header, byte[] payload) {
        byte[] out = new byte[4 + 1 + payload.length];
        out[3] = 1;
        out[4] = (byte) header;
        System.arraycopy(payload, 0, out, 5, payload.length);
        return out;
    }

    static byte[] avcc(byte[] annexB) {
        // Convert test Annex-B (single 4-byte start-coded NAL) into 4-byte length prefixed form.
        if (annexB.length < 5) return new byte[0];
        int len = annexB.length - 4;
        byte[] out = new byte[4 + len];
        out[0] = (byte) ((len >> 24) & 0xFF);
        out[1] = (byte) ((len >> 16) & 0xFF);
        out[2] = (byte) ((len >> 8) & 0xFF);
        out[3] = (byte) (len & 0xFF);
        System.arraycopy(annexB, 4, out, 4, len);
        return out;
    }

    static boolean arraysEqual(byte[] a, byte[] b) {
        return Arrays.equals(a, b);
    }
}
