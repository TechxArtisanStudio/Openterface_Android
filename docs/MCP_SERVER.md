# In-app MCP Server (test control)

The Android app runs a small MCP (Model Context Protocol) server on port 18080 so
an agent / test script can inspect and drive the app without touch coordinates or
`adb shell` commands.

## Enabling

- **In-app settings UI** (recommended): open **Settings → Remote Access → MCP Server**
  (portrait), or tap **MCP Server** under the **Remote Access** group of the landscape
  main menu. The dialog shows the running state, device IP, port, SSE endpoint and access token,
  and lets you start/stop the server, change the port, toggle "Auto-start with app",
  copy the connection info, or regenerate the token.
- **Debug builds**: started automatically in `MainActivity.onCreate()` on
  `0.0.0.0:18080` unless auto-start was turned off (lightweight raw-socket HTTP
  server, no extra dependency).
- **Other builds**: start it with a broadcast (port optional, default 18080):
  ```
  adb shell am broadcast -a com.openterface.AOS.DEBUG_MCP_START --ei port 18080
  adb shell am broadcast -a com.openterface.AOS.DEBUG_MCP_STOP
  ```
  Note: on Android 13+ the debug receiver is registered `RECEIVER_NOT_EXPORTED`,
  so shell broadcasts are only delivered on older platforms (tested on Android 7.1).

## Connecting

The server listens on **all interfaces** (`0.0.0.0:18080`, IPv4/IPv6) and requires
an access token. The token is generated once (32 hex chars), persisted in the app's
`mcp_prefs` SharedPreferences and logged on every start:

```
adb logcat -d -s OP-MCP:* | tail -1     # "MCP server started ... token=<token>"
```

It is also shown in the **Settings → Remote Access → MCP Server** dialog
(with a copy button and "Regenerate Token"), and exposed as `mcp.token` in
`device_status`. Regenerating rotates it immediately; old tokens get HTTP 401.

Every request must carry the token, via any of:

- query parameter: `?token=<token>`
- header `X-Openterface-Token: <token>`
- header `Authorization: Bearer <token>`

Requests without a valid token get HTTP `401` with a JSON-RPC error
(`-32001`). `OPTIONS` preflight is unauthenticated.

Endpoints (substitute the phone's IP, e.g. `192.168.100.119`):

- MCP SSE transport (what MCP clients expect):
  `http://192.168.100.119:18080/sse?token=<token>`
  - `GET /sse` emits `event: endpoint` with `/messages?sessionId=<uuid>&token=<token>`
    (the advertised endpoint already includes the token); responses are pushed back
    as `event: message`.
- Direct JSON-RPC (handy for curl/debugging):
  `POST http://192.168.100.119:18080/mcp?token=<token>` with the JSON-RPC body and
  read the response from the HTTP body.

`adb forward tcp:18080 tcp:18080` still works if you prefer loopback on the host
(`http://127.0.0.1:18080/...`); the token is still required.

```
TOKEN=<token>
curl -s -X POST "http://192.168.100.119:18080/mcp?token=$TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"device_status","arguments":{}}}'
# or: -H "X-Openterface-Token: $TOKEN"  /  -H "Authorization: Bearer $TOKEN"
```

## Tools

| Tool | Purpose |
| --- | --- |
| `device_status` | Snapshot: camera connected / preview size / last `preview stats` (fps) line, orientation, MCP info, all server states. |
| `server_status` | Per-server detail (`server`: `all`/`vnc`/`rustdesk`/`webrtc`): running, port, password / one-time password / token, clients, negotiated codec, bitrate, resolution, relay state. |
| `server_start` | Start a server and wire camera frame capture into it. Args: `server` (required), plus overrides `port`, `password`, `width`, `height`, `fps`, `encoding`, `quality`, `compress`, `gop`, `relay`, `id_server`, `relay_server`, `key`, `device_id`, `stun`, `stop_others` (default `true`; stops other servers first and restarts the target if already running). |
| `server_stop` | Stop `vnc`, `rustdesk`, `webrtc` or `all` (stops frame capture too). |
| `preview_snapshot` | JPEG of the current UVC preview (what the phone shows for the target). Args: `max_dim` (default 1280), `quality` (default 70). |
| `ui_dump` | Visible UI elements of the activity + open dialogs: id, class, text/hint/value, clickable/disabled/checked, bounds. |
| `ui_click` | Click a control by `id` or visible `text` (exact match preferred, substring fallback unless `exact: true`). Walks up to the clickable ancestor. |
| `dialog_open` | Open a settings dialog: `vnc`, `rustdesk`, `webrtc`. |
| `dialog_close` | Dismiss all open `DialogFragment`s. |
| `get_logs` | Recent app-process logcat lines (`lines`, `contains`, `tag`). App UID can read its own logs, including `UVCPreview preview stats`. |

## Example: fast codec / server test loop

1. `server_start {"server":"rustdesk","gop":2,"quality":4}` -> response contains
   `server.temporaryPassword`, `server.port`.
2. Connect a client from the desktop, then poll
   `server_status {"server":"rustdesk"}` -> `clientCount`, `activeCodec`,
   `activeBitrate`, `activeQuality`.
3. `get_logs {"tag":"OP-RUSTDESK","lines":80}` for encoder / negotiation detail.
4. `preview_snapshot` to confirm the camera pipeline still delivers frames.
5. `server_stop {"server":"all"}`.
