package com.openterface.AOS.rustdesk;

import android.util.Log;

import java.io.IOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Arrays;

/**
 * RustDesk rendezvous (ID server / hbbs) client for the controlled peer.
 *
 * - Registers a stable device ID + Ed25519 public key over UDP (RegisterPeer /
 *   RegisterPk) and keeps it alive every 15 s.
 * - Reacts to PunchHole, FetchLocalAddr and RequestRelay instructions from
 *   hbbs by requesting a relay session: sends RelayResponse to hbbs over a
 *   fresh TCP connection, then connects to the relay server (hbbr) and hands
 *   the framed transport to the server service for the secure handshake.
 */
public final class RdRendezvousClient {
    private static final String TAG = "OP-RUSTDESK";
    public static final int RENDEZVOUS_PORT = 21116;
    public static final int RELAY_PORT = 21117;
    private static final int REG_INTERVAL_MS = 15000;
    private static final int UDP_TIMEOUT_MS = 500;
    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final String CLIENT_VERSION = "1.4.6";

    public interface Host {
        /** A relay transport is ready; the service must run the session on it. */
        void onRelayTransport(RdTransport transport, boolean secure);

        /** Registration/online state changed. */
        void onRelayState(boolean registered, String detail);

        /** hbbs reported UUID mismatch; return a fresh registration UUID. */
        byte[] regenerateUuid();

        /** hbbs rejected the current ID; return a fresh device ID. */
        String regenerateId();
    }

    public static final class HostPort {
        public final String host;
        public final int port;

        HostPort(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }

    private final Host host;
    private final String serverHost;
    private final int serverPort;
    private final String relayServerCfg;
    private final String key;
    private final byte[] signSeed;
    private final byte[] signPk;

    private volatile boolean running;
    private Thread thread;
    private volatile DatagramSocket udp;
    private volatile InetAddress serverAddr;
    private volatile String deviceId;
    private volatile byte[] uuid;
    private volatile long lastRegisterSent;
    private volatile long nextPkRetryAt;
    private int uuidMismatchCount;

    public RdRendezvousClient(Host host, String deviceId, byte[] uuid, byte[] signSeed, byte[] signPk,
                              String idServer, String relayServer, String key) {
        this.host = host;
        this.deviceId = deviceId;
        this.uuid = uuid;
        this.signSeed = signSeed;
        this.signPk = signPk;
        HostPort hp = parseHostPort(idServer, RENDEZVOUS_PORT);
        this.serverHost = hp.host;
        this.serverPort = hp.port;
        this.relayServerCfg = relayServer == null ? "" : relayServer.trim();
        this.key = key == null ? "" : key.trim();
    }

    public String getDeviceId() {
        return deviceId;
    }

    public boolean isRunning() {
        return running;
    }

    public void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::runLoop, "RustDesk-Rendezvous");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running = false;
        DatagramSocket s = udp;
        if (s != null) {
            try { s.close(); } catch (Exception ignored) {}
        }
        if (thread != null) thread.interrupt();
    }

    private void runLoop() {
        while (running) {
            try {
                serverAddr = InetAddress.getByName(serverHost);
                DatagramSocket sock = new DatagramSocket();
                sock.setSoTimeout(UDP_TIMEOUT_MS);
                udp = sock;
                Log.i(TAG, "Rendezvous client started: id=" + deviceId
                        + " server=" + serverHost + ":" + serverPort);
                host.onRelayState(false, "Connecting to " + serverHost + ":" + serverPort);
                lastRegisterSent = 0;
                sendRegisterPeer();
                lastRegisterSent = System.currentTimeMillis();
                byte[] buf = new byte[65536];
                while (running) {
                    long now = System.currentTimeMillis();
                    if (now - lastRegisterSent >= REG_INTERVAL_MS) {
                        sendRegisterPeer();
                        lastRegisterSent = now;
                    }
                    if (nextPkRetryAt > 0 && now >= nextPkRetryAt) {
                        nextPkRetryAt = 0;
                        sendRegisterPk();
                    }
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    try {
                        sock.receive(p);
                    } catch (SocketTimeoutException te) {
                        continue;
                    }
                    if (!running) break;
                    // hbbs UDP uses tokio's raw BytesCodec: one protobuf message per datagram, no length header.
                    byte[] payload = Arrays.copyOf(p.getData(), p.getLength());
                    if (payload.length == 0) continue;
                    RdRendezvous.Incoming msg;
                    try {
                        msg = RdRendezvous.parse(payload);
                    } catch (IOException e) {
                        continue;
                    }
                    handle(msg);
                }
            } catch (Exception e) {
                if (running) {
                    Log.w(TAG, "Rendezvous error: " + e.getMessage());
                    host.onRelayState(false, "ID server error: " + e.getMessage());
                }
            } finally {
                DatagramSocket s = udp;
                udp = null;
                if (s != null) {
                    try { s.close(); } catch (Exception ignored) {}
                }
            }
            if (!running) break;
            try {
                Thread.sleep(3000);
            } catch (InterruptedException ie) {
                if (!running) break;
            }
        }
    }

    private void handle(RdRendezvous.Incoming msg) {
        switch (msg.type) {
            case RdRendezvous.M_REGISTER_PEER_RESPONSE:
                if (msg.requestPk) {
                    sendRegisterPk();
                } else {
                    host.onRelayState(true, "Online");
                }
                break;
            case RdRendezvous.M_REGISTER_PK_RESPONSE:
                onRegisterPkResponse(msg);
                break;
            case RdRendezvous.M_PUNCH_HOLE:
            case RdRendezvous.M_FETCH_LOCAL_ADDR:
                if (msg.socketAddr != null && msg.socketAddr.length > 0) {
                    Log.i(TAG, "PunchHole/FetchLocalAddr received, requesting relay (relay_server="
                            + msg.relayServer + ")");
                    spawnRelayWorker(msg.socketAddr, msg.relayServer,
                            RdRendezvous.newUuidV4(), true, true);
                }
                break;
            case RdRendezvous.M_REQUEST_RELAY:
                if (msg.socketAddr != null && msg.socketAddr.length > 0
                        && msg.uuid != null && !msg.uuid.isEmpty()) {
                    Log.i(TAG, "RequestRelay received, uuid=" + msg.uuid + " secure=" + msg.secure);
                    spawnRelayWorker(msg.socketAddr, msg.relayServer, msg.uuid, false, msg.secure);
                }
                break;
            case RdRendezvous.M_CONFIGURE_UPDATE:
                Log.d(TAG, "ConfigUpdate serial=" + msg.serial
                        + " servers=" + msg.rendezvousServers);
                break;
            default:
                break;
        }
    }

    private void onRegisterPkResponse(RdRendezvous.Incoming msg) {
        long now = System.currentTimeMillis();
        switch (msg.pkResult) {
            case RdRendezvous.PK_OK:
                uuidMismatchCount = 0;
                Log.i(TAG, "RegisterPk OK for id=" + deviceId);
                sendRegisterPeer();
                lastRegisterSent = now;
                break;
            case RdRendezvous.PK_UUID_MISMATCH:
                uuidMismatchCount++;
                if (uuidMismatchCount == 1) {
                    // Stored UUID was rejected: rotate it once and re-register.
                    uuid = host.regenerateUuid();
                    sendRegisterPk();
                } else if (uuidMismatchCount == 2) {
                    // ID belongs to another device: pick a fresh ID and UUID.
                    deviceId = host.regenerateId();
                    uuid = host.regenerateUuid();
                    sendRegisterPeer();
                    lastRegisterSent = now;
                } else {
                    Log.w(TAG, "ID registration rejected repeatedly for id=" + deviceId);
                    host.onRelayState(false, "ID rejected by server");
                }
                break;
            case RdRendezvous.PK_TOO_FREQUENT:
                nextPkRetryAt = now + 6000;
                break;
            default:
                Log.w(TAG, "RegisterPk failed: result=" + msg.pkResult + " for id=" + deviceId);
                host.onRelayState(false, "Registration failed (" + msg.pkResult + ")");
                break;
        }
    }

    private void sendRegisterPeer() {
        String id = deviceId;
        if (id == null || id.isEmpty()) return;
        sendUdp(RdRendezvous.encodeRegisterPeer(id, 0));
    }

    private void sendRegisterPk() {
        String id = deviceId;
        byte[] u = uuid;
        if (id == null || id.isEmpty() || u == null || u.length == 0) return;
        sendUdp(RdRendezvous.encodeRegisterPk(id, u, signPk));
    }

    private void sendUdp(byte[] payload) {
        DatagramSocket s = udp;
        InetAddress addr = serverAddr;
        if (s == null || s.isClosed() || addr == null) return;
        try {
            // Raw protobuf datagram (tokio UdpFramed<BytesCodec> has no framing header).
            s.send(new DatagramPacket(payload, payload.length, addr, serverPort));
        } catch (Exception e) {
            Log.w(TAG, "UDP send failed: " + e.getMessage());
        }
    }

    private void spawnRelayWorker(byte[] socketAddr, String relayServer, String relayUuid,
                                  boolean initiate, boolean secure) {
        Thread t = new Thread(() -> runRelayWorker(socketAddr, relayServer, relayUuid, initiate, secure),
                "RustDesk-RelayConn");
        t.setDaemon(true);
        t.start();
    }

    private void runRelayWorker(byte[] socketAddr, String relayServer, String relayUuid,
                                boolean initiate, boolean secure) {
        Socket sig = null;
        Socket relay = null;
        try {
            // 1. Tell hbbs to hand our RelayResponse (with signed pk when initiating)
            //    to the controlling peer waiting on its TCP rendezvous socket.
            sig = connectTcp(serverHost, serverPort);
            OutputStream so = sig.getOutputStream();
            byte[] respMsg = initiate
                    ? RdRendezvous.encodeRelayResponse(socketAddr, relayUuid, relayServer,
                            deviceId, CLIENT_VERSION)
                    : RdRendezvous.encodeRelayResponse(socketAddr, null, null, null, CLIENT_VERSION);
            RdFrameCodec.writeFrame(so, respMsg);
            closeQuietly(sig);
            sig = null;

            // 2. Connect to the relay server and ask to be paired on the UUID.
            String rs = !relayServer.isEmpty() ? relayServer
                    : (!relayServerCfg.isEmpty() ? relayServerCfg
                    : serverHost + ":" + RELAY_PORT);
            HostPort hp = parseHostPort(rs, RELAY_PORT);
            relay = connectTcp(hp.host, hp.port);
            RdTransport transport = new RdTransport(relay);
            transport.writeFrame(RdRendezvous.encodeRequestRelay(key, relayUuid,
                    initiate ? deviceId : null));
            Log.i(TAG, "Relay paired request sent to " + hp.host + ":" + hp.port
                    + " uuid=" + relayUuid + " initiate=" + initiate + " secure=" + secure);
            relay = null; // ownership moves to the session
            host.onRelayTransport(transport, secure);
        } catch (Exception e) {
            Log.w(TAG, "Relay setup failed: " + e.getMessage());
            if (relay != null) closeQuietly(relay);
            if (sig != null) closeQuietly(sig);
        }
    }

    private static Socket connectTcp(String host, int port) throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        s.setTcpNoDelay(true);
        return s;
    }

    private static void closeQuietly(Socket s) {
        try { s.close(); } catch (Exception ignored) {}
    }

    /** Parse "host", "host:port", "[v6]:port" or "tcp://host:port". */
    public static HostPort parseHostPort(String raw, int defaultPort) {
        String s = raw == null ? "" : raw.trim();
        if (s.startsWith("tcp://")) s = s.substring(6);
        if (s.startsWith("ws://")) s = s.substring(5);
        if (s.startsWith("wss://")) s = s.substring(6);
        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.isEmpty()) return new HostPort("", defaultPort);
        if (s.startsWith("[")) {
            int end = s.indexOf(']');
            if (end > 0) {
                String h = s.substring(1, end);
                int port = defaultPort;
                if (end + 2 < s.length() && s.charAt(end + 1) == ':') {
                    try {
                        port = Integer.parseInt(s.substring(end + 2));
                    } catch (NumberFormatException ignored) {}
                }
                return new HostPort(h, port);
            }
        }
        int idx = s.lastIndexOf(':');
        if (idx > 0 && s.indexOf(':') == idx) {
            try {
                int port = Integer.parseInt(s.substring(idx + 1));
                return new HostPort(s.substring(0, idx), port);
            } catch (NumberFormatException ignored) {}
        }
        return new HostPort(s, defaultPort);
    }
}
