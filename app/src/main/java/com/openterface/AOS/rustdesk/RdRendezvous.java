package com.openterface.AOS.rustdesk;

import com.openterface.AOS.rustdesk.RdProtobuf.Field;
import com.openterface.AOS.rustdesk.RdProtobuf.Writer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Typed encoders/decoders for the RustDesk rendezvous protocol
 * (rustdesk/hbb_common protos/rendezvous.proto, hbbs compatible).
 *
 * Impersonates the controlled (server) peer B: registers with an ID server
 * (hbbs) over UDP, answers PunchHole / FetchLocalAddr / RequestRelay by
 * asking for a relay (hbbr) session through RelayResponse + RequestRelay.
 */
public final class RdRendezvous {
    private RdRendezvous() {}

    // RendezvousMessage.oneof union field numbers
    public static final int M_REGISTER_PEER = 6;
    public static final int M_REGISTER_PEER_RESPONSE = 7;
    public static final int M_PUNCH_HOLE_REQUEST = 8;
    public static final int M_PUNCH_HOLE = 9;
    public static final int M_PUNCH_HOLE_SENT = 10;
    public static final int M_PUNCH_HOLE_RESPONSE = 11;
    public static final int M_FETCH_LOCAL_ADDR = 12;
    public static final int M_LOCAL_ADDR = 13;
    public static final int M_CONFIGURE_UPDATE = 14;
    public static final int M_REGISTER_PK = 15;
    public static final int M_REGISTER_PK_RESPONSE = 16;
    public static final int M_REQUEST_RELAY = 18;
    public static final int M_RELAY_RESPONSE = 19;

    // RegisterPkResponse.result enum
    public static final int PK_OK = 0;
    public static final int PK_UUID_MISMATCH = 2;
    public static final int PK_ID_EXISTS = 3;
    public static final int PK_TOO_FREQUENT = 4;
    public static final int PK_INVALID_ID_FORMAT = 5;
    public static final int PK_NOT_SUPPORT = 6;
    public static final int PK_SERVER_ERROR = 7;
    public static final int PK_NOT_DEPLOYED = 8;

    // PunchHoleResponse.failure enum
    public static final int FAIL_ID_NOT_EXIST = 0;
    public static final int FAIL_OFFLINE = 2;
    public static final int FAIL_LICENSE_MISMATCH = 3;
    public static final int FAIL_LICENSE_OVERUSE = 4;

    public static final class Incoming {
        public int type;
        public byte[] raw;

        // RegisterPeerResponse
        public boolean requestPk;

        // RegisterPkResponse
        public int pkResult;
        public int keepAlive;

        // PunchHole / FetchLocalAddr / RequestRelay
        public byte[] socketAddr;
        public String relayServer = "";
        public int natType;
        public boolean forceRelay;

        // RequestRelay / RelayResponse
        public String id = "";
        public String uuid = "";
        public String licenceKey = "";
        public boolean secure;
        public int connType;
        public byte[] pk;

        // PunchHoleResponse
        public int failure;
        public String otherFailure = "";
        public boolean isLocal;

        // RelayResponse
        public String refuseReason = "";
        public String version = "";

        // ConfigUpdate
        public int serial;
        public final List<String> rendezvousServers = new ArrayList<>();
    }

    public static Incoming parse(byte[] data) throws IOException {
        Incoming m = new Incoming();
        m.raw = data;
        for (Field f : RdProtobuf.parse(data)) {
            if (f.wireType != RdProtobuf.WT_LEN || f.bytes == null) continue;
            switch (f.number) {
                case M_REGISTER_PEER_RESPONSE:
                    m.type = M_REGISTER_PEER_RESPONSE;
                    for (Field x : RdProtobuf.parse(f.bytes)) {
                        if (x.number == 2) m.requestPk = x.varint != 0;
                    }
                    break;
                case M_PUNCH_HOLE:
                    m.type = M_PUNCH_HOLE;
                    for (Field x : RdProtobuf.parse(f.bytes)) {
                        switch (x.number) {
                            case 1: m.socketAddr = x.bytes; break;
                            case 2: m.relayServer = x.asString(); break;
                            case 3: m.natType = (int) x.varint; break;
                            case 5: m.forceRelay = x.varint != 0; break;
                            default: break;
                        }
                    }
                    break;
                case M_FETCH_LOCAL_ADDR:
                    m.type = M_FETCH_LOCAL_ADDR;
                    for (Field x : RdProtobuf.parse(f.bytes)) {
                        switch (x.number) {
                            case 1: m.socketAddr = x.bytes; break;
                            case 2: m.relayServer = x.asString(); break;
                            default: break;
                        }
                    }
                    break;
                case M_CONFIGURE_UPDATE:
                    m.type = M_CONFIGURE_UPDATE;
                    for (Field x : RdProtobuf.parse(f.bytes)) {
                        if (x.number == 1) m.serial = (int) x.varint;
                        else if (x.number == 2) m.rendezvousServers.add(x.asString());
                    }
                    break;
                case M_REGISTER_PK_RESPONSE:
                    m.type = M_REGISTER_PK_RESPONSE;
                    for (Field x : RdProtobuf.parse(f.bytes)) {
                        switch (x.number) {
                            case 1: m.pkResult = (int) x.varint; break;
                            case 2: m.keepAlive = (int) x.varint; break;
                            default: break;
                        }
                    }
                    break;
                case M_REQUEST_RELAY:
                    m.type = M_REQUEST_RELAY;
                    for (Field x : RdProtobuf.parse(f.bytes)) {
                        switch (x.number) {
                            case 1: m.id = x.asString(); break;
                            case 2: m.uuid = x.asString(); break;
                            case 3: m.socketAddr = x.bytes; break;
                            case 4: m.relayServer = x.asString(); break;
                            case 5: m.secure = x.varint != 0; break;
                            case 6: m.licenceKey = x.asString(); break;
                            case 7: m.connType = (int) x.varint; break;
                            default: break;
                        }
                    }
                    break;
                case M_RELAY_RESPONSE:
                    m.type = M_RELAY_RESPONSE;
                    for (Field x : RdProtobuf.parse(f.bytes)) {
                        switch (x.number) {
                            case 1: m.socketAddr = x.bytes; break;
                            case 2: m.uuid = x.asString(); break;
                            case 3: m.relayServer = x.asString(); break;
                            case 4: m.id = x.asString(); break;
                            case 5: m.pk = x.bytes; break;
                            case 6: m.refuseReason = x.asString(); break;
                            case 7: m.version = x.asString(); break;
                            default: break;
                        }
                    }
                    break;
                case M_PUNCH_HOLE_RESPONSE:
                    m.type = M_PUNCH_HOLE_RESPONSE;
                    for (Field x : RdProtobuf.parse(f.bytes)) {
                        switch (x.number) {
                            case 1: m.socketAddr = x.bytes; break;
                            case 2: m.pk = x.bytes; break;
                            case 3: m.failure = (int) x.varint; break;
                            case 4: m.relayServer = x.asString(); break;
                            case 5: m.natType = (int) x.varint; break;
                            case 6: m.isLocal = x.varint != 0; break;
                            case 7: m.otherFailure = x.asString(); break;
                            default: break;
                        }
                    }
                    break;
                default:
                    if (m.type == 0) m.type = f.number;
                    break;
            }
        }
        return m;
    }

    /** RendezvousMessage { register_peer = RegisterPeer { id, serial } } */
    public static byte[] encodeRegisterPeer(String id, int serial) {
        Writer rp = new Writer().string(1, id).varint(2, serial);
        return new Writer().message(M_REGISTER_PEER, rp).toByteArray();
    }

    /** RendezvousMessage { register_pk = RegisterPk { id, uuid, pk } } */
    public static byte[] encodeRegisterPk(String id, byte[] uuid, byte[] pk) {
        Writer rk = new Writer().string(1, id).bytes(2, uuid).bytes(3, pk);
        return new Writer().message(M_REGISTER_PK, rk).toByteArray();
    }

    /** RendezvousMessage { relay_response = RelayResponse { ... } } */
    public static byte[] encodeRelayResponse(byte[] socketAddr, String uuid, String relayServer,
                                             String id, String version) {
        Writer rr = new Writer();
        if (socketAddr != null && socketAddr.length > 0) rr.bytes(1, socketAddr);
        if (uuid != null && !uuid.isEmpty()) rr.string(2, uuid);
        if (relayServer != null && !relayServer.isEmpty()) rr.string(3, relayServer);
        if (id != null && !id.isEmpty()) rr.string(4, id);
        if (version != null && !version.isEmpty()) rr.string(7, version);
        return new Writer().message(M_RELAY_RESPONSE, rr).toByteArray();
    }

    /** RendezvousMessage { request_relay = RequestRelay { id, uuid, licence_key } } (to hbbr) */
    public static byte[] encodeRequestRelay(String licenceKey, String uuid, String id) {
        Writer rf = new Writer();
        if (id != null && !id.isEmpty()) rf.string(1, id);
        if (uuid != null && !uuid.isEmpty()) rf.string(2, uuid);
        if (licenceKey != null && !licenceKey.isEmpty()) rf.string(6, licenceKey);
        return new Writer().message(M_REQUEST_RELAY, rf).toByteArray();
    }

    /** Generate a RFC 4122 version 4 UUID string (used as relay pair key). */
    public static String newUuidV4() {
        byte[] b = RdCrypto.randomBytes(16);
        b[6] = (byte) ((b[6] & 0x0F) | 0x40);
        b[8] = (byte) ((b[8] & 0x3F) | 0x80);
        StringBuilder sb = new StringBuilder(36);
        for (int i = 0; i < 16; i++) {
            if (i == 4 || i == 6 || i == 8 || i == 10) sb.append('-');
            sb.append(String.format("%02x", b[i] & 0xFF));
        }
        return sb.toString();
    }
}
