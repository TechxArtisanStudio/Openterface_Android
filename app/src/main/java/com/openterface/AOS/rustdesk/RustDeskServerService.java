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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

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
    private static final int VIDEO_WIDTH_LIMIT = 1280;
    private static final int VIDEO_HEIGHT_LIMIT = 720;

    public interface Callback {
        void onClientConnected(String clientInfo);
        void onClientDisconnected(String clientInfo);
        void onServerError(String error);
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
    private RdVp8Encoder encoder;
    private RdInputRouter inputRouter;
    private int port = 21118;
    private String password = "";
    private int videoFps = 15;
    private int encodedWidth = 1280;
    private int encodedHeight = 720;
    private Callback callback;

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
    public int getClientCount() { return sessions.size(); }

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
        if (running.get()) return true;
        this.port = listenPort > 0 ? listenPort : 21118;
        this.password = accessPassword == null ? "" : accessPassword;
        this.videoFps = fps > 0 ? fps : 15;
        int w = width > 0 ? width : 1920;
        int h = height > 0 ? height : 1080;

        try {
            inputRouter = new RdInputRouter(new AndroidHidSink());
            inputRouter.setFramebufferSize(w, h);

            encoder = new RdVp8Encoder(w, h, VIDEO_WIDTH_LIMIT, VIDEO_HEIGHT_LIMIT,
                    videoFps, 1_500_000, this::onEncodedFrame);
            encoder.start();
            encodedWidth = encoder.getWidth();
            encodedHeight = encoder.getHeight();
            // The advertised display size must match encoded video so RustDesk
            // client mouse coordinates map 1:1 to the framebuffer.
            inputRouter.setFramebufferSize(encodedWidth, encodedHeight);

            serverSocket = new ServerSocket(this.port);
            serverSocket.setReuseAddress(true);
            running.set(true);

            acceptThread = new Thread(this::acceptLoop, "RustDesk-Accept");
            acceptThread.setDaemon(true);
            acceptThread.start();

            startForegroundNotification();
            Log.i(TAG, "RustDesk server started on 0.0.0.0:" + this.port
                    + " video=" + encodedWidth + "x" + encodedHeight + "@" + videoFps
                    + " password=" + (password.isEmpty() ? "none" : "enabled"));
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to start RustDesk server", e);
            if (callback != null) callback.onServerError(e.getMessage());
            stopServer();
            return false;
        }
    }

    public synchronized void stopServer() {
        if (!running.get() && serverSocket == null && encoder == null) return;
        running.set(false);
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {}
        serverSocket = null;
        for (RdSession s : new ArrayList<>(sessions)) {
            s.close();
        }
        sessions.clear();
        if (encoder != null) {
            encoder.release();
            encoder = null;
        }
        inputRouter = null;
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
                RdSession session = new RdSession(client);
                sessions.add(session);
                session.start();
            } catch (IOException e) {
                if (running.get()) Log.w(TAG, "Accept failed: " + e.getMessage());
                break;
            }
        }
    }

    /** Called by RustDeskFrameCapture with raw NV12 camera frames. */
    public void onUvcFrame(ByteBuffer nv12, int width, int height, long nowNs) {
        if (!running.get() || encoder == null) return;
        encoder.encode(nv12, nowNs / 1000L);
    }

    private void onEncodedFrame(byte[] vp8, boolean keyFrame, long ptsMs) {
        if (!running.get() || sessions.isEmpty()) return;
        byte[] message;
        try {
            message = RdMessages.encodeVp8Frame(vp8, keyFrame, ptsMs);
        } catch (Exception e) {
            return;
        }
        synchronized (videoWriteLock) {
            for (RdSession s : sessions) {
                if (s.authorized) s.send(message);
            }
        }
    }

    private final class RdSession extends Thread {
        private final Socket socket;
        private final Object writeLock = new Object();
        private final String salt;
        private final String challenge;
        private volatile boolean authorized = false;
        private volatile boolean passwordRequested = false;
        private volatile boolean closed = false;
        private String clientInfo = "";

        RdSession(Socket socket) {
            super("RustDesk-Session");
            setDaemon(true);
            this.socket = socket;
            this.salt = "op" + randomAlnum(6);
            this.challenge = randomAlnum(6);
        }

        void send(byte[] payload) {
            if (closed) return;
            try {
                synchronized (writeLock) {
                    RdFrameCodec.writeFrame(socket.getOutputStream(), payload);
                }
            } catch (IOException e) {
                close();
            }
        }

        @Override
        public void run() {
            Log.i(TAG, "Client connected: " + socket.getRemoteSocketAddress());
            send(RdMessages.encodeHash(salt, challenge));
            try {
                InputStream in = socket.getInputStream();
                while (!closed && running.get()) {
                    byte[] raw = RdFrameCodec.readFrame(in);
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
                    boolean ok = checkPassword(msg.password);
                    if (!ok) {
                        // RustDesk clients only show the password prompt when the peer
                        // sends a MessageBox of type "input-password"; after the user
                        // types it the client re-sends LoginRequest with the hash of
                        // the typed password (same salt/challenge of this session).
                        boolean emptyAttempt = isEmptyPasswordHash(msg.password);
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
                    send(RdMessages.encodeLoginSuccess(encodedWidth, encodedHeight,
                            "Openterface-" + getLocalIpAddress()));
                    if (inputRouter != null) inputRouter.reset();
                    Log.i(TAG, "Login OK: " + clientInfo + ", VP8 decoding=" + msg.vp8DecodingSupported);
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
                    }
                    break;
                default:
                    break;
            }
        }

        private boolean checkPassword(byte[] received) {
            if (password.isEmpty()) {
                return received == null || received.length == 0;
            }
            if (received == null || received.length != 32) return false;
            try {
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                byte[] h1 = sha.digest((password + salt).getBytes(StandardCharsets.UTF_8));
                byte[] expected = sha.digest(concat(h1, challenge.getBytes(StandardCharsets.UTF_8)));
                boolean ok = MessageDigest.isEqual(expected, received);
                Log.i(TAG, "Auth check salt=" + salt + " challenge=" + challenge
                        + " got=" + hex(received) + " want=" + hex(expected) + " ok=" + ok);
                return ok;
            } catch (Exception e) {
                Log.e(TAG, "Password hash error", e);
                return false;
            }
        }

        private String hex(byte[] b) {
            if (b == null) return "null";
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format("%02x", x));
            return sb.toString();
        }

        /**
         * True when the client hashed an empty password (the hash RustDesk sends
         * when no password has been typed yet), i.e. this is the first attempt
         * and the client should be prompted instead of being rejected.
         */
        private boolean isEmptyPasswordHash(byte[] received) {
            if (received == null || received.length != 32) return true;
            try {
                MessageDigest sha = MessageDigest.getInstance("SHA-256");
                byte[] h1 = sha.digest(salt.getBytes(StandardCharsets.UTF_8));
                byte[] expected = sha.digest(concat(h1, challenge.getBytes(StandardCharsets.UTF_8)));
                return MessageDigest.isEqual(expected, received);
            } catch (Exception e) {
                return false;
            }
        }

        void close() {
            if (closed) return;
            closed = true;
            authorized = false;
            sessions.remove(this);
            try {
                socket.close();
            } catch (Exception ignored) {}
            Log.i(TAG, "Client disconnected: " + clientInfo);
            if (callback != null && !clientInfo.isEmpty()) {
                callback.onClientDisconnected(clientInfo);
            }
        }
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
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
