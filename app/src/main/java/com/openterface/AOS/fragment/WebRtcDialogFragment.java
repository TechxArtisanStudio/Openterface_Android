package com.openterface.AOS.fragment;

import android.app.Dialog;
import android.os.Bundle;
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
import androidx.core.content.ContextCompat;
import androidx.fragment.app.DialogFragment;

import androidx.appcompat.widget.SwitchCompat;

import com.openterface.AOS.R;
import com.openterface.AOS.webrtc.WebRtcConfig;
import com.openterface.AOS.webrtc.WebRtcServerService;

import java.util.List;

/**
 * Dialog fragment for WebRTC Server settings.
 * Allows starting/stopping the WebRTC server and configuring signaling port.
 */
public class WebRtcDialogFragment extends DialogFragment {

    private static final String TAG = "OP-WEBRTC";

    private WebRtcConfig config;
    private WebRtcServerService webRtcService;

    // UI elements
    private TextView tvStatus;
    private TextView tvIpAddress;
    private TextView tvUrl;
    private EditText etPort;
    private EditText etFps;
    private EditText etBitrate;
    private EditText etCaptureTolerance;
    private SwitchCompat swAutoStart;
    private Button btnStart;
    private Button btnStop;
    private Button btnRefreshToken;
    private Button btnCopyLink;

    // Callback listener
    private OnWebRtcSettingsListener listener;

    private int previewWidth = 1920;
    private int previewHeight = 1080;
    private int previewRotation = 0;

    // VNC state for mutual exclusion validation
    private boolean vncAutoStartEnabled;
    private boolean vncServerRunning;

    public interface OnWebRtcSettingsListener {
        void onServerStarted();
        void onServerStopped();
        void onSettingsChanged();
    }

    public void setWebRtcService(WebRtcServerService service) {
        this.webRtcService = service;
    }

    public void setWebRtcConfig(WebRtcConfig config) {
        this.config = config;
    }

    public void setListener(OnWebRtcSettingsListener listener) {
        this.listener = listener;
    }

    public void setPreviewSize(int width, int height) {
        this.previewWidth = width;
        this.previewHeight = height;
    }

    public void setPreviewRotation(int rotation) {
        this.previewRotation = rotation;
    }

    public void setVncAutoStartEnabled(boolean enabled) {
        this.vncAutoStartEnabled = enabled;
    }

    public void setVncServerRunning(boolean running) {
        this.vncServerRunning = running;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        if (config == null) {
            config = new WebRtcConfig(requireContext());
        }

        View view = getLayoutInflater().inflate(R.layout.dialog_webrtc_server_settings, null);

        initViews(view);
        loadSettings();
        updateUI();

        AlertDialog.Builder builder = new AlertDialog.Builder(requireActivity());
        builder.setTitle(R.string.webrtc_server);
        builder.setView(view);
        builder.setPositiveButton(R.string.close, (dialog, which) -> {
            saveSettings();
            dismiss();
        });

        return builder.create();
    }

    @Override
    public void onStart() {
        super.onStart();
        // Constrain dialog width to fit portrait-mode screens.
        // Without this, the two side-by-side buttons and long URL / description
        // text cause the dialog to measure wider than the portrait viewport,
        // producing a horizontally-scrolling / clipped layout.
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
    }

    private void initViews(View view) {
        tvStatus = view.findViewById(R.id.webrtc_status_text);
        tvIpAddress = view.findViewById(R.id.webrtc_ip_address);
        tvUrl = view.findViewById(R.id.webrtc_connection_url);
        etPort = view.findViewById(R.id.webrtc_signaling_port);
        etFps = view.findViewById(R.id.webrtc_fps);
        etBitrate = view.findViewById(R.id.webrtc_bitrate);
        etCaptureTolerance = view.findViewById(R.id.webrtc_capture_tolerance);
        swAutoStart = view.findViewById(R.id.webrtc_auto_start);
        btnStart = view.findViewById(R.id.webrtc_start_button);
        btnStop = view.findViewById(R.id.webrtc_stop_button);
        btnRefreshToken = view.findViewById(R.id.webrtc_refresh_token_button);
        btnCopyLink = view.findViewById(R.id.webrtc_copy_link_button);

        swAutoStart.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked && (vncAutoStartEnabled || vncServerRunning)) {
                // VNC auto-start or VNC running, show conflict warning
                buttonView.setChecked(false);
                new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.cannot_enable_auto_start)
                    .setMessage(R.string.webrtc_vnc_conflict_message)
                    .setPositiveButton("OK", null)
                    .show();
            }
        });

        btnStart.setOnClickListener(v -> startServer());
        btnStop.setOnClickListener(v -> stopServer());
        btnRefreshToken.setOnClickListener(v -> refreshToken());
        btnCopyLink.setOnClickListener(v -> copyLinkInfo());
    }

    /** Copy shareable WebRTC browser URL (with access token when running) to the clipboard. */
    private void copyLinkInfo() {
        List<String> ips = webRtcService != null ? webRtcService.getDeviceIpAddresses() : null;
        if (ips == null || ips.isEmpty()) {
            Toast.makeText(requireContext(), R.string.no_network_connection, Toast.LENGTH_SHORT).show();
            return;
        }
        int port = config != null ? config.getSignallingPort() : 8080;
        try {
            int parsed = Integer.parseInt(etPort.getText().toString().trim());
            if (parsed > 0 && parsed < 65536) {
                port = parsed;
            }
        } catch (NumberFormatException ignored) {
        }
        String token = webRtcService != null ? webRtcService.getAccessToken() : null;
        boolean hasToken = token != null && !token.isEmpty();
        String url = getString(R.string.url_format, ips.get(0), port);
        if (hasToken) {
            url += "/?token=" + token;
        }
        String text = ConnectionInfoShare.buildWebRtcInfo(url, hasToken);
        boolean ok = ConnectionInfoShare.copyToClipboard(requireContext(), "WebRTC connection info", text);
        Toast.makeText(requireContext(),
                ok ? R.string.copied_to_clipboard : R.string.copy_failed_clipboard,
                Toast.LENGTH_SHORT).show();
        Log.i(TAG, ok ? "Connection info copied to clipboard" : "Failed to copy connection info");
    }

    private void loadSettings() {
        if (webRtcService != null) {
            List<String> ips = webRtcService.getDeviceIpAddresses();
            if (!ips.isEmpty()) {
                String ipText = String.join(", ", ips);
                tvIpAddress.setText(ipText);

                // Set connection URL using first IP
                String url = config.getConnectionUrl(ips.get(0));
                tvUrl.setText(url);
            } else {
                tvIpAddress.setText(R.string.no_network_connection);
                tvUrl.setText(R.string.n_a);
            }
        }

        if (config != null) {
            etPort.setText(String.valueOf(config.getSignallingPort()));
            etFps.setText(String.valueOf(config.getVideoFps()));
            etBitrate.setText(String.valueOf(config.getVideoBitrate() / 1000));
            etCaptureTolerance.setText(String.valueOf(config.getCaptureTolerancePercent()));
            swAutoStart.setChecked(config.isAutoStart());
        }
    }

    private void saveSettings() {
        if (config == null) return;

        try {
            int port = Integer.parseInt(etPort.getText().toString());
            if (port > 0 && port < 65536) {
                config.setSignallingPort(port);
            }
        } catch (NumberFormatException e) {
            Log.w(TAG, "Invalid port number");
        }

        try {
            int fps = Integer.parseInt(etFps.getText().toString());
            if (fps > 0 && fps <= 60) {
                config.setVideoFps(fps);
            }
        } catch (NumberFormatException e) {
            Log.w(TAG, "Invalid FPS");
        }

        try {
            int bitrate = Integer.parseInt(etBitrate.getText().toString());
            if (bitrate > 0) {
                config.setVideoBitrate(bitrate * 1000);
            }
        } catch (NumberFormatException e) {
            Log.w(TAG, "Invalid bitrate");
        }

        try {
            int tolerance = Integer.parseInt(etCaptureTolerance.getText().toString().trim());
            if (tolerance < WebRtcConfig.MIN_CAPTURE_TOLERANCE_PERCENT
                    || tolerance > WebRtcConfig.MAX_CAPTURE_TOLERANCE_PERCENT) {
                Toast.makeText(requireContext(), R.string.capture_tolerance_invalid,
                        Toast.LENGTH_SHORT).show();
            } else {
                config.setCaptureTolerancePercent(tolerance);
            }
        } catch (NumberFormatException e) {
            Log.w(TAG, "Invalid capture tolerance");
            Toast.makeText(requireContext(), R.string.capture_tolerance_invalid,
                    Toast.LENGTH_SHORT).show();
        }

        config.setAutoStart(swAutoStart.isChecked());

        if (listener != null) {
            listener.onSettingsChanged();
        }
    }

    private void startServer() {
        if (webRtcService == null) {
            Toast.makeText(requireContext(), R.string.webrtc_service_not_available, Toast.LENGTH_SHORT).show();
            return;
        }

        if (config == null) {
            config = new WebRtcConfig(requireContext());
        }

        saveSettings();

        boolean success = webRtcService.startServer(
            config.getSignallingPort(),
            config.getStunServer(),
            previewWidth,
            previewHeight,
            config.getVideoFps(),
            previewRotation
        );

        if (success) {
            Toast.makeText(requireContext(), R.string.webrtc_server_started, Toast.LENGTH_SHORT).show();
            if (listener != null) {
                listener.onServerStarted();
            }
        } else {
            Toast.makeText(requireContext(), R.string.webrtc_server_failed, Toast.LENGTH_SHORT).show();
        }

        updateUI();
    }

    private void stopServer() {
        if (webRtcService == null) return;

        webRtcService.stopServer();
        Toast.makeText(requireContext(), R.string.webrtc_server_stopped, Toast.LENGTH_SHORT).show();
        if (listener != null) {
            listener.onServerStopped();
        }
        updateUI();
    }

    /**
     * Rotate the access token (persisted + applied to the live server) and
     * refresh the displayed connection URL so the user can share the new one.
     */
    private void refreshToken() {
        if (webRtcService == null) {
            Toast.makeText(requireContext(), R.string.webrtc_service_not_available, Toast.LENGTH_SHORT).show();
            return;
        }
        webRtcService.refreshAccessToken();
        updateUI();
        Toast.makeText(requireContext(), R.string.webrtc_token_refreshed, Toast.LENGTH_SHORT).show();
    }

    private void updateUI() {
        boolean running = webRtcService != null && webRtcService.isRunning();

        if (running) {
            tvStatus.setText(R.string.running);
            tvStatus.setTextColor(ContextCompat.getColor(requireContext(),R.color.green));
            btnStart.setVisibility(View.GONE);
            btnStop.setVisibility(View.VISIBLE);
            etPort.setEnabled(false);
            etFps.setEnabled(false);
            etBitrate.setEnabled(false);
            etCaptureTolerance.setEnabled(false);
        } else {
            tvStatus.setText(R.string.stopped);
            tvStatus.setTextColor(ContextCompat.getColor(requireContext(),R.color.purple_500));
            btnStart.setVisibility(View.VISIBLE);
            btnStop.setVisibility(View.GONE);
            etPort.setEnabled(true);
            etFps.setEnabled(true);
            etBitrate.setEnabled(true);
            etCaptureTolerance.setEnabled(true);
        }

        // Set URL when running (append the per-session access token)
        if (running && webRtcService != null) {
            String hostIp = "device";
            List<String> ips = webRtcService.getDeviceIpAddresses();
            if (!ips.isEmpty()) {
                hostIp = ips.get(0);
            }
            String url = getString(R.string.url_format, hostIp, config.getSignallingPort());
            String token = webRtcService.getAccessToken();
            if (token != null && !token.isEmpty()) {
                url += "/?token=" + token;
            }
            tvUrl.setText(url);
        }
    }
}