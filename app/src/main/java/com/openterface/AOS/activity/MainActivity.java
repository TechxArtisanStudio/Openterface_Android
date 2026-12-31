/**
* @Title: MainActivity
* @Package com.openterface.AOS.activity
* @Description:
 * ========================================================================== *
 *                                                                            *
 *    This file is part of the Openterface Mini KVM App Android version       *
 *                                                                            *
 *    Copyright (C) 2024   <info@openterface.com>                             *
 *                                                                            *
 *    This program is free software: you can redistribute it and/or modify    *
 *    it under the terms of the GNU General Public License as published by    *
 *    the Free Software Foundation version 3.                                 *
 *                                                                            *
 *    This program is distributed in the hope that it will be useful, but     *
 *    WITHOUT ANY WARRANTY; without even the implied warranty of              *
 *    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU        *
 *    General Public License for more details.                                *
 *                                                                            *
 *    You should have received a copy of the GNU General Public License       *
 *    along with this program. If not, see <http://www.gnu.org/licenses/>.    *
 *                                                                            *
 * ========================================================================== *
*/
package com.openterface.AOS.activity;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.ComponentName;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Drawable;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import android.view.InputDevice;
import com.openterface.AOS.serial.BtMouseInputHandler;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.openterface.AOS.IImageCapture;
import com.openterface.AOS.KeyBoardClick.KeyBoardAlt;
import com.openterface.AOS.KeyBoardClick.KeyBoardClose;
import com.openterface.AOS.KeyBoardClick.KeyBoardCtrl;
import com.openterface.AOS.KeyBoardClick.KeyBoardFunction;
import com.openterface.AOS.KeyBoardClick.KeyBoardOpacity;
import com.openterface.AOS.KeyBoardClick.KeyBoardShift;
import com.openterface.AOS.KeyBoardClick.KeyBoardShortCut;
import com.openterface.AOS.KeyBoardClick.KeyBoardSystem;
import com.openterface.AOS.KeyBoardClick.KeyBoardWin;
import com.openterface.AOS.KeyBoardClick.KeyboardSettingsManager;
import com.openterface.AOS.view.KeyPreviewPopup;
import com.openterface.AOS.view.CharacterAlternatesPopup;
import com.openterface.AOS.view.TouchPadView;
import com.openterface.AOS.view.TouchPadHelpDialog;
import com.openterface.AOS.view.MouseControlStripView;
import com.openterface.AOS.KeyBoardClick.TouchPadSettings;
import com.openterface.AOS.dialog.TargetOsPickerDialog;
import com.openterface.AOS.manager.LocaleManager;
import com.openterface.AOS.manager.TargetOsManager;
import com.openterface.AOS.manager.ThemeManager;
import com.openterface.AOS.manager.ShortcutProfileManager;
import com.openterface.AOS.model.ShortcutProfile;
import com.openterface.AOS.adapter.ThemeColorAdapter;
import com.openterface.AOS.drawerLayout.DrawerLayoutDeal;
import com.openterface.AOS.drawerLayout.ZoomLayoutDeal;
import com.openterface.AOS.serial.CustomTouchListener;
import com.openterface.AOS.serial.CH9329Function;
import com.openterface.AOS.serial.UsbDeviceManager;
import com.openterface.AOS.serial.CoordinateConverter;
import com.openterface.AOS.target.CH9329MSKBMap;
import com.openterface.AOS.target.HidManager;
import com.openterface.AOS.target.KeyBoardManager;
import com.openterface.AOS.target.MouseManager;
import com.google.gson.Gson;
import com.openterface.AOS.ImageCapture;
import com.openterface.AOS.VideoCapture;
import com.hjq.permissions.XXPermissions;
import com.serenegiant.opengl.renderer.MirrorMode;
import com.openterface.AOS.CameraHelper;
import com.openterface.AOS.ICameraHelper;
import com.serenegiant.usb.IButtonCallback;
import com.serenegiant.usb.Size;
import com.serenegiant.usb.USBMonitor;
import com.serenegiant.utils.UriHelper;
import com.openterface.AOS.R;
import com.openterface.AOS.databinding.ActivityMainBinding;
import com.openterface.AOS.fragment.CameraControlsDialogFragment;
import com.openterface.AOS.fragment.SettingsFloatingFragment;
import com.openterface.AOS.fragment.DeviceListDialogFragment;
import com.openterface.AOS.fragment.VideoFormatDialogFragment;
import com.openterface.AOS.fragment.VncServerSettingsDialogFragment;
import com.openterface.AOS.fragment.WebRtcDialogFragment;
import com.openterface.AOS.fragment.RustDeskDialogFragment;
import com.openterface.AOS.fragment.McpDialogFragment;
import com.openterface.AOS.fragment.ShortcutManagerFragment;
import com.openterface.AOS.fragment.ShortcutHubFloatingFragment;
import com.openterface.AOS.fragment.LanguagePickerDialogFragment;
import com.openterface.AOS.vnc.VncFrameCapture;
import com.openterface.AOS.vnc.VncKeyMap;
import com.openterface.AOS.vnc.VncServerCallback;
import com.openterface.AOS.vnc.VncServerConfig;
import com.openterface.AOS.vnc.VncServerService;
import com.openterface.AOS.webrtc.WebRtcConfig;
import com.openterface.AOS.webrtc.WebRtcFrameCapture;
import com.openterface.AOS.webrtc.WebRtcInputRouter;
import com.openterface.AOS.webrtc.WebRtcServerService;
import com.openterface.AOS.rustdesk.RustDeskFrameCapture;
import com.openterface.AOS.rustdesk.RustDeskServerService;
import com.openterface.AOS.rustdesk.RdCodecNegotiator;
import com.openterface.AOS.mcp.McpServer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.util.Base64;
import android.widget.CompoundButton;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import java.io.ByteArrayOutputStream;
import com.serenegiant.widget.AspectRatioSurfaceView;

import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.GestureDetector;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.RadioGroup;
import android.widget.RadioButton;

import java.io.File;
import java.text.DecimalFormat;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Timer;
import java.util.TimerTask;
import java.util.Queue;
import java.util.LinkedList;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;

public class MainActivity extends BaseActivity implements SettingsFloatingFragment.SettingsCallback {

    private static final String TAG = "OP-UI";
    private static final boolean DEBUG = true;

    public ActivityMainBinding mBinding;

    private static final int QUARTER_SECOND = 250;

    private static final int DEFAULT_WIDTH = 640;
    private static final int DEFAULT_HEIGHT = 480;

    /**
     * Camera preview width
     */
    private int mPreviewWidth = DEFAULT_WIDTH;
    /**
     * Camera preview height
     */
    private int mPreviewHeight = DEFAULT_HEIGHT;

    /**
     * Get the camera preview width (chip resolution)
     */
    public int getPreviewWidth() {
        return mPreviewWidth;
    }

    /**
     * Get the camera preview height (chip resolution)
     */
    public int getPreviewHeight() {
        return mPreviewHeight;
    }

    private int mPreviewRotation = 0;

    /**
     * Last known camera preview size, updated from camera callbacks and size
     * selections only. Never populated via a synchronous CameraHelper query, so
     * it is always safe to read on the UI thread.
     */
    private volatile Size mLastKnownPreviewSize;

    /**
     * Update the cached camera preview size. Must only be fed with sizes that
     * came from the camera callback or an explicit size selection.
     */
    private void setLastKnownPreviewSize(Size size) {
        if (size != null && size.width > 0 && size.height > 0) {
            mLastKnownPreviewSize = new Size(size.type, size.width, size.height, size.fps, size.fpsList);
        }
    }

    /**
     * Non-blocking alternative to {@link ICameraHelper#getPreviewSize()}, safe to
     * call from the UI thread.
     *
     * CameraHelper.getPreviewSize() calls into CameraConnectionService, whose
     * getCamera(device) blocks on mConnectionSync.wait() until the USB camera is
     * registered again. During a camera disconnect/reconnect (e.g. while the USB
     * permission dialog is pending) that wait can be indefinite, which caused an
     * ANR when the VNC dialog was opened mid-reconnect. This method never touches
     * the service: it returns the cached size, then the saved preference, else null.
     */
    private Size getPreviewSizeNonBlocking() {
        Size size = mLastKnownPreviewSize;
        if (size != null) {
            return size;
        }
        Size saved = getSavedPreviewSize();
        if (saved != null && saved.width > 0 && saved.height > 0) {
            return saved;
        }
        return null;
    }

    public ICameraHelper mCameraHelper;

    private UsbDevice mUsbDevice;
    private final ICameraHelper.StateCallback mStateCallback = new MyCameraHelperCallback();

    private long mRecordStartTime = 0;
    private Timer mRecordTimer = null;
    private DecimalFormat mDecimalFormat;

    private boolean mIsRecording = false;
    private boolean mIsCameraConnected = false;
    // No-video placeholder state (issue #37):
    // - serial-only: no UVC device, but the serial/HID channel is connected
    // - mShowNoVideoSignal: UVC device still enumerated but no preview frames arrive
    //   (HDMI unplugged / target powered off)
    private static final long VIDEO_SIGNAL_TIMEOUT_MS = 2500;
    private static final long VIDEO_SIGNAL_CHECK_INTERVAL_MS = 1000;
    private volatile long mLastPreviewFrameTs = 0;
    private boolean mShowNoVideoSignal = false;
    private final Handler mVideoSignalHandler = new Handler(Looper.getMainLooper());
    private final Runnable mVideoSignalWatchdog = new Runnable() {
        @Override
        public void run() {
            if (!mIsCameraConnected) {
                return;
            }
            // Remote streaming servers take the camera's exclusive frame callback, so
            // the preview surface legitimately stops receiving frames. Don't report
            // that as a lost video signal.
            boolean remoteServerRunning = (vncService != null && vncService.isRunning())
                    || (webRtcService != null && webRtcService.isRunning())
                    || (rustdeskService != null && rustdeskService.isRunning());
            boolean signalLost = false;
            if (!remoteServerRunning && mLastPreviewFrameTs > 0) {
                signalLost = (SystemClock.uptimeMillis() - mLastPreviewFrameTs) > VIDEO_SIGNAL_TIMEOUT_MS;
            }
            if (signalLost != mShowNoVideoSignal) {
                mShowNoVideoSignal = signalLost;
                updateUIControls();
            }
            mVideoSignalHandler.postDelayed(this, VIDEO_SIGNAL_CHECK_INTERVAL_MS);
        }
    };
    // Track whether the main preview surface has been added to camera pipeline
    private boolean mMainSurfaceAdded = false;
    // Track which SurfaceTexture we've already configured the preview for, to prevent
    // duplicate setPreviewDisplay + startPreview calls when both onCameraOpen and
    // onSurfaceTextureAvailable fire for the same surface (e.g. after unplug/replug)
    private SurfaceTexture mCurrentPreviewSurfaceTexture = null;
    // Track the Surface object added to CameraHelper/RendererHolder so we can remove it
    // before adding a new one (e.g. in onSurfaceTextureSizeChanged). Without this, the
    // RendererHolder accumulates stale surfaces which can cause black screen in portrait.
    private android.view.Surface mCurrentPreviewSurface = null;
    // Reference to touch/zoom controller in portrait mode, used to update Matrix on surface ready/size change
    private CustomTouchListener mCustomTouchListener = null;

    private CameraControlsDialogFragment mControlsDialog;
    private DeviceListDialogFragment mDeviceListDialog;
    private VideoFormatDialogFragment mFormatDialog;

    private KeyBoardOpacity mKeyBoardOpacity;

    private TouchPadView touchPadView;
    private MouseControlStripView mouseControlStripView;
    private FrameLayout touchPadContainer;
    private boolean isTouchPadMode = false;
    private TouchPadSettings touchPadSettings;

    private UsbManager usbManager;

    private GestureDetector gestureDetector;

    private UsbDeviceManager usbDeviceManager;

    // VNC Server
    private VncServerService vncService;
    private VncFrameCapture vncFrameCapture;
    private VncServerConfig vncConfig;
    private boolean vncServiceBound = false;

    // VNC server resolution (used for mouse coordinate mapping)
    private int vncServerWidth = 0;
    private int vncServerHeight = 0;

    // WebRTC Server
    private WebRtcServerService webRtcService;
    private WebRtcFrameCapture webRtcFrameCapture;
    private WebRtcConfig webRtcConfig;
    private WebRtcInputRouter webRtcInputRouter;
    private boolean webRtcServiceBound = false;

    // WebRTC server resolution (used for mouse coordinate mapping)
    private int webRtcServerWidth = 0;
    private int webRtcServerHeight = 0;

    // RustDesk Server
    private RustDeskServerService rustdeskService;
    private RustDeskFrameCapture rustdeskFrameCapture;
    private boolean rustdeskServiceBound = false;

    // ======================== MCP server (in-app test control) ========================
    private static final String MCP_PREFS = "mcp_prefs";
    private static final String MCP_PREF_PORT = "port";
    private static final String MCP_PREF_ENABLED = "enabled";
    private static final String MCP_PREF_TOKEN = "token";
    private McpServer mcpServer;
    private int mcpPort = McpServer.DEFAULT_PORT;
    private JSONObject mLastVncStartArgs;
    private JSONObject mLastRustDeskStartArgs;
    private JSONObject mLastWebRtcStartArgs;
    private volatile String mLastWebRtcConnectionState = "";

    private final VncServerCallback vncCallback = new VncServerCallback() {
        @Override
        public void onClientConnected(String ip) {
            Log.i(TAG, "VNC client connected: " + ip);
        }

        @Override
        public void onClientDisconnected(String ip) {
            Log.i(TAG, "VNC client disconnected: " + ip);
        }

        @Override
        public void onPointerEvent(int buttonMask, int x, int y) {
            // Handle VNC client mouse input - route to target via USB serial
            handleVncMouseEvent(buttonMask, x, y);
        }

        @Override
        public void onKeyboardEvent(int keysym, boolean down) {
            // Handle VNC client keyboard input - route to target via USB serial
            handleVncKeyboardEvent(keysym, down);
        }

        @Override
        public void onEncodingChanged(String ip, String encoding) {
            // Show encoding notification popup
            showVncEncodingPopup(ip, encoding);
        }
    };

    public static boolean mKeyboardRequestSent = false;

    private final Queue<Character> characterQueue = new LinkedList<>();
    private String currentFunctionKey;

    // Screen orientation state
    private boolean isPortraitMode = false;
    private static final String KEY_PORTRAIT_MODE = "is_portrait_mode";

    // Screen rotation lock state
    private boolean isRotationLocked = false;

    // Portrait 4-zone module state
    public enum ModuleType { NONE, KEYBOARD, MOUSE, IME, SETTINGS }
    private ModuleType currentModule = ModuleType.NONE;
    private static final String KEY_CURRENT_MODULE = "current_module";

    // Portrait zone views (use View to avoid ClassCastException across orientation changes)
    private View portraitRootLayout;
    private View portraitVideoContainer;
    private View portraitModuleDrawer;
    private View portraitCollapseHandle;
    private FrameLayout portraitModuleContent;
    private View portraitKeyboardTab;
    private View portraitMouseTab;
    private View portraitImeTab;
    private View portraitSettingsTab;
    private View portraitRotationLockButton;
    private View landscapeRotationLockButton;
    private View portraitShortcutStrip;

    // Portrait module views (for reuse)
    private View keyboardModuleView;
    private View mouseModuleView;
    private View imeModuleView;
    private View settingsModuleView;

    // Keyboard settings and popup manager
    private KeyboardSettingsManager keyboardSettingsManager;
    private KeyPreviewPopup keyPreviewPopup;

    // Gesture detector for collapse
    private GestureDetector collapseGestureDetector;

    private Button action_device, action_safely_eject;
    private Drawable action_device_drawable, action_safely_eject_drawable;

    private String[] permissions = {Manifest.permission.RECORD_AUDIO};

    public AspectRatioSurfaceView cameraViewSecond;
    private RelativeLayout thumbnail_container;

    /**
     * Owns the landscape drawer/PiP controller. It is created once per activity and only
     * referenced from here, so it dies with the activity instead of leaking through a
     * static field.
     */
    private ZoomLayoutDeal zoomLayoutDeal;

    public ZoomLayoutDeal getZoomLayoutDeal() {
        return zoomLayoutDeal;
    }

    @SuppressLint("ClickableViewAccessibility")//add
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Window window = getWindow();
        WindowInsetsControllerCompat windowInsetsController =
                WindowCompat.getInsetsController(window, window.getDecorView());
        // Hide the system bars.
        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars());
        super.onCreate(savedInstanceState);

        //Recording Permission
//        ActivityCompat.requestPermissions(this, permissions, 200);

        //Prevent screen from turning off
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        mBinding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(mBinding.getRoot());

        // Ensure Activity can receive focus for hardware keyboard events
        getWindow().getDecorView().setFocusable(true);
        getWindow().getDecorView().setFocusableInTouchMode(true);
        getWindow().getDecorView().requestFocus();

        // Detect connected input devices (for debugging)
        detectInputDevices();

        checkCameraHelper();

        setListeners();

        //init serial-2.0 permission,you must agree
        usbManager = (UsbManager) getSystemService(Context.USB_SERVICE);
        usbDeviceManager = new UsbDeviceManager(this, usbManager);
        usbDeviceManager.init();
        
        // Set UsbDeviceManager instance in KeyBoardManager for enhanced FE0C support
        HidManager.setUsbDeviceManager(usbDeviceManager);
        
        // Set UsbDeviceManager instance in MouseManager for enhanced FE0C support
        HidManager.setUsbDeviceManager(usbDeviceManager);

        // Initialize the mouse event worker thread
        HidManager.initMouse();

        // Initialize mouse mode at startup using MouseModeManager
        com.openterface.AOS.target.MouseMode savedMode =
            com.openterface.AOS.utils.MouseModePreferences.loadMode(this);
        boolean trackpadSensitivity =
            com.openterface.AOS.utils.MouseModePreferences.loadTrackpadSensitivity(this);
        com.openterface.AOS.target.MouseModeManager.setMode(savedMode);
        com.openterface.AOS.target.MouseModeManager.setTrackpadSensitivity(trackpadSensitivity);
        Log.d(TAG, "Mouse mode initialized: " + savedMode + ", trackpad sensitivity: " + trackpadSensitivity);

        // Initialize VNC server components
        vncConfig = new VncServerConfig(this);
        // VNC now only sends changed 32x32 tiles, so pushing at up to 30 fps is
        // cheap and avoids the frame-dropping beat a 15 fps limiter causes with
        // a ~15-20 fps UVC stream (which doubled cursor-move latency).
        vncFrameCapture = new VncFrameCapture(30, vncConfig.getCaptureTolerancePercent());
        bindVncService();

        // Initialize WebRTC server components
        webRtcConfig = new WebRtcConfig(this);
        webRtcInputRouter = new WebRtcInputRouter();
        bindWebRtcService();

        // Initialize RustDesk server components
        rustdeskFrameCapture = new RustDeskFrameCapture(30,
                RustDeskDialogFragment.getCaptureTolerancePercent(this));
        bindRustDeskService();

        // Initialize Target OS Manager
        TargetOsManager.getInstance().initialize(this);

        // Initialize Theme Manager
        ThemeManager.getInstance().initialize(this);
        ThemeManager.getInstance().applyTheme(this);

        //deal mouse click and button ,you can jump CustomTouchListener java
        mCustomTouchListener = new CustomTouchListener(this, usbDeviceManager);

        mBinding.viewMainPreview.setOnTouchListener(mCustomTouchListener);

        // Portrait preview is a centered aspect-ratio band, so pinches landing on the
        // black area around it need their own zoom handler (no-op in landscape layout)
        CustomTouchListener.attachVideoAreaZoomFallback(
                findViewById(R.id.video_area_container));

        // Register BT mouse connection listener to hide/show cursor
        CustomTouchListener.setOnBtMouseConnectionListener(new CustomTouchListener.OnBtMouseConnectionListener() {
            @Override
            public void onBtMouseConnected(boolean connected) {
                runOnUiThread(() -> {
                    // When reconnecting, explicitly cancel any pending cursor restore
                    // and re-hide cursor to prevent flash from system auto-restore
                    if (connected) {
                        CustomTouchListener.cancelBtMouseCursorRestore();
                    }
                    applyBtMousePointerCapture(connected);
                });
            }
        });

        // Setting up the gesture detector
        gestureDetector = new GestureDetector(this, new GestureListener());

        KeyBoardManager keyBoardManager = new KeyBoardManager(this);

        // Check if we're in portrait mode (layout-port has no keyboard overlay buttons)
        boolean isPortraitLayout = (findViewById(R.id.module_selector_bar) != null);
        isPortraitMode = isPortraitLayout;

        // Only initialize landscape keyboard buttons in landscape layout
        // Portrait uses the 4-zone module system instead
        KeyBoardShortCut KeyBoardShortCut = null;
        KeyBoardCtrl KeyBoardCtrlButton = null;
        KeyBoardShift KeyBoardShiftButton = null;
        KeyBoardAlt KeyBoardAltButton = null;
        KeyBoardWin KeyBoardWinButton = null;
        KeyBoardFunction KeyBoardFunction = null;
        KeyBoardSystem KeyBoardSystem = null;
        KeyBoardClose KeyBoardClose = null;
        DrawerLayoutDeal DrawerLayoutDeal = null;

        // Initialize keyboard settings manager
        keyboardSettingsManager = new KeyboardSettingsManager(this);

        if (!isPortraitLayout) {
            // Create KeyPreviewPopup for bubble hint
            KeyPreviewPopup keyPreviewPopup = new KeyPreviewPopup(this);

            //Short Cut Button
            KeyBoardShortCut = new KeyBoardShortCut(mBinding.getRoot());
            //Ctrl Button
            KeyBoardCtrlButton = new KeyBoardCtrl(mBinding.getRoot(), keyPreviewPopup);
            //Shift Button
            KeyBoardShiftButton = new KeyBoardShift(mBinding.getRoot(), keyPreviewPopup);
            //Alt Button
            KeyBoardAltButton = new KeyBoardAlt(mBinding.getRoot(), keyPreviewPopup);
            //Win Button
            KeyBoardWinButton = new KeyBoardWin(mBinding.getRoot(), keyPreviewPopup);
            //FunctionKey Button
            KeyBoardFunction = new KeyBoardFunction(mBinding.getRoot());
            //System Button
            KeyBoardSystem = new KeyBoardSystem(mBinding.getRoot());
            //KeyBoard Close Button
            KeyBoardClose = new KeyBoardClose(mBinding.getRoot());

            // Pass popup and settings to KeyBoardSystem for all-key bubble + sound/vibration
            KeyBoardSystem.setKeyPreviewPopup(keyPreviewPopup);
            KeyBoardSystem.setSettingsManager(keyboardSettingsManager);

            //Drawer Layout
            DrawerLayoutDeal = new DrawerLayoutDeal(this, savedInstanceState, mIsRecording);
        }

        usbDeviceManager.setOnDataReadListener(new UsbDeviceManager.OnDataReadListener() {
            @Override
            public void onDataRead(byte[] data, int length) {
                sendNextCharacter();
            }
        });

        // Track serial/HID channel state so the UI can show a clear "no video input"
        // placeholder (and keep the keyboard button available) when only serial is
        // connected, e.g. HDMI goes straight to an external monitor (issue #37).
        usbDeviceManager.setOnConnectionStatusListener(new UsbDeviceManager.OnConnectionStatusListener() {
            @Override
            public void onConnected(int baudrate) {
                Log.d(TAG, "UsbDeviceManager onConnected: baudrate=" + baudrate);
                runOnUiThread(() -> updateUIControls());
            }

            @Override
            public void onDisconnected() {
                Log.d(TAG, "UsbDeviceManager onDisconnected");
                runOnUiThread(() -> updateUIControls());
            }

            @Override
            public void onError(String error) {
                // Errors are also raised while probing devices without a serial
                // interface; just refresh the UI from the real connection state.
                runOnUiThread(() -> updateUIControls());
            }
        });

        // Enable debugging for FE0C keyboard testing
        // enableKeyboardDebugging(); // Commented out - was auto-typing 'B' key on startup

        // Register debug broadcast receiver
        registerDebugReceiver();
        initMcpServer();
        // Modifier keys (Ctrl, Shift, Alt, Win) are now initialized in their constructors
        // with long-press toggle and press visual feedback

        if (!isPortraitLayout && KeyBoardShortCut != null) {
            KeyBoardShortCut.setShortCutButtonsClickColor();//deal short cut button click color
        }
        if (!isPortraitLayout && KeyBoardFunction != null) {
            KeyBoardFunction.setFunctionButtonsClickColor();//deal function button click color
        }
        if (!isPortraitLayout && KeyBoardSystem != null) {
            KeyBoardSystem.setSystemButtonsClickColor();//deal system button click color
        }
        if (!isPortraitLayout && KeyBoardClose != null) {
            KeyBoardClose.setCloseButtonClickColor();//deal close button click color
        }

        //Keyboard Opacity
        if (!isPortraitLayout) {
            mKeyBoardOpacity = new KeyBoardOpacity(this);
            mKeyBoardOpacity.setOpacityButtonClick();
        }

        // Initialize TouchPad
        initTouchPad();

        // TouchPad toggle button (landscape only)
        if (!isPortraitLayout) {
            ImageButton KeyBoard_TouchPad = findViewById(R.id.KeyBoard_TouchPad);
            if (KeyBoard_TouchPad != null) {
                KeyBoard_TouchPad.setOnClickListener(v -> toggleTouchPadMode());
            }

            if (DrawerLayoutDeal != null) {
                DrawerLayoutDeal.setDrawerLayoutButtonClickColor();//deal drawer layout button click color
            }

            // Input (IME) composer toggle in the landscape keyboard toolbar
            setupLandscapeIme();
        }

        action_device = findViewById(R.id.action_device);
        action_safely_eject = findViewById(R.id.action_safely_eject);

        if (action_device != null) action_device_drawable = action_device.getCompoundDrawables()[1];
        if (action_safely_eject != null) action_safely_eject_drawable = action_safely_eject.getCompoundDrawables()[1];

        //Zoom layout deal
        setCameraViewSecond();
        zoomLayoutDeal = new ZoomLayoutDeal(this, mCameraHelper, mBinding);

        HidManager.setKeyBoardLanguage();

        setLanguage();

        // Initialize portrait 4-zone layout
        initPortraitZones();

    }

    /**
     * Show the keyboard settings dialog (sound and vibration preferences)
     */
    @SuppressLint("ClickableViewAccessibility")
    private void showKeyboardSettingsDialog() {
        if (keyboardSettingsManager == null) {
            keyboardSettingsManager = new KeyboardSettingsManager(this);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.keyboard_settings_title);

        View view = getLayoutInflater().inflate(R.layout.dialog_keyboard_settings, null);
        builder.setView(view);

        // Sound settings
        final androidx.appcompat.widget.SwitchCompat switchKeySound = view.findViewById(R.id.switch_key_sound);
        final SeekBar seekbarVolume = view.findViewById(R.id.seekbar_volume);
        final LinearLayout layoutVolume = view.findViewById(R.id.layout_volume);

        // Vibration settings
        final androidx.appcompat.widget.SwitchCompat switchKeyVibrate = view.findViewById(R.id.switch_key_vibrate);
        final SeekBar seekbarVibrate = view.findViewById(R.id.seekbar_vibrate);
        final LinearLayout layoutVibrate = view.findViewById(R.id.layout_vibrate);

        // Initialize
        switchKeySound.setChecked(keyboardSettingsManager.isSoundEnabled());
        seekbarVolume.setProgress(keyboardSettingsManager.getSoundVolume());
        switchKeyVibrate.setChecked(keyboardSettingsManager.isVibrateEnabled());
        seekbarVibrate.setProgress(keyboardSettingsManager.getVibrateStrength());

        layoutVolume.setVisibility(switchKeySound.isChecked() ? View.VISIBLE : View.GONE);
        layoutVibrate.setVisibility(switchKeyVibrate.isChecked() ? View.VISIBLE : View.GONE);

        switchKeySound.setOnCheckedChangeListener((buttonView, isChecked) -> {
            keyboardSettingsManager.setSoundEnabled(isChecked);
            layoutVolume.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });

        seekbarVolume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) keyboardSettingsManager.setSoundVolume(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        switchKeyVibrate.setOnCheckedChangeListener((buttonView, isChecked) -> {
            keyboardSettingsManager.setVibrateEnabled(isChecked);
            layoutVibrate.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });

        seekbarVibrate.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) keyboardSettingsManager.setVibrateStrength(progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        builder.setPositiveButton(R.string.ok_button, (dialog, which) -> dialog.dismiss());
        builder.setNegativeButton(R.string.permission_cancel, (dialog, which) -> dialog.dismiss());
        builder.show();
    }

    private void setLanguage(){
        Button Left_Than_Button = findViewById(R.id.Left_Than_Button);
        // Get the fully resolved locale code (e.g., "system" -> "ja-rJP")
        LocaleManager localeManager = LocaleManager.getInstance();
        String resolvedLocale = localeManager.getResolvedLocaleCode();

        // Extract the base language for keyboard mapping (e.g., "zh-rCN" -> "zh", "ja-rJP" -> "ja")
        String baseLang = resolvedLocale.contains("-r") ?
            resolvedLocale.substring(0, resolvedLocale.indexOf("-r")) :
            resolvedLocale;

        String keyboardLang = getKeyboardLanguageForLocale(baseLang);

        if (Left_Than_Button != null) Left_Than_Button.setText("");
        KeyBoardSystem.setKeyboardLanguage(keyboardLang);
        KeyBoardFunction.setKeyboardLanguage(keyboardLang);
    }

    /**
     * Maps a language code to the corresponding keyboard layout.
     * Languages without a dedicated keyboard mapping fall back to US layout.
     */
    private String getKeyboardLanguageForLocale(String locale) {
        switch (locale) {
            case "de":
                Log.d(TAG, "German locale, using DE keyboard layout");
                return "de";
            case "en":
            case "us":
                return "us";
            case "zh":
            case "ja":
            case "ko":
            case "es":
            case "fr":
            case "ru":
            case "pt":
            case "ar":
            case "hi":
            case "it":
            case "nl":
            case "pl":
            case "th":
            case "tr":
            case "vi":
                return "us";
            default:
                Log.w(TAG, "Unknown locale: " + locale + ", falling back to US keyboard");
                return "us";
        }
    }

    private void setCameraViewSecond() {
        cameraViewSecond = findViewById(R.id.cameraViewSecond);
        if (cameraViewSecond == null) {
            Log.d(TAG, "cameraViewSecond not found (possibly portrait mode layout)");
            return;
        }
        cameraViewSecond.setAspectRatio(DEFAULT_WIDTH, DEFAULT_HEIGHT);

        cameraViewSecond.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(@NonNull SurfaceHolder holder) {
                if (mCameraHelper != null) {
                    mCameraHelper.addSurface(holder.getSurface(), false);
                }
            }

            @Override
            public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {

            }

            @Override
            public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
                if (mCameraHelper != null) {
                    mCameraHelper.removeSurface(holder.getSurface());
                }
            }
        });
    }


    /**
     * Detect connected input devices for debugging
     */
    private void detectInputDevices() {
        int[] deviceIds = InputDevice.getDeviceIds();
        Log.d(TAG, "=== Connected Input Devices ===");
        for (int deviceId : deviceIds) {
            InputDevice device = InputDevice.getDevice(deviceId);
            if (device != null) {
                boolean isKeyboard = (device.getSources() & InputDevice.SOURCE_KEYBOARD) != 0;
                Log.d(TAG, "Device: " + device.getName()
                    + ", sources: " + device.getSources()
                    + ", isKeyboard: " + isKeyboard
                    + ", vendorId: " + device.getVendorId()
                    + ", productId: " + device.getProductId());
            }
        }
        Log.d(TAG, "=== End Input Devices ===");
    }

    // Key state tracking for hardware keyboard
    private int mLastHardwareKeyCode = 0;
    private boolean mHardwareKeyPressed = false;  // Track if key is currently pressed

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // Check if this is a hardware keyboard or mouse (Bluetooth, USB, etc.)
        if (event.getDevice() != null) {
            int sources = event.getDevice().getSources();

            // ---- Hardware Keyboard ----
            if ((sources & InputDevice.SOURCE_KEYBOARD) != 0) {
                int keyCode = event.getKeyCode();

                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    // Only process if this is the first press (not auto-repeat)
                    // and the same key is not already pressed
                    if (event.getRepeatCount() == 0 && (!mHardwareKeyPressed || keyCode != mLastHardwareKeyCode)) {
                        mLastHardwareKeyCode = keyCode;
                        mHardwareKeyPressed = true;
                        Log.d(TAG, "Hardware key down: " + keyCode + " (" + KeyEvent.keyCodeToString(keyCode) + ")");
                        return handleHardwareKeyDown(event);
                    } else {
                        // Auto-repeat from the keyboard. The target already repeats on
                        // its own because the key stays down, so there is nothing to send.
                        return true;
                    }
                } else if (event.getAction() == KeyEvent.ACTION_UP) {
                    if (keyCode == mLastHardwareKeyCode) {
                        mHardwareKeyPressed = false;
                    }
                    return handleHardwareKeyUp(event);
                }
                return true;
            }

            // ---- Bluetooth Mouse side buttons (BACK / FORWARD) ----
            if ((sources & InputDevice.SOURCE_MOUSE) != 0) {
                int keyCode = event.getKeyCode();
                if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_FORWARD) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                        Log.d(TAG, "BT Mouse side button DOWN: " + KeyEvent.keyCodeToString(keyCode));
                        // Map BACK → mouse button 4 (browser back), FORWARD → button 5
                        String buttonKey = (keyCode == KeyEvent.KEYCODE_BACK) ? "SecBackData" : "SecForwardData";
                        try {
                            com.openterface.AOS.target.HidManager.sendHexRelData(buttonKey, 0, 0, 0, 0);
                        } catch (Exception e) {
                            Log.e(TAG, "BT Mouse side button error: " + e.getMessage());
                        }
                        return true;
                    } else if (event.getAction() == KeyEvent.ACTION_UP) {
                        Log.d(TAG, "BT Mouse side button UP: " + KeyEvent.keyCodeToString(keyCode));
                        try {
                            com.openterface.AOS.target.HidManager.releaseMSRelData();
                        } catch (Exception e) {
                            Log.e(TAG, "BT Mouse side button release error: " + e.getMessage());
                        }
                        return true;
                    }
                }
            }
        }

        // Non-hardware keyboard events, let parent handle
        return super.dispatchKeyEvent(event);
    }

    /**
     * Handle hardware keyboard key down event.
     * Sends a press only. The target OS generates its own auto-repeat while the
     * key stays down, which is what makes holding a key repeat. The matching
     * release is sent from handleHardwareKeyUp().
     */
    private boolean handleHardwareKeyDown(KeyEvent event) {
        int keyCode = event.getKeyCode();

        // Ctrl/Shift/Alt/Meta have no key slot of their own: their state travels in
        // the modifier byte of the next real key press. Sending one on its own puts
        // E0/E1/E2 into the key field, and the target then sees the following key
        // arrive while that bogus key is still held, so it drops it.
        if (isModifierOnlyKey(keyCode)) {
            return true;
        }

        // Use HidManager path (same as on-screen keyboard buttons)
        String functionKey = HidManager.getFunctionKey(event, keyCode);
        String keyName = HidManager.getKeyName(keyCode);

        if (keyName != null && usbDeviceManager != null) {
            HidManager.sendKeyBoardPressQueued(functionKey, keyName);
            return true;
        }
        Log.w(TAG, "Cannot send key - keyName: " + keyName
                + ", usbDeviceManager: " + (usbDeviceManager != null));

        return true;
    }

    /**
     * Modifier keys only contribute to the modifier byte of other keys.
     */
    private static boolean isModifierOnlyKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_CTRL_RIGHT:
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT:
            case KeyEvent.KEYCODE_ALT_LEFT:
            case KeyEvent.KEYCODE_ALT_RIGHT:
            case KeyEvent.KEYCODE_META_LEFT:
            case KeyEvent.KEYCODE_META_RIGHT:
                return true;
            default:
                return false;
        }
    }

    /**
     * Handle hardware keyboard key up event.
     * Releases every key, pairing with the press sent on ACTION_DOWN.
     */
    private boolean handleHardwareKeyUp(KeyEvent event) {
        HidManager.sendKeyBoardReleaseQueued();
        return true;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return CustomTouchListener.handleGenericMotionEvent(event) || super.onGenericMotionEvent(event);
    }

    // Catch BT mouse events at dispatch level (before view consumes them)
    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        int source = event.getSource();
        boolean isMouse = (source & android.view.InputDevice.SOURCE_MOUSE) != 0;
        boolean isTouchpad = (source & android.view.InputDevice.SOURCE_TOUCHPAD) != 0;
        boolean isTouchscreen = (source & android.view.InputDevice.SOURCE_TOUCHSCREEN) != 0;
        int toolType = event.getPointerCount() > 0 ? event.getToolType(0) : -1;

        // Log ALL motion events to diagnose event routing (throttle via action filter)
        if (isMouse || isTouchpad) {
            Log.d(TAG, "dispatchGenericMotionEvent: isMouse=" + isMouse + " isTouchpad=" + isTouchpad
                    + " action=" + event.getAction()
                    + " source=0x" + Integer.toHexString(source)
                    + " toolType=" + toolType
                    + " pointerCount=" + event.getPointerCount());
        }

        // Route touchpad generic motion events (at least ACTION_SCROLL) as well as mouse
        // events: otherwise a touchpad's two-finger scroll is logged and dropped here.
        if (isMouse || isTouchpad) {
            if (CustomTouchListener.handleGenericMotionEvent(event)) {
                return true;
            }
        }
        return super.dispatchGenericMotionEvent(event);
    }

    // Capture touch events during BT mouse button hold
    // Android may send move events as ACTION_MOVE (touch events) when button is pressed
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int source = event.getSource();
        int toolType = event.getPointerCount() > 0 ? event.getToolType(0) : -1;
        int action = event.getActionMasked();
        boolean isMouseTool = (toolType == MotionEvent.TOOL_TYPE_MOUSE);

        // API 34+: a touchpad two-finger scroll arrives as a synthetic single-finger
        // gesture classified CLASSIFICATION_TWO_FINGER_SWIPE, carrying the scroll
        // distance on AXIS_GESTURE_SCROLL_*_DISTANCE. Consume the whole stream as wheel
        // input; if it reached the touch handler it would be treated as a finger drag
        // and move the cursor instead of scrolling.
        if (BtMouseInputHandler.isClassifiedTouchpadScroll(event)) {
            return BtMouseInputHandler.handleTouchpadScrollGesture(event);
        }

        // Log ALL touch events when BT mouse is connected or button is pressed
        if (isMouseTool || BtMouseInputHandler.isBtMouseConnected()) {
            Log.d(TAG, "dispatchTouchEvent: toolType=" + toolType
                    + " action=" + action
                    + " source=0x" + Integer.toHexString(source)
                    + " x=" + event.getX() + " y=" + event.getY()
                    + " buttonState=" + event.getButtonState()
                    + " btMouseButtonPressed=" + BtMouseInputHandler.isBtMouseButtonPressed());
        }

        // Forward mouse-tool touch events to BT mouse handler during drag
        // Some Android versions send BT mouse drag moves as ACTION_MOVE with TOOL_TYPE_MOUSE
        // instead of ACTION_HOVER_MOVE generic motion events
        if (isMouseTool && BtMouseInputHandler.isBtMouseButtonPressed()
                && action == MotionEvent.ACTION_MOVE) {
            if (CustomTouchListener.handleGenericMotionEvent(event)) {
                return true;
            }
        }

        return super.dispatchTouchEvent(event);
    }

    // API 31+: Captured pointer events from BT mouse (system cursor hidden)
    public boolean onCapturedPointerEvent(MotionEvent event) {
        Log.d(TAG, "onCapturedPointerEvent: action=" + event.getAction() + " source=0x" + Integer.toHexString(event.getSource()));
        return CustomTouchListener.handleGenericMotionEvent(event);
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int count, KeyEvent event) {
        String functionKey = HidManager.getFunctionKey(event, keyCode);
        if (event.getAction() == KeyEvent.ACTION_MULTIPLE && event.getCharacters() != null) {
            String characters = event.getCharacters();
            Log.d(TAG, "in this keycode: " + keyCode);
            Log.d(TAG, "in this count: " + count);
            Log.d(TAG, "in this event: " + event);
            Log.d(TAG, "Characters: " + characters);

            for (char Multiple_key : characters.toCharArray()) {
                characterQueue.add(Multiple_key);
            }

            currentFunctionKey = functionKey;
            sendNextCharacter();

            return true;
        }
        return super.onKeyMultiple(keyCode, count, event);
    }

    private void sendNextCharacter() {
        if (!characterQueue.isEmpty() && currentFunctionKey != null) {
            char nextChar = characterQueue.poll();
            String keyName = String.valueOf(nextChar);
            HidManager.sendKeyboardMultiple(keyName);

            HidManager.EmptyKeyboard();

        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        Log.d(TAG, "=== onKeyDown Debug ===");
        Log.d(TAG, "Android KeyCode: " + keyCode + " (" + KeyEvent.keyCodeToString(keyCode) + ")");
        Log.d(TAG, "Event: " + event);

        // Debug trigger: F12 key for FE0C keyboard testing
        if (keyCode == KeyEvent.KEYCODE_F12) {
            Log.d(TAG, "F12 pressed - triggering FE0C keyboard debug test");
            if (usbDeviceManager != null && usbDeviceManager.isConnected()) {
                usbDeviceManager.debugFE0CKeyboard();
                return true;
            } else {
                Log.w(TAG, "Cannot run debug test - UsbDeviceManager not connected");
                return true;
            }
        }

        // Use the new UsbDeviceManager for keyboard handling if available
        if (usbDeviceManager != null && usbDeviceManager.isConnected()) {
            Log.d(TAG, "Using UsbDeviceManager (connected)");
            Log.d(TAG, "Device type: " + (usbDeviceManager.isFE0CDevice() ? "FE0C" : "Other"));
            
            // Convert Android key codes to HID
            int hidKeyCode = UsbDeviceManager.androidKeyToHID(keyCode);
            int modifiers = UsbDeviceManager.getHIDModifiers(event);
            
            Log.d(TAG, "HID KeyCode: 0x" + Integer.toHexString(hidKeyCode));
            Log.d(TAG, "Modifiers: 0x" + Integer.toHexString(modifiers));
            
            if (hidKeyCode != 0) {
                Log.d(TAG, "Sending key via UsbDeviceManager.sendKeyPressWithAutoRelease()");
                // Use the enhanced method with automatic release
                boolean success = usbDeviceManager.sendKeyPressWithAutoRelease(hidKeyCode, modifiers);
                Log.d(TAG, "UsbDeviceManager result: " + (success ? "SUCCESS" : "FAILED"));
                if (success) {
                    mKeyboardRequestSent = true;
                    return true;
                }
            } else {
                Log.w(TAG, "Unsupported key code for HID conversion");
            }
        } else {
            Log.d(TAG, "UsbDeviceManager not available or not connected");
        }
        
        // Fallback to enhanced method first, then original method
        String functionKey = HidManager.getFunctionKey(event, keyCode);
        String keyName = HidManager.getKeyName(keyCode);
        
        Log.d(TAG, "=== FALLBACK METHODS DEBUG ===");
        Log.d(TAG, "FunctionKey: '" + functionKey + "', KeyName: '" + keyName + "'");
        Log.d(TAG, "UsbDeviceManager available: " + (usbDeviceManager != null));
        Log.d(TAG, "UsbDeviceManager connected: " + (usbDeviceManager != null && usbDeviceManager.isConnected()));
        
        // Try enhanced method first (for proper FE0C support)
        if (usbDeviceManager != null) {
            Log.d(TAG, ">>> Trying HidManager.sendKeyBoardDataEnhanced()");
            boolean success = HidManager.sendKeyBoardDataEnhanced(usbDeviceManager, functionKey, keyName);
            Log.d(TAG, "Enhanced method result: " + (success ? "SUCCESS" : "FAILED"));
            if (success) {
                mKeyboardRequestSent = true;
                return true;
            }
        } else {
            Log.w(TAG, "UsbDeviceManager not available for enhanced method");
        }
        
        // Original method as final fallback
        Log.d(TAG, "Using original HidManager.sendKeyBoardData()");
        HidManager.sendKeyBoardData(functionKey, keyName);

        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        Log.d(TAG, "=== onKeyUp Debug ===");
        Log.d(TAG, "Android KeyCode: " + keyCode + " (" + KeyEvent.keyCodeToString(keyCode) + ")");
        Log.d(TAG, "mKeyboardRequestSent: " + mKeyboardRequestSent);
        
        // Check if we're using the new UsbDeviceManager with FE0C device
        if (usbDeviceManager != null && usbDeviceManager.isConnected()) {
            Log.d(TAG, "UsbDeviceManager connected, device type: " + 
                  (usbDeviceManager.isFE0CDevice() ? "FE0C" : "Other"));
            // For FE0C and other devices using UsbDeviceManager, 
            // key release is handled automatically, just reset flag
            if (mKeyboardRequestSent) {
                Log.d(TAG, "Key release handled automatically, resetting flag");
                mKeyboardRequestSent = false;
                return true;
            }
        } else {
            Log.d(TAG, "UsbDeviceManager not connected, using original release logic");
        }
        
        // Original release logic for fallback cases
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                if (mKeyboardRequestSent) {
                    HidManager.EmptyKeyboard();
                    mKeyboardRequestSent = false;
                } else {
                    new Handler(Looper.getMainLooper()).postDelayed(this, 50);
                }
            }
        });
        return super.onKeyUp(keyCode, event);
    }

    //deal long click event
    private class GestureListener extends GestureDetector.SimpleOnGestureListener {
        @Override
        public void onLongPress(MotionEvent e) {
            super.onLongPress(e);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String action = intent.getAction();
        Log.d(TAG, "onNewIntent: action=" + action + " isPortrait=" + isPortraitMode);
        usbDeviceManager.handleUsbDevice(intent);
        if (action != null && action.equals(UsbManager.ACTION_USB_DEVICE_ATTACHED)) {
            UsbDevice device = null;
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice.class);
                } else {
                    device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                }
            } catch (Exception e) {
                Log.w(TAG, "onNewIntent: failed to read EXTRA_DEVICE: " + e.getMessage());
            }
            // This intent is also delivered for serial bridges (CH340 1a86:7523,
            // CH32V208 UART 1a86:fe0c) because device_filter.xml matches them explicitly.
            // Only a UVC device may become the camera candidate; anything else must
            // leave the current camera state untouched.
            if (!isUvcCamera(device)) {
                Log.d(TAG, "onNewIntent: ignoring non-UVC device "
                        + (device != null ? device.getDeviceName()
                        + " vid:pid=" + device.getVendorId() + ":" + device.getProductId() : "null"));
            } else if (!mIsCameraConnected) {
                Log.d(TAG, "onNewIntent: USB camera attached, device=" + device.getDeviceName());
                mUsbDevice = device;
                selectDevice(device);
            } else {
                Log.d(TAG, "onNewIntent: camera already connected, ignoring");
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();

        // Request focus to ensure Activity can receive hardware keyboard events
        getWindow().getDecorView().requestFocus();

        initPreviewView();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Sticky chord modifiers/keys end when the app leaves the foreground.
        KeyBoardSystem.releaseAllChord();
        // Focus can be lost before ACTION_UP arrives. Drop any held key so the
        // target does not keep repeating while the app sits in the background.
        HidManager.sendKeyBoardReleaseQueued();
        // A locked keycap keeps a mouse button down in the host for the same reason.
        HidManager.unlockAll();
        HidManager.releaseMSRelData();
        if (mIsRecording) {
            toggleVideoRecord(false);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        mVideoSignalHandler.removeCallbacks(mVideoSignalWatchdog);
        clearCameraHelper();

        // Stop VNC server
        if (vncService != null && vncServiceBound) {
            vncService.stopServer();
            unbindService(vncServiceConnection);
        }

        // Stop WebRTC server
        if (webRtcService != null && webRtcServiceBound) {
            webRtcService.stopServer();
            unbindService(webRtcServiceConnection);
        }

        // Stop RustDesk server
        if (rustdeskService != null && rustdeskServiceBound) {
            rustdeskService.stopServer();
            unbindService(rustdeskServiceConnection);
        }

        // Release the mouse event worker thread
        HidManager.releaseMouse();

        // Stop the keycap frame queue
        mouseStripExecutor.shutdownNow();

        // Stop MCP server
        stopMcpServer();

        // Cleanup debug broadcast receiver
        if (debugReceiver != null) {
            unregisterReceiver(debugReceiver);
        }

//        usbDeviceManager.release();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // Save current state
        boolean wasPortrait = isPortraitMode;
        ModuleType savedModule = currentModule;

        // Update orientation state
        isPortraitMode = (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT);

        Log.d(TAG, "Configuration changed: " + (isPortraitMode ? "PORTRAIT" : "LANDSCAPE"));

        // The layout is rebuilt below, so the new keycaps are all unlocked. Release the
        // buttons the old ones kept pressed, otherwise every later move is a drag.
        HidManager.unlockAll();
        HidManager.releaseMSRelData();

        // Reload layout for new orientation
        reloadLayoutForOrientation();

        // Restore module state if was expanded
        if (savedModule != ModuleType.NONE && savedModule != null) {
            setModuleState(savedModule, false);
        }

        // Adjust video preview size based on orientation
        if (mCameraHelper != null && mIsCameraConnected) {
            resizePreviewView(mCameraHelper.getPreviewSize());
        }

        // Notify CustomTouchListener about configuration change (for black border overlay)
        CustomTouchListener.onConfigurationChanged();

        Log.d(TAG, "Layout reloaded, module state: " + currentModule);
    }

    /**
     * Reload the layout based on current orientation.
     * Portrait uses the 4-zone layout, landscape uses the original layout.
     */
    private void reloadLayoutForOrientation() {
        Log.d(TAG, "reloadLayoutForOrientation: START, isPortrait=" + isPortraitMode);

        // Create a new context with the correct orientation configuration
        // This forces Android's resource system to load the layout from the correct directory
        // (layout/ for landscape, layout-port/ for portrait)
        Configuration newConfig = new Configuration(getResources().getConfiguration());
        newConfig.orientation = isPortraitMode ? Configuration.ORIENTATION_PORTRAIT : Configuration.ORIENTATION_LANDSCAPE;
        Context configContext = createConfigurationContext(newConfig);

        // Wrap with the Activity's theme to ensure Material components work correctly
        Context themedContext = new android.view.ContextThemeWrapper(configContext, getApplicationInfo().theme);
        LayoutInflater inflater = LayoutInflater.from(themedContext);
        View rootView = inflater.inflate(R.layout.activity_main, null);
        setContentView(rootView);

        // Bind the views from the inflated layout
        mBinding = ActivityMainBinding.bind(rootView);

        // Clear cached module views to ensure they reload in new orientation
        keyboardModuleView = null;
        mouseModuleView = null;
        imeModuleView = null;
        settingsModuleView = null;
        Log.d(TAG, "reloadLayoutForOrientation: layout inflated, module views cleared");

        // Re-check orientation after setting content view
        boolean nowPortrait = (findViewById(R.id.module_selector_bar) != null);
        isPortraitMode = nowPortrait;
        Log.d(TAG, "reloadLayoutForOrientation: nowPortrait=" + nowPortrait);

        // Re-setup all views after layout reload
        setListeners();
        initTouchPad();
        initPortraitZones();
        initPreviewView();
        Log.d(TAG, "reloadLayoutForOrientation: views initialized");

        // Re-attach CustomTouchListener to the new preview view after layout re-inflation
        mCustomTouchListener = new CustomTouchListener(this, usbDeviceManager);
        mBinding.viewMainPreview.setOnTouchListener(mCustomTouchListener);
        CustomTouchListener.attachVideoAreaZoomFallback(
                findViewById(R.id.video_area_container));

        // Update black border overlay for new orientation
        // This will show overlay if BT mouse is connected, and update video rect
        if (mBinding.blackBorderOverlay != null) {
            CustomTouchListener.updateBlackBorderOverlayVisibility();
        }

        // Re-setup DrawerLayoutDeal for new layout (only in landscape)
        if (!nowPortrait) {
            try {
                com.openterface.AOS.drawerLayout.DrawerLayoutDeal drawerLayoutDeal =
                        new com.openterface.AOS.drawerLayout.DrawerLayoutDeal(this, null, mIsRecording);
                drawerLayoutDeal.setDrawerLayoutButtonClickColor();
                Log.d(TAG, "reloadLayoutForOrientation: DrawerLayoutDeal created and buttons wired");
            } catch (Exception e) {
                Log.w(TAG, "reloadLayoutForOrientation: DrawerLayoutDeal failed (expected in portrait): " + e.getMessage());
            }
        }
        // Replace the controller of the previous layout: it still points at the views of
        // the tree that was just thrown away.
        zoomLayoutDeal = null;
        try {
            zoomLayoutDeal = new com.openterface.AOS.drawerLayout.ZoomLayoutDeal(this, mCameraHelper, mBinding);
            Log.d(TAG, "reloadLayoutForOrientation: ZoomLayoutDeal created");
        } catch (Exception e) {
            Log.w(TAG, "reloadLayoutForOrientation: ZoomLayoutDeal failed: " + e.getMessage());
        }

        // Restore keyboard button states (only in landscape)
        if (!nowPortrait) {
            try {
                // Create KeyPreviewPopup for bubble hint
                KeyPreviewPopup restorePreviewPopup = new KeyPreviewPopup(this);

                KeyBoardShortCut KeyBoardShortCut = new KeyBoardShortCut(mBinding.getRoot());
                KeyBoardCtrl KeyBoardCtrlButton = new KeyBoardCtrl(mBinding.getRoot(), restorePreviewPopup);
                KeyBoardShift KeyBoardShiftButton = new KeyBoardShift(mBinding.getRoot(), restorePreviewPopup);
                KeyBoardAlt KeyBoardAltButton = new KeyBoardAlt(mBinding.getRoot(), restorePreviewPopup);
                KeyBoardWin KeyBoardWinButton = new KeyBoardWin(mBinding.getRoot(), restorePreviewPopup);
                KeyBoardFunction KeyBoardFunction = new KeyBoardFunction(mBinding.getRoot());
                KeyBoardSystem KeyBoardSystem = new KeyBoardSystem(mBinding.getRoot());
                KeyBoardClose KeyBoardClose = new KeyBoardClose(mBinding.getRoot());

                // Pass popup and settings to KeyBoardSystem for all-key bubble + sound/vibration
                com.openterface.AOS.KeyBoardClick.KeyBoardSystem.setKeyPreviewPopup(restorePreviewPopup);
                com.openterface.AOS.KeyBoardClick.KeyBoardSystem.setSettingsManager(keyboardSettingsManager);

                KeyBoardShortCut.setShortCutButtonsClickColor();
                KeyBoardFunction.setFunctionButtonsClickColor();
                KeyBoardSystem.setSystemButtonsClickColor();
                KeyBoardClose.setCloseButtonClickColor();

                mKeyBoardOpacity = new KeyBoardOpacity(this);
                mKeyBoardOpacity.setOpacityButtonClick();
                Log.d(TAG, "reloadLayoutForOrientation: keyboard buttons restored");
            } catch (Exception e) {
                Log.e(TAG, "reloadLayoutForOrientation: keyboard init failed", e);
            }

            // Input (IME) composer toggle in the landscape keyboard toolbar
            setupLandscapeIme();
        }

        action_device = findViewById(R.id.action_device);
        action_safely_eject = findViewById(R.id.action_safely_eject);
        if (action_device != null) {
            Drawable[] drawables = action_device.getCompoundDrawables();
            if (drawables.length > 1 && drawables[1] != null) {
                action_device_drawable = drawables[1];
            }
        }
        if (action_safely_eject != null) {
            Drawable[] drawables = action_safely_eject.getCompoundDrawables();
            if (drawables.length > 1 && drawables[1] != null) {
                action_safely_eject_drawable = drawables[1];
            }
        }
        Log.d(TAG, "reloadLayoutForOrientation: action buttons restored");

        setCameraViewSecond();
        setLanguage();
        Log.d(TAG, "reloadLayoutForOrientation: camera view and language set");

        // Reconnect camera surfaces after layout reload if camera is connected
        // Note: We DON'T try to set up the preview here immediately after inflation because
        // the new TextureView's SurfaceTexture is not available yet. It will be set up
        // asynchronously in onSurfaceTextureAvailable when the surface becomes available.
        if (mCameraHelper != null && mIsCameraConnected) {
            Log.d(TAG, "Camera is connected, waiting for onSurfaceTextureAvailable to reconnect preview");
            // Reset tracking - the preview will be set up in onSurfaceTextureAvailable
            mCurrentPreviewSurfaceTexture = null;
            mCurrentPreviewSurface = null;
            mMainSurfaceAdded = false;
        }

        // Update UI controls to reflect current state
        updateUIControls();

        // Re-install the captured-pointer hook after layout reload (BT mouse state persists
        // across rotation)
        if (com.openterface.AOS.serial.CustomTouchListener.isBtMouseConnected()) {
            applyBtMousePointerCapture(true);
            Log.d(TAG, "reloadLayoutForOrientation: BT mouse pointer capture re-applied");
        }

        Log.d(TAG, "reloadLayoutForOrientation: COMPLETE");
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(KEY_PORTRAIT_MODE, isPortraitMode);
        outState.putString(KEY_CURRENT_MODULE, currentModule != null ? currentModule.name() : "NONE");
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        isPortraitMode = savedInstanceState.getBoolean(KEY_PORTRAIT_MODE, false);
        String moduleName = savedInstanceState.getString(KEY_CURRENT_MODULE, "NONE");
        try {
            currentModule = ModuleType.valueOf(moduleName);
        } catch (IllegalArgumentException e) {
            currentModule = ModuleType.NONE;
        }
        if (savedInstanceState != null) {
            isPortraitMode = savedInstanceState.getBoolean(KEY_PORTRAIT_MODE, false);
        }
    }

    private void setListeners() {
        // Only setup floating button listeners for landscape layout
        // Portrait mode uses the Zone 4 tab bar instead
        if (mBinding.keyBoard != null) {
            mBinding.keyBoard.setOnClickListener(v -> {
                // Removed InputMethodManager to prevent Android soft keyboard from appearing
                // InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                // imm.toggleSoftInput(InputMethodManager.SHOW_FORCED,0);
                LinearLayout Fragment_KeyBoard_ShortCut = findViewById(R.id.Fragment_KeyBoard_ShortCut);
                LinearLayout Fragment_KeyBoard_Function = findViewById(R.id.Fragment_KeyBoard_Function);
                LinearLayout Fragment_KeyBoard_System = findViewById(R.id.Fragment_KeyBoard_System);
                LinearLayout keyBoardView = findViewById(R.id.KeyBoard_View);
                Button KeyBoard_ShortCut = findViewById(R.id.KeyBoard_ShortCut);
                Button KeyBoard_Function = findViewById(R.id.KeyBoard_Function);
                ImageButton KeyBoard_System = findViewById(R.id.KeyBoard_System);

                if (keyBoardView != null) {
                    keyBoardView.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            Log.d(TAG,"keyBoardView.getWidth():"+keyBoardView.getWidth() + "keyBoardView.getHeight():"+keyBoardView.getHeight());
                            if (zoomLayoutDeal != null) {
                                zoomLayoutDeal.getViewWidthHeight(keyBoardView.getWidth(), keyBoardView.getHeight());
                            }
                        }
                    });
                    keyBoardView.setVisibility(View.VISIBLE);
                }
                if (mKeyBoardOpacity != null) {
                    mKeyBoardOpacity.restoreOpacity();
                }
                //hide floating button keyboard and set_up_button
                FloatingActionButton keyBoard = findViewById(R.id.keyBoard);
                if (keyBoard != null) keyBoard.setVisibility(View.GONE);
                FloatingActionButton set_up_button = findViewById(R.id.set_up_button);
                if (set_up_button != null) set_up_button.setVisibility(View.GONE);

                if (Fragment_KeyBoard_Function != null) Fragment_KeyBoard_Function.setVisibility(View.GONE);
                if (Fragment_KeyBoard_ShortCut != null) Fragment_KeyBoard_ShortCut.setVisibility(View.GONE);
                if (Fragment_KeyBoard_System != null) Fragment_KeyBoard_System.setVisibility(View.GONE);

                if (KeyBoard_Function != null) KeyBoard_Function.setBackgroundResource(R.drawable.nopress_button_background);
                if (KeyBoard_ShortCut != null) KeyBoard_ShortCut.setBackgroundResource(R.drawable.nopress_button_background);
                if (KeyBoard_System != null) KeyBoard_System.setBackgroundResource(R.drawable.nopress_button_background);

                // Initialize TouchPad settings and help buttons
                initTouchPadButtons();

                // Compact floating keyboard panel: apply size and restore the last
                // dragged position (or center it near the top the first time).
                if (zoomLayoutDeal != null) {
                    zoomLayoutDeal.prepareLandscapeKeyboardPanel();
                }
            });
        }
    }

    public void showCameraControlsDialog() {
        if (mControlsDialog == null) {
            mControlsDialog = new CameraControlsDialogFragment(mCameraHelper);
        }
        // When DialogFragment is not showing
        if (!mControlsDialog.isAdded()) {
            mControlsDialog.show(getSupportFragmentManager(), "camera_controls");
        }
    }

    public void showDeviceListDialog() {
        if (mDeviceListDialog != null && mDeviceListDialog.isAdded()) {
            return;
        }

        mDeviceListDialog = new DeviceListDialogFragment(mCameraHelper, mIsCameraConnected ? mUsbDevice : null);
        mDeviceListDialog.setOnDeviceItemSelectListener(usbDevice -> {
            if (mIsCameraConnected) {
                mCameraHelper.closeCamera();
            }
            mUsbDevice = usbDevice;
            selectDevice(mUsbDevice);
        });
        mDeviceListDialog.show(getSupportFragmentManager(), "device_list");
    }

    public void showVideoFormatDialog() {
        if (mFormatDialog != null && mFormatDialog.isAdded()) {
            return;
        }

        //Determine whether to open the video
        if (mCameraHelper == null || !mIsCameraConnected) {
            Log.e(TAG, "Camera not connected");
            return;
        }

        mFormatDialog = new VideoFormatDialogFragment(mCameraHelper.getSupportedFormatList(), mCameraHelper.getPreviewSize());
        mFormatDialog.setOnVideoFormatSelectListener(size -> {
            if (mIsCameraConnected && !mCameraHelper.isRecording()) {
                mCameraHelper.stopPreview();
                mCameraHelper.setPreviewSize(size);
                mCameraHelper.startPreview();
                setLastKnownPreviewSize(size);
                resizePreviewView(size);
                // save selected preview size
                setSavedPreviewSize(size);
            }
        });

        mFormatDialog.show(getSupportFragmentManager(), "video_format");
    }

    private void closeAllDialogFragment() {
        if (mControlsDialog != null && mControlsDialog.isAdded()) {
            mControlsDialog.dismiss();
        }
        if (mDeviceListDialog != null && mDeviceListDialog.isAdded()) {
            mDeviceListDialog.dismiss();
        }
        if (mFormatDialog != null && mFormatDialog.isAdded()) {
            mFormatDialog.dismiss();
        }
    }

    public void safelyEject() {
        if (mCameraHelper != null) {
            mCameraHelper.closeCamera();

            // Guard against landscape-only views in portrait mode
            if (action_safely_eject_drawable != null && action_safely_eject != null) {
                action_safely_eject_drawable.setColorFilter(ContextCompat.getColor(this,android.R.color.holo_red_light), PorterDuff.Mode.SRC_IN);
                action_safely_eject.setTextColor(ContextCompat.getColor(this,android.R.color.holo_red_light));
            }
            if (action_device_drawable != null && action_device != null) {
                action_device_drawable.setColorFilter(ContextCompat.getColor(this,android.R.color.white), PorterDuff.Mode.SRC_IN);
                action_device.setTextColor(ContextCompat.getColor(this,android.R.color.white));
            }
        }
    }

    /**
     * Get the UsbDeviceManager instance
     * @return the UsbDeviceManager instance
     */
    public UsbDeviceManager getUsbDeviceManager() {
        return usbDeviceManager;
    }

    public void rotateBy(int angle) {
        mPreviewRotation += angle;
        mPreviewRotation %= 360;
        if (mPreviewRotation < 0) {
            mPreviewRotation += 360;
        }

        if (mCameraHelper != null) {
            mCameraHelper.setPreviewConfig(
                    mCameraHelper.getPreviewConfig().setRotation(mPreviewRotation));
        }
    }

    public void flipHorizontally() {
        if (mCameraHelper != null) {
            mCameraHelper.setPreviewConfig(
                    mCameraHelper.getPreviewConfig().setMirror(MirrorMode.MIRROR_VERTICAL));
        }
    }

    public void flipVertically() {
        if (mCameraHelper != null) {
            mCameraHelper.setPreviewConfig(
                    mCameraHelper.getPreviewConfig().setMirror(MirrorMode.MIRROR_HORIZONTAL));
        }
    }

    private void checkCameraHelper() {
        if (!mIsCameraConnected) {
            clearCameraHelper();
        }
        initCameraHelper();
    }

    private void initCameraHelper() {
        if (mCameraHelper == null) {
            mCameraHelper = new CameraHelper();
            mCameraHelper.setStateCallback(mStateCallback);

            setCustomImageCaptureConfig();
            setCustomVideoCaptureConfig();
        }
    }

    private void clearCameraHelper() {
        if (DEBUG) Log.v(TAG, "clearCameraHelper:");
        if (mCameraHelper != null) {
            mCameraHelper.release();
            mCameraHelper = null;
        }
    }

    private void initPreviewView() {
        if (mBinding == null || mBinding.viewMainPreview == null) {
            Log.w(TAG, "initPreviewView: mBinding or viewMainPreview is null, skipping");
            return;
        }
        // Both portrait and landscape: set aspect ratio to match camera buffer.
        // Portrait mode: view will be centered with black bars top/bottom (landscape aspect in portrait screen)
        // Landscape mode: view will fill width with correct height
        mBinding.viewMainPreview.setAspectRatio(mPreviewWidth, mPreviewHeight);
        if (isPortraitMode) {
            // In portrait, ensure TextureView uses MATCH_PARENT width so aspect ratio calculates from width
            ViewGroup.LayoutParams lp = mBinding.viewMainPreview.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            mBinding.viewMainPreview.setLayoutParams(lp);
        }
        Log.d(TAG, "initPreviewView: mPreviewWidth=" + mPreviewWidth + " mPreviewHeight=" + mPreviewHeight + " isPortrait=" + isPortraitMode);

        // Add layout listener to update HID mapping when the view size changes
        mBinding.viewMainPreview.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (left != oldLeft || top != oldTop || right != oldRight || bottom != oldBottom) {
                // CRITICAL: Update HID coordinate mapping with actual displayed dimensions
                // NOT the SurfaceTexture buffer dimensions (which are video resolution)
                int viewWidth = right - left;
                int viewHeight = bottom - top;
                if (viewWidth > 0 && viewHeight > 0) {
                    HidManager.width_height(viewWidth, viewHeight);
                    Log.d(TAG, "Layout changed: updating HID dimensions to " + viewWidth + "x" + viewHeight
                            + " (was buffer size, now actual display size)");
                }
            }
        });

        mBinding.viewMainPreview.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture surface, int width, int height) {
                // Use actual TextureView display dimensions for HID coordinate mapping,
                // NOT the SurfaceTexture buffer dimensions (which are video resolution like 1920x1080)
                // In portrait mode, TextureView displays at ~1080x607, not 1920x1080
                int viewWidth = mBinding.viewMainPreview.getWidth();
                int viewHeight = mBinding.viewMainPreview.getHeight();
                if (viewWidth > 0 && viewHeight > 0) {
                    HidManager.width_height(viewWidth, viewHeight);
                    Log.d(TAG, "onSurfaceTextureAvailable: using TextureView display dimensions " + viewWidth + "x" + viewHeight
                            + " (buffer=" + width + "x" + height + ")");
                } else {
                    // View not laid out yet, OnLayoutChangeListener will update dimensions
                    HidManager.width_height(width, height);
                    Log.d(TAG, "onSurfaceTextureAvailable: TextureView not laid out yet, using buffer " + width + "x" + height
                            + " (will update on layout)");
                }
                if (mCameraHelper != null && mIsCameraConnected && !mMainSurfaceAdded) {
                    // Camera is already connected but surface hasn't been added yet.
                    // This happens when app launches in portrait and onCameraOpen fired
                    // before the TextureView surface was ready (the Runnable in onCameraOpen
                    // exited early because getSurfaceTexture() returned null at that time).
                    Log.d(TAG, "onSurfaceTextureAvailable: camera connected, connecting surface now");

                    // CRITICAL: Get the ACTUAL camera preview size here, not from
                    // mPreviewWidth/mPreviewHeight which may still be DEFAULT (640×480)
                    // if the Runnable in onCameraOpen hasn't updated them yet.
                    Size cameraSize = mCameraHelper.getPreviewSize();
                    if (cameraSize != null && cameraSize.width > 0 && cameraSize.height > 0) {
                        mPreviewWidth = cameraSize.width;
                        mPreviewHeight = cameraSize.height;
                        Log.d(TAG, "onSurfaceTextureAvailable: updated mPreviewWidth=" + mPreviewWidth + " mPreviewHeight=" + mPreviewHeight);
                    }

                    // IMPORTANT: Set buffer size BEFORE creating the Surface.
                    // setAspectRatio uses post() to defer requestLayout(), so onSurfaceTextureSizeChanged
                    // fires AFTER this method returns. Setting the buffer here ensures the Surface
                    // is created with the correct camera resolution.
                    setSurfaceTextureBufferSize(surface, mPreviewWidth, mPreviewHeight);
                    // Set aspect ratio for correct proportions in both modes
                    mBinding.viewMainPreview.setAspectRatio(mPreviewWidth, mPreviewHeight);

                    // Create Surface from SurfaceTexture
                    android.view.Surface previewSurface = new android.view.Surface(surface);
                    // Use RendererHolder pipeline to enable frame distribution to multiple surfaces (including PIP)
                    mCameraHelper.addSurface(previewSurface, false);
                    mCurrentPreviewSurfaceTexture = surface;
                    mCurrentPreviewSurface = previewSurface;
                    mMainSurfaceAdded = true;
                    Log.d(TAG, "onSurfaceTextureAvailable: addSurface called (RendererHolder pipeline), preview=" + mPreviewWidth + "x" + mPreviewHeight);
                    // Restart preview to trigger frame output to the new surface
                    mCameraHelper.startPreview();
                    Log.d(TAG, "onSurfaceTextureAvailable: startPreview called");
                    // Make view visible after surface is ready
                    runOnUiThread(() -> {
                        if (mBinding != null && mBinding.viewMainPreview != null) {
                            mBinding.viewMainPreview.setVisibility(View.VISIBLE);
                            mBinding.viewMainPreview.setKeepScreenOn(true);
                        }
                    });
                    // Portrait mode: apply Matrix to correct stretch after surface is ready
                    if (isPortraitMode && mCustomTouchListener != null) {
                        mBinding.viewMainPreview.post(() -> mCustomTouchListener.applyPortraitZoomTransform());
                    }
                } else if (mIsCameraConnected && surface == mCurrentPreviewSurfaceTexture) {
                    Log.d(TAG, "onSurfaceTextureAvailable: surface already configured by onCameraOpen, skipping duplicate setup");
                } else if (mIsCameraConnected && mMainSurfaceAdded && surface != mCurrentPreviewSurfaceTexture) {
                    // Surface changed (e.g. TextureView was recreated) — reconnect with new surface
                    Log.d(TAG, "onSurfaceTextureAvailable: reconnecting with new surface after orientation/creation change");

                    // Get the actual camera size before creating the Surface
                    Size cameraSize = mCameraHelper != null ? mCameraHelper.getPreviewSize() : null;
                    if (cameraSize != null && cameraSize.width > 0 && cameraSize.height > 0) {
                        mPreviewWidth = cameraSize.width;
                        mPreviewHeight = cameraSize.height;
                    }

                    // Set buffer size BEFORE creating Surface - ensures Surface uses camera resolution
                    setSurfaceTextureBufferSize(surface, mPreviewWidth, mPreviewHeight);
                    // Set aspect ratio for correct proportions in both modes
                    mBinding.viewMainPreview.setAspectRatio(mPreviewWidth, mPreviewHeight);
                    android.view.Surface previewSurface = new android.view.Surface(surface);
                    // Use RendererHolder pipeline to enable frame distribution to multiple surfaces (including PIP)
                    mCameraHelper.addSurface(previewSurface, false);
                    mCurrentPreviewSurfaceTexture = surface;
                    mCurrentPreviewSurface = previewSurface;
                    mMainSurfaceAdded = true;
                    mCameraHelper.startPreview();
                    Log.d(TAG, "onSurfaceTextureAvailable: reconnected surface, preview=" + mPreviewWidth + "x" + mPreviewHeight);
                    runOnUiThread(() -> {
                        if (mBinding != null && mBinding.viewMainPreview != null) {
                            mBinding.viewMainPreview.setVisibility(View.VISIBLE);
                            mBinding.viewMainPreview.setKeepScreenOn(true);
                        }
                    });
                    // Portrait mode: apply Matrix to correct stretch after surface reconnection
                    if (isPortraitMode && mCustomTouchListener != null) {
                        mBinding.viewMainPreview.post(() -> mCustomTouchListener.applyPortraitZoomTransform());
                    }
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture surface, int width, int height) {
                Log.d(TAG, "onSurfaceTextureSizeChanged: " + width + "x" + height +
                    " mMainSurfaceAdded=" + mMainSurfaceAdded + " mIsCameraConnected=" + mIsCameraConnected +
                    " isPortrait=" + isPortraitMode);

                if (mMainSurfaceAdded && mCameraHelper != null && mIsCameraConnected) {
                    // In portrait mode, TextureView is always MATCH_PARENT, size changes only occur during screen rotation.
                    // Skip setAspectRatio (portrait uses Matrix), avoid re-triggering onMeasure which causes flickering.
                    if (!isPortraitMode) {
                        // Surface was already added by onCameraOpen, but the view size changed
                        // (e.g. landscape mode where AspectRatioTextureView's setAspectRatio
                        // triggers onMeasure which changes the view dimensions).
                        // CRITICAL: Remove the OLD Surface from RendererHolder BEFORE adding
                        // a new one. Without removing first, the RendererHolder accumulates
                        // stale Surface objects which causes the preview to render to the
                        // wrong surface (black screen).
                        // Both removeSurface and addSurface post to the same async handler,
                        // so they execute in order: remove first, then add.
                        Log.d(TAG, "onSurfaceTextureSizeChanged: removing old surface and re-adding with new buffer size");
                        if (mCurrentPreviewSurface != null) {
                            mCameraHelper.removeSurface(mCurrentPreviewSurface);
                        }
                        setSurfaceTextureBufferSize(surface, mPreviewWidth, mPreviewHeight);
                        mBinding.viewMainPreview.setAspectRatio(mPreviewWidth, mPreviewHeight);
                        android.view.Surface previewSurface = new android.view.Surface(surface);
                        mCameraHelper.addSurface(previewSurface, false);
                        mCurrentPreviewSurfaceTexture = surface;
                        mCurrentPreviewSurface = previewSurface;
                        mCameraHelper.startPreview();
                        // Keep mMainSurfaceAdded = true — we just re-added it
                    } else {
                        // Portrait mode: surface size changes frequently during keyboard animation, skip surface deletion/recreation to avoid crash.
                        // Still need to set buffer size to camera native resolution to ensure clarity when zoomed.
                        Log.d(TAG, "onSurfaceTextureSizeChanged: portrait mode, updating buffer size without surface recreation");
                        setSurfaceTextureBufferSize(surface, mPreviewWidth, mPreviewHeight);
                        // Reset learned cursor range since TextureView size changed
                        CoordinateConverter.resetLearnedRange();
                        // Update Matrix to recalculate stretch correction
                        if (mCustomTouchListener != null) {
                            mBinding.viewMainPreview.post(() -> mCustomTouchListener.applyPortraitZoomTransform());
                        }
                    }
                } else {
                    // First time or surface was destroyed — set buffer size for later
                    if (!mMainSurfaceAdded) {
                        setSurfaceTextureBufferSize(surface, mPreviewWidth, mPreviewHeight);
                    }
                    // Reset the flag so onSurfaceTextureAvailable will re-add the surface
                    // when the TextureView is fully recreated
                    mMainSurfaceAdded = false;
                    mCurrentPreviewSurface = null;
                }
            }

            @Override
            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture surface) {
                Log.d(TAG, "onSurfaceTextureDestroyed: resetting surface tracking flags");
                if (mCameraHelper != null) {
                    mCameraHelper.removeSurface(surface);
                }
                // Reset the flags so surface can be added again when recreated
                mMainSurfaceAdded = false;
                mCurrentPreviewSurfaceTexture = null;
                mCurrentPreviewSurface = null;
                return false;
            }

            @Override
            public void onSurfaceTextureUpdated(@NonNull SurfaceTexture surface) {
                // A rendered frame means the video signal is alive; clear any
                // "no video signal" placeholder immediately.
                mLastPreviewFrameTs = SystemClock.uptimeMillis();
                if (mShowNoVideoSignal) {
                    mShowNoVideoSignal = false;
                    updateUIControls();
                }
            }
        });
    }

    /**
     * Set SurfaceTexture buffer size to chip resolution for better zoom quality.
     * When the view is smaller than chip resolution, the default buffer would be
     * the view's small size, causing blur when zoomed in. Setting to chip size
     * gives the GPU more source pixels to sample from.
     */
    private void setSurfaceTextureBufferSize(SurfaceTexture surface, int bufferWidth, int bufferHeight) {
        if (surface != null && bufferWidth > 0 && bufferHeight > 0) {
            // Use chip resolution for buffer, not the small view size
            surface.setDefaultBufferSize(bufferWidth, bufferHeight);
            Log.d(TAG, "setSurfaceTextureBufferSize: " + bufferWidth + "x" + bufferHeight);
        }
    }

    /**
     * Returns true if the given USB device exposes a UVC video interface.
     * Openterface boards enumerate the serial/HID bridge as a separate USB device:
     * CH340 (1a86:7523) on Mini-KVM v1, CH32V208 UART (1a86:fe0c) on Mini-KVM v2 /
     * KVM-GO, and CH9329 HID bridges (1a86:e016..e019, 1a86:e329) may also appear.
     * None of them may ever be selected as the camera. Checking the USB class (device
     * or any interface) is the generic way to tell a real UVC camera apart from those
     * bridges; the explicit vendor/product list covers composite devices that hide
     * the video interface behind another class.
     */
    private boolean isUvcCamera(UsbDevice device) {
        if (device == null) {
            return false;
        }
        if (device.getDeviceClass() == UsbConstants.USB_CLASS_VIDEO) {
            return true;
        }
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            if (device.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_VIDEO) {
                return true;
            }
        }
        int vid = device.getVendorId();
        int pid = device.getProductId();
        // Openterface Mini-KVM v1 (534D:2109), KVMGO-VGA (345F:2109), KVMGO (345F:2132)
        return (vid == 0x534D && pid == 0x2109)
                || (vid == 0x345F && (pid == 0x2109 || pid == 0x2132));
    }

    public void attachNewDevice(UsbDevice device) {
        if (device == null) {
            return;
        }
        if (!isUvcCamera(device)) {
            Log.d(TAG, "attachNewDevice: ignoring non-UVC device " + device.getDeviceName()
                    + " vid:pid=" + device.getVendorId() + ":" + device.getProductId());
            return;
        }
        if (mUsbDevice == null) {
            mUsbDevice = device;
            selectDevice(device);
        } else if (!mIsCameraConnected
                && !mUsbDevice.getDeviceName().equals(device.getDeviceName())) {
            // Previous camera candidate never produced a preview (e.g. open failed);
            // switch to the newly attached UVC device instead of staying stuck.
            Log.d(TAG, "attachNewDevice: switching to " + device.getDeviceName());
            mUsbDevice = device;
            selectDevice(device);
        }
    }

    /**
     *     * In Android9+, connected to the UVC CAMERA, CAMERA permission is required
     * @param device
     */
    protected void selectDevice(UsbDevice device) {
        if (DEBUG) Log.v(TAG, "selectDevice:device=" + device.getDeviceName());

        if (isFinishing()) {
            Log.w(TAG, "Activity is finishing, cannot request permissions.");
            return;
        }

        // Check if CAMERA permission is already granted
        boolean hasCameraPermission = ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;

        if (hasCameraPermission) {
            // Already have camera permission, skip the explanation dialog and go straight to connecting
            // This is the common case when replugging a device that was previously connected
            Log.d(TAG, "selectDevice: CAMERA permission already granted, connecting directly");
            connectCamera(device);
        } else {
            // Show permission explanation dialog first to improve UX
            showPermissionExplanationDialog(() -> {
                // After user acknowledges, request CAMERA permission
                requestCameraPermissionAndConnect(device);
            });
        }
    }

    /**
     * Show a dialog explaining why permissions are needed.
     * This improves UX by preparing the user for multiple permission requests.
     */
    private void showPermissionExplanationDialog(Runnable onContinue) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.permission_required_title)
            .setMessage(R.string.permission_explanation_message)
            .setPositiveButton(R.string.permission_continue, (dialog, which) -> {
                onContinue.run();
            })
            .setNegativeButton(R.string.permission_cancel, null)
            .setCancelable(false)
            .show();
    }

    /**
     * Request CAMERA permission and connect to device.
     * Separated from selectDevice for clearer code flow.
     */
    private void requestCameraPermissionAndConnect(UsbDevice device) {
        XXPermissions.with(this)
                .permission(Manifest.permission.CAMERA)
                .request((permissions, all) -> {
                    if (all) {
                        Log.d(TAG, "selectDevice: CAMERA permission granted, connecting camera");
                        connectCamera(device);
                    } else {
                        Log.w(TAG, "selectDevice: CAMERA permission denied");
                        Toast.makeText(this, R.string.permission_camera_denied, Toast.LENGTH_LONG).show();
                    }
                });
    }

    /**
     * Connect to camera after permissions are granted.
     */
    private void connectCamera(UsbDevice device) {
        mIsCameraConnected = false;
        updateUIControls();

        if (mCameraHelper != null) {
            // get usb device
            Log.d(TAG, "selectDevice: calling mCameraHelper.selectDevice()");
            mCameraHelper.selectDevice(device);

            // Guard against landscape-only views in portrait mode
            if (action_device_drawable != null && action_device != null) {
                action_device_drawable.setColorFilter(ContextCompat.getColor(this,android.R.color.holo_red_light), PorterDuff.Mode.SRC_IN);
                action_device.setTextColor(ContextCompat.getColor(this,android.R.color.holo_red_light));
            }
            if (action_safely_eject_drawable != null && action_safely_eject != null) {
                action_safely_eject_drawable.setColorFilter(ContextCompat.getColor(this,android.R.color.white), PorterDuff.Mode.SRC_IN);
                action_safely_eject.setTextColor(ContextCompat.getColor(this,android.R.color.white));
            }
        }
    }

    private class MyCameraHelperCallback implements ICameraHelper.StateCallback {
        @Override
        public void onAttach(UsbDevice device) {
            if (DEBUG) Log.v(TAG, "onAttach:device=" + device.getDeviceName());

            attachNewDevice(device);
        }

        /**
         * After obtaining USB device permissions, connect the USB camera
         */
        @Override
        public void onDeviceOpen(UsbDevice device, boolean isFirstOpen) {
            if (DEBUG) Log.v(TAG, "onDeviceOpen:device=" + device.getDeviceName());

            Size savedPreviewSize = getSavedPreviewSize();
            setLastKnownPreviewSize(savedPreviewSize);
            mCameraHelper.openCamera(savedPreviewSize);

            mCameraHelper.setButtonCallback(new IButtonCallback() {
                @Override
                public void onButton(int button, int state) {
                    Toast.makeText(MainActivity.this, "onButton(button=" + button + "; " +
                            "state=" + state + ")", Toast.LENGTH_SHORT).show();
                }
            });

            // IMPORTANT: Connect serial AFTER the camera has opened and claimed its UVC
            // interfaces. Previously, serial connected first and claimed interfaces on the
            // composite device, which prevented the camera from claiming the video streaming
            // interface. Now camera goes first → serial follows.
            // Small delay to ensure camera has time to claim its interfaces before serial
            // opens its own connection and claims the serial interfaces.
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                usbDeviceManager.connect();
            }, 500);
        }

        @Override
        public void onCameraOpen(UsbDevice device) {
            Log.d(TAG, "onCameraOpen:device=" + device.getDeviceName() + " isPortrait=" + isPortraitMode);
            // Re-register the RustDesk NV12 frame callback on every camera (re)open.
            // After USB re-enumeration the native callback bound to the old UVC
            // session is gone, so a running server stays online but gets zero
            // frames. Restarting capture here reattaches it to the new session.
            if (rustdeskService != null && rustdeskService.isRunning()
                    && (vncService == null || !vncService.isRunning())) {
                restartRustDeskFrameCapture("onCameraOpen");
            }
            // Guard against null mBinding after orientation change
            if (mBinding == null || mBinding.viewMainPreview == null) {
                Log.w(TAG, "onCameraOpen: mBinding or viewMainPreview is null, deferring camera setup");
                mIsCameraConnected = true; // Still mark as connected
                Log.d(TAG, "onCameraOpen: deferred - updateUIControls will be called when surface becomes available");
                // Preview will be set up when surface becomes available
                return;
            }

            boolean hasSurfaceTexture = (mBinding.viewMainPreview.getSurfaceTexture() != null);
            Log.d(TAG, "onCameraOpen: hasSurfaceTexture=" + hasSurfaceTexture);

            // Check if we have a surface texture before proceeding
            if (!hasSurfaceTexture) {
                Log.w(TAG, "onCameraOpen: no surface texture available yet, waiting for onSurfaceTextureAvailable");
                // Don't call startPreview() without surface - it may cause black screen
                // We'll handle this in onSurfaceTextureAvailable when surface becomes available
                mIsCameraConnected = true;
                // Make viewMainPreview VISIBLE so TextureView can create its SurfaceTexture
                // (it was GONE before camera connect, so onSurfaceTextureAvailable never fired)
                updateUIControls();
                return;
            }

            // Make the view visible FIRST to ensure TextureView can properly initialize its SurfaceTexture
            // This is especially important in portrait mode where the layout might not be fully initialized yet
            runOnUiThread(() -> {
                if (mBinding != null && mBinding.viewMainPreview != null) {
                    mBinding.viewMainPreview.setVisibility(View.VISIBLE);
                    mBinding.viewMainPreview.setKeepScreenOn(true);
                    Log.d(TAG, "onCameraOpen: viewMainPreview set VISIBLE BEFORE creating surface");
                }
            });

            // Create Surface from SurfaceTexture in main thread to avoid threading issues.
            // Post to ensure the view has completed its layout pass.
            //
            // IMPORTANT: resizePreviewView is called INSIDE the Runnable (not outside) to ensure:
            // 1. mPreviewWidth/mPreviewHeight are updated BEFORE creating the Surface
            // 2. setSurfaceTextureBufferSize is called BEFORE creating the Surface
            //    (changing buffer size AFTER Surface creation is ignored on some Android versions)
            // 3. The Runnable and Surface creation are atomic on the main thread,
            //    preventing race conditions with onSurfaceTextureSizeChanged
            mBinding.viewMainPreview.post(() -> {
                if (mBinding == null || mBinding.viewMainPreview == null) return;

                // Guard: if onSurfaceTextureAvailable already set up the surface
                // (race condition where callback fires before this Runnable), skip
                if (mMainSurfaceAdded) {
                    Log.d(TAG, "onCameraOpen runnable: surface already added by onSurfaceTextureAvailable, skipping");
                    return;
                }

                SurfaceTexture currentSurfaceTexture = mBinding.viewMainPreview.getSurfaceTexture();
                if (currentSurfaceTexture == null) {
                    Log.w(TAG, "onCameraOpen: SurfaceTexture is null after layout, waiting for onSurfaceTextureAvailable");
                    return;
                }

                // Step 1: Update preview dimensions from camera.
                // This must happen BEFORE creating the Surface, so that
                // mPreviewWidth/mPreviewHeight reflect the actual camera resolution.
                Size previewSize = mCameraHelper != null ? mCameraHelper.getPreviewSize() : null;
                if (previewSize != null && previewSize.width > 0 && previewSize.height > 0) {
                    mPreviewWidth = previewSize.width;
                    mPreviewHeight = previewSize.height;
                    setLastKnownPreviewSize(previewSize);
                    Log.d(TAG, "onCameraOpen runnable: preview size=" + mPreviewWidth + "x" + mPreviewHeight);
                }

                // Step 2: Set aspect ratio on the view (controls how the view is measured)
                // Both modes: use aspect ratio to ensure correct proportions
                mBinding.viewMainPreview.setAspectRatio(mPreviewWidth, mPreviewHeight);

                // Step 3: Set SurfaceTexture buffer size to camera resolution BEFORE creating
                // the Surface. This is the critical step - the buffer size is read by
                // SurfaceTexture when the Surface is created, so it MUST be set first.
                setSurfaceTextureBufferSize(currentSurfaceTexture, mPreviewWidth, mPreviewHeight);

                // Step 4: Create Surface from SurfaceTexture with the correct buffer size
                android.view.Surface previewSurface = new android.view.Surface(currentSurfaceTexture);
                // Use RendererHolder pipeline instead of direct preview to enable frame distribution
                // to multiple surfaces (including PIP/cameraViewSecond).
                // addSurface() adds this as a slave surface to RendererHolder, which receives
                // frames from the camera and distributes them to all registered surfaces.
                mCameraHelper.addSurface(previewSurface, false);
                mCurrentPreviewSurfaceTexture = currentSurfaceTexture;
                mCurrentPreviewSurface = previewSurface;
                mMainSurfaceAdded = true;
                Log.d(TAG, "onCameraOpen: addSurface called for main preview (RendererHolder pipeline)");

                // Guard against landscape-only cameraViewSecond in portrait mode
                if (mBinding.cameraViewSecond != null && mBinding.cameraViewSecond.getHolder() != null
                        && mBinding.cameraViewSecond.getHolder().getSurface() != null
                        && mBinding.cameraViewSecond.getHolder().getSurface().isValid()) {
                    mCameraHelper.addSurface(mBinding.cameraViewSecond.getHolder().getSurface(), false);
                    Log.d(TAG, "onCameraOpen: addSurface called for cameraViewSecond (PIP)");
                }

                // Start preview after adding surfaces to ensure frames flow correctly
                mCameraHelper.startPreview();
                Log.d(TAG, "onCameraOpen: startPreview called after adding surfaces, preview=" + mPreviewWidth + "x" + mPreviewHeight);

                // Portrait mode: apply Matrix to correct stretch after surface is ready
                if (isPortraitMode && mCustomTouchListener != null) {
                    mBinding.viewMainPreview.post(() -> mCustomTouchListener.applyPortraitZoomTransform());
                }
            });

            mIsCameraConnected = true;
            startVideoSignalWatchdog();
            updateUIControls();
//            usbDeviceManager.init();

            // Start VNC frame capture if VNC server is running
            // Use actual camera resolution, not screen dimensions
            Size cameraSize = mCameraHelper.getPreviewSize();
            setLastKnownPreviewSize(cameraSize);
            if (vncService != null && vncService.isRunning() && cameraSize != null) {
                vncFrameCapture.start(mCameraHelper, vncService, cameraSize.width, cameraSize.height);
            }

            // Auto-start VNC server if configured (camera is now ready)
            if (vncConfig.isAutoStart() && vncService != null && !vncService.isRunning()) {
                startVncServer();
            }

            // Auto-start WebRTC server if configured (camera is now ready)
            if (webRtcConfig.isAutoStart() && webRtcService != null && !webRtcService.isRunning() && (vncService == null || !vncService.isRunning())) {
                startWebRtcServer();
            }
        }

        @Override
        public void onCameraClose(UsbDevice device) {
            if (DEBUG) Log.v(TAG, "onCameraClose:device=" + device.getDeviceName());

//            usbDeviceManager.release();

            if (mIsRecording) {
                toggleVideoRecord(false);
            }

            // Stop VNC frame capture
            if (vncFrameCapture != null) {
                vncFrameCapture.stop(mCameraHelper);
            }

            if (mCameraHelper != null && mBinding.viewMainPreview.getSurfaceTexture() != null) {
                mCameraHelper.removeSurface(mBinding.viewMainPreview.getSurfaceTexture());
                // Guard against landscape-only cameraViewSecond in portrait mode
                if (cameraViewSecond != null && cameraViewSecond.getHolder() != null
                        && cameraViewSecond.getHolder().getSurface() != null) {
                    mCameraHelper.removeSurface(cameraViewSecond.getHolder().getSurface());
                }
            }

            // Reset the surface tracking flags when camera closes
            mMainSurfaceAdded = false;
            mCurrentPreviewSurfaceTexture = null;
            mCurrentPreviewSurface = null;

            mIsCameraConnected = false;
            stopVideoSignalWatchdog();
            updateUIControls();

            closeAllDialogFragment();

            if (zoomLayoutDeal != null) {
                zoomLayoutDeal.zoomOut();
            }
        }

        @Override
        public void onDeviceClose(UsbDevice device) {
            if (DEBUG) Log.v(TAG, "onDeviceClose:device=" + device.getDeviceName());
            // Guard against landscape-only views in portrait mode
            if (action_safely_eject_drawable != null && action_safely_eject != null) {
                action_safely_eject_drawable.setColorFilter(ContextCompat.getColor(MainActivity.this,android.R.color.holo_red_light), PorterDuff.Mode.SRC_IN);
                action_safely_eject.setTextColor(ContextCompat.getColor(MainActivity.this,android.R.color.holo_red_light));
            }
            if (action_device_drawable != null && action_device != null) {
                action_device_drawable.setColorFilter(ContextCompat.getColor(MainActivity.this,android.R.color.white), PorterDuff.Mode.SRC_IN);
                action_device.setTextColor(ContextCompat.getColor(MainActivity.this,android.R.color.white));
            }
        }

        @Override
        public void onDetach(UsbDevice device) {
            if (DEBUG) Log.v(TAG, "onDetach:device=" + device.getDeviceName());

            if (device.equals(mUsbDevice)) {
                mUsbDevice = null;
            }
        }

        @Override
        public void onCancel(UsbDevice device) {
            if (DEBUG) Log.v(TAG, "onCancel:device=" + device.getDeviceName());

            if (device.equals(mUsbDevice)) {
                mUsbDevice = null;
            }
        }
    }

    private void resizePreviewView(Size size) {
        // Use actual video dimensions, not screen dimensions, to preserve aspect ratio
        if (size != null && size.width > 0 && size.height > 0) {
            mPreviewWidth = size.width;
            mPreviewHeight = size.height;
        } else {
            // Fallback to screen dimensions if size not available
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    // API 30+: Use WindowMetrics (getDefaultDisplay deprecated)
                    android.graphics.Rect bounds = wm.getCurrentWindowMetrics().getBounds();
                    mPreviewWidth = bounds.width();
                    mPreviewHeight = bounds.height();
                } else {
                    DisplayMetrics metrics = new DisplayMetrics();
                    wm.getDefaultDisplay().getRealMetrics(metrics);
                    mPreviewWidth = metrics.widthPixels;
                    mPreviewHeight = metrics.heightPixels;
                }
            }
        }
        Log.d(TAG, "resizePreviewView: " + mPreviewWidth + "x" + mPreviewHeight + " (mMainSurfaceAdded=" + mMainSurfaceAdded + " isPortrait=" + isPortraitMode + ")");
        // Set the aspect ratio of TextureView to match the aspect ratio of the camera
        // Both modes: use aspect ratio to ensure correct proportions
        mBinding.viewMainPreview.setAspectRatio(mPreviewWidth, mPreviewHeight);
        // Update SurfaceTexture buffer to chip resolution for better zoom quality.
        // IMPORTANT: Only update buffer size if no Surface has been created from this
        // SurfaceTexture yet. Once a Surface is created (mMainSurfaceAdded=true), the
        // buffer size is locked to what was set at Surface creation time. Changing it
        // here would either be ignored or cause the camera to render at the wrong
        // resolution, resulting in a black screen on first portrait launch.
        if (!mMainSurfaceAdded && mBinding.viewMainPreview.getSurfaceTexture() != null) {
            setSurfaceTextureBufferSize(mBinding.viewMainPreview.getSurfaceTexture(), mPreviewWidth, mPreviewHeight);
        } else {
            Log.d(TAG, "resizePreviewView: skipping buffer size update (surface already added)");
        }
    }

    private void startVideoSignalWatchdog() {
        mVideoSignalHandler.removeCallbacks(mVideoSignalWatchdog);
        // Grace period: let the preview deliver its first frame before judging.
        mLastPreviewFrameTs = SystemClock.uptimeMillis();
        mShowNoVideoSignal = false;
        mVideoSignalHandler.postDelayed(mVideoSignalWatchdog, VIDEO_SIGNAL_CHECK_INTERVAL_MS);
    }

    private void stopVideoSignalWatchdog() {
        mVideoSignalHandler.removeCallbacks(mVideoSignalWatchdog);
        mLastPreviewFrameTs = 0;
        mShowNoVideoSignal = false;
    }

    private void updateUIControls() {
        runOnUiThread(() -> {
            boolean serialConnected = usbDeviceManager != null && usbDeviceManager.isConnected();
            Log.d(TAG, "updateUIControls: mIsCameraConnected=" + mIsCameraConnected
                    + " serialConnected=" + serialConnected
                    + " mShowNoVideoSignal=" + mShowNoVideoSignal);

            boolean showNoVideoPlaceholder = false;
            boolean cameraSignalLost = false;

            if (mIsCameraConnected) {
                if (mBinding.viewMainPreview != null) {
                    mBinding.viewMainPreview.setVisibility(View.VISIBLE);
                    Log.d(TAG, "updateUIControls: viewMainPreview set VISIBLE");
                }
                if (mBinding.tvConnectUSBCameraTip != null) {
                    mBinding.tvConnectUSBCameraTip.setVisibility(View.GONE);
                }

                if (mBinding.keyBoard != null) {
                    mBinding.keyBoard.setVisibility(View.VISIBLE);
                }

                // UVC device is up but no frames are arriving (issue #37).
                showNoVideoPlaceholder = mShowNoVideoSignal;
                cameraSignalLost = true;

                Button Recording_Video = findViewById(R.id.Recording_Video);
                if (Recording_Video != null) {
                    Drawable Recording_Video_drawable = Recording_Video.getCompoundDrawables()[1];
                    // Update record button
                    if (mIsRecording) {
                        Recording_Video_drawable.setColorFilter(ContextCompat.getColor(this,android.R.color.holo_red_light), PorterDuff.Mode.SRC_IN);
                        Recording_Video.setTextColor(ContextCompat.getColor(this,android.R.color.holo_red_light));
                    }else{
                        Recording_Video_drawable.setColorFilter(ContextCompat.getColor(this,android.R.color.white), PorterDuff.Mode.SRC_IN);
                        Recording_Video.setTextColor(ContextCompat.getColor(this,android.R.color.white));
                    }
                }

            } else {
                if (mBinding.viewMainPreview != null) {
                    mBinding.viewMainPreview.setVisibility(View.GONE);
                }

                if (serialConnected) {
                    // Serial-only operation: the HID/keyboard channel works but there
                    // is no video device. Explain the blank area and keep the keyboard
                    // button visible so the user can still open it.
                    if (mBinding.tvConnectUSBCameraTip != null) {
                        mBinding.tvConnectUSBCameraTip.setVisibility(View.GONE);
                    }
                    if (mBinding.keyBoard != null) {
                        mBinding.keyBoard.setVisibility(View.VISIBLE);
                    }
                    showNoVideoPlaceholder = true;
                } else {
                    if (mBinding.tvConnectUSBCameraTip != null) {
                        mBinding.tvConnectUSBCameraTip.setVisibility(View.VISIBLE);
                    }
                    if (mBinding.keyBoard != null) {
                        mBinding.keyBoard.setVisibility(View.GONE);
                    }
                }

                if (mBinding.tvVideoRecordTime != null) {
                    mBinding.tvVideoRecordTime.setVisibility(View.GONE);
                }
            }

            if (mBinding.noVideoPlaceholder != null) {
                mBinding.noVideoPlaceholder.setVisibility(
                        showNoVideoPlaceholder ? View.VISIBLE : View.GONE);
                if (showNoVideoPlaceholder) {
                    if (mBinding.tvNoVideoTitle != null) {
                        mBinding.tvNoVideoTitle.setText(cameraSignalLost
                                ? R.string.no_video_signal_title
                                : R.string.no_video_input_title);
                    }
                    if (mBinding.tvNoVideoHint != null) {
                        mBinding.tvNoVideoHint.setText(cameraSignalLost
                                ? R.string.no_video_signal_hint
                                : R.string.no_video_input_hint);
                    }
                }
            }
            invalidateOptionsMenu();
        });
    }

    private Size getSavedPreviewSize() {
        if (mUsbDevice == null) {
            Log.w(TAG, "getSavedPreviewSize: mUsbDevice is null, returning null");
            return null;
        }
        String key = getString(R.string.saved_preview_size) + USBMonitor.getProductKey(mUsbDevice);
        String sizeStr = getPreferences(MODE_PRIVATE).getString(key, null);
        if (TextUtils.isEmpty(sizeStr)) {
            return null;
        }
        Gson gson = new Gson();
        return gson.fromJson(sizeStr, Size.class);
    }

    private void setSavedPreviewSize(Size size) {
        String key = getString(R.string.saved_preview_size) + USBMonitor.getProductKey(mUsbDevice);
        Gson gson = new Gson();
        String json = gson.toJson(size);
        getPreferences(MODE_PRIVATE)
                .edit()
                .putString(key, json)
                .apply();
    }

    private void setCustomImageCaptureConfig() {
//        mCameraHelper.setImageCaptureConfig(
//                mCameraHelper.getImageCaptureConfig().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY));
        mCameraHelper.setImageCaptureConfig(
                mCameraHelper.getImageCaptureConfig().setJpegCompressionQuality(90));
    }

    public void takePicture() {
        if (mIsRecording) {
            return;
        }

        try {

            // Define the directory where the image will be saved
            // Use app-specific external storage (scoped storage compliant on API 29+)
            File baseDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            if (baseDir == null) {
                baseDir = getFilesDir(); // fallback to internal storage
            }
            File directory = new File(baseDir, "Openterface");

            // Create the directory if it does not exist
            if (!directory.exists()) {
                directory.mkdirs();
            }

            // Create a unique file name for the image
            String imageName = "picture_" + System.currentTimeMillis() + ".jpg"; // or .png if you prefer
            File file = new File(directory, imageName);
            ImageCapture.OutputFileOptions options =
                    new ImageCapture.OutputFileOptions.Builder(file).build();
            mCameraHelper.takePicture(options, new ImageCapture.OnImageCaptureCallback() {
                @Override
                public void onImageSaved(@NonNull ImageCapture.OutputFileResults outputFileResults) {
                    Toast.makeText(MainActivity.this,
                            "Saved: \"" + UriHelper.getPath(MainActivity.this, outputFileResults.getSavedUri()) + "\"",
                            Toast.LENGTH_SHORT).show();
                }

                @Override
                public void onError(int imageCaptureError, @NonNull String message, @Nullable Throwable cause) {
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
                }
            });
        } catch (Exception e) {
            Log.e(TAG, e.getLocalizedMessage(), e);
        }
    }

    public void toggleVideoRecord(boolean isRecording) {
        try {
            if (isRecording) {
                if (mIsCameraConnected && mCameraHelper != null && !mCameraHelper.isRecording()) {
                    // Check the recording permission
                    if (ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) 
                            == PackageManager.PERMISSION_GRANTED) {
                        startRecord();
                    } else {
                        // Check if we should show an explanation for why we need the permission
                        if (ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.RECORD_AUDIO)) {
                            // Show an explanation to the user
                            new AlertDialog.Builder(this)
                                    .setTitle(R.string.permission_required)
                                    .setMessage(R.string.recording_permission_required)
                                    .setPositiveButton("OK", (dialog, which) -> {
                                        // Request the permission again
                                        ActivityCompat.requestPermissions(this, 
                                                new String[]{Manifest.permission.RECORD_AUDIO}, 
                                                200);
                                    })
                                    .setNegativeButton("Cancel", null)
                                    .create()
                                    .show();
                        } else {
                            // Request recording permission
                            ActivityCompat.requestPermissions(this, 
                                    new String[]{Manifest.permission.RECORD_AUDIO}, 
                                    200);
                        }
                    }
                }
            } else {
                if (mIsCameraConnected && mCameraHelper != null && mCameraHelper.isRecording()) {
                    stopRecord();
                }
                stopRecordTimer();
            }
        } catch (Exception e) {
            Log.e(TAG, e.getLocalizedMessage(), e);
            stopRecordTimer();
        }

        mIsRecording = isRecording;

        updateUIControls();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 200) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                // The permission acquisition was successful.Start Recording
                if (mIsCameraConnected && mCameraHelper != null && !mCameraHelper.isRecording()) {
                    startRecord();
                }
            } else {
                // The permission was rejected.
                if (!ActivityCompat.shouldShowRequestPermissionRationale(this, Manifest.permission.RECORD_AUDIO)) {
                    // User has permanently denied the permission
                    new AlertDialog.Builder(this)
                            .setTitle(R.string.permission_required)
                            .setMessage(R.string.recording_permission_required_settings)
                            .setPositiveButton("Settings", (dialog, which) -> {
                                // Open app settings
                                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                                Uri uri = Uri.fromParts("package", getPackageName(), null);
                                intent.setData(uri);
                                startActivity(intent);
                            })
                            .setNegativeButton("Cancel", null)
                            .create()
                            .show();
                }
                Toast.makeText(this, "Recording permission is required to record videos", Toast.LENGTH_SHORT).show();
                mIsRecording = false;
                updateUIControls();
            }
        }
    }

    private void setCustomVideoCaptureConfig() {
        mCameraHelper.setVideoCaptureConfig(
                mCameraHelper.getVideoCaptureConfig()
                        .setAudioCaptureEnable(true)
                        .setBitRate((int) (1024 * 1024 * 25 * 0.25))
                        .setVideoFrameRate(25)
                        .setIFrameInterval(1));
    }

    private void startRecord() {

        // Use app-specific external storage (scoped storage compliant on API 29+)
        File baseDir = getExternalFilesDir(Environment.DIRECTORY_MOVIES);
        if (baseDir == null) {
            baseDir = getFilesDir(); // fallback to internal storage
        }
        File directory = new File(baseDir, "Openterface");

        // Create the directory if it does not exist
        if (!directory.exists()) {
            directory.mkdirs();
        }

        // Create a unique file name for the video
        String videoName = "video_" + System.currentTimeMillis() + ".mp4";
        File file = new File(directory, videoName);

        VideoCapture.OutputFileOptions options =
                new VideoCapture.OutputFileOptions.Builder(file).build();
        mCameraHelper.startRecording(options, new VideoCapture.OnVideoCaptureCallback() {
            @Override
            public void onStart() {
                startRecordTimer();
            }

            @Override
            public void onVideoSaved(@NonNull VideoCapture.OutputFileResults outputFileResults) {
                toggleVideoRecord(false);

                Toast.makeText(
                        MainActivity.this,
                        "save \"" + UriHelper.getPath(MainActivity.this, outputFileResults.getSavedUri()) + "\"",
                        Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(int videoCaptureError, @NonNull String message, @Nullable Throwable cause) {
                toggleVideoRecord(false);

                Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void stopRecord() {
        mCameraHelper.stopRecording();
    }

    private void startRecordTimer() {
        runOnUiThread(() -> {
            if (mBinding.tvVideoRecordTime != null) {
                mBinding.tvVideoRecordTime.setVisibility(View.VISIBLE);
            }
        });

        // Set "00:00:00" to record time TextView
        setVideoRecordTimeText(formatTime(0));

        // Start Record Timer
        mRecordStartTime = SystemClock.elapsedRealtime();
        mRecordTimer = new Timer();
        //The timer is refreshed every quarter second
        mRecordTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                long recordTime = (SystemClock.elapsedRealtime() - mRecordStartTime) / 1000;
                if (recordTime > 0) {
                    setVideoRecordTimeText(formatTime(recordTime));
                }
            }
        }, QUARTER_SECOND, QUARTER_SECOND);
    }

    private void stopRecordTimer() {
        runOnUiThread(() -> {
            if (mBinding.tvVideoRecordTime != null) {
                mBinding.tvVideoRecordTime.setVisibility(View.GONE);
            }
        });

        // Stop Record Timer
        mRecordStartTime = 0;
        if (mRecordTimer != null) {
            mRecordTimer.cancel();
            mRecordTimer = null;
        }
        // Set "00:00:00" to record time TextView
        setVideoRecordTimeText(formatTime(0));
    }

    private void setVideoRecordTimeText(String timeText) {
        runOnUiThread(() -> {
            if (mBinding.tvVideoRecordTime != null) {
                mBinding.tvVideoRecordTime.setText(timeText);
            }
        });
    }

    /**
     *
     *
     * @param time seconds
     * @return
     */
    private String formatTime(long time) {
        if (mDecimalFormat == null) {
            mDecimalFormat = new DecimalFormat("00");
        }
        String hh = mDecimalFormat.format(time / 3600);
        String mm = mDecimalFormat.format(time % 3600 / 60);
        String ss = mDecimalFormat.format(time % 60);
        return hh + ":" + mm + ":" + ss;
    }
    
    /**
     * Enable keyboard debugging for FE0C testing
     */
    private void enableKeyboardDebugging() {
        Log.d(TAG, "=== MainActivity Keyboard Debug Enabled ===");
        
        // Enable UsbDeviceManager debugging
        if (usbDeviceManager != null) {
            usbDeviceManager.enableDebugLogging();
            
            // Delayed debug test (wait for device to be ready)
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                if (usbDeviceManager.isConnected()) {
                    usbDeviceManager.debugFE0CKeyboard();
                } else {
                    Log.d(TAG, "Debug: Device not connected yet, skipping test");
                }
            }, 2000); // Wait 2 seconds for device initialization
        }
    }
    
    /**
     * Debug specific key press (can be called from ADB or buttons)
     */
    public void debugKeyPress(int androidKeyCode) {
        Log.d(TAG, "=== Debug Key Press: " + androidKeyCode + " ===");
        
        if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
            Log.e(TAG, "Debug: UsbDeviceManager not ready");
            return;
        }
        
        int hidKeyCode = UsbDeviceManager.androidKeyToHID(androidKeyCode);
        if (hidKeyCode == 0) {
            Log.e(TAG, "Debug: Unsupported key code: " + androidKeyCode);
            return;
        }
        
        Log.d(TAG, "Debug: Android key " + androidKeyCode + " -> HID key 0x" + Integer.toHexString(hidKeyCode));
        
        // Test with debug timing
        usbDeviceManager.debugKeyboardTiming(hidKeyCode, 0);
    }
    
    /**
     * Test keyboard sequence for debugging
     */
    public void testKeyboardSequence() {
        Log.d(TAG, "=== Testing Keyboard Sequence ===");
        
        if (usbDeviceManager == null || !usbDeviceManager.isConnected()) {
            Log.e(TAG, "Debug: UsbDeviceManager not ready");
            return;
        }
        
        // Test sequence: H-E-L-L-O
        int[] testKeys = {
            KeyEvent.KEYCODE_H,  // H
            KeyEvent.KEYCODE_E,  // E  
            KeyEvent.KEYCODE_L,  // L
            KeyEvent.KEYCODE_L,  // L
            KeyEvent.KEYCODE_O   // O
        };
        
        for (int i = 0; i < testKeys.length; i++) {
            final int keyCode = testKeys[i];
            final int delay = i * 200; // 200ms between keys
            
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                debugKeyPress(keyCode);
            }, delay);
        }
    }
    
    private BroadcastReceiver debugReceiver;
    
    /**
     * Register broadcast receiver for remote debugging
     */
    private void registerDebugReceiver() {
        debugReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent.getAction();
                Log.d(TAG, "Debug broadcast received: " + action);
                
                if ("com.openterface.AOS.DEBUG_KEYBOARD".equals(action)) {
                    testKeyboardSequence();
                } else if ("com.openterface.AOS.DEBUG_SINGLE_KEY".equals(action)) {
                    int keyCode = intent.getIntExtra("keyCode", KeyEvent.KEYCODE_A);
                    debugKeyPress(keyCode);
                } else if ("com.openterface.AOS.DEBUG_DEVICE_INFO".equals(action)) {
                    if (usbDeviceManager != null) {
                        usbDeviceManager.debugFE0CKeyboard();
                    }
                } else if ("com.openterface.AOS.DEBUG_MCP_START".equals(action)) {
                    int port = intent.getIntExtra("port", McpServer.DEFAULT_PORT);
                    startMcpServer(port);
                } else if ("com.openterface.AOS.DEBUG_MCP_STOP".equals(action)) {
                    stopMcpServer();
                }
            }
        };
        
        IntentFilter filter = new IntentFilter();
        filter.addAction("com.openterface.AOS.DEBUG_KEYBOARD");
        filter.addAction("com.openterface.AOS.DEBUG_SINGLE_KEY");
        filter.addAction("com.openterface.AOS.DEBUG_DEVICE_INFO");
        filter.addAction("com.openterface.AOS.DEBUG_MCP_START");
        filter.addAction("com.openterface.AOS.DEBUG_MCP_STOP");
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(debugReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            // API 33+ exported/not-exported flags do not exist on older platforms.
            registerReceiver(debugReceiver, filter);
        }
        Log.d(TAG, "Debug broadcast receiver registered");
    }

    // ========================= VNC Server =========================

    private final ServiceConnection vncServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            VncServerService.LocalBinder binder = (VncServerService.LocalBinder) service;
            vncService = binder.getService();
            vncServiceBound = true;
            vncService.setCallback(vncCallback);

            // Auto-start will be handled when camera connects (onCameraOpen)
            // to ensure camera is ready before starting VNC server
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            vncServiceBound = false;
            vncService = null;
        }
    };

    private void bindVncService() {
        Intent intent = new Intent(this, VncServerService.class);
        bindService(intent, vncServiceConnection, Context.BIND_AUTO_CREATE);
    }

    private void startVncServer() {
        if (vncService == null || !vncServiceBound) return;

        // Camera frame callback is exclusive; stop RustDesk first if running
        stopRustDeskServer();

        // Use actual camera resolution, not screen dimensions.
        // Non-blocking: this can run from the UI thread while the camera is reconnecting.
        int width = DEFAULT_WIDTH;
        int height = DEFAULT_HEIGHT;
        Size previewSize = getPreviewSizeNonBlocking();
        if (previewSize != null) {
            width = previewSize.width;
            height = previewSize.height;
        }

        // Store VNC resolution for VNC mouse coordinate mapping (NOT for HID mouse)
        vncServerWidth = width;
        vncServerHeight = height;
        Log.d(TAG, "VNC resolution set to: " + width + "x" + height);
        // DO NOT call HidManager.width_height() here - it would override TextureView dimensions
        // and break touch screen coordinate mapping. VNC uses its own vncServerWidth/Height.

        boolean started = vncService.startServer(vncConfig.getPassword(), vncConfig.getPort(), width, height, vncConfig.getEncoding(), vncConfig.getQualityLevel(), vncConfig.getCompressLevel());
        if (started && mCameraHelper != null) {
            vncFrameCapture.start(mCameraHelper, vncService, width, height);
        }
    }

    public void showVncServerDialog() {
        VncServerSettingsDialogFragment dialog = new VncServerSettingsDialogFragment();
        dialog.setVncService(vncService);
        dialog.setWebrtcAutoStartEnabled(webRtcConfig.isAutoStart());
        dialog.setWebrtcServerRunning(webRtcService != null && webRtcService.isRunning());

        // Pass current camera resolution to dialog.
        // IMPORTANT: use the cached, non-blocking size here. showVncServerDialog()
        // runs on the UI thread and mCameraHelper.getPreviewSize() can block
        // indefinitely in CameraConnectionService while the camera is reconnecting
        // (this was the cause of the VNC dialog ANR).
        final int cameraWidth;
        final int cameraHeight;
        Size previewSize = getPreviewSizeNonBlocking();
        if (previewSize != null) {
            cameraWidth = previewSize.width;
            cameraHeight = previewSize.height;
        } else {
            cameraWidth = DEFAULT_WIDTH;
            cameraHeight = DEFAULT_HEIGHT;
        }
        dialog.setPreviewSize(cameraWidth, cameraHeight);

        dialog.setListener(new VncServerSettingsDialogFragment.OnVncSettingsListener() {
            @Override
            public void onServerStarted(int port, String password) {
                // Store VNC resolution for mouse mapping
                vncServerWidth = cameraWidth;
                vncServerHeight = cameraHeight;
                // Start frame capture when VNC server starts.
                // Reuse the resolution the dialog was created with instead of
                // re-querying CameraHelper on the UI thread (see showVncServerDialog).
                if (mCameraHelper != null) {
                    vncFrameCapture.start(mCameraHelper, vncService, cameraWidth, cameraHeight);
                }
            }

            @Override
            public void onServerStopped() {
                if (vncFrameCapture != null) {
                    vncFrameCapture.stop(mCameraHelper);
                }
            }

            @Override
            public void onSettingsChanged() {
                // Apply frame pacing tolerance immediately (no server restart needed)
                if (vncFrameCapture != null) {
                    vncFrameCapture.setCaptureTolerancePercent(vncConfig.getCaptureTolerancePercent());
                }
            }
        });
        dialog.show(getSupportFragmentManager(), "VncServerSettingsDialog");
    }

    private int lastVncButtonMask = 0;

    /**
     * Convert VNC framebuffer coordinates to HID absolute coordinates [0, 4095].
     * VNC PointerEvent coordinates are already relative to the VNC framebuffer
     * (vncServerWidth x vncServerHeight), while the regular HidManager.sendHexAbs*
     * path normalizes against the preview TextureView dimensions. Sending VNC
     * coordinates through that path scales them by ~1749/1920 = 1.09x and shifts
     * every click down-right. Using the pre-converted HID bypass avoids both the
     * scaling error and any side effect on touch screen mapping.
     */
    private float[] vncPointerToHid(int x, int y) {
        int refWidth = vncServerWidth > 0 ? vncServerWidth : 1920;
        int refHeight = vncServerHeight > 0 ? vncServerHeight : 1080;
        float hidX = Math.max(0f, Math.min(4095f, x / (float) refWidth * 4095f));
        float hidY = Math.max(0f, Math.min(4095f, y / (float) refHeight * 4095f));
        return new float[]{hidX, hidY};
    }

    private void handleVncMouseEvent(int buttonMask, int x, int y) {
        // DO NOT call HidManager.width_height() here - it would override TextureView dimensions
        // and break touch screen coordinate mapping. VNC uses its own vncServerWidth/Height.

        Log.d(TAG, "VNC mouse: button=" + buttonMask + " pos=" + x + "," + y);
        float[] hid = vncPointerToHid(x, y);

        // Button state change detection
        if (buttonMask != lastVncButtonMask) {
            // Button state changed
            if (buttonMask != 0) {
                // Button press - send click
                String mouseClick = "SecNullData";
                if ((buttonMask & 0x01) != 0) mouseClick = "SecLeftData";
                else if ((buttonMask & 0x02) != 0) mouseClick = "SecMiddleData";
                else if ((buttonMask & 0x04) != 0) mouseClick = "SecRightData";
                Log.e(TAG, "VNC mouse click: " + mouseClick);
                HidManager.sendBtMouseHidAbsButtonClickData(mouseClick, hid[0], hid[1]);
            } else {
                // Button release - a plain move would keep the held button pressed
                Log.e(TAG, "VNC mouse release");
                HidManager.sendBtMouseHidAbsReleaseData(hid[0], hid[1]);
            }
            lastVncButtonMask = buttonMask;
        } else {
            // Movement with the same button state: pure move when buttonMask == 0,
            // or a drag when a button is held. doSendHexAbsData keeps the held button
            // (gestureButtons) so the target sees the drag instead of ignoring the move.
            HidManager.sendBtMouseHidAbsData(hid[0], hid[1]);
        }
    }

    private int vncModifierMask = 0;

    private int vncModifierBit(int keysym) {
        switch (keysym) {
            case VncKeyMap.XK_Control_L:
            case VncKeyMap.XK_Control_R: return 0x01;
            case VncKeyMap.XK_Shift_L:
            case VncKeyMap.XK_Shift_R: return 0x02;
            case VncKeyMap.XK_Alt_L:
            case VncKeyMap.XK_Alt_R: return 0x04;
            case VncKeyMap.XK_Meta_L:
            case VncKeyMap.XK_Meta_R:
            case VncKeyMap.XK_Super_L:
            case VncKeyMap.XK_Super_R: return 0x08;
            default: return 0;
        }
    }

    private void handleVncKeyboardEvent(int keysym, boolean down) {
        Log.d(TAG, "VNC keyboard: keysym=0x" + Integer.toHexString(keysym) + " down=" + down);

        if (VncKeyMap.isModifier(keysym)) {
            // CH9329 expects modifiers as a bitmask in the function byte
            // (0x01 Ctrl, 0x02 Shift, 0x04 Alt, 0x08 Win) with no key codes.
            int bit = vncModifierBit(keysym);
            if (down) {
                vncModifierMask |= bit;
            } else {
                vncModifierMask &= ~bit;
            }
            KeyBoardManager.sendModifierState(vncModifierMask);
            return;
        }

        String keyName = VncKeyMap.vncKeysymToKeyName(keysym);
        if (keyName == null) {
            Log.w(TAG, "VNC keysym 0x" + Integer.toHexString(keysym) + " not mapped to keyName");
            return;
        }

        Log.d(TAG, "VNC keyboard: keyName=" + keyName + " down=" + down);
        String functionKey = String.format("%02X", vncModifierMask);
        if (down) {
            HidManager.sendKeyBoardData(functionKey, keyName);
        } else if (vncModifierMask != 0) {
            // Release the key but keep any still-held modifiers applied on the target.
            KeyBoardManager.sendModifierState(vncModifierMask);
        } else {
            HidManager.sendKeyBoardRelease();
        }
    }

    /* ======================== WebRTC Server ======================== */

    /**
     * Callback for WebRTC server events.
     */
    private final WebRtcServerService.WebRtcCallback webRtcCallback = new WebRtcServerService.WebRtcCallback() {
        @Override
        public void onClientConnected(String clientInfo) {
            Log.i(TAG, "WebRTC client connected: " + clientInfo);
        }

        @Override
        public void onClientDisconnected(String clientInfo) {
            Log.i(TAG, "WebRTC client disconnected: " + clientInfo);
        }

        @Override
        public void onServerError(String error) {
            Log.e(TAG, "WebRTC server error: " + error);
        }

        @Override
        public void onMouseEvent(int buttonMask, int x, int y, boolean pressed) {
            if (webRtcInputRouter != null) {
                webRtcInputRouter.onMouseEvent(buttonMask, x, y, pressed);
            }
        }

        @Override
        public void onKeyboardEvent(int keysym, boolean down, int modifier) {
            Log.i(TAG, "MainActivity.onKeyboardEvent: keysym=" + keysym + ", down=" + down + ", modifier=0x" + Integer.toHexString(modifier) + ", router=" + (webRtcInputRouter != null));
            if (webRtcInputRouter != null) {
                webRtcInputRouter.onKeyboardEvent(keysym, down, modifier);
            }
        }

        @Override
        public void onConnectionStateChanged(String state) {
            mLastWebRtcConnectionState = state == null ? "" : state;
            Log.i(TAG, "WebRTC connection state: " + state);
        }
    };

    /**
     * Bind to WebRTC service.
     */
    private void bindWebRtcService() {
        Intent intent = new Intent(this, WebRtcServerService.class);
        bindService(intent, webRtcServiceConnection, Context.BIND_AUTO_CREATE);
    }

    /**
     * Service connection for WebRTC.
     */
    private final ServiceConnection webRtcServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            WebRtcServerService.LocalBinder binder = (WebRtcServerService.LocalBinder) service;
            webRtcService = binder.getService();
            webRtcServiceBound = true;
            webRtcService.setCallback(webRtcCallback);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            webRtcServiceBound = false;
            webRtcService = null;
        }
    };

    /**
     * Start WebRTC server.
     */
    private void startWebRtcServer() {
        if (webRtcService == null || !webRtcServiceBound) return;

        // Camera frame callback is exclusive; stop RustDesk first if running
        stopRustDeskServer();

        WebRtcConfig config = webRtcConfig;

        // Use actual camera resolution (always landscape, regardless of device orientation)
        // Non-blocking: may be called from the UI thread during camera reconnect.
        int width = DEFAULT_WIDTH;
        int height = DEFAULT_HEIGHT;
        Size previewSize = getPreviewSizeNonBlocking();
        if (previewSize != null) {
            width = previewSize.width;
            height = previewSize.height;
        }

        // WebRTC stream is always in camera's native orientation (landscape).
        // No rotation needed - the device orientation doesn't affect the captured content.
        int rotation = 0;

        // Store WebRTC resolution for WebRTC mouse coordinate mapping (NOT for HID mouse)
        webRtcServerWidth = width;
        webRtcServerHeight = height;
        Log.d(TAG, "WebRTC resolution set to: " + width + "x" + height);
        // DO NOT call HidManager.width_height() here - it would override TextureView dimensions
        // and break touch screen coordinate mapping. WebRTC uses its own webRtcServerWidth/Height.

        boolean started = webRtcService.startServer(
                config.getSignallingPort(),
                config.getStunServer(),
                width,
                height,
                config.getVideoFps(),
                rotation
        );

        if (started && mCameraHelper != null) {
            if (webRtcFrameCapture == null) {
                webRtcFrameCapture = new WebRtcFrameCapture(config.getVideoFps(),
                        config.getCaptureTolerancePercent());
            }
            webRtcFrameCapture.start(mCameraHelper, webRtcService, width, height, rotation);

            if (webRtcInputRouter != null) {
                webRtcInputRouter.setFramebufferSize(width, height);
            }
        }
    }


    /**
     * Stop WebRTC server.
     */
    private void stopWebRtcServer() {
        mLastWebRtcStartArgs = null;
        if (webRtcService == null || !webRtcServiceBound) return;

        if (webRtcFrameCapture != null) {
            webRtcFrameCapture.stop(mCameraHelper);
        }
        webRtcService.stopServer();
    }

    /* ======================== RustDesk Server ======================== */

    private final RustDeskServerService.Callback rustdeskCallback = new RustDeskServerService.Callback() {
        @Override public void onClientConnected(String clientInfo) {
            Log.i(TAG, "RustDesk client connected: " + clientInfo);
        }
        @Override public void onClientDisconnected(String clientInfo) {
            Log.i(TAG, "RustDesk client disconnected: " + clientInfo);
        }
        @Override public void onServerError(String error) {
            Log.e(TAG, "RustDesk server error: " + error);
        }
        @Override public void onRelayStateChanged(boolean registered, String detail) {
            Log.i(TAG, "RustDesk relay state: registered=" + registered + " detail=" + detail);
        }
    };

    private final ServiceConnection rustdeskServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            RustDeskServerService.LocalBinder binder = (RustDeskServerService.LocalBinder) service;
            rustdeskService = binder.getService();
            rustdeskServiceBound = true;
            rustdeskService.setCallback(rustdeskCallback);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            rustdeskServiceBound = false;
            rustdeskService = null;
        }
    };

    private void bindRustDeskService() {
        bindService(new Intent(this, RustDeskServerService.class),
                rustdeskServiceConnection, Context.BIND_AUTO_CREATE);
    }

    private void restartRustDeskFrameCapture(String reason) {
        if (mCameraHelper == null || rustdeskService == null || !rustdeskService.isRunning()) return;
        int width = DEFAULT_WIDTH;
        int height = DEFAULT_HEIGHT;
        Size size = getPreviewSizeNonBlocking();
        if (size != null && size.width > 0 && size.height > 0) {
            width = size.width;
            height = size.height;
        }
        if (rustdeskFrameCapture == null) {
            rustdeskFrameCapture = new RustDeskFrameCapture(30,
                    RustDeskDialogFragment.getCaptureTolerancePercent(this));
        }
        rustdeskFrameCapture.setCaptureTolerancePercent(
                RustDeskDialogFragment.getCaptureTolerancePercent(this));
        rustdeskFrameCapture.start(mCameraHelper, rustdeskService, width, height);
        Log.i(TAG, "restartRustDeskFrameCapture(" + reason + "): " + width + "x" + height);
    }

    private void stopRustDeskServer() {
        mLastRustDeskStartArgs = null;
        if (rustdeskService == null || !rustdeskServiceBound) return;
        if (rustdeskFrameCapture != null) {
            rustdeskFrameCapture.stop(mCameraHelper);
        }
        rustdeskService.stopServer();
    }

    /** Show MCP server settings dialog. */
    public void showMcpDialog() {
        McpDialogFragment dialog = new McpDialogFragment();
        dialog.setListener(new McpDialogFragment.Listener() {
            @Override public boolean isMcpRunning() { return MainActivity.this.isMcpServerRunning(); }
            @Override public int getMcpRunningPort() { return MainActivity.this.getMcpServerPort(); }
            @Override public int getMcpSessionCount() { return MainActivity.this.getMcpSessionCount(); }
            @Override public String getMcpToken() { return MainActivity.this.getOrCreateMcpToken(); }
            @Override public List<String> getMcpDeviceIps() { return MainActivity.this.getMcpDeviceIpAddresses(); }
            @Override public boolean isMcpAutoStart() { return MainActivity.this.isMcpAutoStartEnabled(); }
            @Override public void setMcpAutoStart(boolean enabled) { MainActivity.this.setMcpAutoStartEnabled(enabled); }
            @Override public boolean startMcp(int port) { return MainActivity.this.startMcpServer(port); }
            @Override public void stopMcp() { MainActivity.this.stopMcpServer(); }
            @Override public String regenerateMcpToken() { return MainActivity.this.rotateMcpToken(); }
        });
        dialog.show(getSupportFragmentManager(), "McpServerSettingsDialog");
    }

    public void showRustDeskDialog() {
        if (rustdeskService == null || !rustdeskServiceBound) {
            Toast.makeText(this, R.string.rustdesk_service_not_available, Toast.LENGTH_SHORT).show();
            return;
        }
        int cameraWidth = DEFAULT_WIDTH;
        int cameraHeight = DEFAULT_HEIGHT;
        Size previewSize = getPreviewSizeNonBlocking();
        if (previewSize != null) {
            cameraWidth = previewSize.width;
            cameraHeight = previewSize.height;
        }
        RustDeskDialogFragment dialog = new RustDeskDialogFragment();
        dialog.setRustDeskService(rustdeskService);
        dialog.setPreviewSize(cameraWidth, cameraHeight);
        dialog.setOtherServersRunning(
                vncService != null && vncService.isRunning(),
                webRtcService != null && webRtcService.isRunning());
        dialog.setListener(new RustDeskDialogFragment.Listener() {
            @Override
            public void onServerStarted(int port, String password, int width, int height) {
                int tolerance = RustDeskDialogFragment.getCaptureTolerancePercent(MainActivity.this);
                if (rustdeskFrameCapture == null) {
                    rustdeskFrameCapture = new RustDeskFrameCapture(30, tolerance);
                } else {
                    rustdeskFrameCapture.setCaptureTolerancePercent(tolerance);
                }
                if (mCameraHelper != null) {
                    rustdeskFrameCapture.start(mCameraHelper, rustdeskService, width, height);
                }
            }
            @Override
            public void onServerStopped() {
                if (rustdeskFrameCapture != null) {
                    rustdeskFrameCapture.stop(mCameraHelper);
                }
            }
        });
        dialog.show(getSupportFragmentManager(), "RustDeskServerSettingsDialog");
    }

    /**
     * Show WebRTC server settings dialog.
     */
    public void showWebRtcDialog() {
        if (webRtcService == null || !webRtcServiceBound) {
            Toast.makeText(this, "WebRTC service not available", Toast.LENGTH_SHORT).show();
            return;
        }

        WebRtcDialogFragment dialog = new WebRtcDialogFragment();
        dialog.setWebRtcService(webRtcService);
        dialog.setWebRtcConfig(webRtcConfig);
        dialog.setVncAutoStartEnabled(vncConfig.isAutoStart());
        dialog.setVncServerRunning(vncService != null && vncService.isRunning());

        // Pass current camera resolution (non-blocking, safe on the UI thread)
        final int cameraWidth;
        final int cameraHeight;
        Size previewSize = getPreviewSizeNonBlocking();
        if (previewSize != null) {
            cameraWidth = previewSize.width;
            cameraHeight = previewSize.height;
        } else {
            cameraWidth = DEFAULT_WIDTH;
            cameraHeight = DEFAULT_HEIGHT;
        }
        dialog.setPreviewSize(cameraWidth, cameraHeight);
        dialog.setPreviewRotation(mPreviewRotation);

        dialog.setListener(new WebRtcDialogFragment.OnWebRtcSettingsListener() {
            @Override
            public void onServerStarted() {
                // WebRTC stream is always in camera's native orientation (landscape).
                webRtcServerWidth = cameraWidth;
                webRtcServerHeight = cameraHeight;
                if (mCameraHelper != null) {
                    // Use the resolution captured at dialog creation time, or fall back to
                    // querying the camera if available. This ensures frame capture starts
                    // even if the camera preview size isn't set yet.
                    int captureWidth = cameraWidth;
                    int captureHeight = cameraHeight;
                    Size size = getPreviewSizeNonBlocking();
                    if (size != null) {
                        captureWidth = size.width;
                        captureHeight = size.height;
                    }
                    if (webRtcFrameCapture == null) {
                        webRtcFrameCapture = new WebRtcFrameCapture(webRtcConfig.getVideoFps(),
                                webRtcConfig.getCaptureTolerancePercent());
                    } else {
                        webRtcFrameCapture.setCaptureTolerancePercent(
                                webRtcConfig.getCaptureTolerancePercent());
                    }
                    webRtcFrameCapture.start(mCameraHelper, webRtcService, captureWidth, captureHeight, 0);
                    if (webRtcInputRouter != null) {
                        webRtcInputRouter.setFramebufferSize(cameraWidth, cameraHeight);
                    }
                }
            }

            @Override
            public void onServerStopped() {
                if (webRtcFrameCapture != null) {
                    webRtcFrameCapture.stop(mCameraHelper);
                }
            }

            @Override
            public void onSettingsChanged() {
                // Apply frame pacing tolerance immediately (no server restart needed)
                if (webRtcFrameCapture != null && webRtcConfig != null) {
                    webRtcFrameCapture.setCaptureTolerancePercent(
                            webRtcConfig.getCaptureTolerancePercent());
                }
            }
        });

        dialog.show(getSupportFragmentManager(), "WebRtcDialog");
    }

    /* ======================== VNC encoding popup ======================== */
    private TextView tvVncEncodingPopup;
    private Runnable vncEncodingHideRunnable;

    private void showVncEncodingPopup(String ip, String encoding) {
        runOnUiThread(() -> {
            // The popup view is re-inflated on rotation, so always resolve it
            // from the current content view instead of caching a stale reference.
            TextView popup = findViewById(R.id.vnc_encoding_popup);
            tvVncEncodingPopup = popup;
            if (popup == null) {
                Log.d(TAG, "VNC running: " + encoding + " (" + ip + ")");
                return;
            }
            // Cancel any pending hide
            if (vncEncodingHideRunnable != null) {
                popup.removeCallbacks(vncEncodingHideRunnable);
            }
            popup.setText(getString(R.string.vnc_running) + ": " + encoding + " (" + ip + ")");
            popup.setVisibility(View.VISIBLE);
            vncEncodingHideRunnable = () -> popup.setVisibility(View.GONE);
            popup.postDelayed(vncEncodingHideRunnable, 5000);
        });
    }

    // ============================================================
    // Portrait 4-Zone Layout Management
    // ============================================================

    /**
     * Initialize portrait mode zone views and set up listeners.
     * Zone 1: Shortcut Strip (top)
     * Zone 2: Video Stream (center)
     * Zone 3: Module Drawer (hidden by default)
     * Zone 4: Module Selector Bar (bottom)
     */
    private void initPortraitZones() {
        // Try to find portrait-specific views (only exist in portrait layout)
        portraitRootLayout = findViewById(R.id.thisFrameLayout);
        portraitVideoContainer = findViewById(R.id.video_area_container);
        portraitModuleDrawer = findViewById(R.id.module_drawer);
        portraitCollapseHandle = findViewById(R.id.module_collapse_handle);
        portraitModuleContent = findViewById(R.id.module_content_container);
        portraitShortcutStrip = findViewById(R.id.shortcut_strip);

        // Zone 4: Module Selector tabs
        portraitKeyboardTab = findViewById(R.id.tab_keyboard);
        portraitMouseTab = findViewById(R.id.tab_mouse);
        portraitImeTab = findViewById(R.id.tab_ime);
        portraitSettingsTab = findViewById(R.id.tab_settings);
        portraitRotationLockButton = findViewById(R.id.portrait_rotation_lock);
        landscapeRotationLockButton = findViewById(R.id.landscape_rotation_lock);

        // Check if we're in portrait mode by checking if module_selector_bar exists
        // (only portrait layout has this element)
        boolean isPortrait = (findViewById(R.id.module_selector_bar) != null);
        isPortraitMode = isPortrait;

        // The landscape rotation-lock button exists in BOTH orientations (it is part
        // of the landscape toolbar), so it must be wired up before the portrait-only
        // early return below. It used to be registered after the return, which left
        // the button dead in landscape mode.
        if (landscapeRotationLockButton != null) {
            landscapeRotationLockButton.setOnClickListener(v -> toggleRotationLock());
        }

        if (!isPortrait) {
            // In landscape mode, portrait zone views won't exist
            Log.d(TAG, "initPortraitZones: not in portrait, skipping");
            return;
        }

        Log.d(TAG, "initPortraitZones: setting up portrait zone listeners");

        // Set up module tab click listeners
        if (portraitKeyboardTab != null) {
            portraitKeyboardTab.setOnClickListener(v -> toggleModule(ModuleType.KEYBOARD));
        }
        if (portraitMouseTab != null) {
            portraitMouseTab.setOnClickListener(v -> toggleModule(ModuleType.MOUSE));
        }
        if (portraitImeTab != null) {
            portraitImeTab.setOnClickListener(v -> toggleModule(ModuleType.IME));
        }
        if (portraitSettingsTab != null) {
            portraitSettingsTab.setOnClickListener(v -> showFloatingSettings());
        }
        if (portraitRotationLockButton != null) {
            portraitRotationLockButton.setOnClickListener(v -> toggleRotationLock());
        }

        // Collapse handle click listener
        if (portraitCollapseHandle != null) {
            portraitCollapseHandle.setOnClickListener(v -> {
                if (currentModule != ModuleType.NONE) {
                    setModuleState(ModuleType.NONE, true);
                }
            });
        }

        // Setup collapse gesture detector
        collapseGestureDetector = new GestureDetector(this,
            new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onFling(MotionEvent e1, MotionEvent e2,
                                       float velocityX, float velocityY) {
                    // Swipe DOWN to collapse
                    if (velocityY > 500 && Math.abs(velocityY) > Math.abs(velocityX)) {
                        if (currentModule != ModuleType.NONE) {
                            setModuleState(ModuleType.NONE, true);
                            return true;
                        }
                    }
                    return false;
                }
            }
        );

        // Set touch listener on module drawer for swipe collapse
        if (portraitModuleDrawer != null) {
            portraitModuleDrawer.setOnTouchListener((v, event) -> {
                if (collapseGestureDetector != null) {
                    collapseGestureDetector.onTouchEvent(event);
                }
                return false;
            });
        }

        // Update tab visuals for current module state
        updateTabVisuals();

        // Set default module state (hidden)
        setModuleState(currentModule != null ? currentModule : ModuleType.NONE, false);

        // Setup portrait shortcut strip buttons
        setupPortraitShortcutStrip();

        // Update rotation lock button icon to reflect current state
        updateRotationLockButtonIcon();
    }

    /**
     * Setup portrait mode shortcut strip buttons dynamically from active profile.
     * Shows favorites (My Shortcuts) if available, otherwise first N shortcuts from first category.
     * The profile switch button (left) opens the ShortcutHub floating fragment.
     */
    private void setupPortraitShortcutStrip() {
        // Top-left button: open Shortcut Hub directly
        ImageButton profileSwitchButton = findViewById(R.id.shortcut_profile_switch);
        if (profileSwitchButton != null) {
            profileSwitchButton.setOnClickListener(v -> {
                ShortcutHubFloatingFragment fragment = new ShortcutHubFloatingFragment();
                fragment.setOnDismissListener(() -> {
                    // Refresh shortcut strip after closing (config may have changed)
                    setupPortraitShortcutStrip();
                });
                fragment.show(getSupportFragmentManager(), "shortcut_hub_floating");
            });
        }

        // Dynamically populate the shortcut buttons container
        LinearLayout buttonsContainer = findViewById(R.id.shortcut_buttons_container);
        if (buttonsContainer == null) return;

        // Remove all dynamically added buttons (keep only XML-defined ones)
        // We'll remove everything and re-add the settings button at the end
        buttonsContainer.removeAllViews();

        // Get active profile
        ShortcutProfileManager profileManager = ShortcutProfileManager.getInstance(this);
        ShortcutProfile activeProfile = profileManager.getActiveProfile();

        List<ShortcutProfile.Shortcut> displayShortcuts = new ArrayList<>();

        if (activeProfile != null) {
            // First try favorites
            List<ShortcutProfile.Shortcut> favorites = profileManager.getMyShortcuts(activeProfile.id);
            if (!favorites.isEmpty()) {
                displayShortcuts.addAll(favorites);
            } else {
                // Fall back to all shortcuts (handles both old flat list and new categories)
                List<ShortcutProfile.Shortcut> allShortcuts = activeProfile.getAllShortcutsFlat();
                int limit = Math.min(allShortcuts.size(), 8);
                displayShortcuts.addAll(allShortcuts.subList(0, limit));
            }
        }

        // Add shortcut buttons dynamically
        for (ShortcutProfile.Shortcut shortcut : displayShortcuts) {
            Button btn = new Button(this);
            btn.setText(shortcut.label != null ? shortcut.label : shortcut.name);
            btn.setTextSize(11);
            btn.setTextColor(ContextCompat.getColor(this,R.color.text_primary));
            btn.setBackgroundResource(R.drawable.shortcut_button_background);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    (int) (40 * getResources().getDisplayMetrics().density));
            lp.setMargins((int) (3 * getResources().getDisplayMetrics().density), 0,
                    (int) (3 * getResources().getDisplayMetrics().density), 0);
            btn.setLayoutParams(lp);
            btn.setPadding((int) (12 * getResources().getDisplayMetrics().density), 0,
                    (int) (12 * getResources().getDisplayMetrics().density), 0);
            btn.setAllCaps(false);

            btn.setOnClickListener(v -> executePortraitShortcut(shortcut));
            buttonsContainer.addView(btn);
        }

        // Re-add the keyboard settings button at the end
        ImageButton settingsBtn = new ImageButton(this);
        settingsBtn.setImageResource(R.drawable.baseline_settings_24);
        settingsBtn.setScaleType(ImageButton.ScaleType.CENTER_INSIDE);
        settingsBtn.setContentDescription(getString(R.string.keyboard_settings_title));
        int btnSize = (int) (40 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(btnSize, btnSize);
        sLp.setMargins((int) (3 * getResources().getDisplayMetrics().density), 0,
                (int) (3 * getResources().getDisplayMetrics().density), 0);
        settingsBtn.setLayoutParams(sLp);
        settingsBtn.setPadding((int) (10 * getResources().getDisplayMetrics().density),
                (int) (10 * getResources().getDisplayMetrics().density),
                (int) (10 * getResources().getDisplayMetrics().density),
                (int) (10 * getResources().getDisplayMetrics().density));
        settingsBtn.setBackgroundResource(R.drawable.shortcut_button_background);
        settingsBtn.setColorFilter(ContextCompat.getColor(this,R.color.text_primary));
        settingsBtn.setOnClickListener(v -> showKeyboardSettingsDialog());
        buttonsContainer.addView(settingsBtn);
    }

    /**
     * Execute a shortcut from the portrait strip.
     */
    private void executePortraitShortcut(ShortcutProfile.Shortcut shortcut) {
        if (shortcut == null) return;

        String key = hidKeyCodeToString(shortcut.keyCode);
        if (key == null || key.isEmpty()) {
            Toast.makeText(this, getString(R.string.unknown_key), Toast.LENGTH_SHORT).show();
            return;
        }

        // Extract individual modifier flags
        boolean ctrl = (shortcut.modifiers & ShortcutProfile.MOD_CTRL) != 0;
        boolean shift = (shortcut.modifiers & ShortcutProfile.MOD_SHIFT) != 0;
        boolean alt = (shortcut.modifiers & ShortcutProfile.MOD_ALT) != 0;
        boolean win = (shortcut.modifiers & ShortcutProfile.MOD_WIN) != 0;

        Log.d(TAG, "Executing shortcut: ctrl=" + ctrl + " shift=" + shift +
                " alt=" + alt + " win=" + win + " key=" + key);

        // Use HidManager to support both Java and Core implementations
        if (ctrl || shift || alt || win) {
            HidManager.sendKeyBoardFunction(
                    ctrl ? "Ctrl" : "",
                    shift ? "Shift" : "",
                    alt ? "Alt" : "",
                    win ? "Win" : "",
                    key);
        } else {
            HidManager.sendKeyBoardPressAndRelease("", key);
        }
    }

    /**
     * Map HID usage code to the key string expected by KeyBoardManager/HidManager.
     */
    private String hidKeyCodeToString(int keyCode) {
        switch (keyCode) {
            // Letters (a-z)
            case 4: return "A"; case 5: return "B"; case 6: return "C"; case 7: return "D";
            case 8: return "E"; case 9: return "F"; case 10: return "G"; case 11: return "H";
            case 12: return "I"; case 13: return "J"; case 14: return "K"; case 15: return "L";
            case 16: return "M"; case 17: return "N"; case 18: return "O"; case 19: return "P";
            case 20: return "Q"; case 21: return "R"; case 22: return "S"; case 23: return "T";
            case 24: return "U"; case 25: return "V"; case 26: return "W"; case 27: return "X";
            case 28: return "Y"; case 29: return "Z";
            // Numbers (1-0)
            case 30: return "1"; case 31: return "2"; case 32: return "3"; case 33: return "4";
            case 34: return "5"; case 35: return "6"; case 36: return "7"; case 37: return "8";
            case 38: return "9"; case 39: return "0";
            // Enter / Escape / Backspace / Tab / Space
            case 40: return "ENTER"; case 41: return "ESC"; case 42: return "BACKSPACE";
            case 43: return "TAB"; case 44: return "SPACE";
            // Symbols
            case 45: return "-"; case 46: return "="; case 47: return "["; case 48: return "]";
            case 49: return "\\"; case 51: return ";"; case 52: return "'"; case 53: return "`";
            case 54: return ","; case 55: return "."; case 56: return "/";
            // Caps Lock
            case 57: return "CAPSLOCK";
            // Function keys
            case 58: return "F1"; case 59: return "F2"; case 60: return "F3"; case 61: return "F4";
            case 62: return "F5"; case 63: return "F6"; case 64: return "F7"; case 65: return "F8";
            case 66: return "F9"; case 67: return "F10"; case 68: return "F11"; case 69: return "F12";
            // Additional keys
            case 70: return "PRTSC"; case 71: return "SCROLLLOCK"; case 72: return "PAUSE";
            case 73: return "INSERT";
            // Navigation
            case 74: return "HOME"; case 75: return "PAGEUP"; case 76: return "DELETE";
            case 77: return "END"; case 78: return "PAGEDOWN";
            case 79: return "RIGHT"; case 80: return "LEFT"; case 81: return "DOWN"; case 82: return "UP";
            // Num Lock
            case 83: return "NUMLOCK";
            // Numpad operators
            case 84: return "NUMPAD_DIVIDE"; case 85: return "NUMPAD_MULTIPLY";
            case 86: return "NUMPAD_SUBTRACT"; case 87: return "NUMPAD_ADD";
            case 88: return "NUMPAD_ENTER";
            // Numpad digits
            case 89: return "NUMPAD_1"; case 90: return "NUMPAD_2";
            case 91: return "NUMPAD_3"; case 92: return "NUMPAD_4";
            case 93: return "NUMPAD_5"; case 94: return "NUMPAD_6";
            case 95: return "NUMPAD_7"; case 96: return "NUMPAD_8";
            case 97: return "NUMPAD_9"; case 98: return "NUMPAD_0";
            case 99: return "NUMPAD_DECIMAL";
            default: return null;
        }
    }


    @Override
    public void onBackPressed() {
        // Handle back navigation from ShortcutManagerFragment or close module
        if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
            getSupportFragmentManager().popBackStack();
            // After popping, re-inflate the settings module if needed
            if (isPortraitMode && currentModule == ModuleType.SETTINGS && portraitModuleContent != null) {
                settingsModuleView = null; // Clear cache to force recreation
                portraitModuleContent.removeAllViews();
                inflateModuleView(ModuleType.SETTINGS);
            }
            return;
        } else if (isPortraitMode && currentModule != ModuleType.NONE) {
            // Close the current module if back stack is empty and a module is open
            setModuleState(ModuleType.NONE, true);
            return;
        }
        super.onBackPressed();
    }

    private void toggleModule(ModuleType type) {
        if (currentModule == type) {
            // Same module: collapse
            setModuleState(ModuleType.NONE, true);
        } else {
            // Different module: expand
            setModuleState(type, true);
        }
    }

    /**
     * Set the active module and update layout accordingly.
     * Module overlays the bottom of the video stream (fixed 200dp height).
     * Video is NOT pushed up - it stays filling the full dynamic area.
     * Zone 3 is positioned ABOVE Zone 4 (bottom bar).
     * @param type Module to show, or NONE to hide
     * @param animate Whether to animate the transition
     */
    private void setModuleState(ModuleType type, boolean animate) {
        // Switching away from (or collapsing) the keyboard ends any sticky chord so
        // latched modifiers/keys do not stay held on the target while another module shows.
        if (currentModule == ModuleType.KEYBOARD && type != ModuleType.KEYBOARD) {
            KeyBoardSystem.releaseAllChord();
        }
        currentModule = type;

        if (type == ModuleType.NONE) {
            // COLLAPSE: Hide module drawer
            if (portraitModuleDrawer != null) {
                portraitModuleDrawer.setVisibility(View.GONE);
            }
        } else {
            // EXPAND: Show module drawer at bottom
            if (portraitModuleDrawer != null) {
                portraitModuleDrawer.setVisibility(View.VISIBLE);
                // Let the height be determined by content (wrap_content from XML)

                // Inflate or show the appropriate module
                inflateModuleView(type);
            }
        }

        updateTabVisuals();

        // Animate transition
        if (animate && portraitVideoContainer != null) {
            androidx.transition.TransitionManager.beginDelayedTransition(
                (ViewGroup) portraitVideoContainer.getParent(),
                new androidx.transition.ChangeBounds().setDuration(300)
            );
        }
    }

    /**
     * Inflate the appropriate module view into the module content container.
     */
    private void inflateModuleView(ModuleType type) {
        if (portraitModuleContent == null) return;

        // Remove existing module views
        portraitModuleContent.removeAllViews();

        View moduleView = null;
        LayoutInflater inflater = LayoutInflater.from(this);

        switch (type) {
            case KEYBOARD:
                if (keyboardModuleView == null) {
                    keyboardModuleView = inflater.inflate(
                        R.layout.module_portrait_keyboard, portraitModuleContent, false);
                    // Setup keyboard module buttons
                    setupKeyboardModule(keyboardModuleView);
                }
                moduleView = keyboardModuleView;
                break;

            case MOUSE:
                if (mouseModuleView == null) {
                    mouseModuleView = inflater.inflate(
                        R.layout.module_portrait_mouse, portraitModuleContent, false);
                    setupMouseModule(mouseModuleView);
                }
                moduleView = mouseModuleView;
                break;

            case IME:
                if (imeModuleView == null) {
                    imeModuleView = inflater.inflate(
                        R.layout.module_portrait_ime, portraitModuleContent, false);
                    setupImeModule(imeModuleView);
                }
                moduleView = imeModuleView;
                break;

            case SETTINGS:
                if (settingsModuleView == null) {
                    settingsModuleView = inflater.inflate(
                        R.layout.module_portrait_settings, portraitModuleContent, false);
                    setupSettingsModule(settingsModuleView);
                }
                moduleView = settingsModuleView;
                break;
        }

        if (moduleView != null && moduleView.getParent() == null) {
            portraitModuleContent.addView(moduleView);
        }
    }

    /**
     * Setup keyboard module button listeners.
     * NOTE: The existing keyboard classes (KeyBoardShortCut, KeyBoardCtrl, etc.)
     * use activity.findViewById() which expects views in the main activity layout.
     * In portrait module, these views are in the inflated module view.
     * For now, use a try-catch to prevent crashes while we wire up properly.
     */
    private void setupKeyboardModule(View view) {
        try {
            // Create KeyPreviewPopup for bubble hint if not already created
            if (keyPreviewPopup == null) {
                keyPreviewPopup = new KeyPreviewPopup(this);
            }

            KeyBoardShortCut keyBoardShortCut = new KeyBoardShortCut(view);
            KeyBoardCtrl keyBoardCtrl = new KeyBoardCtrl(view, keyPreviewPopup);
            KeyBoardShift keyBoardShift = new KeyBoardShift(view, keyPreviewPopup);
            KeyBoardAlt keyBoardAlt = new KeyBoardAlt(view, keyPreviewPopup);
            KeyBoardWin keyBoardWin = new KeyBoardWin(view, keyPreviewPopup);
            KeyBoardFunction keyBoardFunction = new KeyBoardFunction(view);
            KeyBoardSystem keyBoardSystem = new KeyBoardSystem(view);
            KeyBoardClose keyBoardClose = new KeyBoardClose(view);

            // Pass popup and settings to KeyBoardSystem for all-key bubble + sound/vibration
            KeyBoardSystem.setKeyPreviewPopup(keyPreviewPopup);
            KeyBoardSystem.setSettingsManager(keyboardSettingsManager);

            // Setup CharacterAlternatesPopup for long-press character selection (portrait mode)
            CharacterAlternatesPopup alternatesPopup = new CharacterAlternatesPopup(this);
            KeyBoardSystem.setAlternatesPopup(alternatesPopup);

            keyBoardShortCut.setShortCutButtonsClickColor();
            keyBoardFunction.setFunctionButtonsClickColor();
            keyBoardSystem.setSystemButtonsClickColor();
            keyBoardClose.setCloseButtonClickColor();

            // Use the constructor that accepts rootView for portrait mode
            mKeyBoardOpacity = new KeyBoardOpacity(this, view);
            mKeyBoardOpacity.setOpacityButtonClick();
        } catch (Exception e) {
            Log.w(TAG, "setupKeyboardModule: keyboard init failed: " + e.getMessage());
        }
    }

    /**
     * Setup mouse module for portrait mode.
     * Includes MouseControlStripView (L/M/R) and BasicPortraitScrollStripView.
     */
    private void setupMouseModule(View view) {
        com.openterface.AOS.view.MouseControlStripView portraitMouseStrip =
            view.findViewById(R.id.portrait_mouseButtonStrip);

        if (portraitMouseStrip != null) {
            portraitMouseStrip.setOnMouseClickListener(
                new com.openterface.AOS.view.MouseControlStripView.OnMouseClickListener() {
                    @Override
                    public void onMouseClick(int buttonMask) {
                        String clickType;
                        switch (buttonMask) {
                            case com.openterface.AOS.view.MouseControlStripView.BTN_LEFT:
                                clickType = "SecLeftData"; break;
                            case com.openterface.AOS.view.MouseControlStripView.BTN_RIGHT:
                                clickType = "SecRightData"; break;
                            case com.openterface.AOS.view.MouseControlStripView.BTN_MIDDLE:
                                clickType = "SecMiddleData"; break;
                            default:
                                clickType = "SecNullData";
                        }
                        sendMouseStripPress(clickType);
                    }

                    @Override
                    public void onMouseRelease() {
                        sendMouseStripRelease();
                    }

                    @Override
                    public void onScrollClick() {
                        // Deprecated: scroll handled by BasicPortraitScrollStripView
                    }

                    @Override
                    public void onScrollUp() {
                        // Deprecated: scroll handled by BasicPortraitScrollStripView
                    }

                    @Override
                    public void onScrollDown() {
                        // Deprecated: scroll handled by BasicPortraitScrollStripView
                    }
                });

            // A locked keycap has to keep its button pressed across gestures; report the
            // lock state separately from the press/release callbacks.
            portraitMouseStrip.setOnLockChangeListener(this::applyKeycapLock);
        }

        // Setup scroll strip
        com.openterface.AOS.view.BasicPortraitScrollStripView portraitScrollStrip =
            view.findViewById(R.id.portrait_scroll_strip);

        if (portraitScrollStrip != null) {
            portraitScrollStrip.setOnStripScrollListener(new com.openterface.AOS.view.BasicPortraitScrollStripView.OnStripScrollListener() {
                @Override
                public void onStripScroll(int deltaX, int deltaY) {
                    // deltaY > 0 means scroll up, deltaY < 0 means scroll down
                    if (deltaY != 0) {
                        com.openterface.AOS.target.MouseManager.handleTwoFingerPanSlideUpDown((float) deltaY);
                    }
                }
            });
        }

        // Setup help button — opens touchpad help dialog
        android.widget.ImageButton helpButton = view.findViewById(R.id.btn_mouse_help);
        if (helpButton != null) {
            helpButton.setOnClickListener(v -> com.openterface.AOS.view.TouchPadHelpDialog.show(MainActivity.this));
        }
    }

    /**
     * Keycap press/release frames share one queue: they used to run on two independent
     * threads, so a fast tap could deliver the release before the press and leave the
     * button down in the host.
     */
    private final java.util.concurrent.ExecutorService mouseStripExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    /**
     * Press a keycap button. The button stays pressed until sendMouseStripRelease(): the
     * long-press lock and the "hold L and drag" gesture both rely on it. Releasing it
     * from this side after 30 ms made every hold-to-drag impossible.
     */
    private void sendMouseStripPress(String clickType) {
        HidManager.setHeldButton(clickType);
        String hex = CH9329MSKBMap.MSAbsData().get(clickType);
        final String buttonByte = (hex == null) ? "00" : hex;
        mouseStripExecutor.execute(() -> writeMouseStripFrame(buttonByte));
    }

    /**
     * Release the keycap buttons. Only the buttons that are still locked stay pressed,
     * so unlocking one keycap does not drop another one.
     */
    private void sendMouseStripRelease() {
        HidManager.setHeldButton(null);
        final String buttonByte = String.format("%02X", HidManager.getLockedMask());
        mouseStripExecutor.execute(() -> writeMouseStripFrame(buttonByte));
    }

    /** One relative-mode frame carrying a raw CH9329 button byte. */
    private void writeMouseStripFrame(String buttonHex) {
        try {
            String data = CH9329MSKBMap.getKeyCodeMap().get("prefix1") +
                    CH9329MSKBMap.getKeyCodeMap().get("prefix2") +
                    CH9329MSKBMap.getKeyCodeMap().get("address") +
                    CH9329MSKBMap.CmdData().get("CmdMS_REL") +
                    CH9329MSKBMap.DataLen().get("DataLenRelMS") +
                    CH9329MSKBMap.MSRelData().get("FirstData") +
                    buttonHex + "00" + "00" + "00";
            data += CH9329Function.makeChecksum(data);
            byte[] bytes = CH9329Function.hexStringToByteArray(data);
            if (usbDeviceManager != null && usbDeviceManager.isConnected()) {
                usbDeviceManager.writeData(bytes);
            }
        } catch (Exception e) {
            Log.e(TAG, "Error sending keycap frame: " + e.getMessage());
        }
    }

    /** Keep a locked keycap pressed in the host independently of the touch gestures. */
    private void applyKeycapLock(int buttonMask, boolean locked) {
        String button = keycapName(buttonMask);
        if (button == null) return;
        if (locked) {
            HidManager.lockButton(button);
        } else {
            HidManager.unlockButton(button);
        }
    }

    private static String keycapName(int buttonMask) {
        switch (buttonMask) {
            case com.openterface.AOS.view.MouseControlStripView.BTN_LEFT:
                return "SecLeftData";
            case com.openterface.AOS.view.MouseControlStripView.BTN_MIDDLE:
                return "SecMiddleData";
            case com.openterface.AOS.view.MouseControlStripView.BTN_RIGHT:
                return "SecRightData";
            default:
                return null;
        }
    }

    /**
     * Setup IME module button listeners
     * Updated: TextHidSender for HID send, clear/restore toggle, saved text management, IME insets
     */
    private boolean isSendingText = false;
    private int sendProgress = 0;
    private int sendTotal = 0;
    private ProgressBar imeProgressBar;
    private TextView imeProgressLabel;

    // Clear/Restore undo
    private String undoSnapshot;
    private boolean undoClearEligible;

    // References for Send/Stop toggle
    private java.util.concurrent.atomic.AtomicBoolean cancelSend;
    private android.widget.Button imeSendButton;
    private android.widget.Button imeClearButton;
    private android.widget.Button imeRestoreButton;
    private android.widget.Button imeSaveButton;
    private android.widget.Button imeSavedTextsButton;
    private android.widget.ImageButton imePasteButton;
    private android.widget.ImageButton imeVisibilityToggle;
    private EditText imeTextInput;
    private boolean imeTextMasked;
    private boolean undoSnapshotMasked;
    private android.view.ViewGroup imeSavedTextOverlay;

    // Saved text repository
    private com.openterface.AOS.utils.SavedTextRepository savedTextRepo;

    /**
     * Landscape mode: wire the Input (IME) button in the floating keyboard panel toolbar.
     *
     * <p>Tapping it swaps the key rows for the same text composer used by the portrait
     * Input tab ({@code module_portrait_ime}: paste from clipboard, password masking,
     * USB keystroke send, auto-clear, saved texts, ...) inside the floating keyboard
     * panel. Tapping the Input button again (or tapping System / Shortcut / Function /
     * Close) closes the composer and brings the keys back.
     */
    private void setupLandscapeIme() {
        final ViewGroup imePanel = findViewById(R.id.Fragment_KeyBoard_IME);
        final View imeButton = findViewById(R.id.KeyBoard_IME);
        if (imePanel == null || imeButton == null) return;

        imeButton.setOnClickListener(v -> {
            if (imePanel.getVisibility() == View.VISIBLE) {
                hideLandscapeImePanel(imePanel, imeButton);
                // Restore the default key panel so the toolbar is not left empty
                View systemPanel = findViewById(R.id.Fragment_KeyBoard_System);
                if (systemPanel != null) systemPanel.setVisibility(View.VISIBLE);
                View systemButton = findViewById(R.id.KeyBoard_System);
                if (systemButton != null) systemButton.setBackgroundResource(R.drawable.press_button_background);
            } else {
                // Inflate the composer lazily, and again after the layout is rebuilt
                // (rotation clears imeModuleView).
                if (imeModuleView == null || imeModuleView.getParent() != imePanel) {
                    imePanel.removeAllViews();
                    imeModuleView = LayoutInflater.from(this)
                            .inflate(R.layout.module_portrait_ime, imePanel, false);
                    setupImeModule(imeModuleView);
                    imePanel.addView(imeModuleView);
                }
                hideLandscapeKeyPanels();
                imePanel.setVisibility(View.VISIBLE);
                imeButton.setBackgroundResource(R.drawable.press_button_background);
            }
        });
    }

    /** Hide the landscape Input (IME) composer panel and reset its toolbar button. */
    private void hideLandscapeImePanel(View imePanel, View imeButton) {
        if (imePanel != null) imePanel.setVisibility(View.GONE);
        if (imeButton != null) imeButton.setBackgroundResource(R.drawable.nopress_button_background);
    }

    /** Hide the three landscape key panels (System / Shortcut / Function) and reset their buttons. */
    private void hideLandscapeKeyPanels() {
        int[] panelIds = { R.id.Fragment_KeyBoard_System, R.id.Fragment_KeyBoard_ShortCut, R.id.Fragment_KeyBoard_Function };
        for (int id : panelIds) {
            View panel = findViewById(id);
            if (panel != null) panel.setVisibility(View.GONE);
        }
        int[] buttonIds = { R.id.KeyBoard_System, R.id.KeyBoard_ShortCut, R.id.KeyBoard_Function };
        for (int id : buttonIds) {
            View button = findViewById(id);
            if (button != null) button.setBackgroundResource(R.drawable.nopress_button_background);
        }
    }

    private void setupImeModule(View view) {
        imeSendButton = view.findViewById(R.id.ime_send_button);
        imeClearButton = view.findViewById(R.id.ime_clear_button);
        imeRestoreButton = view.findViewById(R.id.ime_restore_button);
        imeSaveButton = view.findViewById(R.id.ime_save_button);
        imeSavedTextsButton = view.findViewById(R.id.ime_saved_texts_button);
        imePasteButton = view.findViewById(R.id.ime_paste_button);
        imeVisibilityToggle = view.findViewById(R.id.ime_visibility_toggle);
        imeTextInput = view.findViewById(R.id.ime_text_input);
        imeProgressBar = view.findViewById(R.id.ime_send_progress);
        imeProgressLabel = view.findViewById(R.id.ime_send_progress_label);
        imeSavedTextOverlay = view.findViewById(R.id.ime_saved_text_overlay);

        cancelSend = new java.util.concurrent.atomic.AtomicBoolean(false);
        savedTextRepo = new com.openterface.AOS.utils.SavedTextRepository(this);

        // --- Send button ---
        if (imeSendButton != null && imeTextInput != null) {
            imeSendButton.setOnClickListener(v -> {
                if (isSendingText) {
                    // Cancel send
                    cancelSend.set(true);
                    return;
                }
                String text = imeTextInput.getText().toString();
                validateAndSend(text);
            });
        }

        // --- Clear button (independent of restore) ---
        if (imeClearButton != null && imeTextInput != null) {
            imeClearButton.setOnClickListener(v -> {
                if (isSendingText) return;
                String current = imeTextInput.getText().toString();
                if (current.isEmpty()) return;
                // Always remember the last cleared/sent text so Restore can bring it back
                undoSnapshot = current;
                undoSnapshotMasked = imeTextMasked;
                undoClearEligible = true;
                imeTextInput.setText("");
                setImeTextMasked(false);
                updateClearButtonIcon();
                android.util.Log.d(TAG, "Clear: undoSnapshot saved, len=" + current.length() + ", Restore visible");
            });
        }

        // --- Restore button (reuses the last cleared text) ---
        if (imeRestoreButton != null) {
            imeRestoreButton.setOnClickListener(v -> {
                if (isSendingText) return;
                if (undoSnapshot == null || undoSnapshot.isEmpty()) {
                    Toast.makeText(this, getString(R.string.no_text_to_restore), Toast.LENGTH_SHORT).show();
                    return;
                }
                // IMPORTANT: capture into a local variable BEFORE setText().
                // setText() triggers the TextWatcher synchronously, which nulls
                // undoSnapshot (because undoClearEligible is true and length > 0).
                // Without a local, the setSelection() line would NPE.
                final String textToRestore = undoSnapshot;
                final boolean restoreMasked = undoSnapshotMasked;
                if (imeTextInput != null) {
                    imeTextInput.setText(textToRestore);
                    setImeTextMasked(restoreMasked);
                    imeTextInput.setSelection(textToRestore.length());
                }
                // After restore, invalidate the snapshot (one-shot undo)
                undoSnapshot = null;
                undoSnapshotMasked = false;
                undoClearEligible = false;
                updateClearButtonIcon();
                Toast.makeText(this, getString(R.string.restored), Toast.LENGTH_SHORT).show();
            });
        }

        // --- Text watcher: typing or selecting a saved item invalidates undo snapshot ---
        if (imeTextInput != null) {
            imeTextInput.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override
                public void afterTextChanged(android.text.Editable s) {
                    if (s == null || s.length() == 0) {
                        // Editor emptied (Clear or manual delete): clipboard masking is over
                        if (imeTextMasked) setImeTextMasked(false);
                        return;
                    }
                    if (undoClearEligible) {
                        // User typed something new — invalidate the undo snapshot
                        undoClearEligible = false;
                        undoSnapshot = null;
                        undoSnapshotMasked = false;
                        updateClearButtonIcon();
                    }
                }
            });
        }

        // --- Save button ---
        if (imeSaveButton != null && imeTextInput != null) {
            imeSaveButton.setOnClickListener(v -> {
                if (isSendingText) return;
                String text = imeTextInput.getText().toString();
                if (text.isEmpty()) {
                    Toast.makeText(this, getString(R.string.text_empty_cannot_save), Toast.LENGTH_SHORT).show();
                    return;
                }
                com.openterface.AOS.model.SavedTextItem item = savedTextRepo.addFromPlainText(text);
                if (item != null) {
                    Toast.makeText(this, getString(R.string.text_saved), Toast.LENGTH_SHORT).show();
                }
            });
        }

        // --- Saved texts button ---
        if (imeSavedTextsButton != null) {
            imeSavedTextsButton.setOnClickListener(v -> {
                if (isSendingText) return;
                showSavedTextsDialog();
            });
        }

        // --- Paste from system clipboard (issue #38) ---
        if (imePasteButton != null && imeTextInput != null) {
            imePasteButton.setOnClickListener(v -> pasteFromClipboard());
        }

        // --- Reveal clipped text that was pasted as a password (shown only while masked) ---
        if (imeVisibilityToggle != null && imeTextInput != null) {
            imeVisibilityToggle.setOnClickListener(v -> {
                if (isSendingText) return;
                if (imeTextMasked) setImeTextMasked(false);
            });
        }

        // --- IME insets handling ---
        // The portrait drawer is pushed up by the soft keyboard and needs the inset padding.
        // In landscape the composer is a fixed-height floating panel: adding the soft-keyboard
        // inset as bottom padding would crush the editor to nothing, so landscape relies on
        // the window's adjustPan handling instead.
        if (isPortraitMode) {
            setupImeInsets(view);
        }

        // Initial button state
        updateClearButtonIcon();
    }

    /**
     * Read plain text from the system clipboard. Returns null when the clipboard is
     * unavailable/empty or the read is denied by the platform.
     */
    private String readClipboardText() {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return null;
            android.content.ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return null;
            CharSequence text = clip.getItemAt(0).coerceToText(this);
            return text == null ? null : text.toString();
        } catch (Exception e) {
            android.util.Log.w(TAG, "Unable to read clipboard", e);
            return null;
        }
    }

    /**
     * Mask or reveal the IME composer text.
     *
     * <p>Text pasted from the clipboard is masked like a password field by default, so
     * secrets copied from a password manager are not shown in plain text on screen. While
     * masked, the reveal button (eye icon) is shown next to the paste button and the editor
     * reserves extra end padding for it.
     */
    private void setImeTextMasked(boolean masked) {
        imeTextMasked = masked;
        if (imeTextInput != null) {
            imeTextInput.setTransformationMethod(masked
                ? android.text.method.PasswordTransformationMethod.getInstance()
                : null);
            int endDp = masked ? 98 : 52;
            int endPx = Math.round(endDp * getResources().getDisplayMetrics().density);
            imeTextInput.setPadding(
                imeTextInput.getPaddingLeft(),
                imeTextInput.getPaddingTop(),
                endPx,
                imeTextInput.getPaddingBottom());
        }
        if (imeVisibilityToggle != null) {
            imeVisibilityToggle.setVisibility(masked ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * Paste the system clipboard text into the IME composer at the current cursor /
     * selection. Pasted text is masked like a password by default (clipboard content is
     * often a credential); the reveal button lets the user check it before sending. The
     * user then sends it with the existing Send button (which handles non-ASCII and
     * long-text warnings and the progress bar).
     */
    private void pasteFromClipboard() {
        if (isSendingText || imeTextInput == null) return;
        String clip = readClipboardText();
        if (clip == null || clip.isEmpty()) {
            Toast.makeText(this, getString(R.string.ime_clipboard_empty), Toast.LENGTH_SHORT).show();
            return;
        }
        int selStart = imeTextInput.getSelectionStart();
        int selEnd = imeTextInput.getSelectionEnd();
        com.openterface.AOS.utils.ClipboardTextInserter.Result result =
            com.openterface.AOS.utils.ClipboardTextInserter.insert(imeTextInput.getText(), selStart, selEnd, clip);
        imeTextInput.setText(result.text);
        setImeTextMasked(true);
        imeTextInput.setSelection(Math.min(result.cursor, result.text.length()));
        android.util.Log.d(TAG, "Pasted clipboard text into IME composer (masked), len=" + clip.length());
    }

    private void setupImeInsets(View root) {
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            androidx.core.graphics.Insets bars = windowInsets.getInsets(androidx.core.view.WindowInsetsCompat.Type.navigationBars());
            androidx.core.graphics.Insets cut = windowInsets.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            androidx.core.graphics.Insets ime = windowInsets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime());
            int leftInset = Math.max(bars.left, cut.left);
            int rightInset = Math.max(bars.right, cut.right);
            int bottomInset = Math.max(ime.bottom, Math.max(bars.bottom, cut.bottom));

            root.setPadding(
                root.getPaddingLeft(),
                root.getPaddingTop(),
                root.getPaddingRight(),
                bottomInset
            );
            return windowInsets;
        });
        root.post(() -> androidx.core.view.ViewCompat.requestApplyInsets(root));
    }

    private void updateClearButtonIcon() {
        if (imeClearButton != null) {
            imeClearButton.setText(undoClearEligible ? "↩ Clear" : "Clear");
        }
        if (imeRestoreButton != null) {
            // Use enabled state instead of visibility — keeps the layout slot reserved
            // so the action bar row doesn't reflow when Restore toggles.
            boolean hasSnapshot = undoSnapshot != null && !undoSnapshot.isEmpty();
            imeRestoreButton.setEnabled(hasSnapshot);
            imeRestoreButton.setAlpha(hasSnapshot ? 1.0f : 0.4f);
        }
    }

    /**
     * Validate text and device connection before sending.
     * Based on KeyCMD's ImeComposeSendGate validation logic.
     *
     * @param text The text to send
     */
    private void validateAndSend(String text) {
        if (isSendingText) return;

        // Check device connection
        boolean isConnected = usbDeviceManager != null && usbDeviceManager.isConnected();
        if (!isConnected) {
            Toast.makeText(this, "No device connected", Toast.LENGTH_SHORT).show();
            return;
        }

        // Check if text is empty
        if (text == null || text.isEmpty()) {
            Toast.makeText(this, "Text is empty", Toast.LENGTH_SHORT).show();
            return;
        }

        // Check if text contains non-ASCII characters (warning)
        boolean hasNonAscii = com.openterface.AOS.utils.TextValidator.hasNonAscii(text);
        if (hasNonAscii) {
            new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.non_ascii_characters)
                .setMessage(R.string.non_ascii_warning)
                .setPositiveButton("Continue", (dialog, which) -> startSend(text))
                .setNegativeButton("Cancel", null)
                .show();
            return;
        }

        // Check if text is too long (warning)
        boolean isTooLong = com.openterface.AOS.utils.TextValidator.isTooLong(text);
        if (isTooLong) {
            new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.long_text)
                .setMessage(R.string.text_too_long_warning_format)
                .setPositiveButton("Continue", (dialog, which) -> startSend(text))
                .setNegativeButton("Cancel", null)
                .show();
            return;
        }

        // All validations passed, send directly
        startSend(text);
    }

    private void startSend(String text) {
        if (isSendingText) return;
        isSendingText = true;
        cancelSend.set(false);
        sendProgress = 0;
        sendTotal = com.openterface.AOS.utils.TextHidSender.countSendUnits(text);
        if (sendTotal <= 0) sendTotal = text.length();

        // Disable editor
        if (imeTextInput != null) {
            imeTextInput.setEnabled(false);
        }
        if (imePasteButton != null) {
            imePasteButton.setEnabled(false);
        }
        if (imeVisibilityToggle != null) {
            imeVisibilityToggle.setEnabled(false);
        }

        // Show progress
        showSendProgress();

        // Switch send button to stop
        if (imeSendButton != null) {
            imeSendButton.setText(R.string.stop_server);
        }

        final String sendText = text;
        new Thread(() -> {
            com.openterface.AOS.utils.TextHidSender.Result result;
            try {
                result = com.openterface.AOS.utils.TextHidSender.send(
                    sendText,
                    cancelSend,
                    (completed, total) -> {
                        // Progress callback - update UI on main thread
                        runOnUiThread(() -> {
                            sendProgress = completed;
                            updateSendProgress();
                        });
                    }
                );
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                result = com.openterface.AOS.utils.TextHidSender.Result.CANCELLED;
            }

            // Send complete
            final com.openterface.AOS.utils.TextHidSender.Result finalResult = result;
            runOnUiThread(() -> {
                isSendingText = false;
                if (imeTextInput != null) {
                    imeTextInput.setEnabled(true);
                }
                if (imePasteButton != null) {
                    imePasteButton.setEnabled(true);
                }
                if (imeVisibilityToggle != null) {
                    imeVisibilityToggle.setEnabled(true);
                }
                hideSendProgress();

                if (finalResult == com.openterface.AOS.utils.TextHidSender.Result.CANCELLED) {
                    Toast.makeText(MainActivity.this, getString(R.string.send_cancelled), Toast.LENGTH_SHORT).show();
                } else if (finalResult == com.openterface.AOS.utils.TextHidSender.Result.COMPLETED) {
                    Toast.makeText(MainActivity.this, getString(R.string.text_sent), Toast.LENGTH_SHORT).show();
                    // Empty the composer once the text has been fully sent so the next
                    // paste/send starts clean. The sent text is kept as a one-shot undo
                    // snapshot (with its masked flag) so Restore can bring it back.
                    // Order matters: setText("") runs the TextWatcher with an empty
                    // Editable, which only unmasks the field and leaves the snapshot alone.
                    undoSnapshot = sendText;
                    undoSnapshotMasked = imeTextMasked;
                    undoClearEligible = true;
                    if (imeTextInput != null) {
                        imeTextInput.setText("");
                    }
                    setImeTextMasked(false);
                    updateClearButtonIcon();
                }

                // Reset send button
                if (imeSendButton != null) {
                    imeSendButton.setText(R.string.send);
                }
            });
        }, "ime-send").start();
    }

    private void showSendProgress() {
        if (imeProgressBar != null) {
            imeProgressBar.setVisibility(View.VISIBLE);
            imeProgressBar.setMax(sendTotal);
            imeProgressBar.setProgress(0);
        }
        if (imeProgressLabel != null) {
            imeProgressLabel.setVisibility(View.VISIBLE);
            imeProgressLabel.setText(getString(R.string.progress_format, "0", String.valueOf(sendTotal)));
        }
    }

    private void updateSendProgress() {
        if (imeProgressBar != null) {
            imeProgressBar.setProgress(sendProgress);
        }
        if (imeProgressLabel != null) {
            int remaining = sendTotal - sendProgress;
            imeProgressLabel.setText(remaining + " left");
        }
    }

    private void hideSendProgress() {
        if (imeProgressBar != null) {
            imeProgressBar.setVisibility(View.GONE);
        }
        if (imeProgressLabel != null) {
            imeProgressLabel.setVisibility(View.GONE);
        }
    }

    private void showSavedTextsDialog() {
        // Open the full-screen RecyclerView overlay (mirrors KeyCMD ImeSavedTextFragment)
        showImeSavedTextOverlay();
    }

    /**
     * Show full-screen saved texts overlay as a Fragment with a RecyclerView,
     * matching KeyCMD's ImeSavedTextFragment design.
     */
    public void showImeSavedTextOverlay() {
        if (imeSavedTextOverlay == null) {
            // Overlay container is missing in this orientation — bail out gracefully.
            return;
        }
        if (getSupportFragmentManager().findFragmentByTag("ime_saved_text") != null) {
            return; // already visible
        }
        androidx.fragment.app.FragmentTransaction ft = getSupportFragmentManager().beginTransaction();
        ft.replace(android.R.id.content, new com.openterface.AOS.fragment.ImeSavedTextFragment(), "ime_saved_text");
        ft.addToBackStack("ime_saved_text");
        ft.commit();
        // Note: a true overlay-by-replacing-content pauses the IME module behind the overlay.
        // If we wanted a non-modal overlay we'd inflate the fragment into imeSavedTextOverlay,
        // but the FrameLayout overlay isn't currently wired up for child fragments — using the
        // content area keeps things simple and matches the visual feel of KeyCMD's full-screen page.
        if (imeSavedTextOverlay != null) {
            imeSavedTextOverlay.setVisibility(View.GONE);
        }
    }

    public void hideImeSavedTextOverlay() {
        androidx.fragment.app.FragmentManager fm = getSupportFragmentManager();
        // The back stack name must match what we used in addToBackStack() above. Without a
        // matching name, popBackStack returns false silently and the fragment is never popped.
        if (fm.findFragmentByTag("ime_saved_text") != null) {
            fm.popBackStack("ime_saved_text", androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE);
        }
        if (imeSavedTextOverlay != null) {
            imeSavedTextOverlay.setVisibility(View.GONE);
        }
    }

    /**
     * Bridge so the saved texts fragment can read/write the IME editor without
     * coupling to MainActivity internals. Mirrors KeyCMD's MainActivity.getImeSavedTextHost().
     */
    public com.openterface.AOS.fragment.ImeSavedTextFragment.Host getImeSavedTextHost() {
        return new com.openterface.AOS.fragment.ImeSavedTextFragment.Host() {
            @NonNull
            @Override
            public String readCurrentEditorText() {
                if (imeTextInput == null) return "";
                String t = imeTextInput.getText().toString();
                return t != null ? t : "";
            }

            @Override
            public void onLoadIntoEditor(@NonNull String content) {
                if (imeTextInput == null) return;
                imeTextInput.setText(content);
                setImeTextMasked(false);
                imeTextInput.setSelection(content.length());
                // Loading a saved item invalidates the undo snapshot (we now have new editor content)
                undoSnapshot = null;
                undoClearEligible = false;
                updateClearButtonIcon();
            }

            @Override
            public void onSendSavedText(@NonNull String content) {
                if (isSendingText || content == null) return;
                validateAndSend(content);
            }
        };
    }

    private void showSavedTextItemActions(com.openterface.AOS.model.SavedTextItem item) {
        // Legacy entry point kept for forward-compat with any external callers.
        // The new saved texts overlay handles row actions via popup menus inside the fragment.
        if (item == null) return;
        new android.app.AlertDialog.Builder(this)
            .setTitle(item.title != null ? item.title : "(untitled)")
            .setItems(new String[]{getString(R.string.load_to_editor), getString(R.string.send_directly), getString(R.string.rename), getString(R.string.pin_unpin), getString(R.string.delete_text)}, (dialog, which) -> {
                switch (which) {
                    case 0:
                        if (imeTextInput != null && item.content != null) {
                            imeTextInput.setText(item.content);
                            setImeTextMasked(false);
                            imeTextInput.setSelection(item.content.length());
                            undoSnapshot = null;
                            undoClearEligible = false;
                            updateClearButtonIcon();
                        }
                        break;
                    case 1:
                        if (!isSendingText && item.content != null) {
                            validateAndSend(item.content);
                        }
                        break;
                    case 2:
                        EditText input = new EditText(this);
                        new android.app.AlertDialog.Builder(this)
                            .setTitle(R.string.rename)
                            .setView(input)
                            .setPositiveButton(R.string.ok_button, (d, w) -> {
                                String newTitle = input.getText().toString().trim();
                                if (!newTitle.isEmpty()) {
                                    savedTextRepo.updateTitle(item.id, newTitle);
                                    Toast.makeText(this, getString(R.string.renamed), Toast.LENGTH_SHORT).show();
                                }
                            })
                            .setNegativeButton(R.string.permission_cancel, null)
                            .show();
                        break;
                    case 3: // Pin/Unpin
                        savedTextRepo.setPinned(item.id, !item.pinned);
                        Toast.makeText(this, item.pinned ? getString(R.string.unpinned) : getString(R.string.pinned), Toast.LENGTH_SHORT).show();
                        break;
                    case 4: // Delete
                        savedTextRepo.delete(item.id);
                        Toast.makeText(this, getString(R.string.deleted), Toast.LENGTH_SHORT).show();
                        break;
                }
            })
            .setNegativeButton(R.string.back, null)
            .show();
    }

    /**
     * Update tab visual states (active/inactive)
     */
    private void updateTabVisuals() {
        // Get theme-aware colors
        int activeColor = androidx.core.content.ContextCompat.getColor(this, R.color.primary);
        int inactiveColor = androidx.core.content.ContextCompat.getColor(this, R.color.background_light);
        int activeIconColor = androidx.core.content.ContextCompat.getColor(this, R.color.on_primary);
        int inactiveIconColor = androidx.core.content.ContextCompat.getColor(this, R.color.text_secondary);

        // Keyboard tab
        if (portraitKeyboardTab != null) {
            boolean active = (currentModule == ModuleType.KEYBOARD);
            portraitKeyboardTab.setBackgroundColor(active ? activeColor : inactiveColor);
            ImageView icon = portraitKeyboardTab.findViewById(R.id.tab_keyboard_icon);
            if (icon != null) {
                icon.setColorFilter(active ? activeIconColor : inactiveIconColor);
            }
        }

        // Mouse tab
        if (portraitMouseTab != null) {
            boolean active = (currentModule == ModuleType.MOUSE);
            portraitMouseTab.setBackgroundColor(active ? activeColor : inactiveColor);
            ImageView icon = portraitMouseTab.findViewById(R.id.tab_mouse_icon);
            if (icon != null) {
                icon.setColorFilter(active ? activeIconColor : inactiveIconColor);
            }
        }

        // IME tab
        if (portraitImeTab != null) {
            boolean active = (currentModule == ModuleType.IME);
            portraitImeTab.setBackgroundColor(active ? activeColor : inactiveColor);
            ImageView icon = portraitImeTab.findViewById(R.id.tab_ime_icon);
            if (icon != null) {
                icon.setColorFilter(active ? activeIconColor : inactiveIconColor);
            }
        }

        // Settings tab
        if (portraitSettingsTab != null) {
            boolean active = (currentModule == ModuleType.SETTINGS);
            portraitSettingsTab.setBackgroundColor(active ? activeColor : inactiveColor);
            ImageView icon = portraitSettingsTab.findViewById(R.id.tab_settings_icon);
            if (icon != null) {
                icon.setColorFilter(active ? activeIconColor : inactiveIconColor);
            }
        }
    }

    /**
     * Open the settings drawer (same as existing settings menu)
     */
    private void openSettingsDrawer() {
        // Collapse any active module first
        if (currentModule != ModuleType.NONE) {
            setModuleState(ModuleType.NONE, true);
        }

        // Open the existing settings drawer
        LinearLayout drawerSetup = findViewById(R.id.drawer_layout_setup);
        if (drawerSetup != null) {
            drawerSetup.setVisibility(View.VISIBLE);
        }

        DrawerLayout drawerLayout = findViewById(R.id.drawer_layout);
        if (drawerLayout != null) {
            drawerLayout.openDrawer(androidx.core.view.GravityCompat.END);
            drawerSetup.setVisibility(View.VISIBLE);
        }
    }

    /**
     * Toggle screen orientation between portrait and landscape modes.
     * The orientation is set programmatically and the device will stay in that mode
     * until the user toggles it again.
     */
    public void toggleScreenOrientation() {
        int newOrientation;
        if (isPortraitMode) {
            // Currently portrait, switch to landscape
            newOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            isPortraitMode = false;
            Toast.makeText(this, R.string.orientation_toast_landscape, Toast.LENGTH_SHORT).show();
        } else {
            // Currently landscape, switch to portrait
            newOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT;
            isPortraitMode = true;
            Toast.makeText(this, R.string.orientation_toast_portrait, Toast.LENGTH_SHORT).show();
        }

        Log.d(TAG, "toggleScreenOrientation: " + (isPortraitMode ? "PORTRAIT" : "LANDSCAPE"));
        setRequestedOrientation(newOrientation);
    }

    /**
     * Toggle screen rotation lock.
     * When locked, the screen stays in its current orientation regardless of device rotation.
     * When unlocked, the screen follows the device sensor (auto-rotate).
     */
    public void toggleRotationLock() {
        isRotationLocked = !isRotationLocked;

        if (isRotationLocked) {
            // Lock to current orientation
            int currentOrientation = getResources().getConfiguration().orientation;
            if (currentOrientation == Configuration.ORIENTATION_PORTRAIT) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            } else {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            }
            Toast.makeText(this, R.string.rotation_lock_locked, Toast.LENGTH_SHORT).show();
        } else {
            // Unlock: allow sensor-based auto-rotate
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
            Toast.makeText(this, R.string.rotation_lock_unlocked, Toast.LENGTH_SHORT).show();
        }

        Log.d(TAG, "toggleRotationLock: " + (isRotationLocked ? "LOCKED" : "UNLOCKED"));
        updateRotationLockButtonIcon();
    }

    /**
     * Update the rotation lock button icon and background based on current lock state.
     * Shows lock icon with orange background when locked, unlock icon with default background when unlocked.
     */
    private void updateRotationLockButtonIcon() {
        int iconRes = isRotationLocked ? R.drawable.ic_lock_24 : R.drawable.ic_lock_open_24;
        int bgRes = isRotationLocked ? R.drawable.shortcut_button_background_orange : R.drawable.shortcut_button_background;
        if (portraitRotationLockButton != null) {
            ((ImageButton) portraitRotationLockButton).setImageResource(iconRes);
            portraitRotationLockButton.setBackgroundResource(bgRes);
        }
        if (landscapeRotationLockButton != null) {
            ((ImageButton) landscapeRotationLockButton).setImageResource(iconRes);
            landscapeRotationLockButton.setBackgroundResource(bgRes);
        }
    }

    /**
     * Initialize TouchPad / Mouse strip for landscape mode.
     * TouchPadView has been removed from the layout — only MouseControlStripView remains.
     */
    private void initTouchPad() {
        mouseControlStripView = findViewById(R.id.mouseButtonStrip);
        touchPadContainer = findViewById(R.id.TouchPad_View);

        restoreTouchPadOpacity();

        if (mouseControlStripView != null) {
            mouseControlStripView.setOnMouseClickListener(new MouseControlStripView.OnMouseClickListener() {
                @Override
                public void onMouseClick(int buttonMask) {
                    String clickType;
                    switch (buttonMask) {
                        case MouseControlStripView.BTN_LEFT:
                            clickType = "SecLeftData";
                            break;
                        case MouseControlStripView.BTN_RIGHT:
                            clickType = "SecRightData";
                            break;
                        case MouseControlStripView.BTN_MIDDLE:
                            clickType = "SecMiddleData";
                            break;
                        default:
                            clickType = "SecNullData";
                    }
                    Log.d(TAG, "Mouse strip button click: " + clickType);
                    sendMouseStripPress(clickType);
                }

                @Override
                public void onMouseRelease() {
                    Log.d(TAG, "Mouse strip button release");
                    sendMouseStripRelease();
                }

                @Override
                public void onScrollClick() {
                    // Deprecated: scroll handled by BasicPortraitScrollStripView
                }

                @Override
                public void onScrollUp() {
                    // Deprecated: scroll handled by BasicPortraitScrollStripView
                }

                @Override
                public void onScrollDown() {
                    // Deprecated: scroll handled by BasicPortraitScrollStripView
                }
            });

            // A locked keycap has to keep its button pressed across gestures.
            mouseControlStripView.setOnLockChangeListener(this::applyKeycapLock);
        }

        // Setup landscape scroll strip
        com.openterface.AOS.view.BasicPortraitScrollStripView landscapeScrollStrip =
            findViewById(R.id.landscape_scroll_strip);

        if (landscapeScrollStrip != null) {
            landscapeScrollStrip.setOnStripScrollListener(new com.openterface.AOS.view.BasicPortraitScrollStripView.OnStripScrollListener() {
                @Override
                public void onStripScroll(int deltaX, int deltaY) {
                    // deltaY > 0 means scroll up, deltaY < 0 means scroll down
                    if (deltaY != 0) {
                        com.openterface.AOS.target.MouseManager.handleTwoFingerPanSlideUpDown((float) deltaY);
                    }
                }
            });
        }

        // Initialize settings and help buttons
        initTouchPadButtons();

        Log.d(TAG, "TouchPad initialized");
    }

    /**
     * Initialize TouchPad settings and help buttons
     */
    public void initTouchPadButtons() {
        android.widget.ImageButton settingsButton = findViewById(R.id.touchPadSettingsButton);
        android.widget.ImageButton helpButton = findViewById(R.id.touchPadHelpButton);

        if (settingsButton != null) {
            settingsButton.setOnClickListener(v -> {
                // Open settings module
                if (isPortraitMode) {
                    toggleModule(ModuleType.SETTINGS);
                } else {
                    if (touchPadSettings == null) {
                        touchPadSettings = new TouchPadSettings(MainActivity.this);
                    }
                    touchPadSettings.showSettingsDialog();
                }
            });
        }

        if (helpButton != null) {
            helpButton.setOnClickListener(v -> TouchPadHelpDialog.show(MainActivity.this));
        }
    }

    /**
     * Toggle the TouchPad overlay visibility
     */
    public void toggleTouchPadMode() {
        isTouchPadMode = !isTouchPadMode;
        if (touchPadContainer != null) {
            touchPadContainer.setVisibility(isTouchPadMode ? View.VISIBLE : View.GONE);
        }
        Log.d(TAG, "TouchPad mode " + (isTouchPadMode ? "ON" : "OFF"));
    }

    /**
     * Set TouchPad opacity
     */
    public void setTouchPadOpacity(int opacity) {
        if (touchPadContainer != null) {
            touchPadContainer.setAlpha(opacity / 100f);
        }
        if (mouseControlStripView != null) {
            mouseControlStripView.setOpacity(opacity);
        }
        // Save opacity
        getPreferences(Context.MODE_PRIVATE).edit()
                .putInt("touchpad_opacity", opacity).apply();
    }

    /**
     * Restore saved TouchPad opacity
     */
    public void restoreTouchPadOpacity() {
        int savedOpacity = getPreferences(Context.MODE_PRIVATE)
                .getInt("touchpad_opacity", 100);
        if (touchPadContainer != null) {
            touchPadContainer.setAlpha(savedOpacity / 100f);
        }
        if (mouseControlStripView != null) {
            mouseControlStripView.setOpacity(savedOpacity);
        }
    }

    /**
     * Get current TouchPad opacity
     */
    public int getTouchPadOpacity() {
        return getPreferences(Context.MODE_PRIVATE).getInt("touchpad_opacity", 100);
    }

    // ===== Settings Module =====

    private final String PREF_SETTINGS = "AppSettings";
    private final String KEY_SOUND_ENABLED = "key_sound_enabled";
    private final String KEY_SOUND_VOLUME = "key_sound_volume";
    private final String KEY_VIBRATE_ENABLED = "key_vibrate_enabled";
    private final String KEY_VIBRATE_INTENSITY = "key_vibrate_intensity";
    private final String KEY_PRE_VALIDATE = "pre_validate_enabled";
    private final String KEY_AUTO_SAVE = "auto_save_enabled";

    private void setupSettingsModule(View view) {
        android.content.SharedPreferences prefs = getSharedPreferences(PREF_SETTINGS, MODE_PRIVATE);
        if (keyboardSettingsManager == null) {
            keyboardSettingsManager = new KeyboardSettingsManager(this);
        }

        // === Keyboard Settings ===
        androidx.appcompat.widget.SwitchCompat soundSwitch = view.findViewById(R.id.settings_key_sound_switch);
        LinearLayout volumeLayout = view.findViewById(R.id.settings_volume_layout);
        SeekBar volumeSeekbar = view.findViewById(R.id.settings_volume_seekbar);

        androidx.appcompat.widget.SwitchCompat vibrateSwitch = view.findViewById(R.id.settings_vibrate_switch);
        LinearLayout vibrateIntensityLayout = view.findViewById(R.id.settings_vibrate_intensity_layout);
        SeekBar vibrateSeekbar = view.findViewById(R.id.settings_vibrate_intensity_seekbar);

        // === IME Settings ===
        androidx.appcompat.widget.SwitchCompat preValidateSwitch = view.findViewById(R.id.settings_pre_validate_switch);
        androidx.appcompat.widget.SwitchCompat autoSaveSwitch = view.findViewById(R.id.settings_auto_save_switch);

        // Load saved values
        boolean soundEnabled = prefs.getBoolean(KEY_SOUND_ENABLED, true);
        int soundVolume = prefs.getInt(KEY_SOUND_VOLUME, 80);
        boolean vibrateEnabled = prefs.getBoolean(KEY_VIBRATE_ENABLED, true);
        int vibrateIntensity = prefs.getInt(KEY_VIBRATE_INTENSITY, 60);
        boolean preValidate = prefs.getBoolean(KEY_PRE_VALIDATE, true);
        boolean autoSave = prefs.getBoolean(KEY_AUTO_SAVE, false);

        // Apply saved values
        if (soundSwitch != null) soundSwitch.setChecked(soundEnabled);
        if (volumeSeekbar != null) volumeSeekbar.setProgress(soundVolume);
        if (volumeLayout != null) volumeLayout.setVisibility(soundEnabled ? View.VISIBLE : View.GONE);
        if (vibrateSwitch != null) vibrateSwitch.setChecked(vibrateEnabled);
        if (vibrateSeekbar != null) vibrateSeekbar.setProgress(vibrateIntensity);
        if (vibrateIntensityLayout != null) vibrateIntensityLayout.setVisibility(vibrateEnabled ? View.VISIBLE : View.GONE);
        if (preValidateSwitch != null) preValidateSwitch.setChecked(preValidate);
        if (autoSaveSwitch != null) autoSaveSwitch.setChecked(autoSave);

        // === Keyboard Sound Switch ===
        if (soundSwitch != null) {
            soundSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                setSoundEnabled(isChecked);
                if (volumeLayout != null) volumeLayout.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            });
        }

        // === Volume SeekBar ===
        if (volumeSeekbar != null) {
            volumeSeekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) setSoundVolume(progress);
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
        }

        // === Vibrate Switch ===
        if (vibrateSwitch != null) {
            vibrateSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                setVibrateEnabled(isChecked);
                if (vibrateIntensityLayout != null) vibrateIntensityLayout.setVisibility(isChecked ? View.VISIBLE : View.GONE);
            });
        }

        // === Vibrate Intensity ===
        if (vibrateSeekbar != null) {
            vibrateSeekbar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) setVibrateIntensity(progress);
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) {}
            });
        }

        // === Mouse Control Mode Buttons ===
        Button btnAbsoluteMode = view.findViewById(R.id.settings_mouse_mode_absolute);
        Button btnRelativeMode = view.findViewById(R.id.settings_mouse_mode_relative);

        // Load current mouse mode from MouseModeManager
        com.openterface.AOS.target.MouseMode currentMode = com.openterface.AOS.target.MouseModeManager.getMode();
        updateMouseModeButtons(btnAbsoluteMode, btnRelativeMode, currentMode);

        if (btnAbsoluteMode != null) {
            btnAbsoluteMode.setOnClickListener(v -> {
                com.openterface.AOS.target.MouseModeManager.setMode(com.openterface.AOS.target.MouseMode.ABSOLUTE);
                com.openterface.AOS.utils.MouseModePreferences.save(MainActivity.this,
                    com.openterface.AOS.target.MouseMode.ABSOLUTE,
                    com.openterface.AOS.target.MouseModeManager.isTrackpadSensitivityEnabled());
                updateMouseModeButtons(btnAbsoluteMode, btnRelativeMode, com.openterface.AOS.target.MouseMode.ABSOLUTE);
                Log.d(TAG, "Switched to absolute mode from settings panel");
            });
        }
        if (btnRelativeMode != null) {
            btnRelativeMode.setOnClickListener(v -> {
                com.openterface.AOS.target.MouseModeManager.setMode(com.openterface.AOS.target.MouseMode.RELATIVE);
                com.openterface.AOS.utils.MouseModePreferences.save(MainActivity.this,
                    com.openterface.AOS.target.MouseMode.RELATIVE,
                    com.openterface.AOS.target.MouseModeManager.isTrackpadSensitivityEnabled());
                updateMouseModeButtons(btnAbsoluteMode, btnRelativeMode, com.openterface.AOS.target.MouseMode.RELATIVE);
                Log.d(TAG, "Switched to relative mode from settings panel");
            });
        }

        // === Pre-validate Switch ===
        if (preValidateSwitch != null) {
            preValidateSwitch.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(KEY_PRE_VALIDATE, isChecked).apply());
        }

        // === Auto Save Switch ===
        if (autoSaveSwitch != null) {
            autoSaveSwitch.setOnCheckedChangeListener((buttonView, isChecked) ->
                prefs.edit().putBoolean(KEY_AUTO_SAVE, isChecked).apply());
        }

        // === Target OS Configuration ===
        LinearLayout targetOsLayout = view.findViewById(R.id.settings_target_os_layout);
        TextView targetOsValue = view.findViewById(R.id.settings_target_os_value);
        if (targetOsLayout != null && targetOsValue != null) {
            // Display current OS
            targetOsValue.setText(TargetOsManager.getInstance().getCurrentOs().getName());

            targetOsLayout.setOnClickListener(v -> {
                TargetOsPickerDialog dialog = new TargetOsPickerDialog(MainActivity.this);
                dialog.setOnTargetOsSelectedListener(os -> {
                    TargetOsManager.getInstance().setCurrentOs(MainActivity.this, os);
                    targetOsValue.setText(os.getName());
                    // Update Win key label if keyboard is initialized
                    if (KeyBoardSystem.getInstance() != null) {
                        KeyBoardSystem.getInstance().applyTargetOsLabels();
                    }
                });
                dialog.show();
            });
        }

        // === Theme Configuration ===
        LinearLayout themeColorLayout = view.findViewById(R.id.settings_theme_color_layout);
        TextView themeColorValue = view.findViewById(R.id.settings_theme_color_value);
        if (themeColorLayout != null && themeColorValue != null) {
            // Display current theme color
            themeColorValue.setText(ThemeManager.getFamilyDisplayName(ThemeManager.getInstance().getThemeFamily()));

            themeColorLayout.setOnClickListener(v -> {
                showThemePickerDialog();
            });
        }

        LinearLayout themeModeLayout = view.findViewById(R.id.settings_theme_mode_layout);
        TextView themeModeValue = view.findViewById(R.id.settings_theme_mode_value);
        if (themeModeLayout != null && themeModeValue != null) {
            // Display current theme mode
            String mode = ThemeManager.getInstance().getThemeMode();
            String modeDisplay = getThemeModeDisplay(mode);
            themeModeValue.setText(modeDisplay);

            themeModeLayout.setOnClickListener(v -> {
                showThemeModeDialog();
            });
        }

        // === Language Setting ===
        LinearLayout languageLayout = view.findViewById(R.id.settings_language_layout);
        TextView languageValue = view.findViewById(R.id.settings_language_value);
        if (languageLayout != null && languageValue != null) {
            // Display current language
            String currentLocale = LocaleManager.getInstance().getLocale();
            languageValue.setText(LocaleManager.getLocaleDisplayName(currentLocale));

            languageLayout.setOnClickListener(v -> {
                new LanguagePickerDialogFragment().show(getSupportFragmentManager(), "language_picker");
                // Refresh the displayed language after dialog closes
                view.post(() -> {
                    String updatedLocale = LocaleManager.getInstance().getLocale();
                    languageValue.setText(LocaleManager.getLocaleDisplayName(updatedLocale));
                });
            });
        }

        // === Device Connection ===
        LinearLayout deviceConnectLayout = view.findViewById(R.id.settings_device_connect_layout);
        TextView deviceStatus = view.findViewById(R.id.settings_device_status);
        if (deviceConnectLayout != null) {
            updateDeviceStatus(deviceStatus);
            deviceConnectLayout.setOnClickListener(v -> {
                showDeviceListDialog();
                if (currentModule == ModuleType.SETTINGS) {
                    toggleModule(ModuleType.NONE);
                }
            });
        }

        // === Device Disconnect ===
        LinearLayout deviceDisconnectLayout = view.findViewById(R.id.settings_device_disconnect_layout);
        if (deviceDisconnectLayout != null) {
            deviceDisconnectLayout.setOnClickListener(v -> {
                safelyEject();
                updateDeviceStatus(deviceStatus);
            });
        }

        // === Baud Rate ===
        LinearLayout baudrateLayout = view.findViewById(R.id.settings_baudrate_layout);
        TextView baudrateValue = view.findViewById(R.id.settings_baudrate_value);
        if (baudrateLayout != null && baudrateValue != null) {
            // Use preferredBaudrate (user's selection) as the source of truth for UI display
            // getCurrentBaudrate() returns -1 when disconnected, which would show wrong value
            int preferredBaudrate = usbDeviceManager != null ? usbDeviceManager.getPreferredBaudrate() : 115200;
            baudrateValue.setText(String.valueOf(preferredBaudrate > 0 ? preferredBaudrate : 115200));
            baudrateLayout.setOnClickListener(v -> showBaudrateDialogInPortrait(baudrateValue));
        }

        // === Video Format ===
        LinearLayout videoFormatLayout = view.findViewById(R.id.settings_video_format_layout);
        if (videoFormatLayout != null) {
            videoFormatLayout.setOnClickListener(v -> {
                showVideoFormatDialog();
                if (currentModule == ModuleType.SETTINGS) toggleModule(ModuleType.NONE);
            });
        }

        // === Camera Controls ===
        LinearLayout videoControlLayout = view.findViewById(R.id.settings_video_control_layout);
        if (videoControlLayout != null) {
            videoControlLayout.setOnClickListener(v -> {
                showCameraControlsDialog();
                if (currentModule == ModuleType.SETTINGS) toggleModule(ModuleType.NONE);
            });
        }

        // === Screenshot ===
        LinearLayout screenshotLayout = view.findViewById(R.id.settings_screenshot_layout);
        if (screenshotLayout != null) {
            screenshotLayout.setOnClickListener(v -> takePicture());
        }

        // === Video Recording ===
        LinearLayout videoRecordLayout = view.findViewById(R.id.settings_video_record_layout);
        TextView videoRecordText = view.findViewById(R.id.settings_video_record_text);
        ImageView videoRecordIcon = view.findViewById(R.id.settings_video_record_icon);
        if (videoRecordLayout != null) {
            updateRecordingStatus(videoRecordText, videoRecordIcon);
            videoRecordLayout.setOnClickListener(v -> {
                toggleVideoRecord(!mIsRecording);
                mIsRecording = !mIsRecording;
                updateRecordingStatus(videoRecordText, videoRecordIcon);
            });
        }

        // === VNC Server ===
        LinearLayout vncServerLayout = view.findViewById(R.id.settings_vnc_server_layout);
        TextView vncStatus = view.findViewById(R.id.settings_vnc_status);
        if (vncServerLayout != null) {
            updateVncStatus(vncStatus);
            vncServerLayout.setOnClickListener(v -> {
                showVncServerDialog();
                if (currentModule == ModuleType.SETTINGS) toggleModule(ModuleType.NONE);
            });
        }

        // === WebRTC Server ===
        LinearLayout webrtcServerLayout = view.findViewById(R.id.settings_webrtc_server_layout);
        TextView webrtcStatus = view.findViewById(R.id.settings_webrtc_status);
        if (webrtcServerLayout != null) {
            updateWebrtcStatus(webrtcStatus);
            webrtcServerLayout.setOnClickListener(v -> {
                showWebRtcDialog();
                if (currentModule == ModuleType.SETTINGS) toggleModule(ModuleType.NONE);
            });
        }

        // === RustDesk Server ===
        LinearLayout rustdeskServerLayout = view.findViewById(R.id.settings_rustdesk_server_layout);
        TextView rustdeskStatus = view.findViewById(R.id.settings_rustdesk_status);
        if (rustdeskServerLayout != null) {
            updateRustDeskStatus(rustdeskStatus);
            rustdeskServerLayout.setOnClickListener(v -> {
                showRustDeskDialog();
                if (currentModule == ModuleType.SETTINGS) toggleModule(ModuleType.NONE);
            });
        }

        // === MCP Server ===
        LinearLayout mcpServerLayout = view.findViewById(R.id.settings_mcp_server_layout);
        TextView mcpStatus = view.findViewById(R.id.settings_mcp_server_status);
        if (mcpServerLayout != null) {
            updateMcpStatus(mcpStatus);
            mcpServerLayout.setOnClickListener(v -> {
                showMcpDialog();
                if (currentModule == ModuleType.SETTINGS) toggleModule(ModuleType.NONE);
            });
        }
    }

    /**
     * Update mouse mode button states (selected/unselected).
     * Uses MouseMode enum for clear state representation.
     */
    private void updateMouseModeButtons(Button btnAbsolute, Button btnRelative, com.openterface.AOS.target.MouseMode mode) {
        int selectedColor = getResources().getColor(R.color.primary);
        int defaultColor = getResources().getColor(R.color.text_primary);

        if (btnAbsolute != null) {
            boolean isAbs = (mode == com.openterface.AOS.target.MouseMode.ABSOLUTE);
            btnAbsolute.setSelected(isAbs);
            btnAbsolute.setTextColor(isAbs ? 0xFFFFFFFF : defaultColor);
        }
        if (btnRelative != null) {
            boolean isRel = (mode == com.openterface.AOS.target.MouseMode.RELATIVE);
            btnRelative.setSelected(isRel);
            btnRelative.setTextColor(isRel ? 0xFFFFFFFF : defaultColor);
        }
    }

    /**
     * Hook the Bluetooth mouse into the preview while it is in use: it installs the
     * captured-pointer listener that forwards relative motion to the target.
     *
     * The green viewport indicator in the PiP is deliberately left alone. It used to be
     * hidden from here, and because "connected" is really a ten second activity window,
     * every mouse move made the indicator disappear and every pause brought it back.
     */
    private void applyBtMousePointerCapture(boolean btMouseConnected) {
        Log.d(TAG, "applyBtMousePointerCapture: btMouseConnected=" + btMouseConnected
                + " screenWidth=" + MouseManager.screenWidth
                + " screenHeight=" + MouseManager.screenHeight);

        // NOTE: System cursor is now visible intentionally.
        // Users watch the phone screen - seeing the local cursor enter black borders
        // makes the Clamp behavior (remote cursor stops at edge) intuitive.
        // Dual cursor is not a problem: remote cursor is inside video, local cursor
        // is on phone screen, visually distinguishable.

        // Use captured-pointer listener on API 26+ and the older generic-motion
        // listener on API 24/25. PointerCaptureCompat keeps the API 26 interface
        // in a separately loaded class so it is never resolved on Android 7.1.1.
        if (mBinding != null && mBinding.viewMainPreview != null) {
            if (btMouseConnected) {
                PointerCaptureCompat.install(mBinding.viewMainPreview,
                        event -> {
                            Log.d(TAG, "Pointer motion: action=" + event.getAction()
                                    + " source=0x" + Integer.toHexString(event.getSource()));
                            return CustomTouchListener.handleGenericMotionEvent(event);
                        });
                Log.d(TAG, "Pointer listener installed for BT mouse events");
            } else {
                PointerCaptureCompat.remove(mBinding.viewMainPreview);
                Log.d(TAG, "Pointer listener removed");
            }
        }
    }

    /**
     * Update device connection status in portrait settings
     */
    private void updateDeviceStatus(TextView statusView) {
        if (statusView == null) return;
        if (mIsCameraConnected) {
            statusView.setText(R.string.settings_connected);
            statusView.setTextColor(ContextCompat.getColor(this,android.R.color.holo_green_dark));
        } else {
            statusView.setText(R.string.settings_disconnected);
            statusView.setTextColor(ContextCompat.getColor(this,R.color.text_secondary));
        }
    }

    /**
     * Update recording status in portrait settings
     */
    private void updateRecordingStatus(TextView textView, ImageView iconView) {
        if (textView != null) {
            textView.setText(mIsRecording ? R.string.settings_stop_recording : R.string.settings_start_recording);
        }
        if (iconView != null) {
            int color = mIsRecording ? android.R.color.holo_red_light : R.color.text_primary;
            iconView.setColorFilter(ContextCompat.getColor(this,color));
        }
    }

    /**
     * Update VNC server status in portrait settings
     */
    private void updateVncStatus(TextView statusView) {
        if (statusView == null) return;
        boolean running = vncService != null && vncService.isRunning();
        statusView.setText(running ? R.string.settings_running : R.string.settings_stopped);
        statusView.setTextColor(running ?
            ContextCompat.getColor(this,android.R.color.holo_green_dark) :
            ContextCompat.getColor(this,R.color.text_secondary));
    }

    /**
     * Update WebRTC server status in portrait settings
     */
    private void updateWebrtcStatus(TextView statusView) {
        if (statusView == null) return;
        boolean running = webRtcService != null && webRtcService.isRunning();
        statusView.setText(running ? R.string.settings_running : R.string.settings_stopped);
        statusView.setTextColor(running ?
            ContextCompat.getColor(this,android.R.color.holo_green_dark) :
            ContextCompat.getColor(this,R.color.text_secondary));
    }

    /**
     * Update RustDesk server status in portrait settings
     */
    private void updateRustDeskStatus(TextView statusView) {
        if (statusView == null) return;
        boolean running = rustdeskService != null && rustdeskService.isRunning();
        int labelRes = !running ? R.string.settings_stopped
                : (rustdeskService.isRelayActive() ? R.string.rustdesk_settings_running_relay : R.string.settings_running);
        statusView.setText(labelRes);
        statusView.setTextColor(running ?
            ContextCompat.getColor(this, android.R.color.holo_green_dark) :
            ContextCompat.getColor(this, R.color.text_secondary));
    }

    private void updateMcpStatus(TextView statusView) {
        if (statusView == null) return;
        boolean running = isMcpServerRunning();
        statusView.setText(running ? R.string.settings_running : R.string.settings_stopped);
        statusView.setTextColor(running ?
            ContextCompat.getColor(this, android.R.color.holo_green_dark) :
            ContextCompat.getColor(this, R.color.text_secondary));
    }

    /**
     * Show baudrate selection dialog in portrait mode
     */
    private void showBaudrateDialogInPortrait(TextView baudrateValueView) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_baudrate_selection, null);

        RadioGroup radioGroup = dialogView.findViewById(R.id.baudrate_radio_group);
        RadioButton radio115200 = dialogView.findViewById(R.id.radio_115200);
        RadioButton radio9600 = dialogView.findViewById(R.id.radio_9600);
        TextView currentBaudrateText = dialogView.findViewById(R.id.current_baudrate_text);

        int currentBaudrate = usbDeviceManager != null ? usbDeviceManager.getCurrentBaudrate() : 0;
        currentBaudrateText.setText(currentBaudrate > 0
            ? getString(R.string.baudrate_current, String.valueOf(currentBaudrate))
            : "Current: Not connected");

        int preferredBaudrate = usbDeviceManager != null ? usbDeviceManager.getPreferredBaudrate() : 115200;
        if (preferredBaudrate == 9600) radio9600.setChecked(true);
        else radio115200.setChecked(true);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        dialogView.findViewById(R.id.button_ok).setOnClickListener(v -> {
            int newBaudrate = radioGroup.getCheckedRadioButtonId() == R.id.radio_9600 ? 9600 : 115200;
            if (newBaudrate != preferredBaudrate) {
                if (usbDeviceManager != null && usbDeviceManager.isConnected()) {
                    usbDeviceManager.reconnectWithBaudrate(newBaudrate);
                } else if (usbDeviceManager != null) {
                    usbDeviceManager.setPreferredBaudrate(newBaudrate);
                }
                if (baudrateValueView != null) baudrateValueView.setText(String.valueOf(newBaudrate));
            }
            dialog.dismiss();
        });

        dialogView.findViewById(R.id.button_cancel).setOnClickListener(v -> dialog.dismiss());
        dialog.show();
    }

    public boolean isSoundEnabled() {
        return getSharedPreferences(PREF_SETTINGS, MODE_PRIVATE).getBoolean(KEY_SOUND_ENABLED, true);
    }

    public int getSoundVolume() {
        return getSharedPreferences(PREF_SETTINGS, MODE_PRIVATE).getInt(KEY_SOUND_VOLUME, 80);
    }

    public boolean isVibrateEnabled() {
        return getSharedPreferences(PREF_SETTINGS, MODE_PRIVATE).getBoolean(KEY_VIBRATE_ENABLED, true);
    }

    public int getVibrateIntensity() {
        return getSharedPreferences(PREF_SETTINGS, MODE_PRIVATE).getInt(KEY_VIBRATE_INTENSITY, 60);
    }

    // ============================================================
    // SettingsFloatingFragment.SettingsCallback implementation
    // ============================================================

    @Override
    public void setupSettingsContent(View view) {
        // Delegate to existing setupSettingsModule logic
        setupSettingsModule(view);
    }

    @Override
    public void setSoundEnabled(boolean enabled) {
        getSharedPreferences(PREF_SETTINGS, MODE_PRIVATE).edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply();
        if (keyboardSettingsManager != null) {
            keyboardSettingsManager.setSoundEnabled(enabled);
        }
    }

    @Override
    public void setSoundVolume(int volume) {
        getSharedPreferences(PREF_SETTINGS, MODE_PRIVATE).edit().putInt(KEY_SOUND_VOLUME, volume).apply();
        if (keyboardSettingsManager != null) {
            keyboardSettingsManager.setSoundVolume(volume);
        }
    }

    @Override
    public void setVibrateEnabled(boolean enabled) {
        getSharedPreferences(PREF_SETTINGS, MODE_PRIVATE).edit().putBoolean(KEY_VIBRATE_ENABLED, enabled).apply();
        if (keyboardSettingsManager != null) {
            keyboardSettingsManager.setVibrateEnabled(enabled);
        }
    }

    @Override
    public void setVibrateIntensity(int intensity) {
        getSharedPreferences(PREF_SETTINGS, MODE_PRIVATE).edit().putInt(KEY_VIBRATE_INTENSITY, intensity).apply();
        if (keyboardSettingsManager != null) {
            keyboardSettingsManager.setVibrateStrength(intensity);
        }
    }

    /**
     * Show floating settings dialog instead of bottom drawer.
     */
    private void showFloatingSettings() {
        SettingsFloatingFragment fragment = new SettingsFloatingFragment();
        fragment.setOnDismissListener(() -> {
            currentModule = ModuleType.NONE;
            updateTabVisuals();
        });
        fragment.show(getSupportFragmentManager(), "settings_floating");
    }

    private void showThemePickerDialog() {
        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(this);
        builder.setTitle(R.string.select_theme_color);

        String[] families = ThemeManager.getAllFamilies();
        String[] displayNames = new String[families.length];
        for (int i = 0; i < families.length; i++) {
            displayNames[i] = ThemeManager.getFamilyDisplayName(families[i]);
        }

        String currentFamily = ThemeManager.getInstance().getThemeFamily();
        int selectedIndex = 0;
        for (int i = 0; i < families.length; i++) {
            if (families[i].equals(currentFamily)) {
                selectedIndex = i;
                break;
            }
        }

        builder.setSingleChoiceItems(displayNames, selectedIndex, (dialog, which) -> {
            String selectedFamily = families[which];
            ThemeManager.getInstance().setThemeFamily(this, selectedFamily);
            ThemeManager.getInstance().applyTheme(this);

            // Update settings UI display
            android.view.View settingsView = findViewById(R.id.settings_module_root);
            if (settingsView != null) {
                TextView themeValue = settingsView.findViewById(R.id.settings_theme_color_value);
                if (themeValue != null) {
                    themeValue.setText(displayNames[which]);
                }
            }

            dialog.dismiss();
        });

        builder.setNegativeButton(R.string.cancel, (dialog, which) -> dialog.dismiss());

        builder.show();
    }

    private void showThemeModeDialog() {
        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(this);
        builder.setTitle(R.string.select_display_mode);

        String[] modes = {ThemeManager.MODE_LIGHT, ThemeManager.MODE_DARK, ThemeManager.MODE_SYSTEM};
        String[] displayNames = {getString(R.string.light_mode), getString(R.string.dark_mode), getString(R.string.follow_system)};

        String currentMode = ThemeManager.getInstance().getThemeMode();
        int selectedIndex = 0;
        for (int i = 0; i < modes.length; i++) {
            if (modes[i].equals(currentMode)) {
                selectedIndex = i;
                break;
            }
        }

        builder.setSingleChoiceItems(displayNames, selectedIndex, (dialog, which) -> {
            String selectedMode = modes[which];
            ThemeManager.getInstance().setThemeMode(this, selectedMode);
            ThemeManager.getInstance().applyThemeMode(selectedMode);

            // Update settings UI display
            android.view.View settingsView = findViewById(R.id.settings_module_root);
            if (settingsView != null) {
                TextView themeValue = settingsView.findViewById(R.id.settings_theme_mode_value);
                if (themeValue != null) {
                    themeValue.setText(displayNames[which]);
                }
            }

            // Apply theme mode change (requires Activity recreation)
            recreate();

            dialog.dismiss();
        });

        builder.setNegativeButton(R.string.cancel, (dialog, which) -> dialog.dismiss());

        builder.show();
    }

    private String getThemeModeDisplay(String mode) {
        if (mode == null) {
            return getString(R.string.follow_system);
        }
        switch (mode) {
            case ThemeManager.MODE_LIGHT:
                return getString(R.string.light_mode);
            case ThemeManager.MODE_DARK:
                return getString(R.string.dark_mode);
            case ThemeManager.MODE_SYSTEM:
                return getString(R.string.follow_system);
            default:
                return getString(R.string.follow_system);
        }
    }

    /**
     * Show dialog for switching shortcut profiles in portrait mode.
     * Displays a list of available profiles with the active one checked.
     * Selecting a profile updates the active profile and refreshes the shortcut strip.
     * Includes a "Manage" button to open the ShortcutManagerFragment.
     */
    private void showProfileSwitcherDialog() {
        ShortcutProfileManager profileManager = ShortcutProfileManager.getInstance(this);
        java.util.List<ShortcutProfile> profiles = profileManager.getAllProfiles();

        if (profiles.isEmpty()) {
            android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(this);
            builder.setTitle(R.string.shortcut_config_title)
                .setMessage(R.string.no_shortcut_configs_available)
                .setPositiveButton(R.string.ok_button, null)
                .show();
            return;
        }

        String[] profileNames = new String[profiles.size()];
        String activeProfileId = profileManager.getActiveProfile() != null ? profileManager.getActiveProfile().id : null;
        int checkedItem = -1;

        for (int i = 0; i < profiles.size(); i++) {
            ShortcutProfile profile = profiles.get(i);
            profileNames[i] = profile.name;
            if (profile.id.equals(activeProfileId)) {
                checkedItem = i;
            }
        }

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(this);
        builder.setTitle(R.string.select_shortcut_config);
        builder.setSingleChoiceItems(profileNames, checkedItem, (dialog, which) -> {
            ShortcutProfile selected = profiles.get(which);
            profileManager.setActiveProfile(selected.id);
            // Update the shortcut strip buttons to reflect the new profile
            setupPortraitShortcutStrip();
            dialog.dismiss();
        });
        builder.setNegativeButton(R.string.cancel, (dialog, which) -> dialog.dismiss());

        // Add "Manage" button to open ShortcutHubFloatingFragment
        builder.setNeutralButton(R.string.manage, (dialog, which) -> {
            dialog.dismiss();
            // Open Shortcut Hub as a floating panel (left side, dual-panel design)
            ShortcutHubFloatingFragment fragment = new ShortcutHubFloatingFragment();
            fragment.setOnDismissListener(() -> {
                // Refresh shortcut strip after closing (config may have changed)
                setupPortraitShortcutStrip();
            });
            fragment.show(getSupportFragmentManager(), "shortcut_hub_floating");
        });

        builder.show();
    }

    /* ======================== MCP server (in-app test control) ======================== */

    private void initMcpServer() {
        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        SharedPreferences prefs = getSharedPreferences(MCP_PREFS, MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(MCP_PREF_ENABLED, debuggable);
        int port = prefs.getInt(MCP_PREF_PORT, McpServer.DEFAULT_PORT);
        if (enabled) startMcpServer(port);
    }

    /** Start (or restart) the MCP server on the given port. Returns true when it is running. */
    private boolean startMcpServer(int port) {
        int wantPort = (port > 0 && port < 65536) ? port : McpServer.DEFAULT_PORT;
        if (mcpServer != null && mcpServer.isRunning() && mcpServer.getPort() == wantPort) {
            mcpPort = wantPort;
            return true;
        }
        stopMcpServer();
        mcpPort = wantPort;
        getSharedPreferences(MCP_PREFS, MODE_PRIVATE).edit()
                .putInt(MCP_PREF_PORT, wantPort).apply();
        String token = getOrCreateMcpToken();
        McpServer server = new McpServer(mcpPort, token, new McpToolHandler(this));
        if (server.start()) {
            mcpServer = server;
            Log.i(TAG, "MCP server started on 0.0.0.0:" + mcpPort + " token=" + token);
            return true;
        }
        Log.e(TAG, "Failed to start MCP server on port " + mcpPort);
        return false;
    }

    public boolean isMcpServerRunning() {
        return mcpServer != null && mcpServer.isRunning();
    }

    public int getMcpServerPort() {
        return isMcpServerRunning() ? mcpServer.getPort() : mcpPort;
    }

    public int getMcpSessionCount() {
        return mcpServer != null ? mcpServer.getActiveSessionCount() : 0;
    }

    /** IPv4 addresses of this device (for showing the LAN MCP URL). */
    public List<String> getMcpDeviceIpAddresses() {
        List<String> ips = new ArrayList<>();
        try {
            for (NetworkInterface iface : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!iface.isUp() || iface.isLoopback()) continue;
                for (InetAddress addr : Collections.list(iface.getInetAddresses())) {
                    if (addr instanceof java.net.Inet4Address) {
                        ips.add(addr.getHostAddress());
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "getMcpDeviceIpAddresses: " + e);
        }
        return ips;
    }

    public boolean isMcpAutoStartEnabled() {
        boolean debuggable = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        return getSharedPreferences(MCP_PREFS, MODE_PRIVATE)
                .getBoolean(MCP_PREF_ENABLED, debuggable);
    }

    public void setMcpAutoStartEnabled(boolean enabled) {
        getSharedPreferences(MCP_PREFS, MODE_PRIVATE).edit()
                .putBoolean(MCP_PREF_ENABLED, enabled).apply();
        Log.i(TAG, "MCP auto-start " + (enabled ? "enabled" : "disabled"));
    }

    /** Rotate the access token; running server picks it up immediately. Returns the new token. */
    public String rotateMcpToken() {
        byte[] rnd = new byte[16];
        new java.security.SecureRandom().nextBytes(rnd);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : rnd) {
            sb.append(String.format(java.util.Locale.US, "%02x", b));
        }
        String token = sb.toString();
        getSharedPreferences(MCP_PREFS, MODE_PRIVATE).edit()
                .putString(MCP_PREF_TOKEN, token).apply();
        if (mcpServer != null) {
            mcpServer.setAccessToken(token);
            Log.i(TAG, "MCP token rotated; server now requires the new token");
        }
        return token;
    }

    /** Persistent MCP access token (32 hex chars), generated once and kept in SharedPreferences. */
    private String getOrCreateMcpToken() {
        SharedPreferences prefs = getSharedPreferences(MCP_PREFS, MODE_PRIVATE);
        String token = prefs.getString(MCP_PREF_TOKEN, null);
        if (token == null || token.length() < 16) {
            byte[] rnd = new byte[16];
            new java.security.SecureRandom().nextBytes(rnd);
            StringBuilder sb = new StringBuilder(32);
            for (byte b : rnd) {
                sb.append(String.format(java.util.Locale.US, "%02x", b));
            }
            token = sb.toString();
            prefs.edit().putString(MCP_PREF_TOKEN, token).apply();
        }
        return token;
    }

    private void stopMcpServer() {
        if (mcpServer != null) {
            try {
                mcpServer.stop();
            } catch (Exception e) {
                Log.w(TAG, "Error stopping MCP server", e);
            }
            mcpServer = null;
        }
    }

    private static JSONObject mcpError(String message) {
        JSONObject r = new JSONObject();
        try {
            r.put("ok", false);
            r.put("error", message == null ? "unknown error" : message);
        } catch (JSONException ignored) {
        }
        return r;
    }

    /** Snapshot of app / camera / server state for MCP device_status. Main thread. */
    JSONObject mcpGetStatus() {
        JSONObject root = new JSONObject();
        try {
            root.put("ok", true);
            JSONObject app = new JSONObject();
            try {
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                app.put("versionName", pi.versionName);
                app.put("versionCode", pi.versionCode);
                app.put("debuggable", (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0);
            } catch (Exception e) {
                app.put("error", e.toString());
            }
            root.put("app", app);

            JSONObject cam = new JSONObject();
            cam.put("connected", mIsCameraConnected);
            cam.put("mainSurfaceAdded", mMainSurfaceAdded);
            cam.put("helperPresent", mCameraHelper != null);
            Size size = getPreviewSizeNonBlocking();
            if (size != null && size.width > 0 && size.height > 0) {
                cam.put("previewSize", size.width + "x" + size.height);
            } else if (mPreviewWidth > 0 && mPreviewHeight > 0) {
                cam.put("previewSize", mPreviewWidth + "x" + mPreviewHeight);
            } else {
                cam.put("previewSize", JSONObject.NULL);
            }
            cam.put("previewRotation", mPreviewRotation);
            root.put("camera", cam);

            JSONObject ui = new JSONObject();
            ui.put("portraitMode", isPortraitMode);
            ui.put("orientation", getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_PORTRAIT ? "portrait" : "landscape");
            root.put("ui", ui);

            JSONObject mcp = new JSONObject();
            mcp.put("running", mcpServer != null && mcpServer.isRunning());
            mcp.put("bind", "0.0.0.0");
            mcp.put("port", mcpPort);
            mcp.put("token", mcpServer != null ? mcpServer.getAccessToken() : "");
            mcp.put("sessions", mcpServer != null ? mcpServer.getActiveSessionCount() : 0);
            mcp.put("autoStart", isMcpAutoStartEnabled());
            root.put("mcp", mcp);

            root.put("servers", buildMcpServerStatus());
        } catch (Exception e) {
            Log.e(TAG, "mcpGetStatus failed", e);
            return mcpError(e.toString());
        }
        return root;
    }

    /** Server status for MCP server_status. Main thread. */
    JSONObject mcpServerStatus(String which) {
        try {
            JSONObject all = buildMcpServerStatus();
            String w = which == null ? "all" : which.trim().toLowerCase(Locale.US);
            if (w.isEmpty()) w = "all";
            JSONObject r = new JSONObject();
            r.put("ok", true);
            if ("all".equals(w)) {
                r.put("servers", all);
            } else if (all.has(w)) {
                r.put(w, all.get(w));
            } else {
                return mcpError("Unknown server '" + which + "' (use vnc|rustdesk|webrtc|all)");
            }
            return r;
        } catch (Exception e) {
            return mcpError(e.toString());
        }
    }

    private JSONObject buildMcpServerStatus() throws JSONException {
        JSONObject all = new JSONObject();

        // ---- VNC ----
        JSONObject vnc = new JSONObject();
        boolean vncRun = vncService != null && vncService.isRunning();
        vnc.put("running", vncRun);
        vnc.put("serviceBound", vncServiceBound);
        if (vncService != null) {
            vnc.put("port", vncService.getPort());
            vnc.put("clientConnected", vncService.isClientConnected());
            vnc.put("connectedClientIp", vncService.getConnectedClientIp());
            vnc.put("deviceIps", new JSONArray(vncService.getDeviceIpAddresses()));
        }
        if (vncConfig != null) {
            vnc.put("configuredPort", vncConfig.getPort());
            vnc.put("password", vncConfig.getPassword());
            vnc.put("encoding", vncConfig.getEncoding());
            vnc.put("quality", vncConfig.getQualityLevel());
            vnc.put("compress", vncConfig.getCompressLevel());
        }
        vnc.put("resolution", vncServerWidth + "x" + vncServerHeight);
        if (vncRun && mLastVncStartArgs != null) vnc.put("startArgs", mLastVncStartArgs);
        all.put("vnc", vnc);

        // ---- RustDesk ----
        JSONObject rd = new JSONObject();
        boolean rdRun = rustdeskService != null && rustdeskService.isRunning();
        rd.put("running", rdRun);
        rd.put("serviceBound", rustdeskServiceBound);
        if (rustdeskService != null) {
            rd.put("port", rustdeskService.getPort());
            rd.put("clientCount", rustdeskService.getClientCount());
            rd.put("activeCodec", rustdeskService.getActiveVideoCodecName());
            rd.put("supportedCodecs", rustdeskService.getSupportedVideoCodecs());
            rd.put("encodedWidth", rustdeskService.getEncodedWidth());
            rd.put("encodedHeight", rustdeskService.getEncodedHeight());
            rd.put("gopSeconds", rustdeskService.getGopSeconds());
            rd.put("imageQuality", rustdeskService.getImageQuality());
            rd.put("activeBitrate", rustdeskService.getActiveBitrate());
            rd.put("activeQuality", rustdeskService.getActiveQualityName());
            rd.put("temporaryPassword", rustdeskService.getTemporaryPassword());
            rd.put("permanentPassword", rustdeskService.getPermanentPassword());
            rd.put("hasPermanentPassword", rustdeskService.hasPermanentPassword());
            rd.put("encodeBusy", rustdeskService.isEncodeBusy());
            rd.put("relayActive", rustdeskService.isRelayActive());
            rd.put("relayRegistered", rustdeskService.isRelayRegistered());
            rd.put("relayDetail", rustdeskService.getRelayDetail());
            rd.put("relayDeviceId", rustdeskService.getRelayDeviceId());
            rd.put("localIp", rustdeskService.getLocalIpAddress());
        }
        if (rdRun && mLastRustDeskStartArgs != null) rd.put("startArgs", mLastRustDeskStartArgs);
        all.put("rustdesk", rd);

        // ---- WebRTC ----
        JSONObject wr = new JSONObject();
        boolean webrtcRun = webRtcService != null && webRtcService.isRunning();
        wr.put("running", webrtcRun);
        wr.put("serviceBound", webRtcServiceBound);
        if (webRtcService != null) {
            wr.put("signalingPort", webRtcService.getSignalingPort());
            wr.put("accessToken", webRtcService.getAccessToken());
            wr.put("clientConnected", webRtcService.isClientConnected());
            wr.put("connectedClient", webRtcService.getConnectedClient());
            List<String> ips = webRtcService.getDeviceIpAddresses();
            wr.put("deviceIps", new JSONArray(ips));
            if (ips != null && !ips.isEmpty()) {
                wr.put("connectionUrl", "http://" + ips.get(0) + ":" + webRtcService.getSignalingPort());
            }
        }
        if (webRtcConfig != null) {
            wr.put("configuredPort", webRtcConfig.getSignallingPort());
            wr.put("configuredFps", webRtcConfig.getVideoFps());
            wr.put("configuredBitrate", webRtcConfig.getVideoBitrate());
            wr.put("stunServer", webRtcConfig.getStunServer());
        }
        wr.put("resolution", webRtcServerWidth + "x" + webRtcServerHeight);
        wr.put("lastConnectionState", mLastWebRtcConnectionState);
        if (webrtcRun && mLastWebRtcStartArgs != null) wr.put("startArgs", mLastWebRtcStartArgs);
        all.put("webrtc", wr);

        return all;
    }

    /** Start a streaming server with optional overrides. Main thread. */
    JSONObject mcpStartServer(String server, JSONObject args) {
        try {
            String s = server == null ? "" : server.trim().toLowerCase(Locale.US);
            switch (s) {
                case "vnc":
                    return mcpStartVnc(args);
                case "rustdesk":
                    return mcpStartRustDesk(args);
                case "webrtc":
                    return mcpStartWebRtc(args);
                default:
                    return mcpError("Unknown server '" + server + "' (use vnc|rustdesk|webrtc)");
            }
        } catch (Exception e) {
            Log.e(TAG, "mcpStartServer failed", e);
            return mcpError(e.toString());
        }
    }

    private int[] mcpResolveCaptureSize(JSONObject args) {
        int w = args.optInt("width", 0);
        int h = args.optInt("height", 0);
        if (w <= 0 || h <= 0) {
            Size s = getPreviewSizeNonBlocking();
            if (s != null && s.width > 0 && s.height > 0) {
                w = s.width;
                h = s.height;
            } else if (mPreviewWidth > 0 && mPreviewHeight > 0) {
                w = mPreviewWidth;
                h = mPreviewHeight;
            }
        }
        if (w <= 0 || h <= 0) {
            w = DEFAULT_WIDTH;
            h = DEFAULT_HEIGHT;
        }
        return new int[]{w, h};
    }

    private void stopVncServerInternal() {
        if (vncFrameCapture != null) vncFrameCapture.stop(mCameraHelper);
        if (vncService != null && vncServiceBound && vncService.isRunning()) vncService.stopServer();
        mLastVncStartArgs = null;
    }

    private JSONObject mcpStartVnc(JSONObject args) throws Exception {
        if (vncService == null || !vncServiceBound) {
            return mcpError("VNC service is not bound yet (try again in a moment)");
        }
        if (args.optBoolean("stop_others", true)) {
            stopRustDeskServer();
            stopWebRtcServer();
        }
        if (vncService.isRunning()) {
            if (vncFrameCapture != null) vncFrameCapture.stop(mCameraHelper);
            vncService.stopServer();
        }
        int[] wh = mcpResolveCaptureSize(args);
        int width = wh[0];
        int height = wh[1];
        int port = args.has("port") ? args.optInt("port", vncConfig.getPort()) : vncConfig.getPort();
        String password = args.has("password") ? args.optString("password", "") : vncConfig.getPassword();
        int encoding = args.has("encoding") ? args.optInt("encoding", VncServerConfig.ENCODING_AUTO) : vncConfig.getEncoding();
        int quality = args.has("quality") ? args.optInt("quality", VncServerConfig.QUALITY_MEDIUM) : vncConfig.getQualityLevel();
        int compress = args.has("compress") ? args.optInt("compress", VncServerConfig.COMPRESS_MEDIUM) : vncConfig.getCompressLevel();

        vncServerWidth = width;
        vncServerHeight = height;
        boolean started = vncService.startServer(password, port, width, height, encoding, quality, compress);
        if (started && mCameraHelper != null) {
            if (vncFrameCapture == null) {
                vncFrameCapture = new VncFrameCapture(30, vncConfig.getCaptureTolerancePercent());
            }
            vncFrameCapture.setCaptureTolerancePercent(vncConfig.getCaptureTolerancePercent());
            vncFrameCapture.start(mCameraHelper, vncService, width, height);
        }
        if (started) {
            mLastVncStartArgs = new JSONObject()
                    .put("port", port).put("password", password)
                    .put("width", width).put("height", height)
                    .put("encoding", encoding).put("quality", quality).put("compress", compress);
        }
        JSONObject r = new JSONObject();
        r.put("ok", started);
        if (!started) r.put("error", "VNC server failed to start (already running, port in use, or native error; check get_logs tag=OP-VNC)");
        r.put("cameraAttached", mCameraHelper != null);
        r.put("server", buildMcpServerStatus().getJSONObject("vnc"));
        return r;
    }

    private JSONObject mcpStartRustDesk(JSONObject args) throws Exception {
        if (rustdeskService == null || !rustdeskServiceBound) {
            return mcpError("RustDesk service is not bound yet (try again in a moment)");
        }
        if (args.optBoolean("stop_others", true)) {
            stopVncServerInternal();
            stopWebRtcServer();
        }
        if (rustdeskService.isRunning()) {
            if (rustdeskFrameCapture != null) rustdeskFrameCapture.stop(mCameraHelper);
            rustdeskService.stopServer();
        }
        int[] wh = mcpResolveCaptureSize(args);
        int width = wh[0];
        int height = wh[1];
        int port = args.optInt("port", RustDeskDialogFragment.DEFAULT_PORT);
        String password = args.optString("password", "");
        int fps = args.optInt("fps", 30);
        int gop = RdCodecNegotiator.clampGop(args.optInt("gop", RdCodecNegotiator.DEFAULT_GOP_SECONDS));
        int quality = RdCodecNegotiator.normalizeQuality(args.optInt("quality", RdCodecNegotiator.QUALITY_BALANCED));

        RustDeskServerService.RelayConfig cfg = null;
        String idServer = args.optString("id_server", "").trim();
        if (args.optBoolean("relay", false) || !idServer.isEmpty()) {
            cfg = new RustDeskServerService.RelayConfig();
            cfg.enabled = true;
            cfg.idServer = idServer;
            cfg.relayServer = args.optString("relay_server", "").trim();
            cfg.key = args.optString("key", "").trim();
            cfg.deviceId = args.optString("device_id", "").trim();
        }

        boolean started = rustdeskService.startServer(port, password, width, height, fps, gop, quality, cfg);
        if (started && mCameraHelper != null) {
            int tolerance = RustDeskDialogFragment.getCaptureTolerancePercent(this);
            if (rustdeskFrameCapture == null) {
                rustdeskFrameCapture = new RustDeskFrameCapture(30, tolerance);
            } else {
                rustdeskFrameCapture.setCaptureTolerancePercent(tolerance);
            }
            rustdeskFrameCapture.start(mCameraHelper, rustdeskService, width, height);
        }
        if (started) {
            mLastRustDeskStartArgs = new JSONObject()
                    .put("port", port).put("width", width).put("height", height)
                    .put("fps", fps).put("gop", gop).put("quality", quality)
                    .put("relay", cfg != null && cfg.enabled);
            if (cfg != null) {
                mLastRustDeskStartArgs.put("id_server", cfg.idServer)
                        .put("relay_server", cfg.relayServer).put("device_id", cfg.deviceId);
            }
        }
        JSONObject r = new JSONObject();
        r.put("ok", started);
        if (!started) r.put("error", "RustDesk server failed to start (already running, port in use, or relay config error; check get_logs tag=OP-RUSTDESK)");
        r.put("cameraAttached", mCameraHelper != null);
        r.put("server", buildMcpServerStatus().getJSONObject("rustdesk"));
        return r;
    }

    private JSONObject mcpStartWebRtc(JSONObject args) throws Exception {
        if (webRtcService == null || !webRtcServiceBound) {
            return mcpError("WebRTC service is not bound yet (try again in a moment)");
        }
        if (args.optBoolean("stop_others", true)) {
            stopVncServerInternal();
            stopRustDeskServer();
        }
        if (webRtcService.isRunning()) {
            stopWebRtcServer();
        }
        int[] wh = mcpResolveCaptureSize(args);
        int width = wh[0];
        int height = wh[1];
        int port = args.has("port") ? args.optInt("port", WebRtcConfig.DEFAULT_SIGNALLING_PORT) : webRtcConfig.getSignallingPort();
        String stun = args.has("stun") ? args.optString("stun", WebRtcConfig.DEFAULT_STUN_SERVER) : webRtcConfig.getStunServer();
        int fps = args.has("fps") ? args.optInt("fps", WebRtcConfig.DEFAULT_VIDEO_FPS) : webRtcConfig.getVideoFps();

        webRtcServerWidth = width;
        webRtcServerHeight = height;
        boolean started = webRtcService.startServer(port, stun, width, height, fps, 0);
        if (started && mCameraHelper != null) {
            int tolerance = webRtcConfig.getCaptureTolerancePercent();
            if (webRtcFrameCapture == null) {
                webRtcFrameCapture = new WebRtcFrameCapture(fps, tolerance);
            } else {
                webRtcFrameCapture.setCaptureTolerancePercent(tolerance);
            }
            webRtcFrameCapture.start(mCameraHelper, webRtcService, width, height, 0);
            if (webRtcInputRouter != null) {
                webRtcInputRouter.setFramebufferSize(width, height);
            }
        }
        if (started) {
            mLastWebRtcStartArgs = new JSONObject()
                    .put("port", port).put("stun", stun).put("fps", fps)
                    .put("width", width).put("height", height);
        }
        JSONObject r = new JSONObject();
        r.put("ok", started);
        if (!started) r.put("error", "WebRTC server failed to start (already running, port in use, or signaling error; check get_logs tag=OP-WEBRTC)");
        r.put("cameraAttached", mCameraHelper != null);
        r.put("server", buildMcpServerStatus().getJSONObject("webrtc"));
        return r;
    }

    /** Stop one or all servers. Main thread. */
    JSONObject mcpStopServer(String which) {
        try {
            String w = which == null ? "all" : which.trim().toLowerCase(Locale.US);
            if (w.isEmpty()) w = "all";
            boolean all = "all".equals(w);
            if (!all && !"vnc".equals(w) && !"rustdesk".equals(w) && !"webrtc".equals(w)) {
                return mcpError("Unknown server '" + which + "' (use vnc|rustdesk|webrtc|all)");
            }
            if (all || "vnc".equals(w)) stopVncServerInternal();
            if (all || "rustdesk".equals(w)) stopRustDeskServer();
            if (all || "webrtc".equals(w)) stopWebRtcServer();
            JSONObject r = new JSONObject();
            r.put("ok", true);
            r.put("servers", buildMcpServerStatus());
            return r;
        } catch (Exception e) {
            return mcpError(e.toString());
        }
    }

    /** Capture the current preview TextureView content as JPEG base64. Main thread. */
    JSONObject mcpPreviewSnapshot(int maxDim, int quality) {
        try {
            if (mBinding == null || mBinding.viewMainPreview == null) {
                return mcpError("Preview view not available");
            }
            Bitmap bmp = mBinding.viewMainPreview.getBitmap();
            if (bmp == null) {
                return mcpError("Preview bitmap is null (TextureView surface not ready or preview hidden)");
            }
            int srcW = bmp.getWidth();
            int srcH = bmp.getHeight();
            if (srcW <= 0 || srcH <= 0) {
                bmp.recycle();
                return mcpError("Preview bitmap has invalid size " + srcW + "x" + srcH);
            }
            if (maxDim > 0 && (srcW > maxDim || srcH > maxDim)) {
                float scale = Math.min((float) maxDim / srcW, (float) maxDim / srcH);
                int dstW = Math.max(1, Math.round(srcW * scale));
                int dstH = Math.max(1, Math.round(srcH * scale));
                Bitmap scaled = Bitmap.createScaledBitmap(bmp, dstW, dstH, true);
                if (scaled != bmp) {
                    bmp.recycle();
                    bmp = scaled;
                }
            }
            if (quality < 1) quality = 1;
            if (quality > 100) quality = 100;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            boolean ok = bmp.compress(Bitmap.CompressFormat.JPEG, quality, bos);
            int outW = bmp.getWidth();
            int outH = bmp.getHeight();
            bmp.recycle();
            if (!ok) return mcpError("Failed to encode preview bitmap as JPEG");
            byte[] jpeg = bos.toByteArray();
            JSONObject r = new JSONObject();
            r.put("ok", true);
            r.put("base64", Base64.encodeToString(jpeg, Base64.NO_WRAP));
            r.put("width", outW);
            r.put("height", outH);
            r.put("sourceWidth", srcW);
            r.put("sourceHeight", srcH);
            r.put("bytes", jpeg.length);
            r.put("quality", quality);
            return r;
        } catch (Exception e) {
            Log.e(TAG, "mcpPreviewSnapshot failed", e);
            return mcpError(e.toString());
        }
    }

    private List<View> mcpCollectUiRoots() {
        List<View> roots = new ArrayList<>();
        Window w = getWindow();
        if (w != null && w.getDecorView() != null) roots.add(w.getDecorView());
        try {
            for (Fragment f : getSupportFragmentManager().getFragments()) {
                if (f == null) continue;
                if (f instanceof DialogFragment) {
                    Dialog d = ((DialogFragment) f).getDialog();
                    if (d != null && d.isShowing() && d.getWindow() != null) {
                        View dv = d.getWindow().getDecorView();
                        if (!roots.contains(dv)) roots.add(dv);
                    }
                } else if (f.getView() != null) {
                    View rv = f.getView().getRootView();
                    if (rv != null && !roots.contains(rv)) roots.add(rv);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "mcpCollectUiRoots: " + e);
        }
        return roots;
    }

    private void mcpCollectVisibleViews(View v, List<View> out, int[] counter) {
        if (v == null || v.getVisibility() != View.VISIBLE || counter[0] > 800) return;
        counter[0]++;
        out.add(v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                mcpCollectVisibleViews(g.getChildAt(i), out, counter);
            }
        }
    }

    private static String mcpViewText(View v) {
        if (v instanceof TextView) {
            CharSequence cs = ((TextView) v).getText();
            if (cs != null && cs.length() > 0) return cs.toString();
        }
        CharSequence desc = v.getContentDescription();
        if (desc != null && desc.length() > 0) return desc.toString();
        return null;
    }

    private String mcpDescribeView(View v) {
        StringBuilder sb = new StringBuilder();
        int id = v.getId();
        if (id != View.NO_ID) {
            String idName;
            try {
                idName = getResources().getResourceEntryName(id);
            } catch (Exception e) {
                idName = "0x" + Integer.toHexString(id);
            }
            sb.append("id=").append(idName).append(' ');
        }
        sb.append(v.getClass().getSimpleName());
        String text = mcpViewText(v);
        if (text != null) {
            sb.append(" text=\"").append(text.replace("\n", "\\n").replace("\"", "\\\"")).append('"');
        }
        if (v instanceof EditText) {
            CharSequence hint = ((EditText) v).getHint();
            CharSequence value = ((EditText) v).getText();
            if (hint != null && hint.length() > 0) sb.append(" hint=\"").append(hint).append('"');
            if (value != null && value.length() > 0) sb.append(" value=\"").append(value).append('"');
        }
        if (v.isClickable()) sb.append(" clickable");
        if (!v.isEnabled()) sb.append(" disabled");
        if (v instanceof CompoundButton) {
            sb.append(" checked=").append(((CompoundButton) v).isChecked());
        }
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        sb.append(" bounds=").append(loc[0]).append(',').append(loc[1])
                .append('-').append(loc[0] + v.getWidth()).append(',').append(loc[1] + v.getHeight());
        return sb.toString();
    }

    /** Dump visible UI elements as text lines. Main thread. */
    JSONObject mcpUiDump() {
        try {
            List<View> all = new ArrayList<>();
            int[] counter = new int[]{0};
            for (View root : mcpCollectUiRoots()) {
                mcpCollectVisibleViews(root, all, counter);
            }
            StringBuilder sb = new StringBuilder();
            int count = 0;
            for (View v : all) {
                String text = mcpViewText(v);
                boolean labelled = text != null && text.length() > 0;
                boolean clickableWithId = v.isClickable() && v.getId() != View.NO_ID;
                if (!labelled && !clickableWithId) continue;
                sb.append(mcpDescribeView(v)).append('\n');
                count++;
            }
            JSONObject r = new JSONObject();
            r.put("ok", true);
            r.put("count", count);
            r.put("text", sb.toString());
            return r;
        } catch (Exception e) {
            Log.e(TAG, "mcpUiDump failed", e);
            return mcpError(e.toString());
        }
    }

    /** Click a view found by resource id or text (walks up to clickable ancestor). Main thread. */
    JSONObject mcpUiClick(String idArg, String textArg, boolean exact) {
        try {
            List<View> all = new ArrayList<>();
            int[] counter = new int[]{0};
            for (View root : mcpCollectUiRoots()) {
                mcpCollectVisibleViews(root, all, counter);
            }
            View match = null;
            if (idArg != null && !idArg.isEmpty()) {
                String want = idArg.contains("/") ? idArg.substring(idArg.indexOf('/') + 1) : idArg;
                for (View v : all) {
                    if (v.getId() == View.NO_ID) continue;
                    String name;
                    try {
                        name = getResources().getResourceEntryName(v.getId());
                    } catch (Exception e) {
                        continue;
                    }
                    if (want.equals(name)) {
                        match = v;
                        break;
                    }
                }
                if (match == null) return mcpError("No visible view with id '" + idArg + "' (use ui_dump to list ids)");
            } else if (textArg != null && !textArg.isEmpty()) {
                String needle = textArg.trim();
                View exactMatch = null;
                View containsMatch = null;
                for (View v : all) {
                    String t = mcpViewText(v);
                    if (t == null) continue;
                    String tt = t.trim();
                    if (tt.equals(needle)) {
                        exactMatch = v;
                        break;
                    }
                    if (!exact && containsMatch == null && tt.toLowerCase(Locale.US).contains(needle.toLowerCase(Locale.US))) {
                        containsMatch = v;
                    }
                }
                match = exactMatch != null ? exactMatch : containsMatch;
                if (match == null) {
                    return mcpError("No visible view with text " + (exact ? "equal to" : "containing")
                            + " \"" + textArg + "\" (use ui_dump to list texts)");
                }
            } else {
                return mcpError("Provide either 'id' or 'text'");
            }

            View target = match;
            while (target != null && !target.isClickable()) {
                android.view.ViewParent parent = target.getParent();
                target = parent instanceof View ? (View) parent : null;
            }
            if (target == null) {
                return mcpError("Matched view has no clickable ancestor: " + mcpDescribeView(match));
            }
            if (!target.isEnabled()) {
                return mcpError("Matched clickable view is disabled: " + mcpDescribeView(target));
            }
            String desc = mcpDescribeView(target);
            target.performClick();
            Log.i(TAG, "MCP ui_click -> " + desc);
            JSONObject r = new JSONObject();
            r.put("ok", true);
            r.put("clicked", desc);
            return r;
        } catch (Exception e) {
            Log.e(TAG, "mcpUiClick failed", e);
            return mcpError(e.toString());
        }
    }

    /** Open a server settings dialog fragment. Main thread. */
    JSONObject mcpOpenDialog(String name) {
        try {
            String n = name == null ? "" : name.trim().toLowerCase(Locale.US);
            JSONObject r = new JSONObject();
            switch (n) {
                case "vnc":
                    if (vncService == null || !vncServiceBound) return mcpError("VNC service is not bound yet");
                    showVncServerDialog();
                    break;
                case "rustdesk":
                case "rust":
                    if (rustdeskService == null || !rustdeskServiceBound) return mcpError("RustDesk service is not bound yet");
                    showRustDeskDialog();
                    break;
                case "webrtc":
                case "rtc":
                    if (webRtcService == null || !webRtcServiceBound) return mcpError("WebRTC service is not bound yet");
                    showWebRtcDialog();
                    break;
                default:
                    return mcpError("Unknown dialog '" + name + "' (use vnc|rustdesk|webrtc)");
            }
            r.put("ok", true);
            r.put("opened", n);
            return r;
        } catch (Exception e) {
            Log.e(TAG, "mcpOpenDialog failed", e);
            return mcpError(e.toString());
        }
    }

    /** Dismiss all open DialogFragments. Main thread. */
    JSONObject mcpCloseDialogs() {
        try {
            int closed = 0;
            for (Fragment f : new ArrayList<>(getSupportFragmentManager().getFragments())) {
                if (f instanceof DialogFragment) {
                    Dialog d = ((DialogFragment) f).getDialog();
                    if (d != null && d.isShowing()) {
                        ((DialogFragment) f).dismissAllowingStateLoss();
                        closed++;
                    }
                }
            }
            JSONObject r = new JSONObject();
            r.put("ok", true);
            r.put("closed", closed);
            return r;
        } catch (Exception e) {
            Log.e(TAG, "mcpCloseDialogs failed", e);
            return mcpError(e.toString());
        }
    }

}