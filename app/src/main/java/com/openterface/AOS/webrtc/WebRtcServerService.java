package com.openterface.AOS.webrtc;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import com.openterface.AOS.R;
import com.openterface.AOS.activity.MainActivity;

import org.json.JSONObject;
import org.webrtc.*;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Foreground service that manages the WebRTC server lifecycle.
 * Sets up peer connection, signaling server, and handles video/input data flow.
 */
public class WebRtcServerService extends Service {
    private static final String TAG = "OP-WEBRTC";
    private static final int NOTIFICATION_ID = 1002;
    private static final String CHANNEL_ID = "webrtc_server_channel";

    // WebRTC
    private PeerConnectionFactory peerConnectionFactory;
    private PeerConnection peerConnection;
    private WebRtcFrameCapturer videoCapturer;
    private VideoSource videoSource;
    private VideoTrack videoTrack;
    private DataChannel dataChannel;
    private EglBase eglBase;

    // Signaling
    private WebRtcSignalingServer signalingServer;
    private int signalingPort;
    /**
     * Access token required on every signaling API request.
     * Persisted in SharedPreferences so it survives server restarts; use
     * {@link #refreshAccessToken()} to rotate it at runtime.
     */
    private String accessToken = "";

    // Token persistence
    private static final String TOKEN_PREFS = "webrtc_server_prefs";
    private static final String TOKEN_PREF_KEY = "access_token";

    // Characters for the access token (no easily confused glyphs: no 0/O/1/I)
    private static final String TOKEN_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int TOKEN_LENGTH = 8;

    // State
    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    private final AtomicBoolean isConnected = new AtomicBoolean(false);
    private final AtomicReference<String> connectedClient = new AtomicReference<>("");

        // Video parameters
    private int targetFps;
    private int videoWidth;
    private int videoHeight;
    private int rotation;
    // Effective video bitrate cap from WebRtcConfig (applied to SDP b=AS,
    // answer MediaConstraints, RTP sender encoding and encoder start bitrate).
    private int configuredVideoBitrateBps = WebRtcConfig.DEFAULT_VIDEO_BITRATE;

    // Diagnostics
    private boolean enableDiagnostics = true;
    private Runnable diagnosticRunnable;

    // Callback
    private WebRtcCallback callback;

    // Remote ICE candidates may arrive before setRemoteDescription() completes
    // (the browser posts /offer and /ice almost simultaneously). Queue them until
    // the remote description is applied instead of dropping them.
    private final Object pendingIceLock = new Object();
    private final List<IceCandidate> pendingRemoteCandidates = new ArrayList<>();
    private boolean remoteDescriptionSet = false;

    // Main thread handler for UI updates
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // Binder for local binding
    private final IBinder binder = new LocalBinder();

    public interface WebRtcCallback {
        void onClientConnected(String clientInfo);
        void onClientDisconnected(String clientInfo);
        void onServerError(String error);
        void onMouseEvent(int buttonMask, int x, int y, boolean pressed);
        void onKeyboardEvent(int keysym, boolean down, int modifier);
        void onConnectionStateChanged(String state);
    }

    public class LocalBinder extends Binder {
        public WebRtcServerService getService() {
            return WebRtcServerService.this;
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        Log.d(TAG, "Service created");
    }

    @Override
    public void onDestroy() {
        stopServer();
        super.onDestroy();
    }

    public void setCallback(WebRtcCallback cb) {
        this.callback = cb;
    }

    /**
     * Start the WebRTC server.
     *
     * @param signalingPort Port for HTTP signaling server
     * @param stunServer    STUN server URL (e.g., "stun:stun.l.google.com:19302")
     * @param width         Video width
     * @param height        Video height
     * @param fps           Target frame rate
     * @return true if started successfully
     */
    public boolean startServer(int signalingPort, String stunServer, int width, int height, int fps, int rotation) {
        if (isRunning.get()) {
            Log.w(TAG, "Server already running");
            return false;
        }

        this.signalingPort = signalingPort;
        this.targetFps = fps;
        this.videoWidth = width;
        this.videoHeight = height;
        this.rotation = rotation;
        this.configuredVideoBitrateBps = Math.max(100_000, new WebRtcConfig(this).getVideoBitrate());
        RkH264VideoEncoder.setPreferredBitrateBps(this.configuredVideoBitrateBps);
        Log.i(TAG, "Starting WebRTC server: port=" + signalingPort +
                ", video=" + width + "x" + height + "@" + fps + "fps" +
                ", rotation=" + rotation +
                ", maxBitrate=" + (configuredVideoBitrateBps / 1000) + "kbps");

        try {
            // Initialize WebRTC
            if (!initializeWebRTC()) {
                Log.e(TAG, "Failed to initialize WebRTC");
                return false;
            }

            // Create peer connection
            if (!createPeerConnection(stunServer)) {
                Log.e(TAG, "Failed to create peer connection");
                cleanupWebRTC();
                return false;
            }

            // Load the persisted access token (generate + persist on first run) so
            // the browser URL stays valid across server restarts.
            accessToken = loadOrGenerateAccessToken();
            persistAccessToken(accessToken);
            Log.i(TAG, "Access token: " + accessToken);

            // Start signaling server (token auth on all endpoints)
            signalingServer = new WebRtcSignalingServer(signalingPort, accessToken, new SignalingHandler());
            signalingServer.setContext(this);
            signalingServer.start();

            isRunning.set(true);

            // Start foreground service with the correct foreground service type.
            // On Android 14+ (API 34+), explicitly specify the foregroundServiceType
            // declared in the manifest. On older Android versions, use the 2-arg form
            // which internally uses the manifest-declared type.
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startForeground(NOTIFICATION_ID, createNotification(),
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
                } else {
                    startForeground(NOTIFICATION_ID, createNotification());
                }
            } catch (SecurityException e) {
                Log.e(TAG, "Failed to start foreground service", e);
                // Fallback: try without explicit type on API 34+
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    try {
                        startForeground(NOTIFICATION_ID, createNotification());
                    } catch (SecurityException e2) {
                        Log.e(TAG, "Fallback also failed", e2);
                        throw e2;
                    }
                } else {
                    throw e;
                }
            }

            Log.i(TAG, "WebRTC server started");
            return true;

        } catch (Exception e) {
            Log.e(TAG, "Failed to start server", e);
            cleanup();
            return false;
        }
    }

    /**
     * Stop the WebRTC server.
     */
    public void stopServer() {
        if (!isRunning.get()) {
            return;
        }

        Log.i(TAG, "Stopping WebRTC server");
        isRunning.set(false);

        if (signalingServer != null) {
            signalingServer.stopServer();
            signalingServer = null;
        }

        cleanup();

        stopForeground(true);
        Log.i(TAG, "WebRTC server stopped");
    }

    private boolean initializeWebRTC() {
        try {
            // Initialize WebRTC peer connection factory
            PeerConnectionFactory.InitializationOptions options =
                    PeerConnectionFactory.InitializationOptions.builder(getApplicationContext())
                            .setEnableInternalTracer(false)
                            .createInitializationOptions();
            PeerConnectionFactory.initialize(options);

            // Create EGL context for OpenGL rendering
            eglBase = EglBase.create();

            // Create peer connection factory.
            // Prefer hardware H.264 over software VP8/VP9: the board has a
            // dedicated H.264 encoder (OMX.rk.video_encoder.avc) but no
            // hardware VP8 encoder, so leaving libwebrtc's default codec order
            // (software first) would burn CPU in libvpx.
            peerConnectionFactory = PeerConnectionFactory.builder()
                    .setVideoDecoderFactory(new DefaultVideoDecoderFactory(eglBase.getEglBaseContext()))
                    .setVideoEncoderFactory(new PreferHardwareH264EncoderFactory(
                            eglBase.getEglBaseContext(), true))
                    .createPeerConnectionFactory();

            Log.i(TAG, "WebRTC initialized");
            return true;

        } catch (Exception e) {
            Log.e(TAG, "Error initializing WebRTC", e);
            return false;
        }
    }

    /**
     * Diagnostic: Poll RTCP stats every 500ms for first 10s to verify encoder behavior.
     */
    private void startDiagnosticLogger() {
        if (!enableDiagnostics || peerConnection == null) return;

        diagnosticRunnable = new Runnable() {
            private int count = 0;

            @Override
            public void run() {
                if (count >= 20 || peerConnection == null) {
                    Log.i(TAG, "[DIAG] Diagnostic logging complete");
                    return;
                }
                peerConnection.getStats(report -> {
                    try {
                        Map<String, String> codecMimeById = new HashMap<>();
                        for (RTCStats stats : report.getStatsMap().values()) {
                            if ("codec".equals(stats.getType()) && stats.getMembers() != null) {
                                Object mime = stats.getMembers().get("mimeType");
                                if (stats.getId() != null && mime != null) {
                                    codecMimeById.put(stats.getId(), String.valueOf(mime));
                                }
                            }
                        }
                        for (RTCStats stats : report.getStatsMap().values()) {
                            if ("outbound-rtp".equals(stats.getType()) && stats.getMembers() != null) {
                                Map<String, Object> members = stats.getMembers();
                                Object bytesSentObj = members.get("bytesSent");
                                Object framesObj = members.get("framesEncoded");
                                long bytesSent = bytesSentObj instanceof Number ? ((Number) bytesSentObj).longValue() : 0;
                                long framesEncoded = framesObj instanceof Number ? ((Number) framesObj).longValue() : 0;
                                Object codecId = members.get("codecId");
                                Object encoderImpl = members.get("encoderImplementation");
                                String codecMime = codecId != null ? codecMimeById.get(String.valueOf(codecId)) : null;
                                Log.i(TAG, "[DIAG] T=" + (count * 500) + "ms bytesSent=" + bytesSent +
                                        " framesEncoded=" + framesEncoded +
                                        " codec=" + codecMime +
                                        " encoder=" + encoderImpl);
                                break;
                            }
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "[DIAG] Stats extraction error", e);
                    }
                });
                count++;
                mainHandler.postDelayed(this, 500);
            }
        };
        mainHandler.postDelayed(diagnosticRunnable, 500);
    }

    private boolean createPeerConnection(String stunServer) {
        try {
            // Configure ICE servers
            List<PeerConnection.IceServer> iceServers = new ArrayList<>();
            iceServers.add(PeerConnection.IceServer.builder(stunServer).createIceServer());

            // Create peer connection configuration
            PeerConnection.RTCConfiguration rtcConfig =
                    new PeerConnection.RTCConfiguration(iceServers);
            rtcConfig.iceTransportsType = PeerConnection.IceTransportsType.ALL;
            rtcConfig.bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE;
            rtcConfig.rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE;
            rtcConfig.continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY;
            // Frame rate must not be reduced by libwebrtc's adaptive degradation:
            // this is a KVM screen feed, cpu overuse / bandwidth adaptation would
            // silently drop frames or downscale. Bandwidth is governed by the
            // configured bitrate instead.
            rtcConfig.enableCpuOveruseDetection = false;
            rtcConfig.suspendBelowMinBitrate = false;

            peerConnection = peerConnectionFactory.createPeerConnection(rtcConfig, peerObserver);

            // Note: DataChannel is created by browser client and received via onDataChannel
            // We don't create one here - we wait for the browser to create it

            // Create video source and track.
            // isScreencast=true: this is a KVM screen feed, so keep the native
            // 1920x1080 resolution (no camera-style quality downscaling) and
            // prefer sharp text over adaptive framerate.
            videoSource = peerConnectionFactory.createVideoSource(true);
            videoTrack = peerConnectionFactory.createVideoTrack("video0", videoSource);

            List<String> streamIds = new ArrayList<>();
            streamIds.add("stream0");
            peerConnection.addTrack(videoTrack, streamIds);

            // Explicitly put H.264 at the front of the video codec preferences
            // so the answer / send stream selects the hardware H.264 encoder
            // even when the browser offers VP8 first.
            applyVideoCodecPreferences();

            Log.i(TAG, "Peer connection created");
            return true;

        } catch (Exception e) {
            Log.e(TAG, "Error creating peer connection", e);
            return false;
        }
    }

    /**
     * PeerConnection observer.
     * Implemented as a field to allow individual method overrides.
     */
    private final PeerConnection.Observer peerObserver = new PeerConnection.Observer() {
        @Override
        public void onSignalingChange(PeerConnection.SignalingState state) {
            Log.d(TAG, "Signaling state: " + state);
        }

        @Override
        public void onIceConnectionChange(PeerConnection.IceConnectionState state) {
            Log.d(TAG, "ICE connection state: " + state);
        }

        @Override
        public void onIceConnectionReceivingChange(boolean receiving) {
            Log.d(TAG, "ICE connection receiving: " + receiving);
        }

        @Override
        public void onIceGatheringChange(PeerConnection.IceGatheringState state) {
            Log.d(TAG, "ICE gathering state: " + state);
            // When gathering is complete, signal that the answer is ready with all candidates
            if (state == PeerConnection.IceGatheringState.COMPLETE && signalingServer != null) {
                Log.i(TAG, "ICE gathering complete, answer ready with all candidates");
                // The answer is already set via pendingAnswer, browser will poll for it with candidates
            }
        }

        @Override
        public void onIceCandidate(IceCandidate candidate) {
            Log.d(TAG, "New ICE candidate: " + candidate.sdp);
            // Send to browser via signaling server
            if (signalingServer != null) {
                signalingServer.addIceCandidate(candidate);
            }
        }

        @Override
        public void onIceCandidatesRemoved(IceCandidate[] candidates) {
        }

        @Override
        public void onAddStream(MediaStream stream) {
            Log.d(TAG, "Stream added");
        }

        @Override
        public void onRemoveStream(MediaStream stream) {
            Log.d(TAG, "Stream removed");
        }

        @Override
        public void onDataChannel(DataChannel dc) {
            Log.i(TAG, "Data channel received: " + dc.label());
            setupDataChannel(dc);
        }

        @Override
        public void onRenegotiationNeeded() {
            Log.d(TAG, "Renegotiation needed");
        }

        @Override
        public void onAddTrack(RtpReceiver receiver, MediaStream[] mediaStreams) {
            Log.d(TAG, "Track added");
        }
    };

    private void setupDataChannel(DataChannel dc) {
        dataChannel = dc;
        final DataChannel observed = dc;
        dc.registerObserver(new DataChannel.Observer() {
            @Override
            public void onBufferedAmountChange(long previousAmount) {
            }

            @Override
            public void onStateChange() {
                // Use the observer's own channel: the shared field may be cleared by
                // releaseAllKeys() on another thread between a null check and state().
                DataChannel.State state = observed.state();
                Log.i(TAG, "Data channel state: " + state);
                if (state == DataChannel.State.CLOSED) {
                    releaseAllKeys("data channel closed");
                }
            }

            @Override
            public void onMessage(DataChannel.Buffer buffer) {
                handleDataChannelMessage(buffer);
            }
        });
    }

    /**
     * Start video capture at target FPS.
     * Uses full resolution from the start for stable video output.
     */
    public void startVideoCapture(int width, int height, int fps, int rotation) {
        this.rotation = rotation;

        videoCapturer = new WebRtcFrameCapturer(width, height, fps);
        videoCapturer.setRotation(rotation);

        // Initialize capturer with WebRTC internals
        videoCapturer.initialize(null, getApplicationContext(),
                videoSource.getCapturerObserver());
        videoCapturer.startCapture(width, height, fps);

        Log.i(TAG, "Video capture started: " + width + "x" + height + " @ " + fps + "fps");
    }

    /**
     * Feed a frame from UVC camera into WebRTC.
     * Called from WebRtcFrameCapture (similar pattern to VNC).
     */
    public void onUvcFrame(ByteBuffer nv12Buffer, int width, int height, long timestampNs, int rotation) {
        if (videoCapturer != null && isRunning.get()) {
            videoCapturer.onFrame(nv12Buffer, width, height, timestampNs, rotation);
        }
    }

    /**
     * Reorder the video sender codec capabilities so H.264 comes first (then
     * the rest in their original order) and apply them to every video
     * transceiver so the answer/send stream selects hardware H.264.
     */
    private void applyVideoCodecPreferences() {
        try {
            if (peerConnection == null || peerConnectionFactory == null) return;
            RtpCapabilities caps = peerConnectionFactory.getRtpSenderCapabilities(
                    MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO);
            if (caps == null || caps.codecs == null || caps.codecs.isEmpty()) return;

            List<RtpCapabilities.CodecCapability> ordered = new ArrayList<>(caps.codecs.size());
            List<RtpCapabilities.CodecCapability> rest = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (RtpCapabilities.CodecCapability codec : caps.codecs) {
                String name = codec.name;
                if (name == null && codec.mimeType != null && codec.mimeType.contains("/")) {
                    name = codec.mimeType.substring(codec.mimeType.indexOf('/') + 1);
                }
                // Drop duplicate capability entries (same codec/profile listed
                // twice) so the answer SDP keeps one payload type per codec.
                String key = name + "|" + codec.mimeType + "|" + codec.parameters;
                if (!seen.add(key)) {
                    continue;
                }
                if ("H264".equalsIgnoreCase(name)) {
                    ordered.add(codec);
                } else {
                    rest.add(codec);
                }
            }
            if (ordered.isEmpty()) {
                Log.w(TAG, "No H.264 sender codec available; keeping default video codec order");
                return;
            }
            ordered.addAll(rest);

            int applied = 0;
            for (RtpTransceiver transceiver : peerConnection.getTransceivers()) {
                if (transceiver != null
                        && transceiver.getMediaType() == MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO) {
                    transceiver.setCodecPreferences(ordered);
                    applied++;
                }
            }
            StringBuilder names = new StringBuilder();
            for (RtpCapabilities.CodecCapability codec : ordered) {
                if (names.length() > 0) names.append(',');
                names.append(codec.name != null ? codec.name : codec.mimeType);
            }
            Log.i(TAG, "Video codec preferences (H.264 first, " + applied + " transceiver(s)): " + names);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to apply video codec preferences", t);
        }
    }

    /**
     * Rewrite the SDP offer's video m-line to keep only H.264 RTP payload types
     * (plus their associated RTX payload types). Returns the original SDP when
     * there is no video section or no H.264 payload type is offered, so clients
     * without H.264 still fall back to VP8/VP9.
     */
    static String limitOfferVideoToH264(String sdp) {
        if (sdp == null) return null;
        String[] lines = sdp.split("\r\n", -1);
        List<String> out = new ArrayList<>(lines.length);

        int i = 0;
        // Session-level lines before the first m= line.
        while (i < lines.length && !lines[i].startsWith("m=")) {
            out.add(lines[i]);
            i++;
        }

        boolean munged = false;
        while (i < lines.length) {
            int sectionStart = i;
            i++; // skip the m= line
            while (i < lines.length && !lines[i].startsWith("m=")) {
                i++;
            }
            int sectionEnd = i;
            if (!lines[sectionStart].startsWith("m=video")) {
                for (int k = sectionStart; k < sectionEnd; k++) out.add(lines[k]);
                continue;
            }

            String[] mTokens = lines[sectionStart].split(" ");
            // m=<media> <port> <proto> <fmt> ... -> payload types start at index 3.
            Set<String> allPts = new LinkedHashSet<>();
            for (int k = 3; k < mTokens.length; k++) {
                if (!mTokens[k].isEmpty()) allPts.add(mTokens[k]);
            }
            Map<String, String> nameByPt = new HashMap<>();
            Map<String, String> fmtpByPt = new HashMap<>();
            for (int k = sectionStart + 1; k < sectionEnd; k++) {
                String line = lines[k];
                if (line.startsWith("a=rtpmap:")) {
                    String rest = line.substring("a=rtpmap:".length());
                    int sp = rest.indexOf(' ');
                    if (sp > 0) {
                        String pt = rest.substring(0, sp).trim();
                        String enc = rest.substring(sp + 1).trim();
                        int slash = enc.indexOf('/');
                        if (slash > 0) enc = enc.substring(0, slash);
                        nameByPt.put(pt, enc);
                    }
                } else if (line.startsWith("a=fmtp:")) {
                    String rest = line.substring("a=fmtp:".length());
                    int sp = rest.indexOf(' ');
                    if (sp > 0) {
                        fmtpByPt.put(rest.substring(0, sp).trim(), rest.substring(sp + 1).trim());
                    }
                }
            }

            Set<String> kept = new LinkedHashSet<>();
            for (String pt : allPts) {
                if ("H264".equalsIgnoreCase(nameByPt.get(pt))) kept.add(pt);
            }
            if (kept.isEmpty()) {
                // Client does not offer H.264: keep the original section.
                for (int k = sectionStart; k < sectionEnd; k++) out.add(lines[k]);
                continue;
            }
            // Keep RTX payload types whose apt= references a kept H.264 payload type.
            for (String pt : allPts) {
                if ("rtx".equalsIgnoreCase(nameByPt.get(pt))) {
                    String fmtp = fmtpByPt.get(pt);
                    if (fmtp != null) {
                        for (String part : fmtp.split(";")) {
                            String trimmed = part.trim();
                            if (trimmed.startsWith("apt=") && kept.contains(trimmed.substring(4).trim())) {
                                kept.add(pt);
                            }
                        }
                    }
                }
            }
            Set<String> dropped = new LinkedHashSet<>(allPts);
            dropped.removeAll(kept);

            // Rebuild the m= line with only kept payload types.
            StringBuilder mLine = new StringBuilder(mTokens[0]);
            for (int k = 1; k < 3 && k < mTokens.length; k++) mLine.append(' ').append(mTokens[k]);
            for (String pt : allPts) {
                if (kept.contains(pt)) mLine.append(' ').append(pt);
            }
            out.add(mLine.toString());
            for (int k = sectionStart + 1; k < sectionEnd; k++) {
                String line = lines[k];
                String pt = payloadTypeOfAttribute(line);
                if (pt != null && dropped.contains(pt)) continue;
                out.add(line);
            }
            munged = true;

            Map<String, String> keptNames = new java.util.LinkedHashMap<>();
            for (String pt : kept) keptNames.put(pt, nameByPt.get(pt));
            Log.i(TAG, "SDP offer video limited to H.264: kept=" + keptNames + " droppedPts=" + dropped);
        }

        if (!munged) return sdp;
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < out.size(); k++) {
            if (k > 0) sb.append("\r\n");
            sb.append(out.get(k));
        }
        return sb.toString();
    }

    /** For a=rtpmap:/a=fmtp:/a=rtcp-fb: lines, return the payload type token. */
    private static String payloadTypeOfAttribute(String line) {
        String rest;
        if (line.startsWith("a=rtpmap:")) {
            rest = line.substring("a=rtpmap:".length());
        } else if (line.startsWith("a=fmtp:")) {
            rest = line.substring("a=fmtp:".length());
        } else if (line.startsWith("a=rtcp-fb:")) {
            rest = line.substring("a=rtcp-fb:".length());
        } else {
            return null;
        }
        int sp = rest.indexOf(' ');
        return sp > 0 ? rest.substring(0, sp).trim() : rest.trim();
    }

    /** Log the video m-line payload types and their rtpmap codec names of an SDP. */
    private static void logMediaCodecs(String label, String sdp) {
        if (sdp == null) return;
        String[] lines = sdp.split("\r\n");
        String videoLine = null;
        List<String> codecs = new ArrayList<>();
        for (String line : lines) {
            if (line.startsWith("m=video")) {
                videoLine = line;
            } else if (videoLine != null && line.startsWith("a=rtpmap:")) {
                String rest = line.substring("a=rtpmap:".length()).trim();
                int sp = rest.indexOf(' ');
                if (sp > 0) codecs.add(rest.substring(0, sp) + "=" + rest.substring(sp + 1).trim());
            } else if (videoLine != null && line.startsWith("m=")) {
                break;
            }
        }
        if (videoLine != null) {
            Log.i(TAG, label + " video codecs: " + codecs + " | " + videoLine);
        }
    }

    /**
     * Handle incoming signaling offer from client.
     */
    private void handleOffer(String sdpOffer) {
        Log.i(TAG, "Processing SDP offer");

        try {
            // A new offer starts a new session. Drop the previous remote-description
            // flag but keep any candidates that raced ahead of this offer.
            synchronized (pendingIceLock) {
                remoteDescriptionSet = false;
            }

            // Limit the video m-line to H.264 when the client offers it, so the
            // session is guaranteed to use the hardware H.264 encoder instead
            // of libvpx software VP8/VP9. Clients that do not offer H.264 keep
            // their original SDP (VP8 fallback).
            String effectiveOffer = limitOfferVideoToH264(sdpOffer);

            SessionDescription offer = new SessionDescription(
                    SessionDescription.Type.OFFER, effectiveOffer);

            peerConnection.setRemoteDescription(new SdpObserver() {
                @Override
                public void onCreateSuccess(SessionDescription sdp) {
                }

                @Override
                public void onSetSuccess() {
                    Log.i(TAG, "Remote description set");
                    onRemoteDescriptionSet();
                    createAnswer();
                }

                @Override
                public void onCreateFailure(String error) {
                    Log.e(TAG, "SDP creation failed: " + error);
                }

                @Override
                public void onSetFailure(String error) {
                    Log.e(TAG, "Failed to set remote description: " + error);
                    resetRemoteIceState();
                }
            }, offer);

        } catch (Exception e) {
            Log.e(TAG, "Error handling offer", e);
        }
    }

    /**
     * Modify SDP to add video bitrate constraints for better initial quality.
     * This helps WebRTC encoder start with higher bitrate instead of ramping up slowly.
     */
    private SessionDescription modifySdpBitrate(SessionDescription sdp) {
        String description = sdp.description;

        // Add the configured bandwidth limit (b=AS is in kbps) after each
        // m=video line. Previously this was hard-coded to 8000 and the result
        // was never actually applied (the unmodified SDP was passed to
        // setLocalDescription), so the dialog bitrate setting had no effect.
        int kbps = Math.max(1, configuredVideoBitrateBps / 1000);
        String[] lines = description.split("\r\n");
        StringBuilder modified = new StringBuilder();

        for (String line : lines) {
            modified.append(line).append("\r\n");
            if (line.startsWith("m=video")) {
                modified.append("b=AS:").append(kbps).append("\r\n");
            }
        }

        String modifiedDescription = modified.toString();
        Log.i(TAG, "Modified SDP with video bitrate cap b=AS:" + kbps);

        return new SessionDescription(sdp.type, modifiedDescription);
    }

    /**
     * Disable libwebrtc's adaptive frame-rate/resolution reduction on the video
     * sender and cap its encoding bitrate to the configured value. With
     * DISABLED the encoder keeps receiving every captured frame even when the
     * bandwidth estimate dips; only encoder quality changes.
     */
    private void applyUnthrottledVideoSender() {
        if (peerConnection == null) return;
        try {
            List<RtpSender> senders = peerConnection.getSenders();
            Log.i(TAG, "Applying video sender settings, senders=" + (senders != null ? senders.size() : -1));
            for (RtpSender sender : senders) {
                if (sender == null) continue;
                MediaStreamTrack track = sender.track();
                if (track == null || videoTrack == null || !videoTrack.id().equals(track.id())) {
                    continue;
                }
                RtpParameters params = sender.getParameters();
                if (params == null) {
                    Log.w(TAG, "Video sender parameters unavailable; skipping degradation override");
                    return;
                }
                params.degradationPreference = RtpParameters.DegradationPreference.DISABLED;
                if (params.encodings != null) {
                    for (RtpParameters.Encoding encoding : params.encodings) {
                        if (encoding == null) continue;
                        encoding.maxBitrateBps = configuredVideoBitrateBps;
                    }
                }
                boolean applied = sender.setParameters(params);
                RtpParameters.DegradationPreference after =
                        sender.getParameters() != null ? sender.getParameters().degradationPreference : null;
                Log.i(TAG, "Video sender degradation=DISABLED maxBitrateBps="
                        + configuredVideoBitrateBps + " applied=" + applied + " readback=" + after);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Failed to apply video sender degradation preference", t);
        }
    }

    private void createAnswer() {
        MediaConstraints constraints = new MediaConstraints();
        // Use the configured bitrate (kbps) instead of hard-coded 8 Mbps / 4 Mbps.
        constraints.mandatory.add(new MediaConstraints.KeyValuePair(
                "maxBitrate", String.valueOf(Math.max(1, configuredVideoBitrateBps / 1000))));
        constraints.mandatory.add(new MediaConstraints.KeyValuePair("maxWidth", "1920"));
        constraints.mandatory.add(new MediaConstraints.KeyValuePair("maxHeight", "1080"));

        peerConnection.createAnswer(new SdpObserver() {
            @Override
            public void onCreateSuccess(SessionDescription sdp) {
                Log.i(TAG, "Answer created");
                logMediaCodecs("Answer", sdp.description);

                // Modify SDP to add bitrate constraints for better initial quality
                SessionDescription modifiedSdp = modifySdpBitrate(sdp);

                peerConnection.setLocalDescription(new SdpObserver() {
                    @Override
                    public void onCreateSuccess(SessionDescription sdp) {
                    }

                    @Override
                    public void onSetSuccess() {
                        Log.i(TAG, "Local description set");
                        applyUnthrottledVideoSender();
                        if (signalingServer != null) {
                            signalingServer.setPendingAnswer(modifiedSdp.description);
                        }

                        // Diagnostic: Log stats for first 10s
                        startDiagnosticLogger();
                    }

                    @Override
                    public void onCreateFailure(String error) {
                    }

                    @Override
                    public void onSetFailure(String error) {
                        Log.e(TAG, "Failed to set local description: " + error);
                    }
                }, modifiedSdp);
            }

            @Override
            public void onSetSuccess() {
            }

            @Override
            public void onCreateFailure(String error) {
                Log.e(TAG, "Failed to create answer: " + error);
            }

            @Override
            public void onSetFailure(String error) {
            }
        }, constraints);
    }

    private void handleDataChannelMessage(DataChannel.Buffer buffer) {
        try {
            byte[] data = new byte[buffer.data.remaining()];
            buffer.data.get(data);
            String json = new String(data, "UTF-8");
            JSONObject message = new JSONObject(json);

            String type = message.optString("type");

            switch (type) {
                case "mouse":
                    int buttonMask = message.optInt("buttonMask", 0);
                    int x = message.optInt("x", 0);
                    int y = message.optInt("y", 0);
                    boolean pressed = message.optBoolean("pressed", false);
                    if (callback != null) {
                        mainHandler.post(() -> callback.onMouseEvent(buttonMask, x, y, pressed));
                    }
                    break;

                case "keyboard":
                    int keysym = message.optInt("keysym", 0);
                    boolean down = message.optBoolean("down", false);
                    int modifier = message.optInt("modifier", 0);
                    Log.i(TAG, "Keyboard event received: keysym=" + keysym + ", down=" + down + ", modifier=" + modifier);
                    if (callback != null) {
                        Log.i(TAG, "Dispatching to callback");
                        mainHandler.post(() -> callback.onKeyboardEvent(keysym, down, modifier));
                    } else {
                        Log.w(TAG, "No callback registered for keyboard event");
                    }
                    break;

                default:
                    Log.d(TAG, "Unknown message type: " + type);
            }

        } catch (Exception e) {
            Log.e(TAG, "Error handling data channel message", e);
        }
    }

    private void updateConnectionState(PeerConnection.PeerConnectionState state) {
        String stateStr = state.toString();
        if (callback != null) {
            mainHandler.post(() -> callback.onConnectionStateChanged(stateStr));
        }

        switch (state) {
            case CONNECTED:
                isConnected.set(true);
                connectedClient.set("WebRTC Client");
                if (callback != null) {
                    mainHandler.post(() -> callback.onClientConnected("WebRTC Client"));
                }
                updateNotification();
                break;
            case DISCONNECTED:
            case CLOSED:
            case FAILED:
                isConnected.set(false);
                if (callback != null && connectedClient.get() != null) {
                    mainHandler.post(() -> callback.onClientDisconnected(connectedClient.get()));
                }
                connectedClient.set("");
                updateNotification();
                break;
        }
    }

    private void cleanup() {
        releaseAllKeys("session cleanup");
        resetRemoteIceState();

        if (videoCapturer != null) {
            videoCapturer.stopCapture();
            videoCapturer.dispose();
            videoCapturer = null;
        }

        if (dataChannel != null) {
            dataChannel.close();
            dataChannel = null;
        }

        if (videoTrack != null) {
            videoTrack.dispose();
            videoTrack = null;
        }

        if (videoSource != null) {
            videoSource.dispose();
            videoSource = null;
        }

        if (peerConnection != null) {
            peerConnection.close();
            peerConnection.dispose();
            peerConnection = null;
        }

        if (peerConnectionFactory != null) {
            peerConnectionFactory.dispose();
            peerConnectionFactory = null;
        }

        if (eglBase != null) {
            eglBase.release();
            eglBase = null;
        }

        Log.i(TAG, "WebRTC cleanup complete");
    }

    private void cleanupWebRTC() {
        // Separate cleanup just for WebRTC (before signaling)
    }

    // --- Getters ---

    public boolean isRunning() {
        return isRunning.get();
    }

    public boolean isClientConnected() {
        return isConnected.get();
    }

    public String getConnectedClient() {
        return connectedClient.get();
    }

    public int getSignalingPort() {
        return signalingPort;
    }

    /** Per-session access token; empty when the server is not running. */
    public String getAccessToken() {
        return accessToken;
    }

    /** Generate a random human-friendly access token (no 0/O/1/I). */
    private String generateAccessToken() {
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder(TOKEN_LENGTH);
        for (int i = 0; i < TOKEN_LENGTH; i++) {
            sb.append(TOKEN_ALPHABET.charAt(random.nextInt(TOKEN_ALPHABET.length())));
        }
        return sb.toString();
    }

    /** Return the persisted token, or generate a new one when none is saved yet. */
    private String loadOrGenerateAccessToken() {
        try {
            SharedPreferences prefs = getSharedPreferences(TOKEN_PREFS, MODE_PRIVATE);
            String saved = prefs.getString(TOKEN_PREF_KEY, "");
            if (saved != null && !saved.isEmpty()) {
                return saved;
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to read persisted access token", e);
        }
        return generateAccessToken();
    }

    private void persistAccessToken(String token) {
        try {
            getSharedPreferences(TOKEN_PREFS, MODE_PRIVATE)
                    .edit()
                    .putString(TOKEN_PREF_KEY, token)
                    .apply();
        } catch (Exception e) {
            Log.e(TAG, "Failed to persist access token", e);
        }
    }

    /**
     * Rotate the access token: generate a new one, persist it and apply it to the
     * live signaling server (old token becomes invalid immediately).
     *
     * @return the new access token
     */
    public synchronized String refreshAccessToken() {
        accessToken = generateAccessToken();
        persistAccessToken(accessToken);
        if (signalingServer != null) {
            signalingServer.setAccessToken(accessToken);
        }
        Log.i(TAG, "Access token refreshed: " + accessToken);
        return accessToken;
    }

    public List<String> getDeviceIpAddresses() {
        List<String> ips = new ArrayList<>();
        try {
            for (NetworkInterface iface : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (iface.isUp() && !iface.isLoopback()) {
                    for (InetAddress addr : Collections.list(iface.getInetAddresses())) {
                        if (addr instanceof java.net.Inet4Address) {
                            ips.add(addr.getHostAddress());
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to get IP addresses", e);
        }
        return ips;
    }

    // --- Notification ---

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "WebRTC Server",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("WebRTC Server status");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification createNotification() {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, notificationIntent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
        );

        String content = isConnected.get()
                ? "Client connected: " + connectedClient.get()
                : "Waiting for connection on port " + signalingPort;

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("WebRTC Server")
                .setContentText(content)
                .setSmallIcon(android.R.drawable.ic_menu_share)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();
    }

    private void updateNotification() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, createNotification());
        }
    }

    // --- Signaling handler ---

    private class SignalingHandler implements WebRtcSignalingServer.SignalingCallback {
        @Override
        public void onOfferReceived(String sdp) {
            mainHandler.post(() -> handleOffer(sdp));
        }

        @Override
        public void onIceCandidateReceived(String candidateJson) {
            try {
                JSONObject json = new JSONObject(candidateJson);
                String sdp = json.optString("candidate");
                String sdpMid = json.optString("sdpMid");
                int sdpMLineIndex = json.optInt("sdpMLineIndex");

                IceCandidate candidate = new IceCandidate(sdpMid, sdpMLineIndex, sdp);
                // Serialize with handleOffer() on the main thread.
                mainHandler.post(() -> addRemoteIceCandidate(candidate));

            } catch (Exception e) {
                Log.e(TAG, "Error processing ICE candidate", e);
            }
        }
    }

    private void resetRemoteIceState() {
        synchronized (pendingIceLock) {
            remoteDescriptionSet = false;
            pendingRemoteCandidates.clear();
        }
    }

    /**
     * Release any keys held down on the target when the client goes away.
     */
    private void releaseAllKeys(String reason) {
        WebRtcCallback cb = callback;
        if (cb == null) {
            return;
        }
        Log.i(TAG, "Releasing all keys: " + reason);
        mainHandler.post(() -> cb.onKeyboardEvent(0, false, 0));
    }

    private void addRemoteIceCandidate(IceCandidate candidate) {
        synchronized (pendingIceLock) {
            if (peerConnection == null) {
                return;
            }
            if (!remoteDescriptionSet) {
                pendingRemoteCandidates.add(candidate);
                Log.i(TAG, "Queued ICE candidate until remote description is set (queue=" +
                        pendingRemoteCandidates.size() + ")");
                return;
            }
            try {
                peerConnection.addIceCandidate(candidate);
            } catch (Exception e) {
                Log.e(TAG, "Error adding ICE candidate", e);
            }
        }
    }

    private void onRemoteDescriptionSet() {
        List<IceCandidate> toAdd;
        synchronized (pendingIceLock) {
            remoteDescriptionSet = true;
            toAdd = new ArrayList<>(pendingRemoteCandidates);
            pendingRemoteCandidates.clear();
        }
        Log.i(TAG, "Flushing " + toAdd.size() + " queued ICE candidate(s)");
        for (IceCandidate candidate : toAdd) {
            try {
                if (peerConnection != null) {
                    peerConnection.addIceCandidate(candidate);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error adding queued ICE candidate", e);
            }
        }
    }

    // --- SdpObserver abstract base class ---

    private abstract class SdpObserver implements org.webrtc.SdpObserver {
    }
}
