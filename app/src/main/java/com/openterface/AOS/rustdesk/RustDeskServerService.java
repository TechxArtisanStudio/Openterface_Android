package com.openterface.AOS.rustdesk;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.os.Process;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.openterface.AOS.R;
import com.openterface.AOS.activity.MainActivity;
import com.openterface.AOS.target.HidManager;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * RustDesk-compatible server (direct-IP access on TCP 21118).
 *
 * Implements the plaintext length-prefixed protobuf wire protocol used by official
 * RustDesk clients when connecting to an IP:port directly: Hash challenge,
 * LoginRequest/LoginResponse with SHA-256 password auth, VP8 VideoFrame streaming,
 * MouseEvent/KeyEvent forwarding to the target via CH9329 HID, TestDelay echo,
 * and Misc handling.
 */
public class RustDeskServerService extends Service {
    private static final String TAG = "OP-RUSTDESK";
    private static final int NOTIFICATION_ID = 1003;
    private static final String CHANNEL_ID = "rustdesk_server_channel";
    private static final String ALPHANUM = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int VIDEO_WIDTH_LIMIT = 1920;
    private static final int VIDEO_HEIGHT_LIMIT = 1080;
    /** Max frames waiting for protobuf framing + encryption + socket write. */
    private static final int SEND_QUEUE_LIMIT = 3;
    /** Adaptive bitrate (congestion control) tuning. */
    private static final long AB_TICK_NS = 500_000_000L;
    private static final int AB_MIN_BITRATE = 600_000;
    private static final double AB_BACKOFF = 0.85;

    public interface Callback {
        void onClientConnected(String clientInfo);
        void onClientDisconnected(String clientInfo);
        void onServerError(String error);
        default void onRelayStateChanged(boolean registered, String detail) {}
    }

    /** Relay (ID server / hbbs + hbbr) configuration for a server start. */
    public static final class RelayConfig {
        public boolean enabled;
        public String idServer = "";
        public String relayServer = "";
        public String key = "";
        public String deviceId = "";
    }

    public class LocalBinder extends Binder {
        public RustDeskServerService getService() {
            return RustDeskServerService.this;
        }
    }

    private final IBinder binder = new LocalBinder();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final SecureRandom random = new SecureRandom();
    private final List<RdSession> sessions = new CopyOnWriteArrayList<>();
    private final Object videoWriteLock = new Object();

    private ServerSocket serverSocket;
    private Thread acceptThread;
    private final Object encoderLock = new Object();
    private volatile RdVideoEncoder encoder;
    private volatile int activeCodec = RdCodecNegotiator.CODEC_NONE;
    private volatile int encoderGeneration = 0;
    // Video pipeline: UVC callback -> encoder thread -> sender thread (protobuf + encrypt + socket).
    private volatile ExecutorService encoderExecutor;
    private volatile ExecutorService senderExecutor;
    private final AtomicBoolean encodeBusy = new AtomicBoolean(false);
    private final Object sendQueueLock = new Object();
    private final ArrayDeque<EncodedFrame> sendQueue = new ArrayDeque<>();
    private final AtomicBoolean sendDrainScheduled = new AtomicBoolean(false);
    private boolean serverSupportsH264 = false;
    private boolean serverSupportsH265 = false;
    private int sourceWidth = 1920;
    private int sourceHeight = 1080;
    private RdInputRouter inputRouter;
    private int port = 21118;
    private final RdPasswordAuth passwordAuth = new RdPasswordAuth();
    private int videoFps = 30;
    private int videoGopSeconds = RdCodecNegotiator.DEFAULT_GOP_SECONDS;
    private int serverImageQuality = RdCodecNegotiator.QUALITY_BALANCED;
    private volatile int activeBitrate = 0;
    // Adaptive bitrate state, driven by the sender thread: autoBitrate == 0
    // means "use activeBitrate" (the bitrate negotiated for the quality tier).
    private volatile int autoBitrate = 0;
    private long abWindowStartNs = 0;
    private long abWindowBytes = 0;
    private long abWindowWriteNs = 0;
    private long abWindowFrames = 0;
    private long abHoldUntilNs = 0;
    private final AtomicLong abDroppedFrames = new AtomicLong();
    private volatile int activeQuality = RdCodecNegotiator.QUALITY_BALANCED;
    private volatile int activeGopSeconds = RdCodecNegotiator.DEFAULT_GOP_SECONDS;
    private volatile int encodedWidth = 1920;
    private volatile int encodedHeight = 1080;
    private Callback callback;
    private volatile RdRendezvousClient rendezvousClient;
    private volatile boolean relayRegistered = false;
    private volatile String relayDetail = "";
    private volatile String relayDeviceId = "";
    private volatile byte[] signSeed;

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public void onDestroy() {
        stopServer();
        super.onDestroy();
    }

    public void setCallback(Callback cb) {
        this.callback = cb;
    }

    public boolean isRunning() {
        return running.get();
    }

    public int getPort() {
        return port;
    }

    public int getEncodedWidth() { return encodedWidth; }
    public int getEncodedHeight() { return encodedHeight; }
    public int getGopSeconds() { return videoGopSeconds; }
    public int getImageQuality() { return serverImageQuality; }
    public int getActiveBitrate() { return activeBitrate; }
    public int getActiveQuality() { return activeQuality; }
    public String getActiveQualityName() {
        return RdCodecNegotiator.qualityName(activeQuality);
    }
    public int getClientCount() { return sessions.size(); }
    public int getActiveVideoCodec() { return activeCodec; }
    public String getActiveVideoCodecName() {
        return RdCodecNegotiator.codecName(activeCodec);
    }

    /** Space-separated list of codecs this device can encode, best first. */
    public String getSupportedVideoCodecs() {
        StringBuilder sb = new StringBuilder();
        if (serverSupportsH265) sb.append("H.265");
        if (serverSupportsH264) {
            if (sb.length() > 0) sb.append("/");
            sb.append("H.264");
        }
        if (sb.length() > 0) sb.append("/");
        sb.append("VP8");
        return sb.toString();
    }

    public boolean isRelayActive() { return rendezvousClient != null; }
    public boolean isRelayRegistered() { return relayRegistered; }
    public String getRelayDetail() { return relayDetail; }

    /** Current one-time password while the server is running, otherwise empty. */
    public String getTemporaryPassword() {
        return running.get() ? passwordAuth.getTemporaryPassword() : "";
    }

    public boolean hasPermanentPassword() {
        return running.get() && passwordAuth.hasPermanentPassword();
    }

    /** Current permanent password while the server is running, otherwise empty. */
    public String getPermanentPassword() {
        return running.get() ? passwordAuth.getPermanentPassword() : "";
    }

    /** Generates a new one-time password; returns false when the server is stopped. */
    public boolean rotateTemporaryPassword() {
        if (!running.get()) return false;
        passwordAuth.rotateTemporary();
        Log.i(TAG, "One-time password refreshed");
        return true;
    }

    public String getRelayDeviceId() {
        RdRendezvousClient c = rendezvousClient;
        if (c != null && c.getDeviceId() != null && !c.getDeviceId().isEmpty()) {
            return c.getDeviceId();
        }
        if (relayDeviceId != null && !relayDeviceId.isEmpty()) return relayDeviceId;
        return RdRelayIdentity.peekId(this);
    }

    /** Best-effort LAN IPv4 address for display in the connection dialog. */
    public String getLocalIpAddress() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (iface.isLoopback() || !iface.isUp()) continue;
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (SocketException ignored) {}
        return "<device-ip>";
    }

    public synchronized boolean startServer(int listenPort, String accessPassword,
                                            int width, int height, int fps) {
        return startServer(listenPort, accessPassword, width, height, fps,
                RdCodecNegotiator.DEFAULT_GOP_SECONDS, null);
    }

    public synchronized boolean startServer(int listenPort, String accessPassword,
                                            int width, int height, int fps,
                                            RelayConfig relayConfig) {
        return startServer(listenPort, accessPassword, width, height, fps,
                RdCodecNegotiator.DEFAULT_GOP_SECONDS, relayConfig);
    }

    public synchronized boolean startServer(int listenPort, String accessPassword,
                                            int width, int height, int fps,
                                            int gopSeconds, RelayConfig relayConfig) {
        return startServer(listenPort, accessPassword, width, height, fps,
                gopSeconds, RdCodecNegotiator.QUALITY_BALANCED, relayConfig);
    }

    public synchronized boolean startServer(int listenPort, String accessPassword,
                                            int width, int height, int fps,
                                            int gopSeconds, int imageQuality,
                                            RelayConfig relayConfig) {
        if (running.get()) return true;
        if (relayConfig != null && relayConfig.enabled
                && (relayConfig.idServer == null || relayConfig.idServer.trim().isEmpty())) {
            Log.e(TAG, "Relay mode requires an ID server address");
            if (callback != null) callback.onServerError("ID server address is required for relay mode");
            return false;
        }
        this.port = listenPort > 0 ? listenPort : 21118;
        this.passwordAuth.configure(accessPassword == null ? "" : accessPassword);
        this.videoFps = fps > 0 ? fps : 15;
        this.videoGopSeconds = RdCodecNegotiator.clampGop(gopSeconds);
        this.serverImageQuality = RdCodecNegotiator.normalizeQuality(imageQuality);
        this.sourceWidth = width > 0 ? width : 1920;
        this.sourceHeight = height > 0 ? height : 1080;
        int[] size = RdCodecNegotiator.encodeSize(sourceWidth, sourceHeight,
                VIDEO_WIDTH_LIMIT, VIDEO_HEIGHT_LIMIT);
        this.encodedWidth = size[0];
        this.encodedHeight = size[1];
        this.activeCodec = RdCodecNegotiator.CODEC_NONE;
        this.serverSupportsH264 = RdVideoEncoder.isEncoderAvailable(RdCodecNegotiator.CODEC_H264);
        this.serverSupportsH265 = RdVideoEncoder.isEncoderAvailable(RdCodecNegotiator.CODEC_H265);

        try {
            inputRouter = new RdInputRouter(new AndroidHidSink());
            inputRouter.setFramebufferSize(encodedWidth, encodedHeight);

            serverSocket = new ServerSocket(this.port);
            serverSocket.setReuseAddress(true);
            running.set(true);
            startVideoPipelines();

            acceptThread = new Thread(this::acceptLoop, "RustDesk-Accept");
            acceptThread.setDaemon(true);
            acceptThread.start();

            startForegroundNotification();
            Log.i(TAG, "RustDesk server started on 0.0.0.0:" + this.port
                    + " video=" + encodedWidth + "x" + encodedHeight + "@" + videoFps
                    + " gop=" + videoGopSeconds + "s"
                    + " quality=" + RdCodecNegotiator.qualityName(serverImageQuality)
                    + " codecs=" + getSupportedVideoCodecs()
                    + " auth=" + (passwordAuth.hasPermanentPassword()
                    ? "permanent+one-time" : "one-time only"));
            if (relayConfig != null && relayConfig.enabled) {
                startRelay(relayConfig);
            }
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to start RustDesk server", e);
            if (callback != null) callback.onServerError(e.getMessage());
            stopServer();
            return false;
        }
    }

    private void startRelay(RelayConfig cfg) {
        final RdRelayIdentity.Identity identity = RdRelayIdentity.ensure(this, cfg.deviceId);
        this.relayDeviceId = identity.id;
        this.signSeed = identity.signSeed;
        this.relayRegistered = false;
        this.relayDetail = "Connecting to " + cfg.idServer;
        RdRendezvousClient.Host host = new RdRendezvousClient.Host() {
            @Override
            public void onRelayTransport(RdTransport transport, boolean secure) {
                if (!running.get()) {
                    transport.close();
                    return;
                }
                try {
                    RdSession session = new RdSession(transport, secure);
                    sessions.add(session);
                    session.start();
                } catch (Exception e) {
                    Log.w(TAG, "Failed to start relay session: " + e.getMessage());
                    transport.close();
                }
            }

            @Override
            public void onRelayState(boolean registered, String detail) {
                relayRegistered = registered;
                relayDetail = detail == null ? "" : detail;
                RdRendezvousClient c = rendezvousClient;
                if (c != null && c.getDeviceId() != null && !c.getDeviceId().isEmpty()) {
                    relayDeviceId = c.getDeviceId();
                }
                if (callback != null) callback.onRelayStateChanged(registered, relayDetail);
            }

            @Override
            public byte[] regenerateUuid() {
                return RdRelayIdentity.regenerateUuid(RustDeskServerService.this);
            }

            @Override
            public String regenerateId() {
                String id = RdRelayIdentity.regenerateId(RustDeskServerService.this);
                relayDeviceId = id;
                return id;
            }
        };
        RdRendezvousClient client = new RdRendezvousClient(host, identity.id, identity.uuid,
                identity.signSeed, identity.signPk, cfg.idServer, cfg.relayServer, cfg.key);
        rendezvousClient = client;
        client.start();
        Log.i(TAG, "Relay mode started: id=" + identity.id + " server=" + cfg.idServer
                + " relay=" + (cfg.relayServer == null || cfg.relayServer.isEmpty()
                ? "(from server)" : cfg.relayServer));
    }

    public synchronized void stopServer() {
        if (!running.get() && serverSocket == null && encoder == null && rendezvousClient == null) return;
        running.set(false);
        RdRendezvousClient rc = rendezvousClient;
        rendezvousClient = null;
        if (rc != null) rc.stop();
        relayRegistered = false;
        relayDetail = "";
        signSeed = null;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {}
        serverSocket = null;
        for (RdSession s : new ArrayList<>(sessions)) {
            s.close();
        }
        sessions.clear();
        synchronized (encoderLock) {
            releaseEncoderLocked();
        }
        shutdownVideoPipelines();
        inputRouter = null;
        passwordAuth.clear();
        try {
            stopForeground(true);
        } catch (Exception ignored) {}
        Log.i(TAG, "RustDesk server stopped");
    }

    private void acceptLoop() {
        while (running.get() && serverSocket != null) {
            try {
                Socket client = serverSocket.accept();
                client.setTcpNoDelay(true);
                RdSession session = new RdSession(new RdTransport(client), false);
                sessions.add(session);
                session.start();
            } catch (IOException e) {
                if (running.get()) Log.w(TAG, "Accept failed: " + e.getMessage());
                break;
            }
        }
    }

    private static ThreadFactory priorityThreadFactory(String name, int priority) {
        return r -> {
            Thread t = new Thread(() -> {
                Process.setThreadPriority(priority);
                r.run();
            }, name);
            t.setDaemon(true);
            return t;
        };
    }

    private void startVideoPipelines() {
        shutdownVideoPipelines();
        encoderExecutor = Executors.newSingleThreadExecutor(
                priorityThreadFactory("RdEncoder", Process.THREAD_PRIORITY_DISPLAY));
        senderExecutor = Executors.newSingleThreadExecutor(
                priorityThreadFactory("RdSender", Process.THREAD_PRIORITY_DISPLAY));
    }

    private void shutdownVideoPipelines() {
        ExecutorService ee = encoderExecutor;
        encoderExecutor = null;
        ExecutorService se = senderExecutor;
        senderExecutor = null;
        if (ee != null) ee.shutdownNow();
        if (se != null) se.shutdownNow();
        encodeBusy.set(false);
        synchronized (sendQueueLock) {
            sendQueue.clear();
            sendDrainScheduled.set(false);
        }
    }

    /** True while a previously accepted frame is still being encoded. */
    public boolean isEncodeBusy() {
        return encodeBusy.get();
    }

    /**
     * Called by RustDeskFrameCapture with raw NV12 camera frames. Returns true
     * when the frame was accepted for asynchronous encoding; the frame buffer
     * is released via {@code onConsumed} when encoding finishes (or immediately
     * when the frame is dropped). Never blocks the UVC callback thread.
     */
    public boolean onUvcFrame(ByteBuffer nv12, int width, int height, long nowNs,
                              Runnable onConsumed) {
        RdVideoEncoder enc = encoder;
        ExecutorService exec = encoderExecutor;
        if (!running.get() || enc == null || exec == null
                || !encodeBusy.compareAndSet(false, true)) {
            if (onConsumed != null) onConsumed.run();
            return false;
        }
        try {
            exec.execute(() -> {
                try {
                    enc.encode(nv12, nowNs / 1000L);
                } catch (Throwable t) {
                    Log.w(TAG, "Video encode failed: " + t.getMessage());
                } finally {
                    encodeBusy.set(false);
                    if (onConsumed != null) onConsumed.run();
                }
            });
            return true;
        } catch (RejectedExecutionException e) {
            encodeBusy.set(false);
            if (onConsumed != null) onConsumed.run();
            return false;
        }
    }

    private RdVideoEncoder.FrameListener frameListenerFor(final int generation, final int codec) {
        return (data, keyFrame, ptsMs) -> onEncodedFrame(generation, codec, data, keyFrame, ptsMs);
    }

    /** One encoded frame waiting for protobuf framing, encryption and socket write. */
    private static final class EncodedFrame {
        final int generation;
        final int codec;
        final byte[] data;
        final boolean keyFrame;
        final long ptsMs;

        EncodedFrame(int generation, int codec, byte[] data, boolean keyFrame, long ptsMs) {
            this.generation = generation;
            this.codec = codec;
            this.data = data;
            this.keyFrame = keyFrame;
            this.ptsMs = ptsMs;
        }
    }

    /**
     * Called on the encoder thread. Enqueues the frame for the sender thread;
     * when the bounded queue is full, non-keyframes are dropped and keyframes
     * evict the queue (keyframes are never dropped).
     */
    private void onEncodedFrame(int generation, int codec, byte[] data, boolean keyFrame, long ptsMs) {
        if (!running.get() || generation != encoderGeneration || sessions.isEmpty()) return;
        boolean schedule = false;
        synchronized (sendQueueLock) {
            if (sendQueue.size() >= SEND_QUEUE_LIMIT) {
                if (!keyFrame) {
                    abDroppedFrames.incrementAndGet();
                    return;
                }
                abDroppedFrames.addAndGet(sendQueue.size());
                sendQueue.clear();
            }
            sendQueue.addLast(new EncodedFrame(generation, codec, data, keyFrame, ptsMs));
            if (sendDrainScheduled.compareAndSet(false, true)) schedule = true;
        }
        if (!schedule) return;
        ExecutorService exec = senderExecutor;
        if (exec == null) {
            synchronized (sendQueueLock) {
                sendQueue.clear();
                sendDrainScheduled.set(false);
            }
            return;
        }
        try {
            exec.execute(this::drainSendQueue);
        } catch (RejectedExecutionException e) {
            synchronized (sendQueueLock) {
                sendQueue.clear();
                sendDrainScheduled.set(false);
            }
        }
    }

    private void drainSendQueue() {
        while (true) {
            EncodedFrame f;
            synchronized (sendQueueLock) {
                f = sendQueue.pollFirst();
                if (f == null) {
                    sendDrainScheduled.set(false);
                    return;
                }
            }
            deliverEncodedFrame(f);
        }
    }

    private void deliverEncodedFrame(EncodedFrame f) {
        if (!running.get() || f.generation != encoderGeneration || sessions.isEmpty()) return;
        byte[] message;
        try {
            message = RdMessages.encodeVideoFrame(f.codec, f.data, f.keyFrame, f.ptsMs);
        } catch (Exception e) {
            return;
        }
        long t0 = System.nanoTime();
        int sent = 0;
        synchronized (videoWriteLock) {
            for (RdSession s : sessions) {
                if (s.authorized && s.supportsCodec(f.codec)) {
                    s.send(message);
                    sent++;
                }
            }
        }
        if (sent <= 0) return;
        noteDelivered(message.length * sent, (System.nanoTime() - t0) / sent);
    }

    /**
     * Adaptive bitrate (congestion control), called on the sender thread after
     * each frame. Once per AB_TICK_NS it compares the configured target with
     * what the sockets really absorbed: frames dropped from the bounded send
     * queue or slow socket writes mean the path cannot carry the encoded
     * stream, so the encoder bitrate is pulled below the measured throughput
     * (AVC-like: keeps the frame rate by lowering bits per frame instead of
     * letting a multi-second backlog build up, which shows up as < target fps
     * at the client plus growing latency). Without congestion the target climbs
     * back to the configured bitrate.
     */
    private void noteDelivered(int bytes, long writeNs) {
        long now = System.nanoTime();
        if (abWindowStartNs == 0) abWindowStartNs = now;
        abWindowBytes += bytes;
        abWindowWriteNs += writeNs;
        abWindowFrames++;
        long dt = now - abWindowStartNs;
        if (dt < AB_TICK_NS) return;
        int base = activeBitrate;
        if (base <= 0) {
            abWindowStartNs = now;
            abWindowBytes = abWindowWriteNs = abWindowFrames = 0;
            return;
        }
        int cur = autoBitrate > 0 ? autoBitrate : base;
        // abWindowBytes counts bytes; convert to bits per second.
        long deliveredBps = abWindowBytes * 8_000_000_000L / dt;
        long avgWriteNs = abWindowFrames > 0 ? abWindowWriteNs / abWindowFrames : 0;
        long dropped = abDroppedFrames.getAndSet(0);
        boolean congested = dropped > 0 || avgWriteNs > 20_000_000L;
        int next;
        if (congested) {
            // Back off toward the measured delivered rate, but bound the
            // per-tick step (0.7x..0.85x) so a single noisy window (encoder
            // start-up, keyframe burst) cannot collapse the bitrate.
            long byRate = (long) (deliveredBps * AB_BACKOFF);
            long ceiling = (long) (cur * 0.85);
            long floor = Math.max(AB_MIN_BITRATE, (long) (cur * 0.7));
            next = (int) Math.max(AB_MIN_BITRATE, Math.min(ceiling, Math.max(floor, byRate)));
            // Let the standing queue drain for a moment before probing up again.
            abHoldUntilNs = now + 2_000_000_000L;
        } else if (cur < base && now >= abHoldUntilNs) {
            // Gentle 5%/s up-probe so the bitrate hovers just below the path
            // capacity instead of slamming into it every couple of seconds.
            next = (int) Math.min(base, cur + Math.max(25_000, cur / 40));
        } else {
            next = cur;
        }
        abWindowStartNs = now;
        abWindowBytes = 0;
        abWindowWriteNs = 0;
        abWindowFrames = 0;
        if (next != cur) {
            autoBitrate = next;
            RdVideoEncoder enc = encoder;
            if (enc != null) enc.setBitrate(next);
            Log.i(TAG, "ABR: bitrate " + cur + " -> " + next + "bps (delivered="
                    + (deliveredBps / 1000) + "kbps drops=" + dropped
                    + " avgWrite=" + (avgWriteNs / 1_000_000) + "ms)");
        }
    }

    private void releaseEncoderLocked() {
        encoderGeneration++;
        synchronized (sendQueueLock) {
            sendQueue.clear();
        }
        RdVideoEncoder enc = encoder;
        encoder = null;
        activeCodec = RdCodecNegotiator.CODEC_NONE;
        if (enc != null) enc.release();
    }

    /**
     * Picks the best codec supported by every authorized client and (re)starts
     * the hardware encoder when the selection changes. Called on login, logout
     * and whenever a client updates its SupportedDecoding via Misc.option.
     */
    private int ensureEncoderForSessions() {
        synchronized (encoderLock) {
            if (!running.get()) return RdCodecNegotiator.CODEC_NONE;
            List<RdCodecNegotiator.Client> clients = new ArrayList<>();
            int quality = RdCodecNegotiator.normalizeQuality(serverImageQuality);
            for (RdSession s : sessions) {
                if (!s.authorized) continue;
                clients.add(s.negotiationClient());
                // An explicit client image_quality choice (Low/Balanced/Best)
                // overrides the device-side default, as in RustDesk.
                int cq = s.clientImageQuality;
                if (cq == RdCodecNegotiator.QUALITY_LOW || cq == RdCodecNegotiator.QUALITY_BALANCED
                        || cq == RdCodecNegotiator.QUALITY_BEST) {
                    quality = cq;
                }
            }
            if (clients.isEmpty()) {
                if (encoder != null) releaseEncoderLocked();
                return RdCodecNegotiator.CODEC_NONE;
            }
            int[] candidates = RdCodecNegotiator.candidates(clients, true,
                    serverSupportsH264, serverSupportsH265);
            if (candidates.length == 0) {
                // Client explicitly rejected every codec we can encode; try VP8
                // anyway rather than leaving it without any video.
                candidates = new int[]{RdCodecNegotiator.CODEC_VP8};
            }
            if (encoder != null && activeCodec == candidates[0]
                    && activeQuality == quality && activeGopSeconds == videoGopSeconds) {
                int[] curSize = RdCodecNegotiator.encodeSize(sourceWidth, sourceHeight,
                        VIDEO_WIDTH_LIMIT, VIDEO_HEIGHT_LIMIT);
                int curBitrate = RdCodecNegotiator.bitrateFor(candidates[0], curSize[0], curSize[1], quality);
                if (activeBitrate == curBitrate) {
                    return activeCodec;
                }
            }
            releaseEncoderLocked();
            for (int codec : candidates) {
                try {
                    int[] size = RdCodecNegotiator.encodeSize(sourceWidth, sourceHeight,
                            VIDEO_WIDTH_LIMIT, VIDEO_HEIGHT_LIMIT);
                    int bitrate = RdCodecNegotiator.bitrateFor(codec, size[0], size[1], quality);
                    int generation = ++encoderGeneration;
                    RdVideoEncoder enc = new RdVideoEncoder(codec, sourceWidth, sourceHeight,
                            VIDEO_WIDTH_LIMIT, VIDEO_HEIGHT_LIMIT, videoFps, bitrate,
                            videoGopSeconds, frameListenerFor(generation, codec));
                    enc.start();
                    encoder = enc;
                    activeCodec = codec;
                    activeBitrate = bitrate;
                    autoBitrate = 0;
                    abWindowStartNs = 0;
                    abWindowBytes = abWindowWriteNs = abWindowFrames = 0;
                    abHoldUntilNs = 0;
                    abDroppedFrames.set(0);
                    activeQuality = quality;
                    activeGopSeconds = videoGopSeconds;
                    encodedWidth = enc.getWidth();
                    encodedHeight = enc.getHeight();
                    if (inputRouter != null) {
                        inputRouter.setFramebufferSize(encodedWidth, encodedHeight);
                    }
                    Log.i(TAG, "Video encoder selected: " + RdCodecNegotiator.codecName(codec)
                            + " " + encodedWidth + "x" + encodedHeight + "@" + videoFps
                            + " " + bitrate + "bps gop=" + videoGopSeconds + "s quality="
                            + RdCodecNegotiator.qualityName(quality) + " clients=" + clients.size());
                    return codec;
                } catch (Throwable t) {
                    Log.w(TAG, "Encoder " + RdCodecNegotiator.codecName(codec)
                            + " unavailable: " + t.getMessage());
                    if (codec == RdCodecNegotiator.CODEC_H264) serverSupportsH264 = false;
                    if (codec == RdCodecNegotiator.CODEC_H265) serverSupportsH265 = false;
                }
            }
            Log.e(TAG, "No usable video encoder for current clients");
            return RdCodecNegotiator.CODEC_NONE;
        }
    }

    private void requestKeyFrame() {
        RdVideoEncoder enc = encoder;
        if (enc != null) enc.requestKeyFrame();
    }

    private final class RdSession extends Thread {
        private final RdTransport transport;
        private final Socket socket;
        private final boolean doHandshake;
        private final Object writeLock = new Object();
        private final String salt;
        private final String challenge;
        private volatile boolean authorized = false;
        private volatile boolean passwordRequested = false;
        private volatile boolean closed = false;
        private String clientInfo = "";
        private volatile boolean abilityVp8 = true;
        private volatile boolean abilityH264 = false;
        private volatile boolean abilityH265 = false;
        private volatile int preferCodec = RdCodecNegotiator.PREF_AUTO;
        private volatile int clientImageQuality = RdCodecNegotiator.QUALITY_NOTSET;

        RdSession(RdTransport transport, boolean doHandshake) {
            super("RustDesk-Session");
            setDaemon(true);
            this.transport = transport;
            this.socket = transport.getSocket();
            this.doHandshake = doHandshake;
            this.salt = "op" + randomAlnum(6);
            this.challenge = randomAlnum(6);
        }

        void send(byte[] payload) {
            if (closed) return;
            try {
                synchronized (writeLock) {
                    transport.writeFrame(payload);
                }
            } catch (IOException e) {
                close();
            }
        }

        boolean supportsCodec(int codec) {
            switch (codec) {
                case RdCodecNegotiator.CODEC_VP8: return abilityVp8;
                case RdCodecNegotiator.CODEC_H264: return abilityH264;
                case RdCodecNegotiator.CODEC_H265: return abilityH265;
                default: return false;
            }
        }

        void applyImageQuality(RdMessages.Incoming msg) {
            if (msg.hasImageQuality) clientImageQuality = msg.imageQuality;
        }

        void applySupportedDecoding(RdMessages.Incoming msg) {
            if (msg.hasSupportedDecoding) {
                abilityVp8 = msg.vp8DecodingSupported;
                abilityH264 = msg.h264DecodingSupported;
                abilityH265 = msg.h265DecodingSupported;
                preferCodec = msg.codecPreference;
            } else {
                // Older clients only send VP8; treat absent supported_decoding as VP8-only.
                abilityVp8 = true;
                abilityH264 = false;
                abilityH265 = false;
                preferCodec = RdCodecNegotiator.PREF_AUTO;
            }
        }

        RdCodecNegotiator.Client negotiationClient() {
            return new RdCodecNegotiator.Client(true, abilityVp8, abilityH264,
                    abilityH265, preferCodec);
        }

        private void scheduleEncoderRefresh() {
            if (!running.get()) return;
            Thread t = new Thread(RustDeskServerService.this::ensureEncoderForSessions,
                    "RustDesk-EncoderRefresh");
            t.setDaemon(true);
            t.start();
        }

        @Override
        public void run() {
            Log.i(TAG, "Client connected: " + socket.getRemoteSocketAddress()
                    + (doHandshake ? " (relay, secure handshake)" : ""));
            try {
                if (doHandshake) {
                    RdRendezvousClient c = rendezvousClient;
                    String id = c != null ? c.getDeviceId() : relayDeviceId;
                    byte[] seed = signSeed;
                    if (id == null || id.isEmpty() || seed == null) {
                        throw new IOException("missing relay identity for handshake");
                    }
                    transport.setSoTimeout(20000);
                    byte[] sessionKey = RdHandshake.serverHandshake(transport, id, seed);
                    transport.setSoTimeout(0);
                    Log.i(TAG, "Relay handshake done: "
                            + (sessionKey != null ? "session encrypted" : "plaintext fallback"));
                }
                send(RdMessages.encodeHash(salt, challenge));
                while (!closed && running.get()) {
                    byte[] raw = transport.readFrame();
                    if (raw == null) break;
                    if (raw.length == 0) continue; // client handshake NOP
                    handle(RdMessages.parse(raw));
                }
            } catch (Exception e) {
                if (!closed) Log.w(TAG, "Session ended: " + e.getMessage());
            } finally {
                close();
            }
        }

        private void handle(RdMessages.Incoming msg) {
            switch (msg.type) {
                case RdMessages.U_LOGIN_REQUEST: {
                    clientInfo = msg.myName + " (" + msg.myPlatform + " " + msg.version + ")";
                    int match = passwordAuth.verify(msg.password, salt, challenge);
                    if (match == RdPasswordAuth.MATCH_NONE) {
                        // RustDesk clients only show the password prompt when the peer
                        // sends a MessageBox of type "input-password"; after the user
                        // types it the client re-sends LoginRequest with the hash of
                        // the typed password (same salt/challenge of this session).
                        boolean emptyAttempt = RdPasswordAuth.isEmptyPasswordHash(
                                msg.password, salt, challenge);
                        if (emptyAttempt && !passwordRequested) {
                            passwordRequested = true;
                            Log.i(TAG, "Password required, asking client for it (" + clientInfo + ")");
                            send(RdMessages.encodeMessageBox("input-password",
                                    "Password Required",
                                    "Please enter the password for this device."));
                        } else {
                            passwordRequested = false;
                            Log.w(TAG, "Login rejected (wrong password) from " + clientInfo);
                            send(RdMessages.encodeLoginError("Wrong Password"));
                            send(RdMessages.encodeMessageBox("re-input-password",
                                    "Wrong Password",
                                    "The password you entered is incorrect. Please try again."));
                        }
                        return;
                    }
                    authorized = true;
                    passwordRequested = false;
                    applySupportedDecoding(msg);
                    applyImageQuality(msg);
                    boolean viaTemporary = match == RdPasswordAuth.MATCH_TEMPORARY;
                    int codec = ensureEncoderForSessions();
                    boolean advH264 = serverSupportsH264 || codec == RdCodecNegotiator.CODEC_H264;
                    boolean advH265 = serverSupportsH265 || codec == RdCodecNegotiator.CODEC_H265;
                    send(RdMessages.encodeLoginSuccess(encodedWidth, encodedHeight,
                            "Openterface-" + getLocalIpAddress(), true, advH264, advH265));
                    requestKeyFrame();
                    if (inputRouter != null) inputRouter.reset();
                    Log.i(TAG, "Login OK: " + clientInfo + ", auth="
                            + (viaTemporary ? "one-time (rotated)" : "permanent")
                            + ", codecs[vp8=" + msg.vp8DecodingSupported
                            + " h264=" + msg.h264DecodingSupported
                            + " h265=" + msg.h265DecodingSupported
                            + " prefer=" + msg.codecPreference
                            + " image_quality=" + clientImageQuality + "] active="
                            + RdCodecNegotiator.codecName(activeCodec)
                            + " " + activeBitrate + "bps " + RdCodecNegotiator.qualityName(activeQuality));
                    if (callback != null) callback.onClientConnected(clientInfo);
                    break;
                }
                case RdMessages.U_MOUSE_EVENT:
                    if (authorized && inputRouter != null) inputRouter.onMouseEvent(msg);
                    break;
                case RdMessages.U_KEY_EVENT:
                    if (authorized && inputRouter != null) inputRouter.onKeyEvent(msg);
                    break;
                case RdMessages.U_TEST_DELAY:
                    if (msg.testDelayFromClient) {
                        send(RdMessages.encodeTestDelay(msg.testDelayTime, false,
                                msg.testDelayLast, msg.testDelayTargetBitrate));
                    }
                    break;
                case RdMessages.U_MISC:
                    if (msg.miscUnionType == 9) {
                        Log.i(TAG, "Client close reason: " + msg.miscCloseReason);
                    } else if (msg.miscUnionType == 7 && authorized
                            && (msg.hasSupportedDecoding || msg.hasImageQuality)) {
                        // Client updated its decodability (e.g. marked a codec
                        // unsupported) and/or its image_quality tier mid-session.
                        if (msg.hasSupportedDecoding) applySupportedDecoding(msg);
                        if (msg.hasImageQuality) applyImageQuality(msg);
                        Log.i(TAG, "Client option update: vp8=" + abilityVp8
                                + " h264=" + abilityH264 + " h265=" + abilityH265
                                + " prefer=" + preferCodec
                                + " image_quality=" + clientImageQuality);
                        ensureEncoderForSessions();
                        requestKeyFrame();
                    } else if (msg.miscUnionType == 10 && msg.miscRefreshVideo) {
                        requestKeyFrame();
                    }
                    break;
                default:
                    break;
            }
        }

        void close() {
            if (closed) return;
            closed = true;
            boolean wasAuthorized = authorized;
            authorized = false;
            sessions.remove(this);
            transport.close();
            Log.i(TAG, "Client disconnected: " + clientInfo);
            if (wasAuthorized) scheduleEncoderRefresh();
            if (callback != null && !clientInfo.isEmpty()) {
                callback.onClientDisconnected(clientInfo);
            }
        }
    }

    private String randomAlnum(int len) {
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) sb.append(ALPHANUM.charAt(random.nextInt(ALPHANUM.length())));
        return sb.toString();
    }

    /** Android HID sink using the F-04 pre-converted absolute HID bypass path. */
    private static final class AndroidHidSink implements RdInputRouter.Sink {
        @Override public void mouseMove(float hx, float hy) {
            HidManager.sendBtMouseHidAbsData(hx, hy);
        }
        @Override public void mouseDown(String clickType, float hx, float hy) {
            HidManager.sendBtMouseHidAbsButtonClickData(clickType, hx, hy);
        }
        @Override public void mouseUp(float hx, float hy) {
            HidManager.sendBtMouseHidAbsReleaseData(hx, hy);
        }
        @Override public void mouseScroll(float hx, float hy, int deltaY) {
            if (deltaY != 0) {
                HidManager.sendHexRelData("SecNullData", 0, deltaY, 0, deltaY);
            }
        }
        @Override public void keyboardPress(String functionKey, String keyName) {
            HidManager.sendKeyBoardPressQueued(functionKey, keyName);
        }
        @Override public void keyboardRelease() {
            HidManager.sendKeyBoardReleaseQueued();
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "RustDesk Server", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("RustDesk-compatible remote access server");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    private void startForegroundNotification() {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, notificationIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("RustDesk Server")
                .setContentText("Listening on port " + port)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }
}
