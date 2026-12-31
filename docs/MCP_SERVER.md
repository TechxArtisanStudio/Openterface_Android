# In-app MCP Server (test control)

The Android app runs a small MCP (Model Context Protocol) server on loopback so an
agent / test script can inspect and drive the app without touch coordinates or
`adb shell` commands.

## Enabling

- **Debug builds**: started automatically in `MainActivity.onCreate()` on
  `127.0.0.1:18080` (lightweight raw-socket HTTP server, no extra dependency).
- **Other builds**: start it with a broadcast (port optional, default 18080):
  ```
  adb shell am broadcast -a com.openterface.AOS.DEBUG_MCP_START --ei port 18080
  adb shell am broadcast -a com.openterface.AOS.DEBUG_MCP_STOP
  ```
  Note: on Android 13+ the debug receiver is registered `RECEIVER_NOT_EXPORTED`,
  so shell broadcasts are only delivered on older platforms (tested on Android 7.1).

## Connecting

The server binds `127.0.0.1` on the phone only. Forward it over adb:

```
adb forward tcp:18080 tcp:18080
```

- MCP SSE transport (what MCP clients expect): `http://127.0.0.1:18080/sse`
  - `GET /sse` emits `event: endpoint` with `/messages?sessionId=<uuid>`; responses
    are pushed back as `event: message`.
- Direct JSON-RPC (handy for curl/debugging): `POST http://127.0.0.1:18080/mcp`
  with the JSON-RPC body and read the response from the HTTP body.

```
curl -s -X POST http://127.0.0.1:18080/mcp -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"device_status","arguments":{}}}'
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
