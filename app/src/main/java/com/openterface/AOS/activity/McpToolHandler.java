package com.openterface.AOS.activity;

import android.os.Looper;
import android.util.Log;

import com.openterface.AOS.mcp.McpServer;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Tool definitions and execution for the in-app MCP server.
 *
 * Lives in the same package as {@link MainActivity} so it can call the
 * package-private mcp* methods on the activity. Everything that touches UI or
 * server services is executed on the main thread via {@link #callOnUi}.
 */
public class McpToolHandler implements McpServer.ToolHandler {
    private static final String TAG = "OP-MCP";
    private final MainActivity activity;

    public McpToolHandler(MainActivity activity) {
        this.activity = activity;
    }

    @Override
    public JSONArray listTools() {
        return buildToolDefs();
    }

    @Override
    public JSONObject callTool(String name, JSONObject args) throws Exception {
        if (activity == null || activity.isDestroyed() || activity.isFinishing()) {
            return McpServer.errorResult("Openterface app activity is not available (destroyed or finishing)");
        }
        switch (name) {
            case "device_status": {
                JSONObject r = callOnUi(() -> activity.mcpGetStatus(), 8000);
                if (r != null && r.optBoolean("ok", true)) {
                    try {
                        String stats = lastPreviewStats();
                        if (stats != null) r.put("lastPreviewStats", stats);
                    } catch (Exception ignored) {
                    }
                }
                return wrap(r);
            }
            case "server_status": {
                String server = args.optString("server", "all");
                return wrap(callOnUi(() -> activity.mcpServerStatus(server), 8000));
            }
            case "server_start": {
                String server = args.optString("server", "");
                if (server.isEmpty()) {
                    return McpServer.errorResult("Missing required argument: server (vnc|rustdesk|webrtc)");
                }
                return wrap(callOnUi(() -> activity.mcpStartServer(server, args), 20000));
            }
            case "server_stop": {
                String server = args.optString("server", "all");
                return wrap(callOnUi(() -> activity.mcpStopServer(server), 12000));
            }
            case "preview_snapshot": {
                int maxDim = args.optInt("max_dim", 1280);
                int quality = args.optInt("quality", 70);
                JSONObject r = callOnUi(() -> activity.mcpPreviewSnapshot(maxDim, quality), 12000);
                if (r == null) return McpServer.errorResult("No result from preview snapshot");
                if (!r.optBoolean("ok", false)) return wrap(r);
                String b64 = r.optString("base64", "");
                r.remove("base64");
                return McpServer.imageResult(b64, "image/jpeg", r.toString());
            }
            case "ui_dump": {
                JSONObject r = callOnUi(() -> activity.mcpUiDump(), 8000);
                if (r == null) return McpServer.errorResult("No result from ui_dump");
                if (!r.optBoolean("ok", false)) return wrap(r);
                String text = r.optString("text", "");
                return McpServer.textResult(text.isEmpty() ? "(no visible UI elements)" : text);
            }
            case "ui_click": {
                String id = args.optString("id", "");
                String text = args.optString("text", "");
                boolean exact = args.optBoolean("exact", false);
                return wrap(callOnUi(() -> activity.mcpUiClick(id, text, exact), 8000));
            }
            case "dialog_open": {
                String dialog = args.optString("dialog", "");
                if (dialog.isEmpty()) {
                    return McpServer.errorResult("Missing required argument: dialog (vnc|rustdesk|webrtc)");
                }
                return wrap(callOnUi(() -> activity.mcpOpenDialog(dialog), 8000));
            }
            case "dialog_close": {
                return wrap(callOnUi(() -> activity.mcpCloseDialogs(), 8000));
            }
            case "get_logs": {
                return getLogs(args);
            }
            default:
                return McpServer.errorResult("Unknown tool: " + name);
        }
    }

    // ---------------------------------------------------------------------
    // Threading helpers
    // ---------------------------------------------------------------------

    private <T> T callOnUi(Callable<T> task, long timeoutMs) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return task.call();
        }
        FutureTask<T> ft = new FutureTask<>(task);
        activity.runOnUiThread(ft);
        try {
            return ft.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new Exception("Timed out after " + timeoutMs + " ms waiting for the app main thread");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            throw new Exception("Main thread task failed: " + cause);
        }
    }

    private static JSONObject wrap(JSONObject raw) {
        if (raw == null) return McpServer.errorResult("Operation returned no result (activity likely finishing)");
        boolean ok = raw.optBoolean("ok", true);
        String text;
        try {
            text = raw.toString(2);
        } catch (JSONException e) {
            text = raw.toString();
        }
        return ok ? McpServer.textResult(text) : McpServer.errorResult(text);
    }

    // ---------------------------------------------------------------------
    // Logs
    // ---------------------------------------------------------------------

    private static String runLogcat(int tailLines) throws Exception {
        Process p = Runtime.getRuntime().exec(new String[]{
                "logcat", "-d", "-v", "time", "-t", String.valueOf(tailLines)
        });
        InputStream is = p.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = is.read(buf)) > 0) {
            bos.write(buf, 0, n);
            if (bos.size() > 4 * 1024 * 1024) break;
        }
        try {
            // Note: Process.waitFor(long, TimeUnit) requires API 26; we already read
            // until EOF above, so the process has exited (or is about to).
            p.waitFor();
            is.close();
        } catch (InterruptedException ignored) {
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String lastPreviewStats() {
        try {
            String raw = runLogcat(400);
            String[] lines = raw.split("\n");
            for (int i = lines.length - 1; i >= 0; i--) {
                int idx = lines[i].indexOf("preview stats");
                if (idx >= 0) return lines[i].substring(idx).trim();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private JSONObject getLogs(JSONObject args) {
        int lines = args.optInt("lines", 100);
        if (lines < 1) lines = 1;
        if (lines > 1000) lines = 1000;
        String contains = args.optString("contains", null);
        String tag = args.optString("tag", null);
        int bufLines = Math.min(8000, Math.max(400, lines * 8));
        try {
            String raw = runLogcat(bufLines);
            String[] all = raw.split("\n");
            List<String> matched = new ArrayList<>();
            String needle = (contains == null || contains.isEmpty()) ? null : contains.toLowerCase();
            for (String line : all) {
                if (tag != null && !tag.isEmpty() && !line.contains(tag)) continue;
                if (needle != null && !line.toLowerCase().contains(needle)) continue;
                matched.add(line);
            }
            if (matched.isEmpty()) {
                return McpServer.textResult("(no matching log lines; tag=" + tag + " contains=" + contains + ")");
            }
            int from = Math.max(0, matched.size() - lines);
            StringBuilder sb = new StringBuilder();
            for (int i = from; i < matched.size(); i++) {
                sb.append(matched.get(i)).append('\n');
            }
            return McpServer.textResult(sb.toString());
        } catch (Exception e) {
            Log.e(TAG, "get_logs failed", e);
            return McpServer.errorResult("Failed to read logs: " + e);
        }
    }

    // ---------------------------------------------------------------------
    // Tool schema definitions
    // ---------------------------------------------------------------------

    private static JSONObject prop(String type, String description) {
        try {
            return new JSONObject().put("type", type).put("description", description);
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    private static JSONObject enumProp(String description, String... values) {
        try {
            JSONArray arr = new JSONArray();
            for (String v : values) arr.put(v);
            return new JSONObject().put("type", "string").put("description", description).put("enum", arr);
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    private static JSONObject tool(String name, String description, JSONObject properties, String... required) {
        try {
            JSONObject schema = new JSONObject();
            schema.put("type", "object");
            schema.put("properties", properties == null ? new JSONObject() : properties);
            if (required != null && required.length > 0) {
                JSONArray req = new JSONArray();
                for (String r : required) req.put(r);
                schema.put("required", req);
            }
            return new JSONObject()
                    .put("name", name)
                    .put("description", description)
                    .put("inputSchema", schema);
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    private static JSONArray buildToolDefs() {
        JSONArray tools = new JSONArray();
        try {
            tools.put(tool("device_status",
                    "Snapshot of the Openterface Android app: camera connected/preview state, UI orientation, "
                            + "MCP server info and VNC/RustDesk/WebRTC server status. Also includes lastPreviewStats "
                            + "(the most recent UVC preview fps line).",
                    new JSONObject()));

            tools.put(tool("server_status",
                    "Detailed status of one or all streaming servers: running state, port, password/token, "
                            + "connected clients, negotiated codec, bitrate, resolution, relay state.",
                    new JSONObject().put("server", enumProp("Which server to report (default all).", "all", "vnc", "rustdesk", "webrtc"))));

            JSONObject startProps = new JSONObject();
            startProps.put("server", enumProp("Server to start.", "vnc", "rustdesk", "webrtc"));
            startProps.put("port", prop("integer", "Listen port (defaults: vnc 5900/config, rustdesk 21118, webrtc 8080/config)."));
            startProps.put("password", prop("string", "VNC password or RustDesk permanent password (empty for RustDesk = one-time password only)."));
            startProps.put("width", prop("integer", "Capture width; default = current camera preview size."));
            startProps.put("height", prop("integer", "Capture height; default = current camera preview size."));
            startProps.put("fps", prop("integer", "Capture/encode fps (RustDesk/WebRTC; default 30 / config)."));
            startProps.put("encoding", prop("integer", "VNC encoding: -1 auto, 5 hextile, 6 zlib, 7 tight, 16 zrle (default from config)."));
            startProps.put("quality", prop("integer", "VNC JPEG quality (-1 auto, 0-100) or RustDesk quality (2 low, 3 balanced, 4 best)."));
            startProps.put("compress", prop("integer", "VNC compression level: -1 auto, 1 fast, 2 medium, 3 max."));
            startProps.put("gop", prop("integer", "RustDesk GOP seconds (1-10, default 3)."));
            startProps.put("relay", prop("boolean", "RustDesk relay mode (requires id_server)."));
            startProps.put("id_server", prop("string", "RustDesk relay ID server address."));
            startProps.put("relay_server", prop("string", "RustDesk relay server address."));
            startProps.put("key", prop("string", "RustDesk relay key."));
            startProps.put("device_id", prop("string", "RustDesk relay device id."));
            startProps.put("stun", prop("string", "WebRTC STUN server (default from config)."));
            startProps.put("stop_others", prop("boolean", "Stop other streaming servers first (default true; camera frame callback is exclusive)."));
            tools.put(tool("server_start",
                    "Start a screen-streaming server on the phone and wire camera frame capture into it. "
                            + "Stops other streaming servers by default and restarts the target server if already running. "
                            + "Returns the running server status incl. password/token/connection URL.",
                    startProps, "server"));

            tools.put(tool("server_stop",
                    "Stop one or all streaming servers (stops frame capture as well).",
                    new JSONObject().put("server", enumProp("Which server to stop (default all).", "all", "vnc", "rustdesk", "webrtc"))));

            JSONObject snapProps = new JSONObject();
            snapProps.put("max_dim", prop("integer", "Max width/height of the returned JPEG (default 1280; 0 = full size)."));
            snapProps.put("quality", prop("integer", "JPEG quality 1-100 (default 70)."));
            tools.put(tool("preview_snapshot",
                    "Capture the current UVC preview image (what the phone sees on the target screen) as a JPEG. "
                            + "Verifies video capture end-to-end without any remote client.",
                    snapProps));

            tools.put(tool("ui_dump",
                    "Dump visible UI elements (id, class, text, clickable, bounds) of the app screen including open dialogs.",
                    new JSONObject()));

            JSONObject clickProps = new JSONObject();
            clickProps.put("id", prop("string", "Resource id entry name, e.g. btn_start."));
            clickProps.put("text", prop("string", "Visible text to match (exact match preferred)."));
            clickProps.put("exact", prop("boolean", "Require exact text match (default false: substring fallback)."));
            tools.put(tool("ui_click",
                    "Click a UI control by resource id or visible text without using touch coordinates.",
                    clickProps));

            tools.put(tool("dialog_open",
                    "Open an app settings dialog fragment.",
                    new JSONObject().put("dialog", enumProp("Dialog to open.", "vnc", "rustdesk", "webrtc")),
                    "dialog"));

            tools.put(tool("dialog_close",
                    "Dismiss all open dialog fragments.",
                    new JSONObject()));

            JSONObject logProps = new JSONObject();
            logProps.put("lines", prop("integer", "Max lines to return from the end (default 100, max 1000)."));
            logProps.put("contains", prop("string", "Only return lines containing this substring (case-insensitive)."));
            logProps.put("tag", prop("string", "Only return lines containing this tag, e.g. OP-RUSTDESK."));
            tools.put(tool("get_logs",
                    "Read recent logcat lines of the app process (own UID only: OP-* tags, UVCPreview preview stats, etc.).",
                    logProps));
        } catch (JSONException e) {
            Log.e(TAG, "Failed to build tool definitions", e);
        }
        return tools;
    }
}
