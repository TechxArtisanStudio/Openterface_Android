package com.openterface.AOS.drawerLayout;

import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.openterface.AOS.R;
import com.openterface.AOS.activity.MainActivity;
import com.openterface.AOS.serial.UsbDeviceManager;
import com.openterface.AOS.target.MouseMode;
import com.openterface.AOS.target.MouseModeManager;
import com.openterface.AOS.utils.MouseModePreferences;
import com.openterface.AOS.vnc.VncServerConfig;

/**
 * Helper that wires the landscape drawer/settings panel.
 * <p>
 * This is a plain controller, not a fragment: it is only ever created with
 * {@code new} and never handed to a FragmentManager. It used to extend
 * Fragment without a no-arg constructor, which would have crashed the moment
 * anything did try to restore it through the framework.
 */
public class DrawerLayoutDeal {
    private static final String TAG = "OP-UI";
    private final MainActivity activity;
    private final Context context;
    private Bundle savedInstanceState;
    private final FloatingActionButton set_up_button;
    private final DrawerLayout drawer_layout;

    // Mouse mode button drawables
    private final Drawable btnAbsoluteDrawable;
    private final Drawable btnRelativeDrawable;

    private boolean mIsRecording;

    // Mouse mode buttons
    private final Button btnAbsolute;
    private final Button btnRelative;
    private final Button action_device;
    private final Button action_safely_eject;
    private final Button action_control;
    private final Button action_baudrate;
    private final Button action_video_format;
    private final Button action_rotate_90_CW;
    private final Button action_rotate_90_CCW;
    private final Button action_flip_horizontally;
    private final Button action_flip_vertically;
    private final Button ScreenHost_Picture;
    private final Button Recording_Video;
    private final Button Close_DrawLayout;
    private final Button close_about_device_button;
    private final Button about_device;
    private final Button action_vnc_server;
    private final Button action_webrtc_server;
    private final Button action_rustdesk_server;
    private final Button action_mcp_server;

    private final LinearLayout main_drawer_layout;
    private final LinearLayout about_device_layout;
    private final LinearLayout drawer_layout_setup;

    private final TextView android_version;
    private final TextView app_version;

    public DrawerLayoutDeal(MainActivity activity , Bundle savedInstanceState, boolean mIsRecording) {
        this.activity = activity;
        this.context = activity;
        this.savedInstanceState = savedInstanceState;
        this.mIsRecording = mIsRecording;
        set_up_button = activity.findViewById(R.id.set_up_button);
        drawer_layout = activity.findViewById(R.id.drawer_layout);

        // Initialize mouse mode buttons
        btnAbsolute = activity.findViewById(R.id.btn_absolute);
        btnAbsoluteDrawable = btnAbsolute != null ? btnAbsolute.getCompoundDrawables()[1] : null;
        btnRelative = activity.findViewById(R.id.btn_relative);
        btnRelativeDrawable = btnRelative != null ? btnRelative.getCompoundDrawables()[1] : null;

        // Initialize mouse mode from preferences
        MouseMode savedMode = MouseModePreferences.loadMode(context);
        boolean trackpadSensitivity = MouseModePreferences.loadTrackpadSensitivity(context);
        MouseModeManager.setMode(savedMode);
        MouseModeManager.setTrackpadSensitivity(trackpadSensitivity);
        updateMouseModeUI();

        action_device = activity.findViewById(R.id.action_device);
        action_safely_eject = activity.findViewById(R.id.action_safely_eject);
        action_control = activity.findViewById(R.id.action_control);
        action_baudrate = activity.findViewById(R.id.action_baudrate);
        action_video_format = activity.findViewById(R.id.action_video_format);
        action_rotate_90_CW = activity.findViewById(R.id.action_rotate_90_CW);
        action_rotate_90_CCW = activity.findViewById(R.id.action_rotate_90_CCW);
        action_flip_horizontally = activity.findViewById(R.id.action_flip_horizontally);
        action_flip_vertically = activity.findViewById(R.id.action_flip_vertically);
        ScreenHost_Picture = activity.findViewById(R.id.ScreenHost_Picture);
        Recording_Video = activity.findViewById(R.id.Recording_Video);

        Close_DrawLayout = activity.findViewById(R.id.Close_DrawLayout);

        main_drawer_layout = activity.findViewById(R.id.main_drawer_layout);
        drawer_layout_setup = activity.findViewById(R.id.drawer_layout_setup);
        about_device = activity.findViewById(R.id.about_device);
        action_vnc_server = activity.findViewById(R.id.action_vnc_server);
        action_webrtc_server = activity.findViewById(R.id.action_webrtc_server);
        action_rustdesk_server = activity.findViewById(R.id.action_rustdesk_server);
        action_mcp_server = activity.findViewById(R.id.action_mcp_server);
        about_device_layout = activity.findViewById(R.id.about_device_layout);
        close_about_device_button = activity.findViewById(R.id.close_button);
        android_version = activity.findViewById(R.id.android_version);
        app_version = activity.findViewById(R.id.app_version);

        android_version.setText(Build.VERSION.RELEASE);
        try {
            PackageInfo packageInfo = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            String appVersion = packageInfo.versionName;
            app_version.setText(appVersion);
        } catch (PackageManager.NameNotFoundException e) {
            Log.e(TAG, "Cannot read app version: " + e.getMessage(), e);
            app_version.setText(R.string.unknown);
        }
        CameraVideoDeal();
    }

    public void setDrawerLayoutButtonClickColor() {
        drawer_layout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
        drawer_layout.setScrimColor(0x00ffffff);

        set_up_button.setOnClickListener(new View.OnClickListener(){
            @Override
            public void onClick(View v) {
                drawer_layout_setup.setVisibility(View.VISIBLE);
//                if (drawer_layout.isDrawerOpen(GravityCompat.END)) {
//                    drawer_layout.closeDrawer(GravityCompat.END);
//                } else {
//                    drawer_layout.openDrawer(GravityCompat.END);
//                }
            }
        });

        about_device.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //get drawer layout width and set it to about device layout width
                int drawerWidth = main_drawer_layout.getWidth();
                ViewGroup.LayoutParams params = about_device_layout.getLayoutParams();
                params.width = drawerWidth;
                about_device_layout.setLayoutParams(params);

                main_drawer_layout.setVisibility(View.GONE);
                about_device_layout.setVisibility(View.VISIBLE);
            }
        });

        close_about_device_button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                about_device_layout.setVisibility(View.GONE);
                main_drawer_layout.setVisibility(View.VISIBLE);
            }
        });

        // Absolute mode button click handler
        if (btnAbsolute != null) {
            btnAbsolute.setOnClickListener(v -> {
                MouseModeManager.setMode(MouseMode.ABSOLUTE);
                MouseModePreferences.save(context, MouseMode.ABSOLUTE,
                    MouseModeManager.isTrackpadSensitivityEnabled());
                updateMouseModeUI();
                Log.d(TAG, "Switched to absolute mode");
            });
        }

        // Relative mode button click handler
        if (btnRelative != null) {
            btnRelative.setOnClickListener(v -> {
                MouseModeManager.setMode(MouseMode.RELATIVE);
                MouseModePreferences.save(context, MouseMode.RELATIVE,
                    MouseModeManager.isTrackpadSensitivityEnabled());
                updateMouseModeUI();
                Log.d(TAG, "Switched to relative mode");
            });
        }
    }

    /**
     * Update the mouse mode button UI to highlight the selected mode.
     * Uses MouseModeManager as the single source of truth.
     */
    private void updateMouseModeUI() {
        if (btnAbsolute == null || btnRelative == null) {
            return;
        }

        int white = context.getResources().getColor(android.R.color.white);
        int highlight = context.getResources().getColor(android.R.color.holo_red_light);

        // Reset both buttons to white. The drawables come from the layout and may be
        // absent, in which case only the label colour carries the state.
        if (btnAbsoluteDrawable != null) {
            btnAbsoluteDrawable.setColorFilter(white, PorterDuff.Mode.SRC_IN);
        }
        btnAbsolute.setTextColor(white);
        if (btnRelativeDrawable != null) {
            btnRelativeDrawable.setColorFilter(white, PorterDuff.Mode.SRC_IN);
        }
        btnRelative.setTextColor(white);

        // Highlight the active mode
        if (MouseModeManager.isAbsoluteMode()) {
            if (btnAbsoluteDrawable != null) {
                btnAbsoluteDrawable.setColorFilter(highlight, PorterDuff.Mode.SRC_IN);
            }
            btnAbsolute.setTextColor(highlight);
        } else {
            if (btnRelativeDrawable != null) {
                btnRelativeDrawable.setColorFilter(highlight, PorterDuff.Mode.SRC_IN);
            }
            btnRelative.setTextColor(highlight);
        }
    }

    private void CameraVideoDeal(){
        View.OnClickListener buttonClickListener = view -> {
            int id = view.getId();
            if (id == R.id.action_device) {
                activity.showDeviceListDialog();
            } else if (id == R.id.action_safely_eject) {
                activity.safelyEject();
            } else if (id == R.id.action_control) {
                activity.showCameraControlsDialog();
            } else if (id == R.id.action_baudrate) {
                showBaudrateDialog();
            } else if (id == R.id.action_video_format) {
                activity.showVideoFormatDialog();
            } else if (id == R.id.action_rotate_90_CW) {
                activity.rotateBy(90);
            } else if (id == R.id.action_rotate_90_CCW) {
                activity.rotateBy(-90);
            } else if (id == R.id.action_flip_horizontally) {
                activity.flipHorizontally();
            } else if (id == R.id.action_flip_vertically) {
                activity.flipVertically();
            } else if (id == R.id.ScreenHost_Picture) {
                activity.takePicture();
            } else if (id == R.id.Recording_Video) {
                activity.toggleVideoRecord(!mIsRecording);
                mIsRecording = !mIsRecording;
            } else if (id == R.id.Close_DrawLayout) {
                Log.d(TAG, "Close_DrawLayout");
                drawer_layout_setup.setVisibility(View.GONE);
//                    if (drawer_layout.isDrawerOpen(GravityCompat.END)) {
//                        drawer_layout.closeDrawer(GravityCompat.END);
//                    }
            } else if (id == R.id.action_vnc_server) {
                activity.showVncServerDialog();
            } else if (id == R.id.action_webrtc_server) {
                activity.showWebRtcDialog();
            } else if (id == R.id.action_rustdesk_server) {
                activity.showRustDeskDialog();
            } else if (id == R.id.action_mcp_server) {
                activity.showMcpDialog();
            }
        };

        action_device.setOnClickListener(buttonClickListener);
        action_safely_eject.setOnClickListener(buttonClickListener);
        action_control.setOnClickListener(buttonClickListener);
        action_baudrate.setOnClickListener(buttonClickListener);
        action_video_format.setOnClickListener(buttonClickListener);
        action_rotate_90_CW.setOnClickListener(buttonClickListener);
        action_rotate_90_CCW.setOnClickListener(buttonClickListener);
        action_flip_horizontally.setOnClickListener(buttonClickListener);
        action_flip_vertically.setOnClickListener(buttonClickListener);
        ScreenHost_Picture.setOnClickListener(buttonClickListener);
        Recording_Video.setOnClickListener(buttonClickListener);
        Close_DrawLayout.setOnClickListener(buttonClickListener);

        action_vnc_server.setOnClickListener(buttonClickListener);
        action_webrtc_server.setOnClickListener(buttonClickListener);
        action_rustdesk_server.setOnClickListener(buttonClickListener);
        action_mcp_server.setOnClickListener(buttonClickListener);
    }

    /**
     * Show baudrate selection dialog
     */
    private void showBaudrateDialog() {
        LayoutInflater inflater = LayoutInflater.from(context);
        View dialogView = inflater.inflate(R.layout.dialog_baudrate_selection, null);
        
        RadioGroup radioGroup = dialogView.findViewById(R.id.baudrate_radio_group);
        RadioButton radio115200 = dialogView.findViewById(R.id.radio_115200);
        RadioButton radio9600 = dialogView.findViewById(R.id.radio_9600);
        TextView currentBaudrateText = dialogView.findViewById(R.id.current_baudrate_text);
        
        // Get the UsbDeviceManager instance
        UsbDeviceManager usbManager = activity.getUsbDeviceManager();
        
        // Set current baudrate text
        int currentBaudrate = usbManager.getCurrentBaudrate();
        String currentText;
        if (currentBaudrate > 0) {
            currentText = context.getString(R.string.baudrate_current, String.valueOf(currentBaudrate));
        } else {
            currentText = context.getString(R.string.baudrate_not_connected);
        }
        currentBaudrateText.setText(currentText);
        
        // Set the current selection based on preferred baudrate
        int preferredBaudrate = usbManager.getPreferredBaudrate();
        if (preferredBaudrate == 115200) {
            radio115200.setChecked(true);
        } else if (preferredBaudrate == 9600) {
            radio9600.setChecked(true);
        } else {
            // Default to 115200 if unknown
            radio115200.setChecked(true);
        }
        
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setView(dialogView)
                .setCancelable(true)
                .create();
        
        Button buttonOk = dialogView.findViewById(R.id.button_ok);
        Button buttonCancel = dialogView.findViewById(R.id.button_cancel);
        
        buttonOk.setOnClickListener(v -> {
            int selectedId = radioGroup.getCheckedRadioButtonId();
            int newBaudrate;
            
            if (selectedId == R.id.radio_115200) {
                newBaudrate = 115200;
            } else if (selectedId == R.id.radio_9600) {
                newBaudrate = 9600;
            } else {
                newBaudrate = 115200; // Default to 115200
            }
            
            // Apply the new baudrate setting
            if (newBaudrate != preferredBaudrate) {
                Log.d(TAG, "Changing baudrate from " + preferredBaudrate + " to " + newBaudrate);
                
                if (usbManager.isConnected()) {
                    // If connected, reconnect with new baudrate
                    usbManager.reconnectWithBaudrate(newBaudrate);
                } else {
                    // If not connected, just set the preference
                    usbManager.setPreferredBaudrate(newBaudrate);
                }
            }
            
            dialog.dismiss();
        });
        
        buttonCancel.setOnClickListener(v -> dialog.dismiss());
        
        dialog.show();
    }
}
