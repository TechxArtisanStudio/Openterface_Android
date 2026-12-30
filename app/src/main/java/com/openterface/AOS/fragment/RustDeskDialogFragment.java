package com.openterface.AOS.fragment;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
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
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.openterface.AOS.R;
import com.openterface.AOS.rustdesk.RdCodecNegotiator;
import com.openterface.AOS.rustdesk.RustDeskServerService;

import java.util.Locale;

/**
 * Dialog for starting/stopping the RustDesk-compatible server, configuring its
 * optional password and the ID/relay server (hbbs/hbbr) mode.
 */
public class RustDeskDialogFragment extends DialogFragment {
    private static final String TAG = "OP-RUSTDESK";
    public static final int DEFAULT_PORT = 21118;
    private static final String PREFS = "rustdesk_relay_settings";
    private static final String K_RELAY_MODE = "relay_mode";
    private static final String K_ID_SERVER = "id_server";
    private static final String K_RELAY_SERVER = "relay_server";
    private static final String K_KEY = "key";
    private static final String K_GOP = "gop_seconds";
    private static final String K_QUALITY = "image_quality";
    private static final String K_TOLERANCE_PERCENT = "capture_tolerance_percent";

    // Frame pacing tolerance: portion of the target frame interval that must
    // elapse before a camera frame is accepted (100 = strict target fps).
    public static final int DEFAULT_CAPTURE_TOLERANCE_PERCENT = 80;
    public static final int MIN_CAPTURE_TOLERANCE_PERCENT = 50;
    public static final int MAX_CAPTURE_TOLERANCE_PERCENT = 100;

    public interface Listener {
        void onServerStarted(int port, String password, int width, int height);
        void onServerStopped();
    }

    private RustDeskServerService service;
    private Listener listener;
    private int previewWidth = 1920;
    private int previewHeight = 1080;
    private boolean vncRunning;
    private boolean webrtcRunning;

    private TextView tvStatus;
    private TextView tvVideoInfo;
    private EditText etGop;
    private EditText etCaptureTolerance;
    private RadioGroup rgQuality;
    private RadioButton rbQualityLow;
    private RadioButton rbQualityBalanced;
    private RadioButton rbQualityBest;
    private TextView tvAddress;
    private EditText etPassword;
    private Button btnStart;
    private Button btnStop;
    private CheckBox cbRelay;
    private LinearLayout relayFields;
    private EditText etIdServer;
    private EditText etRelayServer;
    private EditText etKey;
    private EditText etDeviceId;
    private TextView tvRelayStatus;
    private TextView tvTempPassword;
    private Button btnTempRefresh;
    private Button btnCopyLink;

    private final Handler statusHandler = new Handler(Looper.getMainLooper());
    private final Runnable statusPoller = new Runnable() {
        @Override
        public void run() {
            if (isAdded() && getDialog() != null && getDialog().isShowing()) {
                updateUI();
                statusHandler.postDelayed(this, 700);
            }
        }
    };

    public void setRustDeskService(RustDeskServerService service) {
        this.service = service;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setPreviewSize(int width, int height) {
        this.previewWidth = width;
        this.previewHeight = height;
    }

    public void setOtherServersRunning(boolean vncRunning, boolean webrtcRunning) {
        this.vncRunning = vncRunning;
        this.webrtcRunning = webrtcRunning;
    }

    /** Read the persisted frame pacing tolerance (clamped to 50..100). */
    public static int getCaptureTolerancePercent(Context ctx) {
        return clampCaptureTolerance(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(K_TOLERANCE_PERCENT, DEFAULT_CAPTURE_TOLERANCE_PERCENT));
    }

    public static int clampCaptureTolerance(int percent) {
        return Math.max(MIN_CAPTURE_TOLERANCE_PERCENT,
                Math.min(MAX_CAPTURE_TOLERANCE_PERCENT, percent));
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        View view = getLayoutInflater().inflate(R.layout.dialog_rustdesk_server_settings, null);
        tvStatus = view.findViewById(R.id.rustdesk_status_text);
        tvVideoInfo = view.findViewById(R.id.rustdesk_video_info_text);
        etGop = view.findViewById(R.id.rustdesk_gop_input);
        etCaptureTolerance = view.findViewById(R.id.rustdesk_capture_tolerance);
        rgQuality = view.findViewById(R.id.rustdesk_quality_group);
        rbQualityLow = view.findViewById(R.id.rustdesk_quality_low);
        rbQualityBalanced = view.findViewById(R.id.rustdesk_quality_balanced);
        rbQualityBest = view.findViewById(R.id.rustdesk_quality_best);
        tvAddress = view.findViewById(R.id.rustdesk_connection_address);
        etPassword = view.findViewById(R.id.rustdesk_password_input);
        btnStart = view.findViewById(R.id.rustdesk_start_button);
        btnStop = view.findViewById(R.id.rustdesk_stop_button);
        cbRelay = view.findViewById(R.id.rustdesk_relay_mode_checkbox);
        relayFields = view.findViewById(R.id.rustdesk_relay_fields);
        etIdServer = view.findViewById(R.id.rustdesk_id_server_input);
        etRelayServer = view.findViewById(R.id.rustdesk_relay_server_input);
        etKey = view.findViewById(R.id.rustdesk_key_input);
        etDeviceId = view.findViewById(R.id.rustdesk_device_id_input);
        tvRelayStatus = view.findViewById(R.id.rustdesk_relay_status_text);
        tvTempPassword = view.findViewById(R.id.rustdesk_temp_password_text);
        btnTempRefresh = view.findViewById(R.id.rustdesk_temp_password_refresh);
        btnCopyLink = view.findViewById(R.id.rustdesk_copy_link_button);

        Context ctx = requireContext();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        cbRelay.setChecked(prefs.getBoolean(K_RELAY_MODE, false));
        etIdServer.setText(prefs.getString(K_ID_SERVER, ""));
        etRelayServer.setText(prefs.getString(K_RELAY_SERVER, ""));
        etKey.setText(prefs.getString(K_KEY, ""));
        etGop.setText(String.valueOf(prefs.getInt(K_GOP,
                RdCodecNegotiator.DEFAULT_GOP_SECONDS)));
        etCaptureTolerance.setText(String.valueOf(clampCaptureTolerance(
                prefs.getInt(K_TOLERANCE_PERCENT, DEFAULT_CAPTURE_TOLERANCE_PERCENT))));
        int savedQuality = RdCodecNegotiator.normalizeQuality(prefs.getInt(K_QUALITY,
                RdCodecNegotiator.QUALITY_BALANCED));
        if (savedQuality == RdCodecNegotiator.QUALITY_LOW) {
            rbQualityLow.setChecked(true);
        } else if (savedQuality == RdCodecNegotiator.QUALITY_BEST) {
            rbQualityBest.setChecked(true);
        } else {
            rbQualityBalanced.setChecked(true);
        }
        rgQuality.setOnCheckedChangeListener((group, checkedId) -> updateUI());
        if (service != null) {
            String id = service.getRelayDeviceId();
            if (!id.isEmpty()) etDeviceId.setText(id);
        }
        cbRelay.setOnCheckedChangeListener((buttonView, isChecked) -> updateUI());
        btnStart.setOnClickListener(v -> startServer());
        btnStop.setOnClickListener(v -> stopServer());
        btnTempRefresh.setOnClickListener(v -> refreshTemporaryPassword());
        btnCopyLink.setOnClickListener(v -> copyLinkInfo());
        updateUI();

        return new AlertDialog.Builder(requireActivity())
                .setTitle(R.string.rustdesk_server_title)
                .setView(view)
                .setPositiveButton(R.string.close, (dialog, which) -> dismiss())
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();
        Dialog dialog = getDialog();
        if (dialog != null) {
            Window window = dialog.getWindow();
            if (window != null) {
                DisplayMetrics metrics = getResources().getDisplayMetrics();
                WindowManager.LayoutParams params = window.getAttributes();
                params.width = (int) (metrics.widthPixels * 0.92f);
                // Bounded height so the root ScrollView can scroll when the
                // dialog content is taller than the screen.
                params.height = (int) (metrics.heightPixels * 0.86f);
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

    private void updateUI() {
        if (tvStatus == null) return;
        boolean running = service != null && service.isRunning();
        boolean relayActive = service != null && service.isRelayActive();
        boolean relayChecked = cbRelay.isChecked();

        String ip = service != null ? service.getLocalIpAddress() : "<device-ip>";
        tvAddress.setText(ip + ":" + DEFAULT_PORT);

        String statusLabel;
        if (running) {
            statusLabel = getString(relayActive ? R.string.rustdesk_settings_running_relay
                    : R.string.rustdesk_status_running);
        } else {
            statusLabel = getString(R.string.status_stopped);
        }
        tvStatus.setText(getString(R.string.status_label, statusLabel));

        if (tvVideoInfo != null) {
            int vw = running && service != null ? service.getEncodedWidth() : previewWidth;
            int vh = running && service != null ? service.getEncodedHeight() : previewHeight;
            String codecText;
            if (running && service != null
                    && service.getActiveVideoCodec() != RdCodecNegotiator.CODEC_NONE) {
                codecText = service.getActiveVideoCodecName();
            } else if (running && service != null) {
                codecText = getString(R.string.rustdesk_video_codec_waiting_fmt,
                        service.getSupportedVideoCodecs());
            } else {
                codecText = getString(R.string.rustdesk_video_codec_supported);
            }
            int gop = running && service != null ? service.getGopSeconds() : parseGopInput();
            String qualityText;
            if (running && service != null && service.getActiveVideoCodec() != RdCodecNegotiator.CODEC_NONE) {
                String q = service.getActiveQualityName();
                int br = service.getActiveBitrate();
                qualityText = br > 0
                        ? String.format(Locale.US, "%s %.1f Mbps", q, br / 1_000_000.0)
                        : q;
            } else {
                qualityText = RdCodecNegotiator.qualityName(selectedQuality());
            }
            tvVideoInfo.setText(getString(R.string.rustdesk_video_info_fmt,
                    vw + "×" + vh, codecText, qualityText, gop));
        }

        btnStart.setVisibility(running ? View.GONE : View.VISIBLE);
        btnStop.setVisibility(running ? View.VISIBLE : View.GONE);
        cbRelay.setEnabled(!running);
        etPassword.setEnabled(!running);
        etIdServer.setEnabled(!running);
        etRelayServer.setEnabled(!running);
        etKey.setEnabled(!running);
        etDeviceId.setEnabled(!running && !relayActive);
        etGop.setEnabled(!running);
        etCaptureTolerance.setEnabled(!running);
        rbQualityLow.setEnabled(!running);
        rbQualityBalanced.setEnabled(!running);
        rbQualityBest.setEnabled(!running);

        String tempPassword = running && service != null ? service.getTemporaryPassword() : "";
        if (tvTempPassword != null) {
            tvTempPassword.setText(tempPassword.isEmpty()
                    ? getString(R.string.rustdesk_temp_password_placeholder) : tempPassword);
        }
        if (btnTempRefresh != null) btnTempRefresh.setEnabled(running);

        boolean showRelay = relayChecked || relayActive;
        relayFields.setVisibility(showRelay ? View.VISIBLE : View.GONE);
        if (showRelay) {
            String id = service != null ? service.getRelayDeviceId() : "";
            if (id.isEmpty()) id = "—";
            if (relayActive) {
                String detail = service.getRelayDetail();
                if (detail == null || detail.isEmpty()) {
                    detail = getString(service.isRelayRegistered()
                            ? R.string.rustdesk_relay_registered : R.string.rustdesk_relay_connecting);
                }
                String otp = tempPassword.isEmpty()
                        ? getString(R.string.rustdesk_temp_password_placeholder) : tempPassword;
                tvRelayStatus.setText(getString(R.string.rustdesk_relay_status_fmt, id, detail, otp));
                tvRelayStatus.setTextColor(0xFF2E7D32);
            } else {
                tvRelayStatus.setText(getString(R.string.rustdesk_relay_status_not_started, id));
                tvRelayStatus.setTextColor(getTextColorSafe());
            }
        }
    }

    /** Copy shareable RustDesk connection info (address, ID/relay config, one-time password). */
    private void copyLinkInfo() {
        String ip = service != null ? service.getLocalIpAddress() : "";
        if (ip == null || ip.isEmpty() || ip.startsWith("<")) {
            Toast.makeText(requireContext(), R.string.no_network_connection, Toast.LENGTH_SHORT).show();
            return;
        }
        boolean running = service != null && service.isRunning();
        boolean relayActive = service != null && service.isRelayActive();
        boolean relay = cbRelay.isChecked() || relayActive;
        String deviceId = relay && service != null ? service.getRelayDeviceId() : "";
        String oneTime = running && service != null ? service.getTemporaryPassword() : "";
        String text = ConnectionInfoShare.buildRustDeskInfo(ip, DEFAULT_PORT, oneTime, relay,
                deviceId, textOf(etIdServer), textOf(etRelayServer), textOf(etKey));
        boolean ok = ConnectionInfoShare.copyToClipboard(requireContext(), "RustDesk connection info", text);
        Toast.makeText(requireContext(),
                ok ? R.string.copied_to_clipboard : R.string.copy_failed_clipboard,
                Toast.LENGTH_SHORT).show();
        Log.i(TAG, ok ? "Connection info copied to clipboard" : "Failed to copy connection info");
    }

    private static String textOf(EditText et) {
        return et == null || et.getText() == null ? "" : et.getText().toString().trim();
    }

    private void refreshTemporaryPassword() {
        if (service == null || !service.isRunning()) return;
        if (service.rotateTemporaryPassword()) {
            Toast.makeText(requireContext(), R.string.rustdesk_temp_password_refreshed,
                    Toast.LENGTH_SHORT).show();
        }
        updateUI();
    }

    private int getTextColorSafe() {
        try {
            return requireContext().getColor(R.color.text_on_surface);
        } catch (Exception e) {
            return 0xFF333333;
        }
    }

    private void startServer() {
        if (service == null) {
            Toast.makeText(requireContext(), R.string.rustdesk_service_not_available, Toast.LENGTH_SHORT).show();
            return;
        }
        if (vncRunning || webrtcRunning) {
            new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.rustdesk_server_title)
                    .setMessage(R.string.rustdesk_conflict_message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            return;
        }
        String password = etPassword.getText() == null ? "" : etPassword.getText().toString().trim();
        boolean relayEnabled = cbRelay.isChecked();
        String idServer = etIdServer.getText() == null ? "" : etIdServer.getText().toString().trim();
        String relayServer = etRelayServer.getText() == null ? "" : etRelayServer.getText().toString().trim();
        String key = etKey.getText() == null ? "" : etKey.getText().toString().trim();
        String deviceId = etDeviceId.getText() == null ? "" : etDeviceId.getText().toString().trim();
        int gopSeconds = parseGopInput();
        int imageQuality = selectedQuality();
        if (relayEnabled && idServer.isEmpty()) {
            Toast.makeText(requireContext(), R.string.rustdesk_relay_id_required, Toast.LENGTH_SHORT).show();
            return;
        }
        int captureTolerance = parseToleranceInput();
        if (captureTolerance < 0) return;
        Context ctx = requireContext();
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(K_RELAY_MODE, relayEnabled)
                .putString(K_ID_SERVER, idServer)
                .putString(K_RELAY_SERVER, relayServer)
                .putString(K_KEY, key)
                .putInt(K_GOP, gopSeconds)
                .putInt(K_QUALITY, imageQuality)
                .putInt(K_TOLERANCE_PERCENT, captureTolerance)
                .apply();

        RustDeskServerService.RelayConfig cfg = null;
        if (relayEnabled) {
            cfg = new RustDeskServerService.RelayConfig();
            cfg.enabled = true;
            cfg.idServer = idServer;
            cfg.relayServer = relayServer;
            cfg.key = key;
            cfg.deviceId = deviceId;
        }
        boolean ok = service.startServer(DEFAULT_PORT, password, previewWidth, previewHeight, 30,
                gopSeconds, imageQuality, cfg);
        if (ok) {
            Toast.makeText(requireContext(), R.string.rustdesk_server_started, Toast.LENGTH_SHORT).show();
            if (listener != null) listener.onServerStarted(DEFAULT_PORT, password, previewWidth, previewHeight);
        } else {
            Toast.makeText(requireContext(), R.string.rustdesk_server_failed, Toast.LENGTH_SHORT).show();
        }
        updateUI();
    }

    /** Parse the GOP input field, clamping to 1..10 seconds (default 3 when empty/invalid). */
    private int parseGopInput() {
        if (etGop == null || etGop.getText() == null) {
            return RdCodecNegotiator.DEFAULT_GOP_SECONDS;
        }
        String raw = etGop.getText().toString().trim();
        if (raw.isEmpty()) return RdCodecNegotiator.DEFAULT_GOP_SECONDS;
        try {
            int v = Integer.parseInt(raw);
            int clamped = RdCodecNegotiator.clampGop(v);
            if (clamped != v) {
                etGop.setText(String.valueOf(clamped));
                Toast.makeText(requireContext(),
                        getString(R.string.rustdesk_gop_invalid, clamped), Toast.LENGTH_SHORT).show();
            }
            return clamped;
        } catch (NumberFormatException e) {
            return RdCodecNegotiator.DEFAULT_GOP_SECONDS;
        }
    }

    /** Parse the tolerance input, showing a toast and returning -1 when invalid. */
    private int parseToleranceInput() {
        if (etCaptureTolerance == null || etCaptureTolerance.getText() == null) {
            return DEFAULT_CAPTURE_TOLERANCE_PERCENT;
        }
        try {
            int v = Integer.parseInt(etCaptureTolerance.getText().toString().trim());
            if (v < MIN_CAPTURE_TOLERANCE_PERCENT || v > MAX_CAPTURE_TOLERANCE_PERCENT) {
                Toast.makeText(requireContext(), R.string.capture_tolerance_invalid,
                        Toast.LENGTH_SHORT).show();
                return -1;
            }
            return v;
        } catch (NumberFormatException e) {
            Toast.makeText(requireContext(), R.string.capture_tolerance_invalid,
                    Toast.LENGTH_SHORT).show();
            return -1;
        }
    }

    private int selectedQuality() {
        if (rgQuality == null) return RdCodecNegotiator.QUALITY_BALANCED;
        int id = rgQuality.getCheckedRadioButtonId();
        if (id == R.id.rustdesk_quality_low) return RdCodecNegotiator.QUALITY_LOW;
        if (id == R.id.rustdesk_quality_best) return RdCodecNegotiator.QUALITY_BEST;
        return RdCodecNegotiator.QUALITY_BALANCED;
    }

    private void stopServer() {
        if (service == null) return;
        service.stopServer();
        Toast.makeText(requireContext(), R.string.rustdesk_server_stopped, Toast.LENGTH_SHORT).show();
        if (listener != null) listener.onServerStopped();
        updateUI();
    }
}
