package com.openterface.AOS.fragment;

import android.app.Dialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;

import com.openterface.AOS.R;

import java.util.List;

/**
 * Settings dialog for the in-app MCP (Model Context Protocol) test-control server.
 * Lets the user start/stop the server, change its port, auto-start preference and
 * inspect / rotate the access token and connection URL.
 */
public class McpDialogFragment extends DialogFragment {
    private static final String TAG = "OP-MCP";

    public interface Listener {
        boolean isMcpRunning();
        int getMcpRunningPort();
        int getMcpSessionCount();
        String getMcpToken();
        List<String> getMcpDeviceIps();
        boolean isMcpAutoStart();
        void setMcpAutoStart(boolean enabled);
        boolean startMcp(int port);
        void stopMcp();
        String regenerateMcpToken();
    }

    private Listener listener;

    private TextView tvStatus;
    private TextView tvIpAddress;
    private TextView tvSseUrl;
    private TextView tvToken;
    private EditText etPort;
    private SwitchCompat swAutoStart;
    private Button btnStart;
    private Button btnStop;
    private Button btnCopy;
    private Button btnRegenerate;

    private final Handler statusHandler = new Handler(Looper.getMainLooper());
    private final Runnable statusPoller = new Runnable() {
        @Override
        public void run() {
            if (isAdded() && getDialog() != null && getDialog().isShowing()) {
                updateUI();
                statusHandler.postDelayed(this, 1000);
            }
        }
    };

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        View view = getLayoutInflater().inflate(R.layout.dialog_mcp_settings, null);

        tvStatus = view.findViewById(R.id.mcp_status_text);
        tvIpAddress = view.findViewById(R.id.mcp_ip_address);
        tvSseUrl = view.findViewById(R.id.mcp_sse_url);
        tvToken = view.findViewById(R.id.mcp_token_text);
        etPort = view.findViewById(R.id.mcp_port_input);
        swAutoStart = view.findViewById(R.id.mcp_auto_start);
        btnStart = view.findViewById(R.id.mcp_start_button);
        btnStop = view.findViewById(R.id.mcp_stop_button);
        btnCopy = view.findViewById(R.id.mcp_copy_link_button);
        btnRegenerate = view.findViewById(R.id.mcp_regenerate_token_button);

        loadSettings();

        swAutoStart.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (listener != null) listener.setMcpAutoStart(isChecked);
        });
        btnStart.setOnClickListener(v -> startServer());
        btnStop.setOnClickListener(v -> stopServer());
        btnCopy.setOnClickListener(v -> copyConnectionInfo());
        btnRegenerate.setOnClickListener(v -> confirmRegenerateToken());

        updateUI();

        AlertDialog.Builder builder = new AlertDialog.Builder(requireActivity());
        builder.setTitle(R.string.mcp_server);
        builder.setView(view);
        builder.setPositiveButton(R.string.close, (dialog, which) -> dismiss());
        return builder.create();
    }

    @Override
    public void onStart() {
        super.onStart();
        // Constrain dialog width to fit portrait-mode screens (same as WebRTC dialog).
        Dialog dialog = getDialog();
        if (dialog != null) {
            Window window = dialog.getWindow();
            if (window != null) {
                DisplayMetrics metrics = getResources().getDisplayMetrics();
                int screenWidth = metrics.widthPixels;
                int maxWidth = (int) (screenWidth * 0.92f);
                WindowManager.LayoutParams params = window.getAttributes();
                params.width = maxWidth;
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                window.setAttributes(params);
            }
        }
        statusHandler.removeCallbacks(statusPoller);
        statusHandler.post(statusPoller);
    }

    @Override
    public void onStop() {
        super.onStop();
        statusHandler.removeCallbacks(statusPoller);
    }

    private void loadSettings() {
        if (listener == null) return;
        etPort.setText(String.valueOf(listener.getMcpRunningPort()));
        swAutoStart.setChecked(listener.isMcpAutoStart());
    }

    private int readPort() {
        try {
            int parsed = Integer.parseInt(etPort.getText().toString().trim());
            if (parsed > 0 && parsed < 65536) return parsed;
        } catch (NumberFormatException ignored) {
        }
        return -1;
    }

    private String buildSseUrl() {
        if (listener == null) return "";
        List<String> ips = listener.getMcpDeviceIps();
        String host = (ips != null && !ips.isEmpty()) ? ips.get(0) : "127.0.0.1";
        int port = readPort();
        if (port < 0) port = listener.getMcpRunningPort();
        String token = listener.getMcpToken();
        return "http://" + host + ":" + port + "/sse?token=" + token;
    }

    private void updateUI() {
        if (listener == null || tvStatus == null) return;

        boolean running = listener.isMcpRunning();
        int sessions = listener.getMcpSessionCount();
        if (running) {
            if (sessions > 0) {
                tvStatus.setText(getString(R.string.mcp_status_running_sessions, sessions));
            } else {
                tvStatus.setText(R.string.settings_running);
            }
        } else {
            tvStatus.setText(R.string.settings_stopped);
        }
        tvStatus.setTextColor(running
                ? ContextCompat.getColor(requireContext(), android.R.color.holo_green_dark)
                : ContextCompat.getColor(requireContext(), R.color.text_secondary));

        btnStart.setVisibility(running ? View.GONE : View.VISIBLE);
        btnStop.setVisibility(running ? View.VISIBLE : View.GONE);

        List<String> ips = listener.getMcpDeviceIps();
        if (ips != null && !ips.isEmpty()) {
            tvIpAddress.setText(String.join(", ", ips));
        } else {
            tvIpAddress.setText(R.string.no_network_connection);
        }
        tvSseUrl.setText(buildSseUrl());
        tvToken.setText(listener.getMcpToken());
    }

    private void startServer() {
        if (listener == null) return;
        int port = readPort();
        if (port < 0) {
            Toast.makeText(requireContext(), R.string.mcp_invalid_port, Toast.LENGTH_SHORT).show();
            return;
        }
        boolean ok = listener.startMcp(port);
        Toast.makeText(requireContext(),
                ok ? R.string.mcp_server_started : R.string.mcp_server_start_failed,
                Toast.LENGTH_SHORT).show();
        Log.i(TAG, "MCP dialog start on port " + port + " -> " + ok);
        updateUI();
    }

    private void stopServer() {
        if (listener == null) return;
        listener.stopMcp();
        Toast.makeText(requireContext(), R.string.mcp_server_stopped, Toast.LENGTH_SHORT).show();
        Log.i(TAG, "MCP dialog stopped server");
        updateUI();
    }

    private void copyConnectionInfo() {
        if (listener == null) return;
        String text = getString(R.string.mcp_server) + "\n"
                + "SSE: " + buildSseUrl() + "\n"
                + "Direct: http://" + hostOf(buildSseUrl()) + "/mcp?token=" + listener.getMcpToken() + "\n"
                + "Token: " + listener.getMcpToken() + "\n"
                + "Headers: X-Openterface-Token / Authorization: Bearer";
        boolean ok = ConnectionInfoShare.copyToClipboard(requireContext(), "MCP connection info", text);
        Toast.makeText(requireContext(),
                ok ? R.string.copied_to_clipboard : R.string.copy_failed_clipboard,
                Toast.LENGTH_SHORT).show();
    }

    private static String hostOf(String url) {
        try {
            int scheme = url.indexOf("://");
            int slash = url.indexOf('/', scheme + 3);
            return slash > 0 ? url.substring(scheme + 3, slash) : url.substring(scheme + 3);
        } catch (Exception e) {
            return "127.0.0.1";
        }
    }

    private void confirmRegenerateToken() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.mcp_regenerate_token)
                .setMessage(R.string.mcp_regenerate_confirm)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    if (listener != null) {
                        String token = listener.regenerateMcpToken();
                        Log.i(TAG, "MCP token rotated");
                        Toast.makeText(requireContext(), R.string.mcp_token_regenerated,
                                Toast.LENGTH_SHORT).show();
                    }
                    updateUI();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
