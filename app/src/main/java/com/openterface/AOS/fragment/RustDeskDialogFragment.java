package com.openterface.AOS.fragment;

import android.app.Dialog;
import android.os.Bundle;
import android.util.DisplayMetrics;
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
import androidx.fragment.app.DialogFragment;

import com.openterface.AOS.R;
import com.openterface.AOS.rustdesk.RustDeskServerService;

/**
 * Dialog for starting/stopping the RustDesk-compatible server and setting its
 * optional password.
 */
public class RustDeskDialogFragment extends DialogFragment {
    private static final String TAG = "OP-RUSTDESK";
    public static final int DEFAULT_PORT = 21118;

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
    private TextView tvAddress;
    private EditText etPassword;
    private Button btnStart;
    private Button btnStop;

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

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        View view = getLayoutInflater().inflate(R.layout.dialog_rustdesk_server_settings, null);
        tvStatus = view.findViewById(R.id.rustdesk_status_text);
        tvAddress = view.findViewById(R.id.rustdesk_connection_address);
        etPassword = view.findViewById(R.id.rustdesk_password_input);
        btnStart = view.findViewById(R.id.rustdesk_start_button);
        btnStop = view.findViewById(R.id.rustdesk_stop_button);

        btnStart.setOnClickListener(v -> startServer());
        btnStop.setOnClickListener(v -> stopServer());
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
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                window.setAttributes(params);
            }
        }
    }

    private void updateUI() {
        boolean running = service != null && service.isRunning();
        String ip = service != null ? service.getLocalIpAddress() : "<device-ip>";
        tvAddress.setText(ip + ":" + DEFAULT_PORT);
        tvStatus.setText(getString(R.string.status_label,
                getString(running ? R.string.rustdesk_status_running : R.string.status_stopped)));
        btnStart.setVisibility(running ? View.GONE : View.VISIBLE);
        btnStop.setVisibility(running ? View.VISIBLE : View.GONE);
        etPassword.setEnabled(!running);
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
        boolean ok = service.startServer(DEFAULT_PORT, password, previewWidth, previewHeight, 15);
        if (ok) {
            Toast.makeText(requireContext(), R.string.rustdesk_server_started, Toast.LENGTH_SHORT).show();
            if (listener != null) listener.onServerStarted(DEFAULT_PORT, password, previewWidth, previewHeight);
        } else {
            Toast.makeText(requireContext(), R.string.rustdesk_server_failed, Toast.LENGTH_SHORT).show();
        }
        updateUI();
    }

    private void stopServer() {
        if (service == null) return;
        service.stopServer();
        Toast.makeText(requireContext(), R.string.rustdesk_server_stopped, Toast.LENGTH_SHORT).show();
        if (listener != null) listener.onServerStopped();
        updateUI();
    }
}
