package com.openterface.AOS.rustdesk;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.openterface.AOS.rustdesk.RdProtobuf.Field;
import com.openterface.AOS.rustdesk.RdProtobuf.Writer;

import org.junit.Test;

import java.util.Arrays;

/**
 * Tests for codec negotiation (SupportedDecoding in LoginRequest/Misc option),
 * LoginResponse encoding advertisement, VideoFrame union encoding, pure-Java
 * bitstream helpers and codec selection / rate-control helpers.
 */
public class RdVideoCodecTest {

    private static Field find(byte[] msg, int number) throws Exception {
        for (Field f : RdProtobuf.parse(msg)) {
            if (f.number == number) return f;
        }
        return null;
    }

    private static byte[] supportedDecoding(int h264, int h265, int prefer, int vp8) {
        return new Writer().varint(2, h264).varint(3, h265)
                .varint(4, prefer).varint(5, vp8).toByteArray();
    }

    private static byte[] loginRequestWithOption(byte[] option) {
        byte[] lr = new Writer()
                .string(1, "user")
                .string(5, "rd-client")
                .bytes(6, option)
                .string(11, "1.4.6")
                .string(13, "Mac OS")
                .toByteArray();
        return fieldMessage(RdMessages.U_LOGIN_REQUEST, lr);
    }

    @Test
    public void parsesLoginRequestSupportedDecoding() throws Exception {
        byte[] sd = supportedDecoding(1, 1, RdCodecNegotiator.PREF_AUTO, 1);
        byte[] option = concat(new Writer().varint(1, 0).toByteArray(), fieldMessage(10, sd));

        RdMessages.Incoming m = RdMessages.parse(loginRequestWithOption(option));
        assertEquals(RdMessages.U_LOGIN_REQUEST, m.type);
        assertTrue(m.hasSupportedDecoding);
        assertTrue(m.vp8DecodingSupported);
        assertTrue(m.h264DecodingSupported);
        assertTrue(m.h265DecodingSupported);
        assertEquals(RdCodecNegotiator.PREF_AUTO, m.codecPreference);

        // Explicit H.264 preference and no H.265 ability.
        byte[] sd2 = supportedDecoding(1, 0, RdCodecNegotiator.PREF_H264, 1);
        byte[] opt2 = concat(new Writer().varint(1, 0).toByteArray(), fieldMessage(10, sd2));
        byte[] lr2 = new Writer().string(5, "c").bytes(6, opt2).string(11, "1.4.6").toByteArray();
        RdMessages.Incoming m2 = RdMessages.parse(fieldMessage(RdMessages.U_LOGIN_REQUEST, lr2));
        assertTrue(m2.hasSupportedDecoding);
        assertTrue(m2.h264DecodingSupported);
        assertFalse(m2.h265DecodingSupported);
        assertTrue(m2.vp8DecodingSupported);
        assertEquals(RdCodecNegotiator.PREF_H264, m2.codecPreference);
    }

    @Test
    public void legacyLoginWithoutSupportedDecodingIsVp8Only() throws Exception {
        byte[] lr = new Writer().string(5, "old-client").string(11, "1.1.0").toByteArray();
        RdMessages.Incoming m = RdMessages.parse(fieldMessage(RdMessages.U_LOGIN_REQUEST, lr));
        assertFalse(m.hasSupportedDecoding);
        assertTrue(m.vp8DecodingSupported);
        assertFalse(m.h264DecodingSupported);
        assertFalse(m.h265DecodingSupported);
        assertEquals(RdCodecNegotiator.PREF_AUTO, m.codecPreference);
    }

    @Test
    public void parsesMiscOptionSupportedDecodingUpdate() throws Exception {
        // Client marks H.265 as unsupported after a decode failure: vp8=1, h264=1, h265=0.
        byte[] sd = supportedDecoding(1, 0, RdCodecNegotiator.PREF_AUTO, 1);
        byte[] option = concat(new Writer().varint(1, 0).toByteArray(), fieldMessage(10, sd));
        byte[] misc = fieldMessage(7, option); // Misc.option = 7
        byte[] msg = fieldMessage(RdMessages.U_MISC, misc);
        RdMessages.Incoming m = RdMessages.parse(msg);
        assertEquals(RdMessages.U_MISC, m.type);
        assertEquals(7, m.miscUnionType);
        assertTrue(m.hasSupportedDecoding);
        assertTrue(m.vp8DecodingSupported);
        assertTrue(m.h264DecodingSupported);
        assertFalse(m.h265DecodingSupported);
    }

    @Test
    public void loginSuccessAdvertisesEncodingsAndDisplayDims() throws Exception {
        byte[] resp = RdMessages.encodeLoginSuccess(1920, 1080, "host", true, true, true);
        Field lrTop = find(resp, RdMessages.U_LOGIN_RESPONSE);
        assertEquals(RdMessages.U_LOGIN_RESPONSE, lrTop.number);
        byte[] lr = lrTop.bytes;
        Field piField = find(lr, 2);
        byte[] pi = piField.bytes;
        Field dispField = find(pi, 4);
        byte[] disp = dispField.bytes;
        assertEquals(1920, find(disp, 3).varint);
        assertEquals(1080, find(disp, 4).varint);
        Field encField = find(pi, 10);
        byte[] enc = encField.bytes;
        assertEquals(1, find(enc, 1).varint); // h264
        assertEquals(1, find(enc, 2).varint); // h265
        assertEquals(1, find(enc, 3).varint); // vp8
    }

    @Test
    public void videoFrameUsesCorrectUnionFieldPerCodec() throws Exception {
        byte[] payload = new byte[]{9, 8, 7, 6, 5};
        int[] codecs = {RdCodecNegotiator.CODEC_H264, RdCodecNegotiator.CODEC_H265,
                RdCodecNegotiator.CODEC_VP8};
        int[] unionFields = {10, 11, 12};
        for (int i = 0; i < codecs.length; i++) {
            byte[] msg = RdMessages.encodeVideoFrame(codecs[i], payload, true, 123456L);
            Field vfField = find(msg, RdMessages.U_VIDEO_FRAME);
            assertEquals(RdMessages.U_VIDEO_FRAME, vfField.number);
            byte[] vf = vfField.bytes;
            assertEquals(0, find(vf, 14).varint); // display = 0
            Field framesField = find(vf, unionFields[i]);
            assertEquals("union field for " + RdCodecNegotiator.codecName(codecs[i]),
                    unionFields[i], framesField.number);
            Field frameList = find(framesField.bytes, 1);
            byte[] frame = frameList.bytes;
            assertArrayEquals(payload, find(frame, 1).bytes);
            assertEquals(1, find(frame, 2).varint); // key frame
            assertEquals(123456L, find(frame, 3).varint); // pts ms
            // Old VP8 helper matches the explicit codec path.
            if (codecs[i] == RdCodecNegotiator.CODEC_VP8) {
                assertArrayEquals(msg, RdMessages.encodeVp8Frame(payload, true, 123456L));
            }
        }
    }

    @Test
    public void codecSelectionFollowsClientCapabilities() {
        RdCodecNegotiator.Client auto = new RdCodecNegotiator.Client(true, true, true, true,
                RdCodecNegotiator.PREF_AUTO);
        int[] c = RdCodecNegotiator.candidates(Arrays.asList(auto), true, true, true);
        assertEquals(3, c.length);
        assertEquals(RdCodecNegotiator.CODEC_H265, c[0]);
        assertEquals(RdCodecNegotiator.CODEC_H264, c[1]);
        assertEquals(RdCodecNegotiator.CODEC_VP8, c[2]);

        // Server H.265 unavailable -> H.264, then VP8.
        c = RdCodecNegotiator.candidates(Arrays.asList(auto), true, true, false);
        assertEquals(RdCodecNegotiator.CODEC_H264, c[0]);
        assertEquals(RdCodecNegotiator.CODEC_VP8, c[1]);

        // Client supports H.264 + VP8 only.
        RdCodecNegotiator.Client h264Only = new RdCodecNegotiator.Client(true, true, true, false,
                RdCodecNegotiator.PREF_AUTO);
        c = RdCodecNegotiator.candidates(Arrays.asList(h264Only), true, true, true);
        assertEquals(RdCodecNegotiator.CODEC_H264, c[0]);
        assertEquals(RdCodecNegotiator.CODEC_VP8, c[1]);
        assertEquals(2, c.length);

        // Legacy client (no supported_decoding) -> VP8 only.
        RdCodecNegotiator.Client legacy = new RdCodecNegotiator.Client(
                false, true, false, false, RdCodecNegotiator.PREF_AUTO);
        c = RdCodecNegotiator.candidates(Arrays.asList(legacy), true, true, true);
        assertEquals(1, c.length);
        assertEquals(RdCodecNegotiator.CODEC_VP8, c[0]);

        // Explicit preferences.
        RdCodecNegotiator.Client prefVp8 = new RdCodecNegotiator.Client(true, true, true, true,
                RdCodecNegotiator.PREF_VP8);
        assertEquals(RdCodecNegotiator.CODEC_VP8,
                RdCodecNegotiator.candidates(Arrays.asList(prefVp8), true, true, true)[0]);
        RdCodecNegotiator.Client prefH264 = new RdCodecNegotiator.Client(true, true, true, true,
                RdCodecNegotiator.PREF_H264);
        assertEquals(RdCodecNegotiator.CODEC_H264,
                RdCodecNegotiator.candidates(Arrays.asList(prefH264), true, true, true)[0]);
        RdCodecNegotiator.Client prefH265 = new RdCodecNegotiator.Client(true, true, true, true,
                RdCodecNegotiator.PREF_H265);
        assertEquals(RdCodecNegotiator.CODEC_H265,
                RdCodecNegotiator.candidates(Arrays.asList(prefH265), true, true, true)[0]);

        // Two clients: one Auto, one VP8-only -> common codec is VP8.
        RdCodecNegotiator.Client vp8Only = new RdCodecNegotiator.Client(true, true, false, false,
                RdCodecNegotiator.PREF_AUTO);
        c = RdCodecNegotiator.candidates(Arrays.asList(auto, vp8Only), true, true, true);
        assertEquals(1, c.length);
        assertEquals(RdCodecNegotiator.CODEC_VP8, c[0]);

        // Client rejects every codec we can encode -> no candidates.
        RdCodecNegotiator.Client none = new RdCodecNegotiator.Client(true, false, false, false,
                RdCodecNegotiator.PREF_AUTO);
        assertEquals(0, RdCodecNegotiator.candidates(Arrays.asList(none), true, true, true).length);

        // Client prefers H.265 but lacks H.265 ability -> Auto order picks H.264.
        RdCodecNegotiator.Client prefersUnavailable = new RdCodecNegotiator.Client(
                true, true, true, false, RdCodecNegotiator.PREF_H265);
        assertEquals(RdCodecNegotiator.CODEC_H264,
                RdCodecNegotiator.candidates(Arrays.asList(prefersUnavailable),
                        true, true, true)[0]);
    }

    @Test
    public void encodeSizeCapsAndAligns() {
        assertArrayEquals(new int[]{1920, 1080},
                RdCodecNegotiator.encodeSize(1920, 1080, 1920, 1080));
        assertArrayEquals(new int[]{1920, 1080},
                RdCodecNegotiator.encodeSize(2560, 1440, 1920, 1080));
        assertArrayEquals(new int[]{1280, 720},
                RdCodecNegotiator.encodeSize(1280, 720, 1920, 1080));
        assertArrayEquals(new int[]{1360, 768},
                RdCodecNegotiator.encodeSize(1366, 768, 1920, 1080));
        assertArrayEquals(new int[]{640, 480},
                RdCodecNegotiator.encodeSize(640, 480, 1920, 1080));
    }

    @Test
    public void bitrateScalesWithResolutionAndCodec() {
        int h265 = RdCodecNegotiator.bitrateFor(RdCodecNegotiator.CODEC_H265, 1920, 1080);
        int h264 = RdCodecNegotiator.bitrateFor(RdCodecNegotiator.CODEC_H264, 1920, 1080);
        int vp8 = RdCodecNegotiator.bitrateFor(RdCodecNegotiator.CODEC_VP8, 1920, 1080);
        assertEquals(2_600_000, h265);
        assertEquals(2_600_000, h264);
        assertEquals(2_600_000, vp8);
        int h265small = RdCodecNegotiator.bitrateFor(RdCodecNegotiator.CODEC_H265, 1280, 720);
        assertTrue(h265small < h265);
        assertTrue(h265small >= 600_000);
        assertTrue(RdCodecNegotiator.bitrateFor(RdCodecNegotiator.CODEC_H264, 3840, 2160) <= 9_000_000);
        assertTrue(RdCodecNegotiator.bitrateFor(RdCodecNegotiator.CODEC_H265, 320, 240) >= 600_000);
    }

    @Test
    public void annexBHelpersDetectParameterSetsAndIdr() {
        byte[] sps = RdBitstream.nal4(0x67, new byte[]{1, 2, 3});
        byte[] pps = RdBitstream.nal4(0x68, new byte[]{4, 5});
        byte[] idr = RdBitstream.nal4(0x65, new byte[]{6, 7, 8});
        byte[] delta = RdBitstream.nal4(0x41, new byte[]{9});

        byte[] config = RdBitstream.concat(sps, pps);
        assertTrue(RdBitstream.containsParameterSets(RdCodecNegotiator.CODEC_H264, config));
        assertFalse(RdBitstream.containsParameterSets(RdCodecNegotiator.CODEC_H264, idr));
        assertFalse(RdBitstream.containsParameterSets(RdCodecNegotiator.CODEC_H264, delta));
        assertTrue(RdBitstream.containsParameterSets(RdCodecNegotiator.CODEC_H264,
                RdBitstream.concat(config, idr)));
        assertTrue(RdBitstream.containsIdr(RdCodecNegotiator.CODEC_H264, idr));
        assertFalse(RdBitstream.containsIdr(RdCodecNegotiator.CODEC_H264, delta));
        assertTrue(RdBitstream.isAnnexB(idr));
        assertArrayEquals(idr, RdBitstream.toAnnexB(idr));

        // Single NAL AVCC -> Annex-B.
        assertArrayEquals(idr, RdBitstream.toAnnexB(RdBitstream.avcc(idr)));

        // Multi-NAL AVCC -> Annex-B with each NAL start-code framed.
        byte[] avcc = concat(lengthPrefixed(new byte[]{1, 2, 3}), lengthPrefixed(new byte[]{4, 5}));
        byte[] expectedBytes = concat(new byte[]{0, 0, 0, 1, 1, 2, 3},
                new byte[]{0, 0, 0, 1, 4, 5});
        assertArrayEquals(expectedBytes, RdBitstream.toAnnexB(avcc));

        // H.265 parameter sets: VPS(32)/SPS(33)/PPS(34) and IDR_W_RADL(19).
        byte[] vps = RdBitstream.nal4(32 << 1, new byte[]{1});
        byte[] h265sps = RdBitstream.nal4(33 << 1, new byte[]{2});
        byte[] h265pps = RdBitstream.nal4(34 << 1, new byte[]{3});
        byte[] h265idr = RdBitstream.nal4(19 << 1, new byte[]{4});
        byte[] h265config = concat(concat(vps, h265sps), h265pps);
        assertTrue(RdBitstream.containsParameterSets(RdCodecNegotiator.CODEC_H265, h265config));
        assertFalse(RdBitstream.containsParameterSets(RdCodecNegotiator.CODEC_H265,
                concat(h265sps, h265pps))); // VPS missing
        assertTrue(RdBitstream.containsIdr(RdCodecNegotiator.CODEC_H265, h265idr));
        assertFalse(RdBitstream.containsIdr(RdCodecNegotiator.CODEC_H265, h265sps));
    }

    @Test
    public void gopClampsAndDefaultsToThreeSeconds() {
        assertEquals(3, RdCodecNegotiator.DEFAULT_GOP_SECONDS);
        assertEquals(3, RdCodecNegotiator.clampGop(3));
        assertEquals(1, RdCodecNegotiator.clampGop(0));
        assertEquals(1, RdCodecNegotiator.clampGop(-5));
        assertEquals(10, RdCodecNegotiator.clampGop(99));
        assertEquals(10, RdCodecNegotiator.MAX_GOP_SECONDS);
    }

    @Test
    public void imageQualityTiersScaleBitrate() {
        int w = 1920, h = 1080;
        assertEquals(2_600_000, RdCodecNegotiator.bitrateFor(
                RdCodecNegotiator.CODEC_H265, w, h, RdCodecNegotiator.QUALITY_BALANCED));
        assertEquals(2_600_000, RdCodecNegotiator.bitrateFor(
                RdCodecNegotiator.CODEC_H265, w, h, RdCodecNegotiator.QUALITY_NOTSET));
        int low = RdCodecNegotiator.bitrateFor(
                RdCodecNegotiator.CODEC_H265, w, h, RdCodecNegotiator.QUALITY_LOW);
        int best = RdCodecNegotiator.bitrateFor(
                RdCodecNegotiator.CODEC_H265, w, h, RdCodecNegotiator.QUALITY_BEST);
        // Low = 0.5/0.67 of Balanced (~1.94 Mbps), Best = 1.5/0.67 (~5.82 Mbps).
        assertTrue(low < 2_600_000 && low >= 1_900_000);
        assertTrue(best >= 5_800_000 && best <= 6_000_000);
        // H.264 Best stays under the OMX avc 9 Mbps ceiling (2.6M * 1.5/0.67 ~= 5.82M).
        int h264Best = RdCodecNegotiator.bitrateFor(
                RdCodecNegotiator.CODEC_H264, w, h, RdCodecNegotiator.QUALITY_BEST);
        assertTrue(h264Best >= 5_800_000 && h264Best <= 9_000_000);

        // Explicit client tier overrides the server default; NotSet/invalid falls back to it.
        assertEquals(RdCodecNegotiator.QUALITY_BEST, RdCodecNegotiator.effectiveQuality(
                RdCodecNegotiator.QUALITY_BALANCED, RdCodecNegotiator.QUALITY_BEST));
        assertEquals(RdCodecNegotiator.QUALITY_LOW, RdCodecNegotiator.effectiveQuality(
                RdCodecNegotiator.QUALITY_BALANCED, RdCodecNegotiator.QUALITY_LOW));
        assertEquals(RdCodecNegotiator.QUALITY_BALANCED, RdCodecNegotiator.effectiveQuality(
                RdCodecNegotiator.QUALITY_BALANCED, RdCodecNegotiator.QUALITY_NOTSET));
        assertEquals(RdCodecNegotiator.QUALITY_LOW, RdCodecNegotiator.effectiveQuality(
                RdCodecNegotiator.QUALITY_LOW, RdCodecNegotiator.QUALITY_NOTSET));
        assertEquals(RdCodecNegotiator.QUALITY_BEST, RdCodecNegotiator.effectiveQuality(
                RdCodecNegotiator.QUALITY_BEST, 99));
        assertEquals("Low", RdCodecNegotiator.qualityName(RdCodecNegotiator.QUALITY_LOW));
        assertEquals("Balanced", RdCodecNegotiator.qualityName(RdCodecNegotiator.QUALITY_BALANCED));
        assertEquals("Best", RdCodecNegotiator.qualityName(RdCodecNegotiator.QUALITY_BEST));
    }

    @Test
    public void parsesImageQualityFromLoginOptionAndMiscUpdate() throws Exception {
        // LoginRequest.option.image_quality = Best (4), no supported_decoding.
        byte[] option = new Writer().varint(1, RdCodecNegotiator.QUALITY_BEST).toByteArray();
        RdMessages.Incoming m = RdMessages.parse(loginRequestWithOption(option));
        assertTrue(m.hasImageQuality);
        assertEquals(RdCodecNegotiator.QUALITY_BEST, m.imageQuality);
        assertFalse(m.hasSupportedDecoding);

        // Legacy explicit 0 -> hasImageQuality true, value NotSet.
        byte[] opt0 = new Writer().varint(1, 0).toByteArray();
        RdMessages.Incoming m0 = RdMessages.parse(loginRequestWithOption(opt0));
        assertTrue(m0.hasImageQuality);
        assertEquals(RdCodecNegotiator.QUALITY_NOTSET, m0.imageQuality);

        // Misc.option mid-session update to Low (2) without supported_decoding.
        byte[] miscOpt = new Writer().varint(1, RdCodecNegotiator.QUALITY_LOW).toByteArray();
        byte[] msg = fieldMessage(RdMessages.U_MISC, fieldMessage(7, miscOpt));
        RdMessages.Incoming mu = RdMessages.parse(msg);
        assertEquals(RdMessages.U_MISC, mu.type);
        assertEquals(7, mu.miscUnionType);
        assertTrue(mu.hasImageQuality);
        assertEquals(RdCodecNegotiator.QUALITY_LOW, mu.imageQuality);
        assertFalse(mu.hasSupportedDecoding);

        // Absent option leaves defaults.
        byte[] lr = new Writer().string(5, "c").string(11, "1.4.6").toByteArray();
        RdMessages.Incoming mn = RdMessages.parse(fieldMessage(RdMessages.U_LOGIN_REQUEST, lr));
        assertFalse(mn.hasImageQuality);
        assertEquals(RdCodecNegotiator.QUALITY_NOTSET, mn.imageQuality);
    }

    // ---- small helper builders ----

    private static byte[] fieldMessage(int number, byte[] payload) {
        return concat(concat(varint((number << 3) | 2), varint(payload.length)), payload);
    }

    private static byte[] varint(int v) {
        Writer w = new Writer();
        w.writeVarint(v & 0xFFFFFFFFL);
        return w.toByteArray();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static byte[] lengthPrefixed(byte[] nal) {
        byte[] out = new byte[4 + nal.length];
        out[0] = (byte) ((nal.length >> 24) & 0xFF);
        out[1] = (byte) ((nal.length >> 16) & 0xFF);
        out[2] = (byte) ((nal.length >> 8) & 0xFF);
        out[3] = (byte) (nal.length & 0xFF);
        System.arraycopy(nal, 0, out, 4, nal.length);
        return out;
    }
}
