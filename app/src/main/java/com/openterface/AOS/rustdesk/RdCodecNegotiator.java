package com.openterface.AOS.rustdesk;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java RustDesk video codec negotiation and rate-control helpers.
 *
 * Mirrors the server side of RustDesk's scrap::codec::Encoder::update():
 * a codec is usable only when every connected client advertises it in
 * SupportedDecoding and the local server can encode it. Preference is
 * decided by the most frequent client preference; Auto (or a preference
 * the server cannot satisfy) picks H.265 &gt; H.264 &gt; VP8.
 */
public final class RdCodecNegotiator {
    private RdCodecNegotiator() {}

    public static final int CODEC_NONE = 0;
    public static final int CODEC_VP8 = 1;
    public static final int CODEC_H264 = 2;
    public static final int CODEC_H265 = 3;

    // SupportedDecoding.PreferCodec values (message.proto)
    public static final int PREF_AUTO = 0;
    public static final int PREF_VP9 = 1;
    public static final int PREF_H264 = 2;
    public static final int PREF_H265 = 3;
    public static final int PREF_VP8 = 4;
    public static final int PREF_AV1 = 5;

    /** Keyframe interval (GOP) bounds in seconds; 3s default keeps bandwidth
     *  for P-frames while still letting a late-joining decoder recover fast. */
    public static final int DEFAULT_GOP_SECONDS = 3;
    public static final int MIN_GOP_SECONDS = 1;
    public static final int MAX_GOP_SECONDS = 10;

    /** Clamp a user-supplied GOP value (seconds) into [MIN_GOP_SECONDS, MAX_GOP_SECONDS]. */
    public static int clampGop(int seconds) {
        if (seconds < MIN_GOP_SECONDS) return MIN_GOP_SECONDS;
        if (seconds > MAX_GOP_SECONDS) return MAX_GOP_SECONDS;
        return seconds;
    }

    // OptionMessage.ImageQuality enum values (message.proto)
    public static final int QUALITY_NOTSET = 0;
    public static final int QUALITY_LOW = 2;
    public static final int QUALITY_BALANCED = 3;
    public static final int QUALITY_BEST = 4;

    /** RustDesk scrap Quality::ratio() multipliers relative to the base bitrate. */
    public static double qualityRatio(int quality) {
        switch (quality) {
            case QUALITY_LOW: return 0.5;
            case QUALITY_BEST: return 1.5;
            case QUALITY_BALANCED:
            default: return 0.67;
        }
    }

    /**
     * Effective quality: an explicit client choice (image_quality Low/Balanced/Best)
     * overrides the server-side default; NotSet/unknown falls back to the server value.
     */
    public static int effectiveQuality(int serverQuality, int clientQuality) {
        if (clientQuality == QUALITY_LOW || clientQuality == QUALITY_BALANCED
                || clientQuality == QUALITY_BEST) {
            return clientQuality;
        }
        return normalizeQuality(serverQuality);
    }

    public static int normalizeQuality(int quality) {
        if (quality == QUALITY_LOW || quality == QUALITY_BEST) return quality;
        return QUALITY_BALANCED;
    }

    public static String qualityName(int quality) {
        switch (quality) {
            case QUALITY_LOW: return "Low";
            case QUALITY_BEST: return "Best";
            default: return "Balanced";
        }
    }

    /** Per-client decoder capabilities from LoginRequest.option.supported_decoding. */
    public static final class Client {
        public boolean hasSupportedDecoding;
        public boolean vp8 = true;
        public boolean h264;
        public boolean h265;
        public int prefer = PREF_AUTO;

        public Client() {}

        public Client(boolean hasSupportedDecoding, boolean vp8, boolean h264, boolean h265, int prefer) {
            this.hasSupportedDecoding = hasSupportedDecoding;
            this.vp8 = vp8;
            this.h264 = h264;
            this.h265 = h265;
            this.prefer = prefer;
        }

        public boolean supports(int codec) {
            switch (codec) {
                case CODEC_VP8: return vp8;
                case CODEC_H264: return h264;
                case CODEC_H265: return h265;
                default: return false;
            }
        }
    }

    /**
     * Ordered list of codecs supported by both the server and every client.
     * The first element is the preferred selection; later elements are valid
     * fallbacks when the first encoder fails to start. Empty when there is no
     * common codec.
     */
    public static int[] candidates(List<Client> clients,
                                   boolean serverVp8, boolean serverH264, boolean serverH265) {
        if (clients == null || clients.isEmpty()) return new int[0];
        boolean commonVp8 = serverVp8;
        boolean commonH264 = serverH264;
        boolean commonH265 = serverH265;
        for (Client c : clients) {
            if (c == null) continue;
            commonVp8 &= c.vp8;
            commonH264 &= c.h264;
            commonH265 &= c.h265;
        }

        int pref = majorityPreference(clients);
        List<Integer> out = new ArrayList<>(3);
        if (pref == PREF_VP8 && commonVp8) addUnique(out, CODEC_VP8);
        else if (pref == PREF_H264 && commonH264) addUnique(out, CODEC_H264);
        else if (pref == PREF_H265 && commonH265) addUnique(out, CODEC_H265);

        // Auto order: H.265 > H.264 > VP8.
        if (commonH265) addUnique(out, CODEC_H265);
        if (commonH264) addUnique(out, CODEC_H264);
        if (commonVp8) addUnique(out, CODEC_VP8);

        int[] result = new int[out.size()];
        for (int i = 0; i < result.length; i++) result[i] = out.get(i);
        return result;
    }

    private static void addUnique(List<Integer> list, int codec) {
        if (!list.contains(codec)) list.add(codec);
    }

    private static int majorityPreference(List<Client> clients) {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (Client c : clients) {
            if (c == null) continue;
            int p = c.prefer;
            // Codecs this server never encodes fall back to Auto preference.
            if (p == PREF_VP9 || p == PREF_AV1) p = PREF_AUTO;
            Integer cur = counts.get(p);
            counts.put(p, cur == null ? 1 : cur + 1);
        }
        int best = PREF_AUTO;
        int bestCount = -1;
        for (Map.Entry<Integer, Integer> e : counts.entrySet()) {
            if (e.getValue() > bestCount) {
                best = e.getKey();
                bestCount = e.getValue();
            }
        }
        return best;
    }

    public static String codecName(int codec) {
        switch (codec) {
            case CODEC_VP8: return "VP8";
            case CODEC_H264: return "H.264";
            case CODEC_H265: return "H.265";
            default: return "None";
        }
    }

    public static String mimeFor(int codec) {
        switch (codec) {
            case CODEC_VP8: return "video/x-vnd.on2.vp8";
            case CODEC_H264: return "video/avc";
            case CODEC_H265: return "video/hevc";
            default: throw new IllegalArgumentException("unknown codec " + codec);
        }
    }

    /**
     * Encoded size for a source of srcW x srcH capped to maxW x maxH and aligned
     * down to the 16x8 macroblock alignment required by Rockchip hardware encoders.
     */
    public static int[] encodeSize(int srcW, int srcH, int maxW, int maxH) {
        int w = Math.min(srcW, maxW);
        int h = Math.min(srcH, maxH);
        w = Math.max(16, (w / 16) * 16);
        h = Math.max(8, (h / 8) * 8);
        return new int[]{w, h};
    }

    /**
     * Target bitrate (bit/s) for the given codec and encoded size at Balanced
     * quality. Tuned for a LAN/relay KVM stream: H.265 and H.264 are 2.6 Mbps
     * at 1080p (enough for 1080p@15fps screen content while fitting typical
     * Wi-Fi/relay uplinks of ~3 Mbps so the frame rate does not collapse
     * during motion; the server's congestion control backs off further when
     * the path is slower and "Best" raises the cap to ~5.8 Mbps on fast
     * links). Rockchip OMX encoders accept up to 40 Mbps hevc / 10 Mbps avc;
     * VP8 (software encoded on this platform) is kept comparable to H.264.
     * Clamped to the ranges accepted by Rockchip's OMX encoders.
     */
    public static int bitrateFor(int codec, int width, int height) {
        return bitrateFor(codec, width, height, QUALITY_BALANCED);
    }

    /**
     * Bitrate for a RustDesk ImageQuality tier. Balanced (and NotSet) is the
     * 2.6 Mbps 1080p baseline; Low is 0.5/0.67x and Best is 1.5/0.67x of it,
     * following scrap's Quality::ratio() (0.5 / 0.67 / 1.5).
     */
    public static int bitrateFor(int codec, int width, int height, int quality) {
        double scale = (width * (double) height) / (1920.0 * 1080.0);
        if (scale < 0.25) scale = 0.25;
        if (scale > 1.5) scale = 1.5;
        int base;
        int max;
        switch (codec) {
            case CODEC_H265:
                base = 2_600_000;
                max = 8_000_000;
                break;
            case CODEC_H264:
                base = 2_600_000;
                max = 9_000_000; // OMX.rk.video_encoder.avc limit is 10 Mbps
                break;
            case CODEC_VP8:
            default:
                base = 2_600_000;
                max = 8_000_000;
                break;
        }
        double q = qualityRatio(effectiveQuality(QUALITY_BALANCED, quality))
                / qualityRatio(QUALITY_BALANCED);
        int br = (int) Math.round(base * scale * q);
        if (br < 600_000) br = 600_000;
        if (br > max) br = max;
        return br;
    }
}
