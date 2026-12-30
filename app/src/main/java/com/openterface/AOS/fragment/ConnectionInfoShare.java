package com.openterface.AOS.fragment;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

/**
 * Shared helpers that build copyable connection-info text for VNC, WebRTC and
 * RustDesk so a user can share connection details with someone else (chat,
 * email, etc). Keeping the text construction free of Android dependencies makes
 * the format unit-testable on the JVM.
 */
public final class ConnectionInfoShare {

    private ConnectionInfoShare() {
    }

    /** Pipe the given text to the system clipboard. Returns false when unavailable. */
    public static boolean copyToClipboard(Context ctx, String label, String text) {
        if (ctx == null || text == null || text.isEmpty()) return false;
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getApplicationContext()
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return false;
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Connection info for a VNC client: host:port plus the optional password. */
    public static String buildVncInfo(String ip, int port, String password) {
        StringBuilder sb = new StringBuilder();
        sb.append("Openterface VNC Server\n");
        sb.append("Address: ").append(ip).append(':').append(port).append('\n');
        if (password != null && !password.isEmpty()) {
            sb.append("Password: ").append(password);
        } else {
            sb.append("Password: (none)");
        }
        return sb.toString();
    }

    /** Connection info for the WebRTC browser URL (token included only when present). */
    public static String buildWebRtcInfo(String url, boolean hasToken) {
        StringBuilder sb = new StringBuilder();
        sb.append("Openterface WebRTC Server\n");
        sb.append("URL: ").append(url).append('\n');
        if (hasToken) {
            sb.append("Open this URL in a browser (Chrome / Edge / Safari) to connect. ")
                    .append("The link contains an access token - keep it private; ")
                    .append("use Refresh Token in the app to invalidate it.");
        } else {
            sb.append("Open this URL in a browser (Chrome / Edge / Safari) to connect. ")
                    .append("Start the WebRTC server in the app first.");
        }
        return sb.toString();
    }

    /**
     * Connection info for RustDesk. Direct mode shares the local address and
     * the current one-time password; relay mode also shares the RustDesk ID,
     * ID server and (when set) relay server / public key.
     */
    public static String buildRustDeskInfo(String ip, int port, String oneTimePassword,
            boolean relayMode, String deviceId, String idServer,
            String relayServer, String key) {
        StringBuilder sb = new StringBuilder();
        sb.append("Openterface RustDesk Server\n");
        sb.append("Address: ").append(ip).append(':').append(port).append('\n');
        if (relayMode) {
            if (deviceId != null && !deviceId.isEmpty()) {
                sb.append("RustDesk ID: ").append(deviceId).append('\n');
            }
            if (idServer != null && !idServer.isEmpty()) {
                sb.append("ID server: ").append(idServer).append('\n');
            }
            if (relayServer != null && !relayServer.isEmpty()) {
                sb.append("Relay server: ").append(relayServer).append('\n');
            }
            if (key != null && !key.isEmpty()) {
                sb.append("Key: ").append(key).append('\n');
            }
            sb.append("Add the ID server and Key in the RustDesk client, then connect using the RustDesk ID. ")
                    .append("Press \"Copy Link Info\" again after restarting the server.\n");
        }
        if (oneTimePassword != null && !oneTimePassword.isEmpty()) {
            sb.append("One-time password: ").append(oneTimePassword);
        } else {
            sb.append("One-time password: (shown in the app while the server is running)");
        }
        return sb.toString();
    }
}
