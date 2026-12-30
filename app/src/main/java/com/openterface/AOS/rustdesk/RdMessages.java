package com.openterface.AOS.rustdesk;

import com.openterface.AOS.rustdesk.RdProtobuf.Field;
import com.openterface.AOS.rustdesk.RdProtobuf.Writer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Typed encoders/decoders for the RustDesk direct-IP protobuf subset.
 * All field numbers match rustdesk/libs/base/protos/message.proto.
 */
public final class RdMessages {
    private RdMessages() {}

    // Message.oneof union field numbers
    public static final int U_SIGNED_ID = 3;
    public static final int U_PUBLIC_KEY = 4;
    public static final int U_TEST_DELAY = 5;
    public static final int U_VIDEO_FRAME = 6;
    public static final int U_LOGIN_REQUEST = 7;
    public static final int U_LOGIN_RESPONSE = 8;
    public static final int U_HASH = 9;
    public static final int U_MOUSE_EVENT = 10;
    public static final int U_KEY_EVENT = 15;
    public static final int U_MISC = 19;
    public static final int U_MESSAGE_BOX = 21;
    public static final int U_PEER_INFO = 25;

    // MouseEvent mask layout (src/server/input_service.rs)
    public static final int MOUSE_TYPE_MASK = 0x7;
    public static final int MOUSE_TYPE_MOVE = 0;
    public static final int MOUSE_TYPE_DOWN = 1;
    public static final int MOUSE_TYPE_UP = 2;
    public static final int MOUSE_TYPE_WHEEL = 3;
    public static final int MOUSE_TYPE_TRACKPAD = 4;
    public static final int MOUSE_TYPE_MOVE_RELATIVE = 5;

    public static final int BUTTON_LEFT = 0x01;   // mask >> 3
    public static final int BUTTON_RIGHT = 0x02;
    public static final int BUTTON_WHEEL = 0x04;
    public static final int BUTTON_BACK = 0x08;
    public static final int BUTTON_FORWARD = 0x10;

    // KeyEvent union field numbers
    public static final int KEY_CONTROL = 3;
    public static final int KEY_CHR = 4;
    public static final int KEY_UNICODE = 5;
    public static final int KEY_SEQ = 6;
    public static final int KEY_WIN2WIN_HOTKEY = 7;

    // ControlKey enum (subset)
    public static final int CK_SHIFT = 29;
    public static final int CK_CONTROL = 4;
    public static final int CK_ALT = 1;
    public static final int CK_META = 23;
    public static final int CK_RSHIFT = 73;
    public static final int CK_RCONTROL = 74;
    public static final int CK_RALT = 75;

    public static final class Incoming {
        public int type;                 // Message union field number, 0 if unknown
        public byte[] raw;

        // Hash
        public String salt = "";
        public String challenge = "";

        // LoginRequest
        public String username = "";
        public byte[] password;
        public String myName = "";
        public String myPlatform = "";
        public String version = "";
        public boolean vp8DecodingSupported = true;
        /** True when option.supported_decoding was present in the LoginRequest/Misc option. */
        public boolean hasSupportedDecoding = false;
        public boolean h264DecodingSupported = false;
        public boolean h265DecodingSupported = false;
        /** SupportedDecoding.PreferCodec enum value (0 = Auto). */
        public int codecPreference = RdCodecNegotiator.PREF_AUTO;
        /** OptionMessage.ImageQuality value (0 = NotSet, 2 = Low, 3 = Balanced, 4 = Best). */
        public boolean hasImageQuality = false;
        public int imageQuality = RdCodecNegotiator.QUALITY_NOTSET;

        // MouseEvent
        public int mouseMask;
        public int mouseX;
        public int mouseY;
        public final List<Integer> modifiers = new ArrayList<>();

        // KeyEvent
        public boolean keyDown;
        public boolean keyPress;
        public int keyUnionType;
        public long keyValue;
        public String keyText = "";
        public int keyMode;

        // TestDelay
        public long testDelayTime;
        public boolean testDelayFromClient;
        public long testDelayLast;
        public long testDelayTargetBitrate;

        // Misc
        public int miscUnionType;
        public boolean miscRefreshVideo;
        public String miscCloseReason = "";
    }

    public static Incoming parse(byte[] data) throws IOException {
        Incoming m = new Incoming();
        m.raw = data;
        List<Field> fields = RdProtobuf.parse(data);
        for (Field f : fields) {
            if (f.wireType != RdProtobuf.WT_LEN || f.bytes == null) continue;
            switch (f.number) {
                case U_HASH: {
                    m.type = U_HASH;
                    for (Field h : RdProtobuf.parse(f.bytes)) {
                        if (h.number == 1) m.salt = h.asString();
                        else if (h.number == 2) m.challenge = h.asString();
                    }
                    break;
                }
                case U_LOGIN_REQUEST: {
                    m.type = U_LOGIN_REQUEST;
                    for (Field lr : RdProtobuf.parse(f.bytes)) {
                        switch (lr.number) {
                            case 1: m.username = lr.asString(); break;
                            case 2: m.password = lr.bytes; break;
                            case 5: m.myName = lr.asString(); break;
                            case 6:
                                if (lr.wireType == RdProtobuf.WT_LEN) parseOptionMessage(lr.bytes, m);
                                break;
                            case 11: m.version = lr.asString(); break;
                            case 13: m.myPlatform = lr.asString(); break;
                            default: break;
                        }
                    }
                    break;
                }
                case U_MOUSE_EVENT: {
                    m.type = U_MOUSE_EVENT;
                    for (Field me : RdProtobuf.parse(f.bytes)) {
                        switch (me.number) {
                            case 1: m.mouseMask = (int) me.varint; break;
                            case 2: m.mouseX = RdProtobuf.zigZag32(me.varint); break;
                            case 3: m.mouseY = RdProtobuf.zigZag32(me.varint); break;
                            case 4: m.modifiers.add((int) me.varint); break;
                            default: break;
                        }
                    }
                    break;
                }
                case U_KEY_EVENT: {
                    m.type = U_KEY_EVENT;
                    for (Field ke : RdProtobuf.parse(f.bytes)) {
                        switch (ke.number) {
                            case 1: m.keyDown = ke.varint != 0; break;
                            case 2: m.keyPress = ke.varint != 0; break;
                            case 3: case 4: case 5: case 6: case 7:
                                m.keyUnionType = ke.number;
                                if (ke.wireType == RdProtobuf.WT_VARINT) m.keyValue = ke.varint;
                                else if (ke.wireType == RdProtobuf.WT_LEN) m.keyText = ke.asString();
                                break;
                            case 8: m.modifiers.add((int) ke.varint); break;
                            case 9: m.keyMode = (int) ke.varint; break;
                            default: break;
                        }
                    }
                    break;
                }
                case U_TEST_DELAY: {
                    m.type = U_TEST_DELAY;
                    for (Field td : RdProtobuf.parse(f.bytes)) {
                        switch (td.number) {
                            case 1: m.testDelayTime = td.varint; break;
                            case 2: m.testDelayFromClient = td.varint != 0; break;
                            case 3: m.testDelayLast = td.varint; break;
                            case 4: m.testDelayTargetBitrate = td.varint; break;
                            default: break;
                        }
                    }
                    break;
                }
                case U_MISC: {
                    m.type = U_MISC;
                    for (Field mi : RdProtobuf.parse(f.bytes)) {
                        switch (mi.number) {
                            case 7: case 9: case 10: case 28: case 34:
                                m.miscUnionType = mi.number;
                                if (mi.wireType == RdProtobuf.WT_VARINT) {
                                    m.miscRefreshVideo = mi.varint != 0;
                                } else if (mi.number == 9) {
                                    m.miscCloseReason = mi.asString();
                                } else if (mi.number == 7 && mi.wireType == RdProtobuf.WT_LEN) {
                                    // Misc.option updates supported_decoding mid-session
                                    // (e.g. when the client marks a decoder unsupported).
                                    parseOptionMessage(mi.bytes, m);
                                }
                                break;
                            default: break;
                        }
                    }
                    break;
                }
                default:
                    if (m.type == 0) m.type = f.number;
                    break;
            }
        }
        return m;
    }

    /**
     * Parses OptionMessage (field 6 of LoginRequest, field 7 of Misc):
     * image_quality (field 1, ImageQuality enum) and supported_decoding
     * (field 10). SupportedDecoding fields: 1 ability_vp9, 2 ability_h264,
     * 3 ability_h265, 4 prefer, 5 ability_vp8, 6 ability_av1. Absent ability
     * fields mean 0 (unsupported); when supported_decoding itself is absent
     * the client is treated as VP8-only.
     */
    private static void parseOptionMessage(byte[] optionBytes, Incoming m) throws IOException {
        for (Field o : RdProtobuf.parse(optionBytes)) {
            if (o.number == 1 && o.wireType == RdProtobuf.WT_VARINT) {
                m.hasImageQuality = true;
                m.imageQuality = (int) o.varint;
                continue;
            }
            if (o.number != 10 || o.wireType != RdProtobuf.WT_LEN) continue;
            boolean vp8 = false;
            boolean h264 = false;
            boolean h265 = false;
            int prefer = RdCodecNegotiator.PREF_AUTO;
            for (Field sd : RdProtobuf.parse(o.bytes)) {
                if (sd.wireType != RdProtobuf.WT_VARINT) continue;
                switch (sd.number) {
                    case 2: h264 = sd.varint != 0; break;
                    case 3: h265 = sd.varint != 0; break;
                    case 4: prefer = (int) sd.varint; break;
                    case 5: vp8 = sd.varint != 0; break;
                    default: break;
                }
            }
            m.hasSupportedDecoding = true;
            m.vp8DecodingSupported = vp8;
            m.h264DecodingSupported = h264;
            m.h265DecodingSupported = h265;
            m.codecPreference = prefer;
        }
    }

    /** Message { hash = Hash { salt, challenge } } */
    public static byte[] encodeHash(String salt, String challenge) {
        Writer h = new Writer().string(1, salt).string(2, challenge);
        return new Writer().message(U_HASH, h).toByteArray();
    }

    /** Message { login_response = LoginResponse { error = "..." } } */
    public static byte[] encodeLoginError(String error) {
        Writer lr = new Writer().string(1, error);
        return new Writer().message(U_LOGIN_RESPONSE, lr).toByteArray();
    }

    /**
     * Message { message_box = MessageBox { msgtype, title, text } }
     *
     * The RustDesk client asks for a password through a MessageBox whose
     * msgtype is "input-password" (first time) or "re-input-password"
     * (wrong password); it then re-sends LoginRequest with the typed
     * password hashed against the salt/challenge of this session.
     */
    public static byte[] encodeMessageBox(String msgtype, String title, String text) {
        Writer mb = new Writer().string(1, msgtype).string(2, title).string(3, text);
        return new Writer().message(U_MESSAGE_BOX, mb).toByteArray();
    }

    /**
     * Message { login_response = LoginResponse { peer_info = PeerInfo { ... } } }
     * Advertises platform "Windows" so desktop clients send Windows set-1 scancodes
     * in KeyEvent.chr (Map keyboard mode), which maps cleanly to CH9329 HID keys.
     */
    public static byte[] encodeLoginSuccess(int width, int height, String hostname) {
        return encodeLoginSuccess(width, height, hostname, true, false, false);
    }

    /**
     * LoginResponse with PeerInfo advertising the server's encoder capabilities
     * (SupportedEncoding: h264 = 1, h265 = 2, vp8 = 3) and display dimensions.
     */
    public static byte[] encodeLoginSuccess(int width, int height, String hostname,
                                            boolean supportVp8, boolean supportH264, boolean supportH265) {
        Writer display = new Writer()
                .varint(1, RdProtobuf.encodeZigZag32(0)) // x (sint32)
                .varint(2, RdProtobuf.encodeZigZag32(0)) // y (sint32)
                .varint(3, width)
                .varint(4, height)
                .string(5, "Display 1")
                .bool(6, true);
        Writer encoding = new Writer();
        if (supportH264) encoding.bool(1, true);
        if (supportH265) encoding.bool(2, true);
        if (supportVp8) encoding.bool(3, true);
        Writer pi = new Writer()
                .string(1, "openterface")
                .string(2, hostname)
                .string(3, "Windows")
                .message(4, display)
                .varint(5, 0)   // current_display
                .bool(6, false) // sas_enabled
                .string(7, "1.4.6")
                .message(10, encoding);
        Writer lr = new Writer().message(2, pi);
        return new Writer().message(U_LOGIN_RESPONSE, lr).toByteArray();
    }

    /**
     * Message { video_frame = VideoFrame { vp8s/h264s/h265s = EncodedVideoFrames {
     * frames = [ EncodedVideoFrame { data, key, pts } ] }, display = 0 } }
     */
    public static byte[] encodeVideoFrame(int codec, byte[] data, boolean key, long ptsMs) {
        int unionField;
        switch (codec) {
            case RdCodecNegotiator.CODEC_H264: unionField = 10; break; // h264s
            case RdCodecNegotiator.CODEC_H265: unionField = 11; break; // h265s
            case RdCodecNegotiator.CODEC_VP8: unionField = 12; break;  // vp8s
            default: throw new IllegalArgumentException("unknown video codec " + codec);
        }
        Writer frame = new Writer().bytes(1, data).bool(2, key).varint(3, ptsMs);
        Writer frames = new Writer().message(1, frame);
        Writer vf = new Writer().message(unionField, frames).varint(14, 0);
        return new Writer().message(U_VIDEO_FRAME, vf).toByteArray();
    }

    /** Backwards-compatible VP8 helper. */
    public static byte[] encodeVp8Frame(byte[] vp8, boolean key, long ptsMs) {
        return encodeVideoFrame(RdCodecNegotiator.CODEC_VP8, vp8, key, ptsMs);
    }

    /** Echo a TestDelay message back to the client. */
    public static byte[] encodeTestDelay(long time, boolean fromClient, long lastDelay, long targetBitrate) {
        Writer td = new Writer().varint(1, time).bool(2, fromClient)
                .varint(3, lastDelay).varint(4, targetBitrate);
        return new Writer().message(U_TEST_DELAY, td).toByteArray();
    }
}
