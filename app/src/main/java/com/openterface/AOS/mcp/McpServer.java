package com.openterface.AOS.mcp;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight MCP (Model Context Protocol) server running inside the Android app.
 *
 * Transport: HTTP on 0.0.0.0 (all interfaces) with a simple access token. Every
 * request must present the token via `?token=<token>`, `X-Openterface-Token` or
 * `Authorization: Bearer <token>`; requests without it get HTTP 401. The token is
 * logged on start and can be read via `adb logcat -s OP-MCP` or `device_status`.
 *  - GET  /sse                       MCP SSE transport (protocol 2024-11-05):
 *                                    emits `event: endpoint` with /messages?sessionId=..., then
 *                                    pushes each JSON-RPC response as `event: message`.
 *  - POST /messages?sessionId=...    accepts a JSON-RPC request, replies 202, pushes result via SSE.
 *  - POST /mcp                       convenience: direct JSON-RPC, response in the HTTP body.
 *                                    Handy for curl-based debugging.
 *
 * The server only implements the protocol; tool definitions and execution are
 * delegated to a {@link ToolHandler}.
 */
public class McpServer {
    private static final String TAG = "OP-MCP";

    public static final int DEFAULT_PORT = 18080;
    public static final String PROTOCOL_VERSION = "2024-11-05";
    public static final String SERVER_NAME = "openterface-android";
    public static final String SERVER_VERSION = "1.0.0";

    private static final String[] SUPPORTED_PROTOCOL_VERSIONS = {
            "2024-11-05", "2025-03-26", "2025-06-18"
    };
    private static final int MAX_SSE_SESSIONS = 8;
    private static final int MAX_BODY_BYTES = 4 * 1024 * 1024;
    private static final int MAX_LINE_BYTES = 16 * 1024;
    private static final String CRLF = "\r\n";

    public interface ToolHandler {
        JSONArray listTools();

        /** Returns a complete tools/call result envelope: {"content":[...],"isError":bool?}. */
        JSONObject callTool(String name, JSONObject arguments) throws Exception;
    }

    private static final class SseSession {
        final String id;
        final BlockingQueue<String> queue = new LinkedBlockingQueue<>();
        volatile boolean closed;

        SseSession(String id) {
            this.id = id;
        }
    }

    private static final class HttpRequest {
        String method;
        String path;
        Map<String, String> query = new HashMap<>();
        final Map<String, String> headers = new HashMap<>();
        byte[] body = new byte[0];

        String bodyString() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    private final int port;
    private final ToolHandler toolHandler;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Map<String, SseSession> sessions = new ConcurrentHashMap<>();
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile String accessToken = "";

    public McpServer(int port, String accessToken, ToolHandler toolHandler) {
        this.port = (port > 0 && port < 65536) ? port : DEFAULT_PORT;
        this.toolHandler = toolHandler;
        setAccessToken(accessToken);
    }

    /** Replace the access token. An empty/null token disables auth (not used by the app). */
    public void setAccessToken(String token) {
        this.accessToken = token == null ? "" : token.trim();
    }

    public String getAccessToken() {
        return accessToken;
    }

    public int getPort() {
        return port;
    }

    public boolean isRunning() {
        return running.get();
    }

    public int getActiveSessionCount() {
        return sessions.size();
    }

    /** Bind 0.0.0.0:port (all interfaces, token protected) and start accepting connections. Idempotent. */
    public synchronized boolean start() {
        if (running.get()) return true;
        try {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(port), 16);
            serverSocket = ss;
        } catch (IOException e) {
            Log.e(TAG, "Failed to bind 0.0.0.0:" + port + " - " + e);
            return false;
        }
        running.set(true);
        acceptThread = new Thread(this::acceptLoop, "mcp-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        Log.i(TAG, "MCP server listening on 0.0.0.0:" + port
                + " (GET /sse, POST /messages, POST /mcp) token="
                + (accessToken.isEmpty() ? "(auth disabled)" : accessToken));
        return true;
    }

    public synchronized void stop() {
        if (!running.getAndSet(false)) return;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
        }
        serverSocket = null;
        for (SseSession s : sessions.values()) {
            s.closed = true;
            s.queue.offer("");
        }
        sessions.clear();
        Log.i(TAG, "MCP server stopped");
    }

    private void acceptLoop() {
        while (running.get()) {
            try {
                final Socket socket = serverSocket.accept();
                Thread t = new Thread(() -> handleConnection(socket), "mcp-conn");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                if (running.get()) {
                    Log.w(TAG, "Accept failed: " + e);
                }
            }
        }
    }

    private void handleConnection(Socket socket) {
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(30000);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            HttpRequest req = readRequest(in, out);
            if (req == null) return;
            // SSE streams stay open for minutes; drop the read timeout for the write loop.
            socket.setSoTimeout(0);
            route(req, out);
        } catch (IOException e) {
            Log.d(TAG, "Connection closed: " + e.getMessage());
        } catch (Exception e) {
            Log.e(TAG, "Connection error", e);
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    // ---------------------------------------------------------------------
    // HTTP routing
    // ---------------------------------------------------------------------

    private void route(HttpRequest req, OutputStream out) throws IOException {
        if ("OPTIONS".equals(req.method)) {
            writeSimple(out, 204, "No Content", null, new byte[0],
                    "Access-Control-Allow-Origin: *" + CRLF
                            + "Access-Control-Allow-Methods: GET, POST, OPTIONS" + CRLF
                            + "Access-Control-Allow-Headers: Content-Type, Authorization, X-Openterface-Token" + CRLF);
            return;
        }
        if (!isAuthorized(req)) {
            Log.w(TAG, "Unauthorized " + req.method + " " + req.path);
            writeJson(out, 401, "Unauthorized",
                    errorJson(null, -32001,
                            "Missing or invalid MCP access token (pass ?token=..., X-Openterface-Token, or Authorization: Bearer)",
                            null),
                    "WWW-Authenticate: Bearer realm=\"openterface-mcp\"" + CRLF);
            return;
        }
        if ("GET".equals(req.method) && "/sse".equals(req.path)) {
            serveSse(out);
            return;
        }
        if ("POST".equals(req.method) && "/messages".equals(req.path)) {
            serveMessages(req, out);
            return;
        }
        if ("POST".equals(req.method)
                && ("/mcp".equals(req.path) || "/".equals(req.path) || "/rpc".equals(req.path))) {
            serveDirect(req, out);
            return;
        }
        if ("GET".equals(req.method) && "/".equals(req.path)) {
            String info = SERVER_NAME + " MCP server " + SERVER_VERSION
                    + "\nSSE: GET /sse?token=<token>\nMessages: POST /messages?sessionId=<id>&token=<token>\n"
                    + "Direct JSON-RPC: POST /mcp?token=<token>\nToken: ?token=, X-Openterface-Token, Authorization: Bearer\n";
            writeSimple(out, 200, "OK", "text/plain; charset=utf-8",
                    info.getBytes(StandardCharsets.UTF_8), null);
            return;
        }
        writeJson(out, 404, "Not Found",
                errorJson(null, -32601, "Unknown endpoint " + req.method + " " + req.path, null));
    }

    /**
     * Checks the configured access token against {@code ?token=}, the
     * {@code X-Openterface-Token} header or {@code Authorization: Bearer}.
     * An empty configured token disables auth for backwards compatibility.
     */
    private boolean isAuthorized(HttpRequest req) {
        String expected = accessToken;
        if (expected.isEmpty()) return true;
        String supplied = req.query.get("token");
        if (supplied == null || supplied.isEmpty()) {
            supplied = req.headers.get("x-openterface-token");
        }
        if (supplied == null || supplied.isEmpty()) {
            String auth = req.headers.get("authorization");
            if (auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)) {
                supplied = auth.substring(7).trim();
            }
        }
        if (supplied == null || supplied.isEmpty()) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }

    private void serveDirect(HttpRequest req, OutputStream out) throws IOException {
        String resp = processPayload(req.bodyString());
        if (resp == null) {
            writeSimple(out, 202, "Accepted", "application/json", new byte[0], null);
        } else {
            writeJson(out, 200, "OK", resp);
        }
    }

    private void serveMessages(HttpRequest req, OutputStream out) throws IOException {
        String sid = req.query.get("sessionId");
        final SseSession session = sid == null ? null : sessions.get(sid);
        if (session == null || session.closed) {
            writeJson(out, 404, "Not Found",
                    errorJson(null, -32000, "Unknown or expired MCP session: " + sid, null));
            return;
        }
        writeSimple(out, 202, "Accepted", "application/json", new byte[0], null);
        final String body = req.bodyString();
        Thread t = new Thread(() -> {
            try {
                String resp = processPayload(body);
                if (resp != null && !session.closed) {
                    session.queue.offer("event: message" + "\n" + "data: " + resp + "\n\n");
                }
            } catch (Throwable e) {
                Log.e(TAG, "Message processing failed", e);
            }
        }, "mcp-msg");
        t.setDaemon(true);
        t.start();
    }

    private void serveSse(OutputStream out) {
        if (sessions.size() >= MAX_SSE_SESSIONS) {
            try {
                writeJson(out, 503, "Service Unavailable",
                        errorJson(null, -32000, "Too many MCP sessions", null));
            } catch (IOException ignored) {
            }
            return;
        }
        final String id = UUID.randomUUID().toString();
        final SseSession session = new SseSession(id);
        sessions.put(id, session);
        Log.i(TAG, "SSE session opened: " + id);
        try {
            String headers = "HTTP/1.1 200 OK" + CRLF
                    + "Content-Type: text/event-stream; charset=utf-8" + CRLF
                    + "Cache-Control: no-cache" + CRLF
                    + "Connection: keep-alive" + CRLF
                    + "Transfer-Encoding: chunked" + CRLF
                    + CRLF;
            out.write(headers.getBytes(StandardCharsets.US_ASCII));
            String endpoint = "/messages?sessionId=" + id;
            if (!accessToken.isEmpty()) {
                // Carry the token in the endpoint URL so SSE clients that simply POST
                // to the advertised endpoint are authenticated without extra headers.
                endpoint += "&token=" + URLEncoder.encode(accessToken, "UTF-8");
            }
            writeChunk(out, "event: endpoint" + "\n" + "data: " + endpoint + "\n\n");
            out.flush();
            while (running.get() && !session.closed) {
                String frame;
                try {
                    frame = session.queue.poll(15, TimeUnit.SECONDS);
                } catch (InterruptedException ie) {
                    break;
                }
                if (session.closed) break;
                if (frame == null) frame = ": keepalive\n\n";
                if (frame.isEmpty()) continue;
                writeChunk(out, frame);
                out.flush();
            }
        } catch (IOException e) {
            Log.d(TAG, "SSE session closed: " + e.getMessage());
        } finally {
            session.closed = true;
            sessions.remove(id);
            Log.i(TAG, "SSE session ended: " + id);
        }
    }

    private static void writeChunk(OutputStream out, String text) throws IOException {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        out.write((Integer.toHexString(data.length) + CRLF).getBytes(StandardCharsets.US_ASCII));
        out.write(data);
        out.write(CRLF.getBytes(StandardCharsets.US_ASCII));
    }

    private static void writeJson(OutputStream out, int code, String reason, String json) throws IOException {
        writeJson(out, code, reason, json, null);
    }

    private static void writeJson(OutputStream out, int code, String reason, String json,
                                  String extraHeaders) throws IOException {
        writeSimple(out, code, reason, "application/json; charset=utf-8",
                json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8), extraHeaders);
    }

    private static void writeSimple(OutputStream out, int code, String reason, String contentType,
                                    byte[] body, String extraHeaders) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append(CRLF);
        if (contentType != null) sb.append("Content-Type: ").append(contentType).append(CRLF);
        sb.append("Content-Length: ").append(body.length).append(CRLF);
        sb.append("Cache-Control: no-store").append(CRLF);
        sb.append("Connection: close").append(CRLF);
        if (extraHeaders != null) sb.append(extraHeaders);
        sb.append(CRLF);
        out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
        if (body.length > 0) out.write(body);
        out.flush();
    }

    // ---------------------------------------------------------------------
    // HTTP request parsing
    // ---------------------------------------------------------------------

    private static HttpRequest readRequest(InputStream in, OutputStream out) throws IOException {
        String requestLine = readLine(in);
        if (requestLine == null || requestLine.isEmpty()) return null;
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) throw new IOException("Bad request line: " + requestLine);
        HttpRequest req = new HttpRequest();
        req.method = parts[0].toUpperCase(Locale.US);
        String target = parts[1];
        int q = target.indexOf('?');
        if (q >= 0) {
            req.path = target.substring(0, q);
            req.query = parseQuery(target.substring(q + 1));
        } else {
            req.path = target;
        }
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int c = line.indexOf(':');
            if (c > 0) {
                String k = line.substring(0, c).trim().toLowerCase(Locale.US);
                String v = line.substring(c + 1).trim();
                String prev = req.headers.get(k);
                req.headers.put(k, prev == null ? v : prev + ", " + v);
            }
        }
        String expect = req.headers.get("expect");
        if (expect != null && expect.toLowerCase(Locale.US).contains("100-continue")) {
            out.write(("HTTP/1.1 100 Continue" + CRLF + CRLF).getBytes(StandardCharsets.US_ASCII));
            out.flush();
        }
        String te = req.headers.get("transfer-encoding");
        if (te != null && te.toLowerCase(Locale.US).contains("chunked")) {
            req.body = readChunkedBody(in);
        } else {
            String cl = req.headers.get("content-length");
            if (cl != null) {
                long len;
                try {
                    len = Long.parseLong(cl.trim());
                } catch (NumberFormatException e) {
                    throw new IOException("Bad Content-Length: " + cl);
                }
                if (len > MAX_BODY_BYTES) throw new IOException("Body too large");
                if (len > 0) req.body = readFully(in, (int) len);
            }
        }
        return req;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        boolean sawAnything = false;
        while ((b = in.read()) != -1) {
            sawAnything = true;
            if (b == '\n') break;
            buf.write(b);
            if (buf.size() > MAX_LINE_BYTES) throw new IOException("Line too long");
        }
        if (!sawAnything) return null;
        if (b == -1 && buf.size() == 0) return null;
        String s = new String(buf.toByteArray(), StandardCharsets.ISO_8859_1);
        if (s.endsWith("\r")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static byte[] readFully(InputStream in, int len) throws IOException {
        byte[] data = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(data, off, len - off);
            if (n < 0) throw new IOException("Unexpected EOF");
            off += n;
        }
        return data;
    }

    private static byte[] readChunkedBody(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        while (true) {
            String sizeLine = readLine(in);
            if (sizeLine == null) break;
            int semi = sizeLine.indexOf(';');
            String hex = (semi >= 0 ? sizeLine.substring(0, semi) : sizeLine).trim();
            if (hex.isEmpty()) continue;
            int size;
            try {
                size = Integer.parseInt(hex, 16);
            } catch (NumberFormatException e) {
                throw new IOException("Bad chunk size: " + sizeLine);
            }
            if (size == 0) {
                // consume trailer headers until empty line
                while (true) {
                    String t = readLine(in);
                    if (t == null || t.isEmpty()) break;
                }
                break;
            }
            if (bos.size() + size > MAX_BODY_BYTES) throw new IOException("Body too large");
            byte[] chunk = readFully(in, size);
            bos.write(chunk, 0, size);
            readLine(in); // trailing CRLF after chunk data
        }
        return bos.toByteArray();
    }

    private static Map<String, String> parseQuery(String q) {
        Map<String, String> m = new HashMap<>();
        if (q == null || q.isEmpty()) return m;
        for (String kv : q.split("&")) {
            if (kv.isEmpty()) continue;
            int i = kv.indexOf('=');
            String k = i < 0 ? kv : kv.substring(0, i);
            String v = i < 0 ? "" : kv.substring(i + 1);
            try {
                m.put(URLDecoder.decode(k, "UTF-8"), URLDecoder.decode(v, "UTF-8"));
            } catch (Exception e) {
                m.put(k, v);
            }
        }
        return m;
    }

    // ---------------------------------------------------------------------
    // JSON-RPC 2.0 / MCP protocol
    // ---------------------------------------------------------------------

    private String processPayload(String body) {
        if (body == null) return errorJson(null, -32700, "Parse error", null);
        String trimmed = body.trim();
        if (trimmed.isEmpty()) return errorJson(null, -32700, "Parse error: empty body", null);
        try {
            if (trimmed.startsWith("[")) {
                JSONArray arr = new JSONArray(trimmed);
                JSONArray out = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject item = arr.optJSONObject(i);
                    if (item == null) continue;
                    String r = processSingle(item);
                    if (r != null) out.put(new JSONObject(r));
                }
                return out.length() == 0 ? null : out.toString();
            }
            return processSingle(new JSONObject(trimmed));
        } catch (JSONException e) {
            return errorJson(null, -32700, "Parse error: " + e.getMessage(), null);
        }
    }

    /** Returns the JSON-RPC response string, or null for notifications. */
    private String processSingle(JSONObject req) {
        boolean hasId = req.has("id") && !req.isNull("id");
        Object id = hasId ? req.opt("id") : null;
        String method = req.optString("method", "");
        JSONObject params = req.optJSONObject("params");
        if (params == null) params = new JSONObject();
        if (!hasId) {
            // Notifications (notifications/initialized, notifications/cancelled, ...) need no reply.
            Log.d(TAG, "Notification: " + method);
            return null;
        }
        try {
            JSONObject result;
            switch (method) {
                case "initialize":
                    result = buildInitializeResult(params);
                    break;
                case "ping":
                    result = new JSONObject();
                    break;
                case "tools/list":
                    result = new JSONObject();
                    JSONArray tools = toolHandler != null ? toolHandler.listTools() : null;
                    result.put("tools", tools != null ? tools : new JSONArray());
                    break;
                case "tools/call":
                    result = handleToolsCall(params);
                    break;
                case "resources/list":
                    result = new JSONObject().put("resources", new JSONArray());
                    break;
                case "prompts/list":
                    result = new JSONObject().put("prompts", new JSONArray());
                    break;
                case "logging/setLevel":
                    result = new JSONObject();
                    break;
                default:
                    return errorJson(id, -32601, "Method not found: " + method, null);
            }
            JSONObject resp = new JSONObject();
            resp.put("jsonrpc", "2.0");
            resp.put("id", id);
            resp.put("result", result);
            return resp.toString();
        } catch (Throwable e) {
            Log.e(TAG, "Error processing " + method, e);
            return errorJson(id, -32603, "Internal error: " + e, null);
        }
    }

    private JSONObject handleToolsCall(JSONObject params) {
        String name = params.optString("name", "");
        JSONObject args = params.optJSONObject("arguments");
        if (args == null) args = new JSONObject();
        Log.i(TAG, "tools/call " + name + " args=" + args);
        JSONObject result;
        try {
            result = toolHandler.callTool(name, args);
            if (result == null) result = textResult("(no result)");
        } catch (Throwable t) {
            Log.e(TAG, "Tool '" + name + "' failed", t);
            result = errorResult("Tool '" + name + "' failed: " + t);
        }
        return result;
    }

    private static JSONObject buildInitializeResult(JSONObject params) throws JSONException {
        String requested = params.optString("protocolVersion", "");
        String version = PROTOCOL_VERSION;
        for (String v : SUPPORTED_PROTOCOL_VERSIONS) {
            if (v.equals(requested)) {
                version = v;
                break;
            }
        }
        JSONObject result = new JSONObject();
        result.put("protocolVersion", version);
        result.put("capabilities", new JSONObject().put("tools", new JSONObject()));
        result.put("serverInfo", new JSONObject()
                .put("name", SERVER_NAME)
                .put("version", SERVER_VERSION));
        result.put("instructions",
                "Openterface Android KVM host app. Controls the phone-side VNC/RustDesk/WebRTC streaming "
                        + "servers, camera preview state, app UI and logs. The server listens on all "
                        + "interfaces (port 18080) and requires the access token via ?token=, "
                        + "X-Openterface-Token or Authorization: Bearer.");
        return result;
    }

    private static String errorJson(Object id, int code, String message, JSONObject data) {
        try {
            JSONObject err = new JSONObject();
            err.put("code", code);
            err.put("message", message == null ? "" : message);
            if (data != null) err.put("data", data);
            JSONObject resp = new JSONObject();
            resp.put("jsonrpc", "2.0");
            resp.put("id", id == null ? JSONObject.NULL : id);
            resp.put("error", err);
            return resp.toString();
        } catch (JSONException e) {
            return "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32603,\"message\":\"error encoding\"}}";
        }
    }

    // ---------------------------------------------------------------------
    // Tool result helpers
    // ---------------------------------------------------------------------

    public static JSONObject textResult(String text) {
        JSONObject r = new JSONObject();
        try {
            r.put("content", new JSONArray().put(
                    new JSONObject().put("type", "text").put("text", text == null ? "" : text)));
        } catch (JSONException ignored) {
        }
        return r;
    }

    public static JSONObject errorResult(String text) {
        JSONObject r = textResult(text);
        try {
            r.put("isError", true);
        } catch (JSONException ignored) {
        }
        return r;
    }

    public static JSONObject imageResult(String base64, String mimeType, String caption) {
        JSONObject r = new JSONObject();
        try {
            JSONArray content = new JSONArray();
            content.put(new JSONObject()
                    .put("type", "image")
                    .put("data", base64)
                    .put("mimeType", mimeType));
            if (caption != null && !caption.isEmpty()) {
                content.put(new JSONObject().put("type", "text").put("text", caption));
            }
            r.put("content", content);
        } catch (JSONException ignored) {
        }
        return r;
    }
}
