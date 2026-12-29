package com.limelight;


import com.limelight.folddesk.GestureController;
import com.limelight.folddesk.HeldInput;
import com.limelight.folddesk.PreviousPicture;
import com.limelight.folddesk.RemoteInputConnection;
import com.limelight.folddesk.StreamSizing;
import com.limelight.folddesk.front.ConnectingScreen;
import com.limelight.folddesk.front.GameFailure;
import com.limelight.folddesk.front.LastScreen;
import com.limelight.folddesk.StreamState;
import com.limelight.folddesk.StreamToolbar;
import com.limelight.folddesk.TextFieldProbe;
import com.limelight.folddesk.ToolLayout;
import com.limelight.folddesk.TouchSplitter;
import com.limelight.folddesk.ViewportTransform;
import com.limelight.folddesk.update.Updater;
import android.os.Looper;
import android.os.SystemClock;
import android.preference.PreferenceManager;
import android.text.TextUtils;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import com.limelight.binding.PlatformBinding;
import com.limelight.binding.audio.AndroidAudioRenderer;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.binding.input.capture.InputCaptureManager;
import com.limelight.binding.input.capture.InputCaptureProvider;
import com.limelight.binding.input.driver.UsbDriverService;
import com.limelight.binding.input.evdev.EvdevListener;
import com.limelight.binding.input.virtual_controller.VirtualController;
import com.limelight.binding.video.CrashListener;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.binding.video.PerfOverlayListener;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.NvConnectionListener;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.input.ControllerPacket;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.GameGestures;
import com.limelight.ui.StreamView;
import com.limelight.utils.Dialog;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.UiHelper;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.PictureInPictureParams;
import android.app.PictureInPictureUiState;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.util.Rational;
import android.view.Display;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PixelCopy;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.View.OnGenericMotionListener;
import android.view.View.OnSystemUiVisibilityChangeListener;
import android.view.View.OnTouchListener;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;


public class Game extends Activity implements SurfaceHolder.Callback,
        OnGenericMotionListener, OnTouchListener, NvConnectionListener, EvdevListener,
        OnSystemUiVisibilityChangeListener, GameGestures, StreamView.InputCallbacks,
        PerfOverlayListener, UsbDriverService.UsbDriverStateListener, View.OnKeyListener {
    private int lastButtonState = 0;

    private static final String PREF_QUALITY = "folddesk_quality";
    private static final int QUALITY_AUTO = 0;
    private static final int QUALITY_HIGH = 1;
    private static final int QUALITY_SAVER = 2;
    private static final int METERED_BITRATE_KBPS = 15000;
    private static final int SAVER_BITRATE_KBPS = 10000;

    private static final int RESIZE_SETTLE_MS = 600;
    private static final int QUALITY_SETTLE_MS = 1500;
    private static final int PICTURE_TIMEOUT_MS = 300;
    private static final int PICTURE_MAX_SIDE = 2560;
    private static final int FIRST_FRAME_POLL_MS = 50;
    // Counted from the start of the reconnect, but connecting itself may take longer
    private static final int FIRST_FRAME_TIMEOUT_MS = 10000;
    private static final int FIRST_FRAME_MIN_WAIT_MS = 5000;
    // Typing something we held back for longer than this would surprise the user
    private static final int HELD_INPUT_KEEP_MS = 60000;
    // The keyboard comes back after folding, but not after spending a while in another app
    private static final int KEYBOARD_RESTORE_MS = 10000;
    // If the keyboard closed by itself this close to a change of the window, that change closed it
    private static final int KEYBOARD_CLOSED_MS = 2000;
    // Finger travel for one mouse wheel notch
    private static final float SCROLL_NOTCH_DP = 40;
    private static final int WHEEL_DELTA = 120;
    private static final int MIN_SCROLL_STEP = 20;

    private final ViewportTransform viewport = new ViewportTransform();
    private GestureController gestures;
    // The trackpad below the video on unfolded phones
    private GestureController padGestures;
    private StreamToolbar toolbar;
    // The part of the window that shows the video. Only this shrinks when the tools open.
    private FrameLayout streamFrame;
    private boolean ensureVisiblePending;
    // What covers the bottom and the left of the video frame. The viewport learns it together with the new layout.
    private int frameBottomInset, frameLeftInset;
    private boolean frameKeyboardShown;
    private boolean stretchVideo;
    // What we took over from the activity that had the previous stream
    private StreamState restoredState;
    private PreviousPicture previousPicture;
    private boolean zoomRestorePending;
    // When we were asked to open the keyboard again (elapsedRealtime), or 0. Long.MAX_VALUE while the user waits
    // for the new connection, however long that takes.
    private long keyboardRestoreTime;
    // What the insets last said about the keyboard. When the window changes, they may already be the new ones.
    private boolean keyboardShown;
    // The user closed it, but the insets don't know yet
    private boolean keyboardClosing;
    // When it closed without the user (uptimeMillis), or 0
    private long keyboardClosedTime;
    private long windowChangedTime;
    private boolean focusRestorePending;
    // We continue an earlier stream and haven't seen the new one yet
    private volatile boolean awaitingFirstFrame;
    private long firstFrameDeadline;
    // An activity we took over from has shown the PC's screen
    private boolean shownBefore;
    // What we were started for. The intent may already be for another PC.
    private String pcUuid;
    private int appId;
    // What the next activity will take over from us
    private StreamState savedState;
    private long keyboardSeenTime;
    private int restartToken;
    // When we went to the background (elapsedRealtime), or 0
    private long stoppedAt;
    private HeldInput heldInput = new HeldInput();
    // Text that is too old to be sent without asking, or null
    private String staleText;
    // Where the video was before the window changed its size. Folding may take the surface away from us
    // right after that, and then the picture of the old stream keeps the size it had.
    private Placement beforeResize;
    private Rect windowOfFrame;
    // Keys and buttons the PC thinks are down. The root build changes them on its own thread.
    private final Set<Short> sentKeys = Collections.synchronizedSet(new HashSet<>());
    private final Set<Byte> sentButtons = Collections.synchronizedSet(new HashSet<>());
    // This touch started on the previous picture
    private boolean ignoringTouch;
    // Mouse buttons that were pressed in the black around the video. The PC never hears of them.
    private int ignoredButtons;
    private boolean lastPressIgnored;
    private final TouchSplitter touchSplitter = new TouchSplitter(this::dispatchToTools, super::dispatchTouchEvent);
    private boolean repeatingKey;
    private boolean backClosesTools;
    // The click button and a finger on the video may hold the left button together
    private int leftHolds;
    private boolean movedWhileDown;
    private final boolean[] padButtonDown = new boolean[2];
    private long lastClickTime;
    private RemoteInputConnection textInput;
    // Null if the keyboard shouldn't open by itself
    private TextFieldProbe textFieldProbe;
    private volatile long lastTapClickTime;
    private View backgroundTouchView;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private float scrollRemainderX, scrollRemainderY;
    private boolean clearingModifiers;
    private boolean winModifierUsed;
    // The stream was cut because we went to the background, so reconnect when we come back
    private boolean reconnectOnResume;
    private boolean restarting;

    private static final int STYLUS_DOWN_DEAD_ZONE_DELAY = 100;
    private static final int STYLUS_DOWN_DEAD_ZONE_RADIUS = 20;

    private static final int STYLUS_UP_DEAD_ZONE_DELAY = 150;
    private static final int STYLUS_UP_DEAD_ZONE_RADIUS = 50;

    private ControllerHandler controllerHandler;
    private KeyboardTranslator keyboardTranslator;
    private VirtualController virtualController;

    private PreferenceConfiguration prefConfig;
    private SharedPreferences tombstonePrefs;

    private NvConnection conn;
    private ConnectingScreen spinner;
    // What NvConnection told the user while connecting. Shown on the failure screen.
    private String connectMessage;
    private boolean displayedFailureDialog = false;
    private boolean connecting = false;
    private volatile boolean connected = false;
    private boolean autoEnterPip = false;
    private boolean surfaceCreated = false;
    private boolean attemptedConnection = false;
    private int suppressPipRefCount = 0;
    private String pcName;
    private String appName;
    private NvApp app;
    private float desiredRefreshRate;

    private InputCaptureProvider inputCaptureProvider;
    private int modifierFlags = 0;
    private boolean grabbedInput = true;
    private boolean cursorVisible = false;
    private boolean waitingForAllModifiersUp = false;
    private int specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private StreamView streamView;
    private long lastAbsTouchUpTime = 0;
    private long lastAbsTouchDownTime = 0;
    private float lastAbsTouchUpX, lastAbsTouchUpY;
    private float lastAbsTouchDownX, lastAbsTouchDownY;

    private boolean isHidingOverlays;
    private TextView notificationOverlayView;
    private int requestedNotificationOverlayVisibility = View.GONE;
    private TextView performanceOverlayView;

    private MediaCodecDecoderRenderer decoderRenderer;
    private boolean reportedCrash;

    private WifiManager.WifiLock highPerfWifiLock;
    private WifiManager.WifiLock lowLatencyWifiLock;

    private boolean connectedToUsbDriverService = false;
    private ServiceConnection usbDriverServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder iBinder) {
            UsbDriverService.UsbDriverBinder binder = (UsbDriverService.UsbDriverBinder) iBinder;
            binder.setListener(controllerHandler);
            binder.setStateListener(Game.this);
            binder.start();
            connectedToUsbDriverService = true;
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            connectedToUsbDriverService = false;
        }
    };

    public static final String EXTRA_HOST = "Host";
    public static final String EXTRA_PORT = "Port";
    public static final String EXTRA_HTTPS_PORT = "HttpsPort";
    public static final String EXTRA_APP_NAME = "AppName";
    public static final String EXTRA_APP_ID = "AppId";
    public static final String EXTRA_UNIQUEID = "UniqueId";
    public static final String EXTRA_PC_UUID = "UUID";
    public static final String EXTRA_PC_NAME = "PcName";
    public static final String EXTRA_APP_HDR = "HDR";
    public static final String EXTRA_SERVER_CERT = "ServerCert";
    public static final String EXTRA_PREFER_HTTPS = "PreferHttps";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Updater.hold(this, true);

        UiHelper.setLocale(this);

        // We don't want a title bar
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        // Full-screen
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        // If we're going to use immersive mode, we want to have
        // the entire screen
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);

        // Listen for UI visibility events
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(this);

        // Change volume button behavior
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        // Inflate the content
        setContentView(R.layout.activity_game);

        pcUuid = getIntent().getStringExtra(EXTRA_PC_UUID);
        appId = getIntent().getIntExtra(EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID);
        restoredState = takeOverState();
        shownBefore = awaitingFirstFrame = restoredState != null;

        // Start the spinner
        if (isFirstConnection()) {
            spinner = ConnectingScreen.show(this, getIntent().getStringExtra(EXTRA_PC_NAME),
                    getIntent().getStringExtra(EXTRA_PC_UUID));
        }

        // Read the stream preferences
        prefConfig = PreferenceConfiguration.readPreferences(this);
        tombstonePrefs = Game.this.getSharedPreferences("DecoderTombstone", 0);

        // Initialize the MediaCodec helper before asking it about the decoders
        GlPreferences glPrefs = GlPreferences.readPreferences(this);
        MediaCodecHelper.initialize(this, glPrefs.glRenderer);

        if (prefConfig.autoResolution) {
            // The PC sends its real monitor, so this doesn't depend on our window
            int[] size = StreamSizing.monitor(StreamSizing.decoderWidth(
                    prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_H264));
            prefConfig.width = size[0];
            prefConfig.height = size[1];
            prefConfig.bitrate = chooseBitrate();
            LimeLog.info("Streaming the PC's monitor: " + size[0] + "x" + size[1] + " @ " + prefConfig.bitrate + " kbps");
        }

        // Enter landscape unless we're on a square screen
        setPreferredOrientationForCurrentDisplay();

        if (prefConfig.autoResolution || prefConfig.stretchVideo || shouldIgnoreInsetsForResolution(prefConfig.width, prefConfig.height)) {
            // Allow the activity to layout under notches if the fill-screen option
            // was turned on by the user or it's a full-screen native resolution
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
        }

        // Listen for non-touch events on the game surface
        streamView = findViewById(R.id.surfaceView);
        streamView.setOnGenericMotionListener(this);
        streamView.setOnKeyListener(this);
        streamView.setInputCallbacks(this);
        streamView.setTextInputProvider(this::createTextInput);

        // Listen for touch events on the background touch view to enable trackpad mode
        // to work on areas outside of the StreamView itself. We use a separate View
        // for this rather than just handling it at the Activity level, because that
        // allows proper touch splitting, which the OSC relies upon.
        backgroundTouchView = findViewById(R.id.backgroundTouchView);
        backgroundTouchView.setOnTouchListener(this);
        streamFrame = findViewById(R.id.streamFrame);
        setupFoldDeskUi();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Request unbuffered input event dispatching for all input classes we handle here.
            // Without this, input events are buffered to be delivered in lock-step with VBlank,
            // artificially increasing input latency while streaming.
            streamView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                    InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                    InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                    InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                    InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
            backgroundTouchView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                    InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                    InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                    InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                    InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
        }

        notificationOverlayView = findViewById(R.id.notificationOverlay);

        performanceOverlayView = findViewById(R.id.performanceOverlay);

        inputCaptureProvider = InputCaptureManager.getInputCaptureProvider(this, this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            streamView.setOnCapturedPointerListener(new View.OnCapturedPointerListener() {
                @Override
                public boolean onCapturedPointer(View view, MotionEvent motionEvent) {
                    return handleMotionEvent(view, motionEvent);
                }
            });
        }

        // Warn the user if they're on a metered connection
        ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connMgr.isActiveNetworkMetered()) {
            displayTransientMessage(getResources().getString(R.string.conn_metered));
        }

        // Make sure Wi-Fi is fully powered up
        WifiManager wifiMgr = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        try {
            highPerfWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Moonlight High Perf Lock");
            highPerfWifiLock.setReferenceCounted(false);
            highPerfWifiLock.acquire();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                lowLatencyWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "Moonlight Low Latency Lock");
                lowLatencyWifiLock.setReferenceCounted(false);
                lowLatencyWifiLock.acquire();
            }
        } catch (SecurityException e) {
            // Some Samsung Galaxy S10+/S10e devices throw a SecurityException from
            // WifiLock.acquire() even though we have android.permission.WAKE_LOCK in our manifest.
            e.printStackTrace();
        }

        appName = Game.this.getIntent().getStringExtra(EXTRA_APP_NAME);
        pcName = Game.this.getIntent().getStringExtra(EXTRA_PC_NAME);

        String host = Game.this.getIntent().getStringExtra(EXTRA_HOST);
        int port = Game.this.getIntent().getIntExtra(EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT);
        int httpsPort = Game.this.getIntent().getIntExtra(EXTRA_HTTPS_PORT, 0); // 0 is treated as unknown
        String uniqueId = Game.this.getIntent().getStringExtra(EXTRA_UNIQUEID);
        boolean appSupportsHdr = Game.this.getIntent().getBooleanExtra(EXTRA_APP_HDR, false);
        byte[] derCertData = Game.this.getIntent().getByteArrayExtra(EXTRA_SERVER_CERT);
        boolean preferHttps = Game.this.getIntent().getBooleanExtra(EXTRA_PREFER_HTTPS, false);

        app = new NvApp(appName != null ? appName : "app", appId, appSupportsHdr);

        X509Certificate serverCert = null;
        try {
            if (derCertData != null) {
                serverCert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(derCertData));
            }
        } catch (CertificateException e) {
            e.printStackTrace();
        }

        if (appId == StreamConfiguration.INVALID_APP_ID) {
            finish();
            return;
        }

        // Check if the user has enabled HDR
        boolean willStreamHdr = false;
        if (prefConfig.enableHdr) {
            // Start our HDR checklist
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                Display display = UiHelper.getDisplay(this);
                Display.HdrCapabilities hdrCaps = display.getHdrCapabilities();

                // We must now ensure our display is compatible with HDR10
                if (hdrCaps != null) {
                    // getHdrCapabilities() returns null on Lenovo Lenovo Mirage Solo (vega), Android 8.0
                    for (int hdrType : hdrCaps.getSupportedHdrTypes()) {
                        if (hdrType == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                            willStreamHdr = true;
                            break;
                        }
                    }
                }

                if (!willStreamHdr) {
                    // Nope, no HDR for us :(
                    Toast.makeText(this, "Display does not support HDR10", Toast.LENGTH_LONG).show();
                }
            }
            else {
                Toast.makeText(this, "HDR requires Android 7.0 or later", Toast.LENGTH_LONG).show();
            }
        }

        // Check if the user has enabled performance stats overlay
        if (prefConfig.enablePerfOverlay) {
            performanceOverlayView.setVisibility(View.VISIBLE);
        }

        decoderRenderer = new MediaCodecDecoderRenderer(
                this,
                prefConfig,
                new CrashListener() {
                    @Override
                    public void notifyCrash(Exception e) {
                        // The MediaCodec instance is going down due to a crash
                        // let's tell the user something when they open the app again

                        // We must use commit because the app will crash when we return from this function
                        tombstonePrefs.edit().putInt("CrashCount", tombstonePrefs.getInt("CrashCount", 0) + 1).commit();
                        reportedCrash = true;
                    }
                },
                tombstonePrefs.getInt("CrashCount", 0),
                connMgr.isActiveNetworkMetered(),
                willStreamHdr,
                glPrefs.glRenderer,
                this);

        // Don't stream HDR if the decoder can't support it
        if (willStreamHdr && !decoderRenderer.isHevcMain10Hdr10Supported() && !decoderRenderer.isAv1Main10Supported()) {
            willStreamHdr = false;
            Toast.makeText(this, "Decoder does not support HDR10 profile", Toast.LENGTH_LONG).show();
        }

        // Display a message to the user if HEVC was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC && !decoderRenderer.isHevcSupported()) {
            Toast.makeText(this, "No HEVC decoder found", Toast.LENGTH_LONG).show();
        }

        // Display a message to the user if AV1 was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 && !decoderRenderer.isAv1Supported()) {
            Toast.makeText(this, "No AV1 decoder found", Toast.LENGTH_LONG).show();
        }

        // H.264 is always supported
        int supportedVideoFormats = MoonBridge.VIDEO_FORMAT_H264;
        if (decoderRenderer.isHevcSupported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265;
            if (willStreamHdr && decoderRenderer.isHevcMain10Hdr10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265_MAIN10;
            }
        }
        if (decoderRenderer.isAv1Supported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN8;
            if (willStreamHdr && decoderRenderer.isAv1Main10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN10;
            }
        }

        int gamepadMask = ControllerHandler.getAttachedControllerMask(this);
        if (!prefConfig.multiController) {
            // Always set gamepad 1 present for when multi-controller is
            // disabled for games that don't properly support detection
            // of gamepads removed and replugged at runtime.
            gamepadMask = 1;
        }
        if (prefConfig.onscreenController) {
            // If we're using OSC, always set at least gamepad 1.
            gamepadMask |= 1;
        }

        // Set to the optimal mode for streaming
        float displayRefreshRate = prepareDisplayForRendering();
        LimeLog.info("Display refresh rate: "+displayRefreshRate);

        // If the user requested frame pacing using a capped FPS, we will need to change our
        // desired FPS setting here in accordance with the active display refresh rate.
        int roundedRefreshRate = Math.round(displayRefreshRate);
        int chosenFrameRate = prefConfig.fps;
        if (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            if (prefConfig.fps >= roundedRefreshRate) {
                if (prefConfig.fps > roundedRefreshRate + 3) {
                    // Use frame drops when rendering above the screen frame rate
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Using drop mode for FPS > Hz");
                } else if (roundedRefreshRate <= 49) {
                    // Let's avoid clearly bogus refresh rates and fall back to legacy rendering
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Bogus refresh rate: " + roundedRefreshRate);
                }
                else {
                    chosenFrameRate = roundedRefreshRate - 1;
                    LimeLog.info("Adjusting FPS target for screen to " + chosenFrameRate);
                }
            }
        }

        StreamConfiguration config = new StreamConfiguration.Builder()
                .setResolution(prefConfig.width, prefConfig.height)
                .setLaunchRefreshRate(prefConfig.fps)
                .setRefreshRate(chosenFrameRate)
                .setApp(app)
                .setBitrate(prefConfig.bitrate)
                .setEnableSops(prefConfig.enableSops)
                .enableLocalAudioPlayback(prefConfig.playHostAudio)
                .setMaxPacketSize(1392)
                .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_AUTO) // NvConnection will perform LAN and VPN detection
                .setSupportedVideoFormats(supportedVideoFormats)
                .setAttachedGamepadMask(gamepadMask)
                .setClientRefreshRateX100((int)(displayRefreshRate * 100))
                .setAudioConfiguration(prefConfig.audioConfiguration)
                .setColorSpace(decoderRenderer.getPreferredColorSpace())
                .setColorRange(decoderRenderer.getPreferredColorRange())
                .setPersistGamepadsAfterDisconnect(!prefConfig.multiController)
                .build();

        // Initialize the connection
        conn = new NvConnection(getApplicationContext(),
                new ComputerDetails.AddressTuple(host, port),
                httpsPort, uniqueId, config,
                PlatformBinding.getCryptoProvider(this), serverCert, preferHttps);
        if (prefConfig.autoKeyboard) {
            // Wait out a possible double tap, or the keyboard could cover the spot before the second tap
            textFieldProbe = new TextFieldProbe(host, TextFieldProbe.PORT,
                    r -> uiHandler.postAtTime(r, lastTapClickTime + GestureController.DOUBLE_TAP_GAP_MS),
                    this::showKeyboard);
        }
        controllerHandler = new ControllerHandler(this, conn, this, prefConfig);
        keyboardTranslator = new KeyboardTranslator();

        InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
        inputManager.registerInputDeviceListener(keyboardTranslator, null);

        if (prefConfig.onscreenController) {
            // create virtual onscreen controller
            virtualController = new VirtualController(controllerHandler,
                    (FrameLayout)toolbar.getParent(),
                    this);
            virtualController.refreshLayout();
            virtualController.show();
            toolbar.bringToFront();
        }

        if (prefConfig.usbDriver) {
            // Start the USB driver
            bindService(new Intent(this, UsbDriverService.class),
                    usbDriverServiceConnection, Service.BIND_AUTO_CREATE);
        }

        if (!decoderRenderer.isAvcSupported()) {
            if (spinner != null) {
                spinner.dismiss();
                spinner = null;
            }

            // If we can't find an AVC decoder, we can't proceed
            Dialog.displayDialog(this, getResources().getString(R.string.conn_error_title),
                    "This device or ROM doesn't support hardware accelerated H.264 playback.", true);
            return;
        }

        // The connection will be started when the surface gets created
        streamView.getHolder().addCallback(this);
    }

    private void setPreferredOrientationForCurrentDisplay() {
        if (prefConfig.autoResolution) {
            // The video finds its place in any window, so any orientation is fine
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
            return;
        }

        Display display = UiHelper.getDisplay(this);

        // For semi-square displays, we use more complex logic to determine which orientation to use (if any)
        if (PreferenceConfiguration.isSquarishScreen(display)) {
            int desiredOrientation = Configuration.ORIENTATION_UNDEFINED;

            // OSC doesn't properly support portrait displays, so don't use it in portrait mode by default
            if (prefConfig.onscreenController) {
                desiredOrientation = Configuration.ORIENTATION_LANDSCAPE;
            }

            // For native resolution, we will lock the orientation to the one that matches the specified resolution
            if (PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height)) {
                if (prefConfig.width > prefConfig.height) {
                    desiredOrientation = Configuration.ORIENTATION_LANDSCAPE;
                }
                else {
                    desiredOrientation = Configuration.ORIENTATION_PORTRAIT;
                }
            }

            if (desiredOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
            }
            else if (desiredOrientation == Configuration.ORIENTATION_PORTRAIT) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
            }
            else {
                // If we don't have a reason to lock to portrait or landscape, allow any orientation
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
            }
        }
        else {
            // For regular displays, we always request landscape
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // Set requested orientation for possible new screen size
        setPreferredOrientationForCurrentDisplay();

        if (virtualController != null) {
            // Refresh layout of OSC for possible new screen size
            virtualController.refreshLayout();
            toolbar.bringToFront();
        }

        float density = getResources().getDisplayMetrics().density;
        gestures.setDensity(density);
        padGestures.setDensity(density);
        viewport.setDetailWidth(StreamSizing.MONITOR_WIDTH * density);

        if (decoderRenderer != null) {
            // Folding switches to a panel with display modes of its own
            desiredRefreshRate = chooseDisplayMode();
            applyFrameRate(streamView.getHolder().getSurface());
        }
    }

    @TargetApi(Build.VERSION_CODES.O)
    private PictureInPictureParams getPictureInPictureParams(boolean autoEnter) {
        PictureInPictureParams.Builder builder =
                new PictureInPictureParams.Builder()
                        .setAspectRatio(new Rational(prefConfig.width, prefConfig.height))
                        .setSourceRectHint(new Rect(
                                streamFrame.getLeft() + streamView.getLeft(), streamFrame.getTop() + streamView.getTop(),
                                streamFrame.getLeft() + streamView.getRight(), streamFrame.getTop() + streamView.getBottom()));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter);
            builder.setSeamlessResizeEnabled(true);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (appName != null) {
                builder.setTitle(appName);
                if (pcName != null) {
                    builder.setSubtitle(pcName);
                }
            }
            else if (pcName != null) {
                builder.setTitle(pcName);
            }
        }

        return builder.build();
    }

    private void updatePipAutoEnter() {
        if (!prefConfig.enablePip || isFinishing() || isDestroyed()) {
            return;
        }

        boolean autoEnter = connected && suppressPipRefCount == 0;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                setPictureInPictureParams(getPictureInPictureParams(autoEnter));
            } catch (IllegalArgumentException ignored) {}
        }
        else {
            autoEnterPip = autoEnter;
        }
    }

    public void setMetaKeyCaptureState(boolean enabled) {
        // Android has native keyboard capture support starting in API 36.1
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
            windowLayoutParams.setKeyboardCaptureEnabled(enabled);
            getWindow().setAttributes(windowLayoutParams);
        }
        else {
            // This uses custom APIs present on some Samsung devices to allow capture of
            // meta key events while streaming.
            try {
                Class<?> semWindowManager = Class.forName("com.samsung.android.view.SemWindowManager");
                Method getInstanceMethod = semWindowManager.getMethod("getInstance");
                Object manager = getInstanceMethod.invoke(null);

                if (manager != null) {
                    Class<?>[] parameterTypes = new Class<?>[2];
                    parameterTypes[0] = ComponentName.class;
                    parameterTypes[1] = boolean.class;
                    Method requestMetaKeyEventMethod = semWindowManager.getDeclaredMethod("requestMetaKeyEvent", parameterTypes);
                    requestMetaKeyEventMethod.invoke(manager, this.getComponentName(), enabled);
                }
                else {
                    LimeLog.warning("SemWindowManager.getInstance() returned null");
                }
            } catch (ClassNotFoundException ignored) {
            } catch (NoSuchMethodException e) {
                e.printStackTrace();
            } catch (InvocationTargetException e) {
                e.printStackTrace();
            } catch (IllegalAccessException e) {
                e.printStackTrace();
            }
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();

        // PiP is only supported on Oreo and later, and we don't need to manually enter PiP on
        // Android S and later. On Android R, we will use onPictureInPictureRequested() instead.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (autoEnterPip) {
                try {
                    // This has thrown all sorts of weird exceptions on Samsung devices
                    // running Oreo. Just eat them and close gracefully on leave, rather
                    // than crashing.
                    enterPictureInPictureMode(getPictureInPictureParams(false));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }

    private void adjustUiStateForPip(boolean isPip) {
        if (isPip) {
            isHidingOverlays = true;
            toolbar.setVisibility(View.GONE);
            setVideoFrame(null, 0, 0);

            if (virtualController != null) {
                virtualController.hide();
            }

            performanceOverlayView.setVisibility(View.GONE);
            notificationOverlayView.setVisibility(View.GONE);

            // Disable sensors while in PiP mode
            if (controllerHandler != null) {
                controllerHandler.disableSensors();
            }

            // Update GameManager state to indicate we're in PiP (still gaming, but interruptible)
            UiHelper.notifyStreamEnteringPiP(this);
        }
        else {
            isHidingOverlays = false;
            toolbar.setVisibility(View.VISIBLE);
            toolbar.reloadSettings();

            // Restore overlays to previous state when leaving PiP

            if (virtualController != null) {
                virtualController.show();
            }

            if (prefConfig.enablePerfOverlay) {
                performanceOverlayView.setVisibility(View.VISIBLE);
            }

            notificationOverlayView.setVisibility(requestedNotificationOverlayVisibility);

            // Enable sensors again after exiting PiP
            if (controllerHandler != null) {
                controllerHandler.enableSensors();
            }

            // Update GameManager state to indicate we're out of PiP (gaming, non-interruptible)
            UiHelper.notifyStreamExitingPiP(this);
        }
    }

    @Override
    public void onPictureInPictureUiStateChanged(PictureInPictureUiState pipState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            if (pipState.isTransitioningToPip()) {
                adjustUiStateForPip(true);
            }
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        adjustUiStateForPip(isInPictureInPictureMode);
    }

    @Override
    @TargetApi(Build.VERSION_CODES.R)
    public boolean onPictureInPictureRequested() {
        // Enter PiP when requested unless we're on Android 12 which supports auto-enter.
        if (autoEnterPip && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            enterPictureInPictureMode(getPictureInPictureParams(false));
        }
        return true;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        // We can't guarantee the state of modifiers keys which may have
        // lifted while focus was not on us. Clear the modifier state.
        this.modifierFlags = 0;

        // With Android native pointer capture, capture is lost when focus is lost,
        // so it must be requested again when focus is regained.
        inputCaptureProvider.onWindowFocusChanged(hasFocus);

        if (hasFocus) {
            restoreKeyboard();
        }
    }

    private boolean isRefreshRateEqualMatch(float refreshRate) {
        return refreshRate >= prefConfig.fps &&
                refreshRate <= prefConfig.fps + 3;
    }

    private boolean isRefreshRateGoodMatch(float refreshRate) {
        return refreshRate >= prefConfig.fps &&
                Math.round(refreshRate) % prefConfig.fps <= 3;
    }

    private boolean shouldIgnoreInsetsForResolution(int width, int height) {
        // Never ignore insets for non-native resolutions
        if (!PreferenceConfiguration.isNativeResolution(width, height)) {
            return false;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display display = UiHelper.getDisplay(this);
            for (Display.Mode candidate : display.getSupportedModes()) {
                // Ignore insets if this is an exact match for the display resolution
                if ((width == candidate.getPhysicalWidth() && height == candidate.getPhysicalHeight()) ||
                        (height == candidate.getPhysicalWidth() && width == candidate.getPhysicalHeight())) {
                    return true;
                }
            }
        }

        return false;
    }

    private boolean mayReduceRefreshRate() {
        return prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS ||
                prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED && prefConfig.reduceRefreshRate);
    }

    // Returns the refresh rate of the mode
    private float chooseDisplayMode() {
        Display display = UiHelper.getDisplay(this);
        WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
        float displayRefreshRate;

        if (windowLayoutParams.preferredDisplayModeId != 0) {
            boolean stillThere = false;
            for (Display.Mode mode : display.getSupportedModes()) {
                stillThere |= mode.getModeId() == windowLayoutParams.preferredDisplayModeId;
            }
            if (!stillThere) {
                windowLayoutParams.preferredDisplayModeId = 0;
                getWindow().setAttributes(windowLayoutParams);
            }
        }

        // On M, we can explicitly set the optimal display mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display.Mode bestMode = display.getMode();
            boolean isNativeResolutionStream = PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height);
            boolean refreshRateIsGood = isRefreshRateGoodMatch(bestMode.getRefreshRate());
            boolean refreshRateIsEqual = isRefreshRateEqualMatch(bestMode.getRefreshRate());

            LimeLog.info("Current display mode: "+bestMode.getPhysicalWidth()+"x"+
                    bestMode.getPhysicalHeight()+"x"+bestMode.getRefreshRate());

            for (Display.Mode candidate : display.getSupportedModes()) {
                boolean refreshRateReduced = candidate.getRefreshRate() < bestMode.getRefreshRate();
                boolean resolutionReduced = candidate.getPhysicalWidth() < bestMode.getPhysicalWidth() ||
                        candidate.getPhysicalHeight() < bestMode.getPhysicalHeight();
                boolean resolutionFitsStream = candidate.getPhysicalWidth() >= prefConfig.width &&
                        candidate.getPhysicalHeight() >= prefConfig.height;

                LimeLog.info("Examining display mode: "+candidate.getPhysicalWidth()+"x"+
                        candidate.getPhysicalHeight()+"x"+candidate.getRefreshRate());

                if (candidate.getPhysicalWidth() > 4096 && prefConfig.width <= 4096) {
                    // Avoid resolutions options above 4K to be safe
                    continue;
                }

                // On non-4K streams, we force the resolution to never change unless it's above
                // 60 FPS, which may require a resolution reduction due to HDMI bandwidth limitations,
                // or it's a native resolution stream.
                if (prefConfig.width < 3840 && prefConfig.fps <= 60 && !isNativeResolutionStream) {
                    if (display.getMode().getPhysicalWidth() != candidate.getPhysicalWidth() ||
                            display.getMode().getPhysicalHeight() != candidate.getPhysicalHeight()) {
                        continue;
                    }
                }

                // Make sure the resolution doesn't regress unless if it's over 60 FPS
                // where we may need to reduce resolution to achieve the desired refresh rate.
                if (resolutionReduced && !(prefConfig.fps > 60 && resolutionFitsStream)) {
                    continue;
                }

                if (mayReduceRefreshRate() && refreshRateIsEqual && !isRefreshRateEqualMatch(candidate.getRefreshRate())) {
                    // If we had an equal refresh rate and this one is not, skip it. In min latency
                    // mode, we want to always prefer the highest frame rate even though it may cause
                    // microstuttering.
                    continue;
                }
                else if (refreshRateIsGood) {
                    // We've already got a good match, so if this one isn't also good, it's not
                    // worth considering at all.
                    if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                        continue;
                    }

                    if (mayReduceRefreshRate()) {
                        // User asked for the lowest possible refresh rate, so don't raise it if we
                        // have a good match already
                        if (candidate.getRefreshRate() > bestMode.getRefreshRate()) {
                            continue;
                        }
                    }
                    else {
                        // User asked for the highest possible refresh rate, so don't reduce it if we
                        // have a good match already
                        if (refreshRateReduced) {
                            continue;
                        }
                    }
                }
                else if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                    // We didn't have a good match and this match isn't good either, so just don't
                    // reduce the refresh rate.
                    if (refreshRateReduced) {
                        continue;
                    }
                } else {
                    // We didn't have a good match and this match is good. Prefer this refresh rate
                    // even if it reduces the refresh rate. Lowering the refresh rate can be beneficial
                    // when streaming a 60 FPS stream on a 90 Hz device. We want to select 60 Hz to
                    // match the frame rate even if the active display mode is 90 Hz.
                }

                bestMode = candidate;
                refreshRateIsGood = isRefreshRateGoodMatch(candidate.getRefreshRate());
                refreshRateIsEqual = isRefreshRateEqualMatch(candidate.getRefreshRate());
            }

            LimeLog.info("Best display mode: "+bestMode.getPhysicalWidth()+"x"+
                    bestMode.getPhysicalHeight()+"x"+bestMode.getRefreshRate());

            // Only apply new window layout parameters if we've actually changed the display mode
            if (display.getMode().getModeId() != bestMode.getModeId()) {
                // If we only changed refresh rate and we're on an OS that supports Surface.setFrameRate()
                // use that instead of using preferredDisplayModeId to avoid the possibility of triggering
                // bugs that can cause the system to switch from 4K60 to 4K24 on Chromecast 4K.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        display.getMode().getPhysicalWidth() != bestMode.getPhysicalWidth() ||
                        display.getMode().getPhysicalHeight() != bestMode.getPhysicalHeight()) {
                    // Apply the display mode change
                    windowLayoutParams.preferredDisplayModeId = bestMode.getModeId();
                    getWindow().setAttributes(windowLayoutParams);
                }
                else {
                    LimeLog.info("Using setFrameRate() instead of preferredDisplayModeId due to matching resolution");
                }
            }
            else {
                LimeLog.info("Current display mode is already the best display mode");
            }

            displayRefreshRate = bestMode.getRefreshRate();
        }
        // On L, we can at least tell the OS that we want a refresh rate
        else {
            float bestRefreshRate = display.getRefreshRate();
            for (float candidate : display.getSupportedRefreshRates()) {
                LimeLog.info("Examining refresh rate: "+candidate);

                if (candidate > bestRefreshRate) {
                    // Ensure the frame rate stays around 60 Hz for <= 60 FPS streams
                    if (prefConfig.fps <= 60) {
                        if (candidate >= 63) {
                            continue;
                        }
                    }

                    bestRefreshRate = candidate;
                }
            }

            LimeLog.info("Selected refresh rate: "+bestRefreshRate);
            windowLayoutParams.preferredRefreshRate = bestRefreshRate;
            displayRefreshRate = bestRefreshRate;

            // Apply the refresh rate change
            getWindow().setAttributes(windowLayoutParams);
        }

        return displayRefreshRate;
    }

    private float prepareDisplayForRendering() {
        Display display = UiHelper.getDisplay(this);
        float displayRefreshRate = chooseDisplayMode();

        // Until Marshmallow, we can't ask for a 4K display mode, so we'll
        // need to hint the OS to provide one.
        boolean aspectRatioMatch = false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            // We'll calculate whether we need to scale by aspect ratio. If not, we'll use
            // setFixedSize so we can handle 4K properly. The only known devices that have
            // >= 4K screens have exactly 4K screens, so we'll be able to hit this good path
            // on these devices. On Marshmallow, we can start changing to 4K manually but no
            // 4K devices run 6.0 at the moment.
            Point screenSize = new Point(0, 0);
            display.getSize(screenSize);

            double screenAspectRatio = ((double)screenSize.y) / screenSize.x;
            double streamAspectRatio = ((double)prefConfig.height) / prefConfig.width;
            if (Math.abs(screenAspectRatio - streamAspectRatio) < 0.001) {
                LimeLog.info("Stream has compatible aspect ratio with output display");
                aspectRatioMatch = true;
            }
        }

        // The view is resized whenever the tools open, but the surface always has the size of the video.
        // setVideoFrame() takes care of the aspect ratio.
        streamView.getHolder().setFixedSize(prefConfig.width, prefConfig.height);
        stretchVideo = prefConfig.stretchVideo && !prefConfig.autoResolution || aspectRatioMatch;
        Rect window = getWindowManager().getCurrentWindowMetrics().getBounds();
        applyVideoAspect(window.width(), window.height());

        // Set the desired refresh rate that will get passed into setFrameRate() later
        desiredRefreshRate = displayRefreshRate;

        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
                getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK)) {
            // TVs may take a few moments to switch refresh rates, and we can probably assume
            // it will be eventually activated.
            // TODO: Improve this
            return displayRefreshRate;
        }
        else {
            // Use the lower of the current refresh rate and the selected refresh rate.
            // The preferred refresh rate may not actually be applied (ex: Battery Saver mode).
            return Math.min(UiHelper.getDisplay(this).getRefreshRate(), displayRefreshRate);
        }
    }

    @SuppressLint("InlinedApi")
    private final Runnable hideSystemUi = new Runnable() {
            @Override
            public void run() {
                // TODO: Do we want to use WindowInsetsController here on R+ instead of
                // SYSTEM_UI_FLAG_IMMERSIVE_STICKY? They seem to do the same thing as of S...

                // In multi-window mode on N+, we need to drop our layout flags or we'll
                // be drawing underneath the system UI.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode()) {
                    Game.this.getWindow().getDecorView().setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
                }
                else {
                    // Use immersive mode
                    Game.this.getWindow().getDecorView().setSystemUiVisibility(
                            View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                            View.SYSTEM_UI_FLAG_FULLSCREEN |
                            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                }
            }
    };

    private void hideSystemUi(int delay) {
        Handler h = getWindow().getDecorView().getHandler();
        if (h != null) {
            h.removeCallbacks(hideSystemUi);
            h.postDelayed(hideSystemUi, delay);
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.N)
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);

        // In multi-window, we don't want to use the full-screen layout
        // flag. It will cause us to collide with the system UI.
        // This function will also be called for PiP so we can cover
        // that case here too.
        if (isInMultiWindowMode) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if (decoderRenderer != null) {
                decoderRenderer.notifyVideoBackground();
            }
        }
        else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if (decoderRenderer != null) {
                decoderRenderer.notifyVideoForeground();
            }
        }

        // Correct the system UI visibility flags
        hideSystemUi(50);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Updater.hold(this, false);

        if (controllerHandler != null) {
            controllerHandler.destroy();
        }
        if (keyboardTranslator != null) {
            InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
            inputManager.unregisterInputDeviceListener(keyboardTranslator);
        }

        if (lowLatencyWifiLock != null) {
            lowLatencyWifiLock.release();
        }
        if (highPerfWifiLock != null) {
            highPerfWifiLock.release();
        }

        if (connectedToUsbDriverService) {
            // Unbind from the discovery service
            unbindService(usbDriverServiceConnection);
        }

        // Destroy the capture provider
        inputCaptureProvider.destroy();
    }

    @Override
    protected void onPause() {
        if (isFinishing()) {
            // Stop any further input device notifications before we lose focus (and pointer capture)
            if (controllerHandler != null) {
                controllerHandler.stop();
            }

            // Ungrab input to prevent further input device notifications
            setInputGrabState(false);
        }
        else if (isStreamReady() && !isInPictureInPictureMode()) {
            // Folding the phone may take the surface away before we can restart the stream
            capturePicture(null);
        }

        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        limitKeyboardRestore();

        if (spinner != null) {
            spinner.dismiss();
            spinner = null;
        }
        Dialog.closeDialogs();

        if (virtualController != null) {
            virtualController.hide();
        }

        boolean interrupted = !displayedFailureDialog && !isFinishing();
        uiHandler.removeCallbacks(windowSettled);
        uiHandler.removeCallbacks(restartForQuality);
        if (!isChangingConfigurations() && !displayedFailureDialog) {
            // If we were still taking a picture for the restart, onResume() will do it instead
            restartToken++;
            restarting = false;
        }

        if (conn != null) {
            int videoFormat = decoderRenderer.getActiveVideoFormat();

            displayedFailureDialog = true;
            stopConnection();

            if (prefConfig.enableLatencyToast && isFinishing()) {
                int averageEndToEndLat = decoderRenderer.getAverageEndToEndLatency();
                int averageDecoderLat = decoderRenderer.getAverageDecoderLatency();
                String message = null;
                if (averageEndToEndLat > 0) {
                    message = getResources().getString(R.string.conn_client_latency)+" "+averageEndToEndLat+" ms";
                    if (averageDecoderLat > 0) {
                        message += " ("+getResources().getString(R.string.conn_client_latency_hw)+" "+averageDecoderLat+" ms)";
                    }
                }
                else if (averageDecoderLat > 0) {
                    message = getResources().getString(R.string.conn_hardware_latency)+" "+averageDecoderLat+" ms";
                }

                // Add the video codec to the post-stream toast
                if (message != null) {
                    message += " [";

                    if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
                        message += "H.264";
                    }
                    else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
                        message += "HEVC";
                    }
                    else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
                        message += "AV1";
                    }
                    else {
                        message += "UNKNOWN";
                    }

                    if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0) {
                        message += " HDR";
                    }

                    message += "]";
                }

                if (message != null) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                }
            }

            // Clear the tombstone count if we terminated normally
            if (!reportedCrash && tombstonePrefs.getInt("CrashCount", 0) != 0) {
                tombstonePrefs.edit()
                        .putInt("CrashCount", 0)
                        .putInt("LastNotifiedCrashCount", 0)
                        .apply();
            }
        }

        if (isChangingConfigurations()) {
            // recreate() will start a new stream
            return;
        }

        if (interrupted) {
            // The screen turned off, the phone was folded, or the user went to another app.
            // We'll pick up where we left off when we become visible again.
            reconnectOnResume = true;
            stoppedAt = SystemClock.elapsedRealtime();
        }
        else {
            finish();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (reconnectOnResume) {
            uiHandler.post(this::restartStream);
        }
        else if (!isInPictureInPictureMode()) {
            // The stream survived the pause, so the picture taken for it isn't needed
            if (!restarting) {
                savedState = null;
                keyboardSeenTime = 0;
            }
            toolbar.reloadSettings();
        }
    }

    // recreate() hands this to the next activity
    @Override
    @SuppressWarnings("deprecation")
    public Object onRetainNonConfigurationInstance() {
        return restarting ? savedState : null;
    }

    // The old picture and the unsent text belong to one PC and app, whatever we were opened for in the meantime
    @SuppressWarnings("deprecation")
    private StreamState takeOverState() {
        StreamState state = (StreamState)getLastNonConfigurationInstance();
        return state != null && state.shown && state.appId == appId && TextUtils.equals(state.pcUuid, pcUuid) ? state : null;
    }

    // We stay around in the background, so shortcuts for another PC or app end up here
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        restartStream();
    }

    // Reconnects using the current settings
    private void restartStream() {
        if (restarting || isFinishing() || isDestroyed()) {
            return;
        }
        restarting = true;
        if (!isStreamReady()) {
            finishRestart();
            return;
        }

        // Take a picture first, so there is something to look at until the new stream arrives
        int token = ++restartToken;
        Runnable next = () -> {
            if (token == restartToken) {
                restartToken++;
                if (displayedFailureDialog) {
                    // The connection was lost in the meantime and the user has already been told
                    restarting = false;
                    return;
                }
                finishRestart();
            }
        };
        capturePicture(next);
        uiHandler.postDelayed(next, PICTURE_TIMEOUT_MS);
    }

    private void finishRestart() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        if (isStreamReady()) {
            rememberState();
        }
        else if (savedState == null) {
            // We never got to show a new picture, so pass on what we were given
            savedState = restoredState != null ? restoredState : new StreamState();
        }
        savedState.pcUuid = pcUuid;
        savedState.appId = appId;
        savedState.shown = !isFirstConnection();
        savedState.startedAt = SystemClock.elapsedRealtime();
        savedState.modifiers = toolbar.getActiveModifiers();
        savedState.keyboard = isKeyboardVisible() || isKeyboardRestorePending() ||
                (keyboardSeenTime != 0 && SystemClock.elapsedRealtime() - keyboardSeenTime < KEYBOARD_RESTORE_MS);

        displayedFailureDialog = true;
        stopConnection();
        if (textInput != null) {
            // Not connected anymore, so the syllable being composed ends up in heldInput
            textInput.flushAndReset();
        }
        if (stoppedAt != 0 && SystemClock.elapsedRealtime() - stoppedAt >= HELD_INPUT_KEEP_MS) {
            // The user has long forgotten about this. Ask before typing it somewhere.
            staleText = getUnsentText();
            heldInput = new HeldInput();
            savedState.modifiers.clear();
        }
        savedState.held = heldInput;
        savedState.unsent = staleText;
        recreate();
    }

    // The video on the screen, zoom included, and its frame. Pixels in the window.
    private static final class Placement {
        float width, left, top;
        int frameWidth, frameHeight;
        Rect window;
    }

    private Placement currentPlacement() {
        Placement placement = new Placement();
        placement.width = viewport.getContentWidth() * viewport.getScale();
        placement.left = streamView.getLeft() + viewport.getTranslationX();
        placement.top = streamView.getTop() + viewport.getTranslationY();
        placement.frameWidth = streamFrame.getWidth();
        placement.frameHeight = streamFrame.getHeight();
        placement.window = windowOfFrame;
        return placement;
    }

    private void rememberState() {
        if (savedState == null) {
            savedState = new StreamState();
        }
        savedState.zoom = viewport.getScale();
        float width = Math.max(1f, viewport.getContentWidth());
        float height = Math.max(1f, viewport.getContentHeight());
        savedState.hasFocus = gestures.hasLastContent();
        savedState.focusX = gestures.getLastContentX() / width;
        savedState.focusY = gestures.getLastContentY() / height;
        savedState.centerX = viewport.toContentX(streamFrame.getWidth() / 2f) / width;
        savedState.centerY = viewport.toContentY((streamFrame.getHeight() - viewport.getBottomInset()) / 2f) / height;
        if (isKeyboardVisible()) {
            keyboardSeenTime = SystemClock.elapsedRealtime();
        }
    }

    // Copies what the video currently shows. Calls back in any case, unless there is nobody to call.
    private void capturePicture(Runnable done) {
        rememberState();
        StreamState state = savedState;
        // The text keeps the size it had before the window changed
        Placement placement = beforeResize != null ? beforeResize : currentPlacement();
        float shownWidth = placement.width;
        if (shownWidth < 1f || !streamView.getHolder().getSurface().isValid()) {
            if (done != null) {
                done.run();
            }
            return;
        }

        float limit = Math.min(1f, PICTURE_MAX_SIDE / (float)Math.max(prefConfig.width, prefConfig.height));
        float ratio = Math.min(limit, shownWidth / prefConfig.width);
        try {
            Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(prefConfig.width * ratio)),
                    Math.max(1, Math.round(prefConfig.height * ratio)), Bitmap.Config.ARGB_8888);
            PixelCopy.request(streamView, bitmap, result -> {
                if (result == PixelCopy.SUCCESS) {
                    state.picture = bitmap;
                    state.pictureScale = shownWidth / bitmap.getWidth();
                    state.pictureLeft = placement.left;
                    state.pictureTop = placement.top;
                    state.frameWidth = placement.frameWidth;
                    state.frameHeight = placement.frameHeight;
                }
                if (done != null) {
                    done.run();
                }
            }, uiHandler);
        } catch (IllegalArgumentException | OutOfMemoryError e) {
            // The surface went away. We can do without a picture.
            LimeLog.warning("No picture of the previous screen: " + e);
            if (done != null) {
                done.run();
            }
        }
    }

    private void restoreState() {
        if (restoredState == null) {
            return;
        }
        heldInput = restoredState.held;
        staleText = restoredState.unsent;
        toolbar.restoreModifiers(restoredState.modifiers);
        zoomRestorePending = restoredState.zoom > 1f;
        focusRestorePending = restoredState.hasFocus;
        keyboardRestoreTime = restoredState.keyboard ? Long.MAX_VALUE : 0;
        if (restoredState.picture != null) {
            previousPicture = new PreviousPicture(this, restoredState);
            streamFrame.addView(previousPicture, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
    }

    // The keyboard can only open once nothing else covers our window
    private void restoreKeyboard() {
        if (keyboardRestoreTime != 0 && hasWindowFocus()) {
            boolean pending = isKeyboardRestorePending();
            keyboardRestoreTime = 0;
            if (pending) {
                uiHandler.post(this::showKeyboard);
            }
        }
    }

    // After some time away, the user doesn't expect the keyboard anymore
    private boolean isKeyboardRestorePending() {
        return keyboardRestoreTime == Long.MAX_VALUE || (keyboardRestoreTime != 0 &&
                SystemClock.elapsedRealtime() - keyboardRestoreTime < KEYBOARD_RESTORE_MS);
    }

    // The user doesn't wait for the connection anymore
    private void limitKeyboardRestore() {
        if (keyboardRestoreTime == Long.MAX_VALUE) {
            keyboardRestoreTime = SystemClock.elapsedRealtime();
        }
    }

    // Keys and text may be sent. Until then the user is looking at the previous picture.
    private boolean isStreamReady() {
        return connected && !awaitingFirstFrame;
    }

    private void onStreamConnected() {
        toolbar.setLink(StreamToolbar.Link.OK);
        limitKeyboardRestore();
        restoreKeyboard();
        if (!awaitingFirstFrame) {
            onStreamReady();
        }
        else {
            // While connecting, stageFailed() decides. A slow network may need more than the 10 seconds
            // just for that, so there's always some time left for the first frame.
            firstFrameDeadline = Math.max(restoredState.startedAt + FIRST_FRAME_TIMEOUT_MS,
                    SystemClock.elapsedRealtime() + FIRST_FRAME_MIN_WAIT_MS);
            waitForFirstFrame.run();
        }
    }

    // A surface without any frames has nothing to copy
    private final Runnable waitForFirstFrame = new Runnable() {
        @Override
        public void run() {
            if (!connected || !awaitingFirstFrame) {
                return;
            }
            if (SystemClock.elapsedRealtime() >= firstFrameDeadline) {
                if (decoderRenderer.hasRenderedFrame()) {
                    // There is a picture. We just can't copy it on this device.
                    onFirstFrame();
                }
                else {
                    failWithoutFirstFrame();
                }
                return;
            }
            try {
                PixelCopy.request(streamView, Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888), result -> {
                    if (result == PixelCopy.SUCCESS) {
                        onFirstFrame();
                    }
                    else {
                        uiHandler.postDelayed(waitForFirstFrame, FIRST_FRAME_POLL_MS);
                    }
                }, uiHandler);
            } catch (IllegalArgumentException e) {
                uiHandler.postDelayed(this, FIRST_FRAME_POLL_MS);
            }
        }
    };

    private void onFirstFrame() {
        if (!connected || !awaitingFirstFrame) {
            return;
        }
        awaitingFirstFrame = false;
        if (previousPicture != null) {
            streamFrame.removeView(previousPicture);
            previousPicture = null;
        }
        restoredState.picture = null;
        onStreamReady();
    }

    // Nothing the user typed may go to a screen they never saw
    private void failWithoutFirstFrame() {
        LimeLog.severe("No first frame after reconnecting");
        displayedFailureDialog = true;
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setInputGrabState(false);
        stopConnection();
        GameFailure.noFirstFrame(this, getUnsentText());
    }

    private final HeldInput.Sink heldInputSink = new HeldInput.Sink() {
        @Override
        public void backspaces(int count) {
            for (int i = 0; i < count; i++) {
                sendVk(VK_BACK, true, 0);
                sendVk(VK_BACK, false, 0);
            }
        }

        @Override
        public void text(String text) {
            conn.sendUtf8Text(text);
        }

        @Override
        public void enter() {
            sendVk(VK_RETURN, true, 0);
            sendVk(VK_RETURN, false, 0);
        }

        @Override
        public void key(short code, byte modifiers, byte flags) {
            boolean shift = (modifiers & KeyboardPacket.MODIFIER_SHIFT) != 0;
            if (shift) {
                sendVk(VK_LSHIFT, true, 0);
            }
            conn.sendKeyboardInput(code, KeyboardPacket.KEY_DOWN, modifiers, flags);
            conn.sendKeyboardInput(code, KeyboardPacket.KEY_UP, modifiers, flags);
            if (shift) {
                sendVk(VK_LSHIFT, false, 0);
            }
        }
    };

    private void onStreamReady() {
        heldInput.drainTo(heldInputSink);
        for (StreamToolbar.Modifier modifier : toolbar.getActiveModifiers()) {
            winModifierUsed = false;
            sendVk(getModifierVk(modifier), true, 0);
        }
        toolbar.showHintOnce();
        if (staleText != null) {
            toolbar.showUnsentSheet(staleText, this::sendStaleText, () -> staleText = null);
        }
    }

    private void sendStaleText() {
        if (!isStreamReady()) {
            toolbar.showNotice(getResources().getString(R.string.fd_st_wait_new));
            return;
        }
        String text = staleText;
        staleText = null;
        flushTextInput();
        releaseToolbarModifiers();
        HeldInput.sendLines(text, heldInputSink);
    }

    private final Runnable restartForQuality = this::restartStream;

    private int getQuality() {
        return PreferenceManager.getDefaultSharedPreferences(this).getInt(PREF_QUALITY, QUALITY_AUTO);
    }

    private int chooseBitrate() {
        // The defaults are tuned for games. Text needs more to stay sharp.
        int sharpBitrate = PreferenceConfiguration.getDefaultBitrate(prefConfig.width, prefConfig.height, prefConfig.fps) * 3 / 2;
        switch (getQuality()) {
            case QUALITY_HIGH:
                return sharpBitrate;
            case QUALITY_SAVER:
                return SAVER_BITRATE_KBPS;
            default:
                ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                return connMgr.isActiveNetworkMetered() ? METERED_BITRATE_KBPS : sharpBitrate;
        }
    }

    // Folding, unfolding, rotation and split-screen only move the video. The PC keeps sending the same picture.
    private final Runnable windowSettled = () -> {
        // What's on the screen now is what the user is used to
        beforeResize = null;
        if (connected && !isInPictureInPictureMode()) {
            restoreKeyboard();
            updatePipAutoEnter();
        }
    };

    private void applyViewportTransform() {
        streamView.setPivotX(0);
        streamView.setPivotY(0);
        streamView.setScaleX(viewport.getScale());
        streamView.setScaleY(viewport.getScale());
        streamView.setTranslationX(viewport.getTranslationX());
        streamView.setTranslationY(viewport.getTranslationY());
        toolbar.setZoom(viewport.getScale());
    }

    private boolean fillsFrame(int frameWidth, int frameHeight) {
        double aspect = (double)prefConfig.width / prefConfig.height;
        return stretchVideo || frameHeight <= 0 || Math.abs((double)frameWidth / frameHeight / aspect - 1) < 0.003;
    }

    // Leaves the view free to fill the frame if that is what the video does anyway
    private void applyVideoAspect(int frameWidth, int frameHeight) {
        streamView.setDesiredAspectRatio(fillsFrame(frameWidth, frameHeight) ? 0 : (double)prefConfig.width / prefConfig.height);
    }

    // In an upright window the video leaves room above and below, so it can stay clear of the tools.
    // Returns whether it has to move. Centered if the frame is null.
    private boolean placeVideo(Rect frame) {
        int gravity = Gravity.CENTER;
        int top = 0;
        if (frame != null) {
            int height = frame.height();
            int width = frame.width();
            if (!fillsFrame(width, height)) {
                height = Math.min(height, (int)Math.round((double)width * prefConfig.height / prefConfig.width));
                width = Math.min(width, (int)Math.round((double)height * prefConfig.width / prefConfig.height));
            }
            gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            top = Math.max(0, Math.min(frame.height() - height, toolbar.getVideoTop(width, height)));
        }
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams)streamView.getLayoutParams();
        if (params.gravity == gravity && params.topMargin == top) {
            return false;
        }
        params.gravity = gravity;
        params.topMargin = top;
        streamView.setLayoutParams(params);
        return true;
    }

    // The whole window if the frame is null
    private void setVideoFrame(Rect frame, int bottomInset, int leftInset) {
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams)streamFrame.getLayoutParams();
        int width = frame == null ? FrameLayout.LayoutParams.MATCH_PARENT : frame.width();
        int height = frame == null ? FrameLayout.LayoutParams.MATCH_PARENT : frame.height();
        int left = frame == null ? 0 : frame.left;
        int top = frame == null ? 0 : frame.top;
        boolean moved = params.width != width || params.height != height ||
                params.leftMargin != left || params.topMargin != top;
        moved |= placeVideo(frame);
        Rect window = frame == null ? null : new Rect(0, 0, toolbar.getWidth(), toolbar.getHeight());
        // Keep the text field the user just tapped above the keyboard. On unfolded phones, the keyboard covers
        // neither the frame nor changes it. If only the video moves, the user may be looking at something else.
        boolean keyboard = frame != null && toolbar.getToolLayout().keyboardShown;
        ensureVisiblePending = (bottomInset > 0 || keyboard) && (ensureVisiblePending ||
                (window != null && !window.equals(windowOfFrame)) || (keyboard && !frameKeyboardShown) ||
                bottomInset != frameBottomInset || leftInset != frameLeftInset);
        frameBottomInset = bottomInset;
        frameLeftInset = leftInset;
        frameKeyboardShown = keyboard;
        if (previousPicture != null) {
            Insets safe = toolbar.getSafeInsets();
            previousPicture.setBottomInset(bottomInset);
            previousPicture.setInsets(Math.max(0, safe.left - left), Math.max(0, safe.top - top),
                    frame == null ? safe.right : Math.max(0, safe.right - (toolbar.getWidth() - frame.right)));
        }
        if (window != null) {
            rememberPlacement(window);
        }

        if (moved) {
            params.gravity = Gravity.TOP | Gravity.LEFT;
            params.width = width;
            params.height = height;
            params.leftMargin = left;
            params.topMargin = top;
            applyVideoAspect(frame == null ? toolbar.getRootView().getWidth() : width,
                    frame == null ? toolbar.getRootView().getHeight() : height);
            streamFrame.setLayoutParams(params);
        }
        else if (!streamFrame.isLayoutRequested()) {
            updateViewport();
        }
    }

    // Must be called before the video moves to its place in the new window
    private void rememberPlacement(Rect window) {
        if (windowOfFrame != null && !window.equals(windowOfFrame)) {
            if (beforeResize == null && isStreamReady() && viewport.getContentWidth() > 0) {
                beforeResize = currentPlacement();
            }
            else if (beforeResize != null && window.equals(beforeResize.window)) {
                beforeResize = null;
            }
            // Some keyboards close when the window changes, and we may hear of that first
            windowChangedTime = SystemClock.uptimeMillis();
            if (connected && (keyboardShown || (keyboardClosedTime != 0 &&
                    windowChangedTime - keyboardClosedTime < KEYBOARD_CLOSED_MS))) {
                keyboardRestoreTime = SystemClock.elapsedRealtime();
            }
        }
        windowOfFrame = window;
    }

    private void onKeyboardInsets(boolean visible) {
        if (visible) {
            if (!keyboardClosing) {
                keyboardShown = true;
                keyboardClosedTime = 0;
            }
            return;
        }
        if (keyboardShown) {
            keyboardClosedTime = SystemClock.uptimeMillis();
            if (connected && windowChangedTime != 0 && keyboardClosedTime - windowChangedTime < KEYBOARD_CLOSED_MS) {
                keyboardRestoreTime = SystemClock.elapsedRealtime();
                uiHandler.removeCallbacks(windowSettled);
                uiHandler.postDelayed(windowSettled, RESIZE_SETTLE_MS);
            }
        }
        keyboardShown = keyboardClosing = false;
    }

    // The user closed the keyboard, so a new window must not bring it back
    private void forgetKeyboard() {
        keyboardClosing |= keyboardShown;
        keyboardShown = false;
        keyboardClosedTime = 0;
        keyboardRestoreTime = 0;
    }

    // Both the frame and the video have their final size here
    private void updateViewport() {
        float oldWidth = viewport.getContentWidth();
        float oldHeight = viewport.getContentHeight();
        viewport.setLayout(streamFrame.getWidth(), streamFrame.getHeight(),
                streamView.getLeft(), streamView.getTop(), streamView.getWidth(), streamView.getHeight(),
                frameBottomInset, frameLeftInset);
        if (oldWidth > 0 && oldHeight > 0 &&
                (oldWidth != viewport.getContentWidth() || oldHeight != viewport.getContentHeight())) {
            gestures.contentResized(viewport.getContentWidth() / oldWidth, viewport.getContentHeight() / oldHeight);
            padGestures.contentResized(viewport.getContentWidth() / oldWidth, viewport.getContentHeight() / oldHeight);
        }
        if (focusRestorePending && viewport.getContentWidth() > 0 && viewport.getContentHeight() > 0) {
            focusRestorePending = false;
            float x = restoredState.focusX * viewport.getContentWidth();
            float y = restoredState.focusY * viewport.getContentHeight();
            gestures.setLastContent(x, y);
            padGestures.setLastContent(x, y);
        }
        if (streamFrame.getWidth() > 0 && zoomRestorePending) {
            zoomRestorePending = false;
            viewport.restore(restoredState.zoom, restoredState.centerX, restoredState.centerY);
        }
        if (ensureVisiblePending) {
            ensureVisiblePending = false;
            viewport.ensureVisible(gestures.getLastContentX(), gestures.getLastContentY(),
                    SCROLL_NOTCH_DP * getResources().getDisplayMetrics().density);
        }
        applyViewportTransform();
    }

    private void setupFoldDeskUi() {
        float density = getResources().getDisplayMetrics().density;
        gestures = new GestureController(viewport, gestureOutput, density);
        gestures.setTrackpadMode(prefConfig.touchscreenTrackpad);
        padGestures = new GestureController(viewport, padOutput, density);
        padGestures.setDetachedPad();
        viewport.setDetailWidth(StreamSizing.MONITOR_WIDTH * density);

        toolbar = new StreamToolbar(this, toolbarListener);
        toolbar.setTrackpadMode(prefConfig.touchscreenTrackpad);
        toolbar.setQuality(getToolbarQuality());
        // The bitrate comes from the settings when the resolution does
        toolbar.setQualityFixed(!prefConfig.autoResolution);
        ((ViewGroup)streamFrame.getParent()).addView(toolbar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        toolbar.setOnApplyWindowInsetsListener((v, insets) -> {
            // Before the toolbar moves the video
            onKeyboardInsets(insets.isVisible(WindowInsets.Type.ime()));
            return v.onApplyWindowInsets(insets);
        });

        View.OnLayoutChangeListener layoutListener = (v, l, t, r, b, oldL, oldT, oldR, oldB) -> updateViewport();
        streamFrame.addOnLayoutChangeListener(layoutListener);
        streamView.addOnLayoutChangeListener(layoutListener);

        // Opening the tools resizes the video but not the toolbar, so this only sees window changes
        toolbar.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL || b - t != oldB - oldT) {
                uiHandler.removeCallbacks(windowSettled);
                uiHandler.postDelayed(windowSettled, RESIZE_SETTLE_MS);
            }
        });
        restoreState();
    }

    // The video may be shown smaller than the PC's screen, so send positions between two pixels too
    private void sendContentPosition(float x, float y, float width, float height) {
        int scale = ViewportTransform.positionScale(width, height);
        conn.sendMousePosition((short)(x * scale), (short)(y * scale), (short)(width * scale), (short)(height * scale));
    }

    // The trackpad and the video share one mouse pointer
    private final GestureController.Output gestureOutput = new StreamGestureOutput() {
        @Override
        public void moveMouse(float contentX, float contentY) {
            padGestures.setLastContent(contentX, contentY);
            super.moveMouse(contentX, contentY);
        }
    };

    private final GestureController.Output padOutput = new StreamGestureOutput() {
        @Override
        public void moveMouse(float contentX, float contentY) {
            gestures.setLastContent(contentX, contentY);
            super.moveMouse(contentX, contentY);
        }
    };

    private class StreamGestureOutput implements GestureController.Output {
        @Override
        public void moveMouse(float contentX, float contentY) {
            movedWhileDown |= leftHolds > 0;
            sendContentPosition(contentX, contentY, viewport.getContentWidth(), viewport.getContentHeight());
        }

        @Override
        public void leftDown() {
            if (leftHolds++ > 0) {
                return;
            }
            flushTextInput();
            movedWhileDown = false;
            sendMouseButton(MouseButtonPacket.BUTTON_LEFT, true);
        }

        @Override
        public void leftUp() {
            if (leftHolds == 0 || --leftHolds > 0) {
                return;
            }
            sendMouseButton(MouseButtonPacket.BUTTON_LEFT, false);
            releaseToolbarModifiers();
            // A drag or a double click has probably selected something
            long now = SystemClock.uptimeMillis();
            toolbar.setSelectionSignal(movedWhileDown ||
                    now - lastClickTime <= GestureController.DOUBLE_TAP_GAP_MS);
            lastClickTime = movedWhileDown ? 0 : now;
        }

        @Override
        public void tapClicked() {
            if (textFieldProbe != null && !isKeyboardVisible()) {
                lastTapClickTime = SystemClock.uptimeMillis();
                textFieldProbe.tap();
            }
        }

        @Override
        public void rightClick() {
            if (leftHolds > 0) {
                // A finger resting on the video while the click button is held
                return;
            }
            flushTextInput();
            sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, true);
            sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, false);
            releaseToolbarModifiers();
        }

        @Override
        public void scroll(float dyPx, float dxPx) {
            float perPx = WHEEL_DELTA / (SCROLL_NOTCH_DP * getResources().getDisplayMetrics().density);
            scrollRemainderY += dyPx * perPx;
            scrollRemainderX -= dxPx * perPx;
            if (Math.abs(scrollRemainderY) >= MIN_SCROLL_STEP) {
                conn.sendMouseHighResScroll((short)scrollRemainderY);
                scrollRemainderY -= (short)scrollRemainderY;
            }
            if (Math.abs(scrollRemainderX) >= MIN_SCROLL_STEP) {
                conn.sendMouseHighResHScroll((short)scrollRemainderX);
                scrollRemainderX -= (short)scrollRemainderX;
            }
        }

        @Override
        public void toggleKeyboard() {
            Game.this.toggleKeyboard();
        }

        @Override
        public void transformChanged() {
            applyViewportTransform();
        }

        @Override
        public void schedule(Runnable r, long delayMs) {
            uiHandler.postDelayed(r, delayMs);
        }

        @Override
        public void cancel(Runnable r) {
            uiHandler.removeCallbacks(r);
        }
    }

    private static final byte KEY_FLAGS_NONE = 0;
    private static final short VK_BACK = 0x08, VK_TAB = 0x09, VK_RETURN = 0x0D, VK_HANGUL = 0x15, VK_HANJA = 0x19,
            VK_ESCAPE = 0x1B, VK_LEFT = 0x25, VK_UP = 0x26, VK_RIGHT = 0x27, VK_DOWN = 0x28, VK_DELETE = 0x2E,
            VK_LWIN = 0x5B, VK_LSHIFT = 0xA0, VK_LCONTROL = 0xA2, VK_LMENU = 0xA4;

    private void sendVk(short vk, boolean down, int modifiers) {
        conn.sendKeyboardInput((short)((0x80 << 8) | vk), down ? KeyboardPacket.KEY_DOWN : KeyboardPacket.KEY_UP,
                (byte)modifiers, KEY_FLAGS_NONE);
    }

    // Nothing may be clicked before the new picture is there, and only what was pressed is released
    private void sendMouseButton(byte button, boolean down) {
        if (down) {
            if (isStreamReady()) {
                sentButtons.add(button);
                conn.sendMouseButtonDown(button);
            }
        }
        else if (sentButtons.remove(button)) {
            conn.sendMouseButtonUp(button);
        }
    }

    private static short getModifierVk(StreamToolbar.Modifier modifier) {
        switch (modifier) {
            case CTRL: return VK_LCONTROL;
            case ALT: return VK_LMENU;
            case SHIFT: return VK_LSHIFT;
            default: return VK_LWIN;
        }
    }

    private int getToolbarModifierFlags() {
        int flags = 0;
        if (toolbar.isActive(StreamToolbar.Modifier.CTRL)) flags |= KeyboardPacket.MODIFIER_CTRL;
        if (toolbar.isActive(StreamToolbar.Modifier.ALT)) flags |= KeyboardPacket.MODIFIER_ALT;
        if (toolbar.isActive(StreamToolbar.Modifier.SHIFT)) flags |= KeyboardPacket.MODIFIER_SHIFT;
        return flags;
    }

    // Toolbar modifiers are really held down on the host until the next key or click
    private void releaseToolbarModifiers() {
        if (toolbar.hasActiveModifiers()) {
            clearingModifiers = true;
            toolbar.clearModifiers();
            clearingModifiers = false;
        }
    }

    // Presses a key together with whatever modifiers are active on the toolbar
    private void tapKey(short vk, StreamToolbar.Modifier... extraModifiers) {
        if (!isStreamReady()) {
            toolbar.showNotice(getResources().getString(R.string.fd_st_wait_new));
            return;
        }
        winModifierUsed = true;
        int flags = getToolbarModifierFlags();
        for (StreamToolbar.Modifier modifier : extraModifiers) {
            sendVk(getModifierVk(modifier), true, flags);
        }
        for (StreamToolbar.Modifier modifier : extraModifiers) {
            switch (modifier) {
                case CTRL: flags |= KeyboardPacket.MODIFIER_CTRL; break;
                case ALT: flags |= KeyboardPacket.MODIFIER_ALT; break;
                case SHIFT: flags |= KeyboardPacket.MODIFIER_SHIFT; break;
                default: break;
            }
        }
        sendVk(vk, true, flags);
        sendVk(vk, false, flags);
        for (int i = extraModifiers.length - 1; i >= 0; i--) {
            sendVk(getModifierVk(extraModifiers[i]), false, 0);
        }
        if (!repeatingKey) {
            releaseToolbarModifiers();
        }
    }

    private String getQualityLabel() {
        switch (getQuality()) {
            case QUALITY_HIGH: return getResources().getString(R.string.fd_quality_high);
            case QUALITY_SAVER: return getResources().getString(R.string.fd_quality_saver);
            default: return getResources().getString(R.string.fd_quality_auto);
        }
    }

    private StreamToolbar.Quality getToolbarQuality() {
        switch (getQuality()) {
            case QUALITY_HIGH: return StreamToolbar.Quality.HIGH;
            case QUALITY_SAVER: return StreamToolbar.Quality.SAVER;
            default: return StreamToolbar.Quality.AUTO;
        }
    }

    private final StreamToolbar.Listener toolbarListener = new StreamToolbar.Listener() {
        @Override
        public void onAction(StreamToolbar.Action action) {
            if (action == StreamToolbar.Action.DISCONNECT) {
                finish();
                return;
            }
            if (!isStreamReady() && action != StreamToolbar.Action.KEYBOARD && action != StreamToolbar.Action.TOUCH_MODE) {
                toolbar.showNotice(getResources().getString(R.string.fd_st_wait_new));
                return;
            }
            dismissTextFieldProbe();
            if (action != StreamToolbar.Action.KEYBOARD) {
                flushTextInput();
            }

            switch (action) {
                case KEYBOARD: toggleKeyboard(); break;
                case ESC: tapKey(VK_ESCAPE); break;
                case TAB: tapKey(VK_TAB); break;
                case DEL: tapKey(VK_DELETE); break;
                case HANGUL: tapKey(VK_HANGUL); break;
                case UP: tapKey(VK_UP); break;
                case DOWN: tapKey(VK_DOWN); break;
                case LEFT: tapKey(VK_LEFT); break;
                case RIGHT: tapKey(VK_RIGHT); break;
                case COPY: tapKey((short)'C', StreamToolbar.Modifier.CTRL); break;
                case PASTE: tapKey((short)'V', StreamToolbar.Modifier.CTRL); break;
                case UNDO: tapKey((short)'Z', StreamToolbar.Modifier.CTRL); break;
                case ALT_TAB: tapKey(VK_TAB, StreamToolbar.Modifier.ALT); break;
                case TASK_VIEW: tapKey(VK_TAB, StreamToolbar.Modifier.WIN); break;
                case TOUCH_MODE: {
                    boolean trackpad = !gestures.isTrackpadMode();
                    gestures.setTrackpadMode(trackpad);
                    toolbar.setTrackpadMode(trackpad);
                    PreferenceManager.getDefaultSharedPreferences(Game.this).edit()
                            .putBoolean(PreferenceConfiguration.TOUCHSCREEN_TRACKPAD_PREF_STRING, trackpad).apply();
                    toolbar.showNotice(getResources().getString(R.string.fd_st_touch_changed,
                            getResources().getString(trackpad ? R.string.fd_mode_trackpad : R.string.fd_mode_touch)));
                    break;
                }
                case ZOOM_RESET:
                    viewport.reset();
                    applyViewportTransform();
                    break;
                case QUALITY:
                    if (!prefConfig.autoResolution) {
                        toolbar.showNotice(getResources().getString(R.string.fd_st_quality_fixed));
                        break;
                    }
                    PreferenceManager.getDefaultSharedPreferences(Game.this).edit()
                            .putInt(PREF_QUALITY, (getQuality() + 1) % 3).apply();
                    toolbar.setQuality(getToolbarQuality());
                    toolbar.showNotice(getResources().getString(R.string.fd_st_quality_changed, getQualityLabel()));
                    // Wait in case the user is cycling through the options
                    uiHandler.removeCallbacks(restartForQuality);
                    uiHandler.postDelayed(restartForQuality, QUALITY_SETTLE_MS);
                    break;
                case REFIT:
                    restartStream();
                    break;
                default:
                    break;
            }
        }

        @Override
        public void onModifierChanged(StreamToolbar.Modifier modifier, boolean active) {
            if (!isStreamReady()) {
                // onStreamReady() presses the ones that are still on
                return;
            }
            if (active) {
                dismissTextFieldProbe();
                flushTextInput();
            }

            if (modifier == StreamToolbar.Modifier.WIN) {
                if (active) {
                    winModifierUsed = false;
                }
                else if (clearingModifiers && !winModifierUsed) {
                    // Released by a click rather than a key. Mask it to avoid opening the Start menu.
                    sendVk(VK_LCONTROL, true, 0);
                    sendVk(VK_LCONTROL, false, 0);
                }
            }
            sendVk(getModifierVk(modifier), active, 0);
        }

        @Override
        public void onRepeat(boolean active) {
            repeatingKey = active;
            if (!active) {
                releaseToolbarModifiers();
            }
        }

        @Override
        public void onVideoLayout(Rect frame, int bottomInset, int leftInset) {
            if (!isHidingOverlays) {
                setVideoFrame(frame, bottomInset, leftInset);
            }
        }

        @Override
        public void onPadTouch(MotionEvent event) {
            if (isStreamReady()) {
                handleFingerEvent(padGestures, event);
            }
        }

        @Override
        public void onPadButton(boolean right, boolean down, boolean canceled) {
            // A release only counts if the PC got the press
            if (!isStreamReady() || (!down && !padButtonDown[right ? 1 : 0])) {
                return;
            }
            padButtonDown[right ? 1 : 0] = down;
            if (down) {
                dismissTextFieldProbe();
            }
            if (!right) {
                if (down) {
                    padOutput.leftDown();
                }
                else {
                    boolean clicked = !canceled && !movedWhileDown;
                    padOutput.leftUp();
                    if (clicked) {
                        padOutput.tapClicked();
                    }
                }
            }
            else if (down) {
                flushTextInput();
                sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, true);
            }
            else {
                sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, false);
                releaseToolbarModifiers();
            }
        }

        @Override
        public void onHideKeyboard() {
            forgetKeyboard();
            if (isKeyboardVisible()) {
                toggleKeyboard();
            }
        }
    };

    private RemoteInputConnection createTextInput(EditorInfo info) {
        RemoteInputConnection.configure(info);
        if (textInput != null) {
            // Don't lose a syllable that is still being composed
            textInput.flushAndReset();
            textInput.invalidate();
        }
        textInput = new RemoteInputConnection(streamView, textInputHost);
        return textInput;
    }

    // The user moved on, so the keyboard must not open for the last tap anymore
    private void dismissTextFieldProbe() {
        if (textFieldProbe != null) {
            textFieldProbe.dismiss();
        }
    }

    // Must be called before anything that may move the text cursor on the host
    private void flushTextInput() {
        if (textInput != null) {
            textInput.flushAndReset();
            textInputHost.requestRestartInput();
        }
    }

    private final Runnable restartTextInput = new Runnable() {
        @Override
        public void run() {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.restartInput(streamView);
        }
    };

    private final RemoteInputConnection.Host textInputHost = new RemoteInputConnection.Host() {
        @Override
        public void sendBackspaces(int count) {
            if (!isStreamReady()) {
                heldInput.backspace(count, (short)((0x80 << 8) | VK_BACK));
                return;
            }
            for (int i = 0; i < count; i++) {
                sendVk(VK_BACK, true, 0);
                sendVk(VK_BACK, false, 0);
            }
        }

        @Override
        public void sendText(String text) {
            if (isStreamReady()) {
                conn.sendUtf8Text(text);
            }
            else {
                heldInput.text(text);
            }
        }

        @Override
        public void sendKey(short vk, boolean shift) {
            if (shift) {
                tapKey(vk, StreamToolbar.Modifier.SHIFT);
            }
            else {
                tapKey(vk);
            }
        }

        @Override
        public void sendEnter() {
            if (!isStreamReady() && !toolbar.hasActiveModifiers()) {
                heldInput.enter();
                return;
            }
            tapKey(VK_RETURN);
        }

        @Override
        public boolean hasActiveModifiers() {
            return toolbar.hasActiveModifiers();
        }

        @Override
        public void onPreviewChanged(String held) {
            toolbar.setPreview(held);
        }

        @Override
        public void requestRestartInput() {
            uiHandler.removeCallbacks(restartTextInput);
            uiHandler.post(restartTextInput);
        }

        @Override
        public boolean handleKeyEvent(KeyEvent event) {
            switch (event.getAction()) {
                case KeyEvent.ACTION_DOWN:
                    return handleKeyDown(event);
                case KeyEvent.ACTION_UP:
                    return handleKeyUp(event);
                case KeyEvent.ACTION_MULTIPLE:
                    return handleKeyMultiple(event);
                default:
                    return false;
            }
        }
    };

    // Korean keyboards report the Hangul and Hanja keys without an Android key code
    private short translateKey(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_LANGUAGE_SWITCH ||
                (event.getKeyCode() == KeyEvent.KEYCODE_UNKNOWN && event.getScanCode() == 122)) {
            return (short)((0x80 << 8) | VK_HANGUL);
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_UNKNOWN && event.getScanCode() == 123) {
            return (short)((0x80 << 8) | VK_HANJA);
        }
        return keyboardTranslator.translate(event.getKeyCode(), event.getDeviceId());
    }

    private void setInputGrabState(boolean grab) {
        // Grab/ungrab the mouse cursor
        if (grab && !isFinishing() && !isDestroyed()) {
            inputCaptureProvider.enableCapture();

            // Enabling capture may hide the cursor again, so
            // we will need to show it again.
            if (cursorVisible) {
                inputCaptureProvider.showCursor();
            }
        }
        else {
            inputCaptureProvider.disableCapture();
        }

        // Grab/ungrab system keyboard shortcuts
        setMetaKeyCaptureState(grab);

        grabbedInput = grab;
    }

    private final Runnable toggleGrab = new Runnable() {
        @Override
        public void run() {
            setInputGrabState(!grabbedInput);
        }
    };

    // Returns true if the key stroke was consumed
    private boolean handleSpecialKeys(int androidKeyCode, boolean down) {
        int modifierMask = 0;
        int nonModifierKeyCode = KeyEvent.KEYCODE_UNKNOWN;

        if (androidKeyCode == KeyEvent.KEYCODE_CTRL_LEFT ||
            androidKeyCode == KeyEvent.KEYCODE_CTRL_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_CTRL;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
                 androidKeyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_SHIFT;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_ALT_LEFT ||
                 androidKeyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_ALT;
        }
        else if (androidKeyCode == KeyEvent.KEYCODE_META_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_META_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_META;
        }
        else {
            nonModifierKeyCode = androidKeyCode;
        }

        if (down) {
            this.modifierFlags |= modifierMask;
        }
        else {
            this.modifierFlags &= ~modifierMask;
        }

        // Handle the special combos on the key up
        if (waitingForAllModifiersUp || specialKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
            if (specialKeyCode == androidKeyCode) {
                // If this is a key up for the special key itself, eat that because the host never saw the original key down
                return true;
            }
            else if (modifierFlags != 0) {
                // While we're waiting for modifiers to come up, eat all key downs and allow all key ups to pass
                return down;
            }
            else {
                // When all modifiers are up, perform the special action
                switch (specialKeyCode) {
                    // Toggle input grab
                    case KeyEvent.KEYCODE_Z:
                        Handler h = getWindow().getDecorView().getHandler();
                        if (h != null) {
                            h.postDelayed(toggleGrab, 250);
                        }
                        break;

                    // Quit
                    case KeyEvent.KEYCODE_Q:
                        finish();
                        break;

                    // Toggle cursor visibility
                    case KeyEvent.KEYCODE_C:
                        if (!grabbedInput) {
                            inputCaptureProvider.enableCapture();
                            grabbedInput = true;
                        }
                        cursorVisible = !cursorVisible;
                        if (cursorVisible) {
                            inputCaptureProvider.showCursor();
                        } else {
                            inputCaptureProvider.hideCursor();
                        }
                        break;

                    default:
                        break;
                }

                // Reset special key state
                specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
                waitingForAllModifiersUp = false;
            }
        }
        // Check if Ctrl+Alt+Shift is down when a non-modifier key is pressed
        else if ((modifierFlags & (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT)) ==
                (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT) &&
                (down && nonModifierKeyCode != KeyEvent.KEYCODE_UNKNOWN)) {
            switch (androidKeyCode) {
                case KeyEvent.KEYCODE_Z:
                case KeyEvent.KEYCODE_Q:
                case KeyEvent.KEYCODE_C:
                    // Remember that a special key combo was activated, so we can consume all key
                    // events until the modifiers come up
                    specialKeyCode = androidKeyCode;
                    waitingForAllModifiersUp = true;
                    return true;

                default:
                    // This isn't a special combo that we consume on the client side
                    return false;
            }
        }

        // Not a special combo
        return false;
    }

    // We cannot simply use modifierFlags for all key event processing, because
    // some IMEs will not generate real key events for pressing Shift. Instead
    // they will simply send key events with isShiftPressed() returning true,
    // and we will need to send the modifier flag ourselves.
    private byte getModifierState(KeyEvent event) {
        // Start with the global modifier state to ensure we cover the case
        // detailed in https://github.com/moonlight-stream/moonlight-android/issues/840
        byte modifier = getModifierState();
        if (event.isShiftPressed()) {
            modifier |= KeyboardPacket.MODIFIER_SHIFT;
        }
        if (event.isCtrlPressed()) {
            modifier |= KeyboardPacket.MODIFIER_CTRL;
        }
        if (event.isAltPressed()) {
            modifier |= KeyboardPacket.MODIFIER_ALT;
        }
        if (event.isMetaPressed()) {
            modifier |= KeyboardPacket.MODIFIER_META;
        }
        return applyKeySpecificModifiers(event.getKeyCode(), modifier);
    }

    private byte getModifierState(int keyCode) {
        return applyKeySpecificModifiers(keyCode, getModifierState());
    }

    private byte applyKeySpecificModifiers(int keyCode, byte modifier) {
        if (keyCode == KeyEvent.KEYCODE_PLUS) {
            // The host protocol has a single US =/+ virtual key, so Android's semantic plus key needs Shift.
            modifier |= KeyboardPacket.MODIFIER_SHIFT;
        }
        return modifier;
    }

    private byte getModifierState() {
        return (byte) modifierFlags;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return handleKeyDown(event) || super.onKeyDown(keyCode, event);
    }

    // Sheets and tools close before the keyboard, but the keyboard would get the back key first
    private boolean closesTools(KeyEvent event) {
        return event.getKeyCode() == KeyEvent.KEYCODE_BACK && toolbar != null &&
                (event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (toolbar.goBack()) {
            return;
        }
        if (isKeyboardVisible()) {
            toggleKeyboard();
        }
        else if (connected) {
            toolbar.showDisconnectSheet();
        }
        else {
            finish();
        }
    }

    @Override
    public boolean handleKeyDown(KeyEvent event) {
        if (closesTools(event)) {
            backClosesTools = toolbar.canGoBack();
            if (backClosesTools) {
                return true;
            }
        }

        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click. This event WILL repeat if
        // the right mouse button is held down, so we ignore those.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons) {
                sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, true);
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        boolean handled = false;

        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            if (controllerHandler != null) {
                handled = controllerHandler.handleButtonDown(event);
            }
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            // Let this method take duplicate key down events
            if (handleSpecialKeys(event.getKeyCode(), true)) {
                return true;
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            dismissTextFieldProbe();

            // We'll send it as a raw key event if we have a key mapping, otherwise we'll send it
            // as UTF-8 text (if it's a printable character).
            short translated = translateKey(event);
            if (translated == 0) {
                // Make sure it has a valid Unicode representation and it's not a dead character
                // (which we don't support). If those are true, we can send it as UTF-8 text.
                //
                // NB: We need to be sure this happens before the getRepeatCount() check because
                // UTF-8 events don't auto-repeat on the host side.
                int unicodeChar = event.getUnicodeChar();
                if ((unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0 && (unicodeChar & KeyCharacterMap.COMBINING_ACCENT_MASK) != 0) {
                    if (isStreamReady()) {
                        conn.sendUtf8Text(""+(char)unicodeChar);
                    }
                    else {
                        heldInput.text(""+(char)unicodeChar);
                    }
                    return true;
                }

                return false;
            }

            // This key may move the text cursor
            if (!KeyEvent.isModifierKey(event.getKeyCode()) && textInput != null) {
                // Don't restart input here, or the IME may never deliver the matching key up event
                textInput.flushAndReset();
            }

            byte flags = keyboardTranslator.hasNormalizedMapping(event.getKeyCode(), event.getDeviceId()) ? 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED;
            if (!isStreamReady()) {
                holdKey(event, translated, flags);
                return true;
            }

            // Eat repeat down events
            if (event.getRepeatCount() > 0) {
                return true;
            }

            sentKeys.add(translated);
            conn.sendKeyboardInput(translated, KeyboardPacket.KEY_DOWN, getModifierState(event), flags);
        }

        return true;
    }

    // Keeps typing in order until the new picture arrives. Everything that is not typing could do
    // something to a screen the user can't see yet, so it isn't kept.
    private void holdKey(KeyEvent event, short translated, byte flags) {
        int keyCode = event.getKeyCode();
        if (KeyEvent.isModifierKey(keyCode)) {
            // Comes with the keys it belongs to
            return;
        }
        byte modifiers = getModifierState(event);
        short vk = (short)(translated & 0xFF);
        boolean shortcut = toolbar.hasActiveModifiers() ||
                (modifiers & (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_META)) != 0;
        if (vk == VK_BACK && !shortcut) {
            heldInput.backspace(1, translated);
            return;
        }

        int unicodeChar = event.getUnicodeChar();
        boolean printable = (unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0 && unicodeChar >= ' ' && unicodeChar != 0x7F;
        boolean changesTyping = vk == VK_HANGUL || keyCode == KeyEvent.KEYCODE_CAPS_LOCK;
        if (event.getRepeatCount() > 0) {
            return;
        }
        if (shortcut || !(printable || changesTyping || vk == VK_RETURN)) {
            toolbar.showNotice(getResources().getString(R.string.fd_st_wait_new));
            return;
        }
        heldInput.key(translated, modifiers, flags, vk == VK_RETURN ? "\n" : printable ? new String(Character.toChars(unicodeChar)) : "");
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return handleKeyUp(event) || super.onKeyUp(keyCode, event);
    }

    @Override
    public boolean handleKeyUp(KeyEvent event) {
        if (closesTools(event) && backClosesTools) {
            backClosesTools = false;
            if (!event.isCanceled()) {
                toolbar.goBack();
            }
            return true;
        }

        if (closesTools(event) && keyboardShown && !event.isCanceled()) {
            // The keyboard gets this one and closes
            forgetKeyboard();
        }

        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons) {
                sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, false);
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        boolean handled = false;
        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            if (controllerHandler != null) {
                handled = controllerHandler.handleButtonUp(event);
            }
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            if (handleSpecialKeys(event.getKeyCode(), false)) {
                return true;
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            short translated = translateKey(event);
            if (translated == 0) {
                // If we sent this event as UTF-8 on key down, also report that it was handled
                // when we get the key up event for it.
                int unicodeChar = event.getUnicodeChar();
                return (unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0 && (unicodeChar & KeyCharacterMap.COMBINING_ACCENT_MASK) != 0;
            }

            if (!sentKeys.remove(translated)) {
                // The PC never got the key down
                return true;
            }

            conn.sendKeyboardInput(translated, KeyboardPacket.KEY_UP, getModifierState(event),
                    keyboardTranslator.hasNormalizedMapping(event.getKeyCode(), event.getDeviceId()) ? 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);

            if (!KeyEvent.isModifierKey(event.getKeyCode())) {
                winModifierUsed = true;
                releaseToolbarModifiers();
            }
        }

        return true;
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
        return handleKeyMultiple(event) || super.onKeyMultiple(keyCode, repeatCount, event);
    }

    private boolean handleKeyMultiple(KeyEvent event) {
        // We can receive keys from a software keyboard that don't correspond to any existing
        // KEYCODE value. Android will give those to us as an ACTION_MULTIPLE KeyEvent.
        //
        // Despite the fact that the Android docs say this is unused since API level 29, these
        // events are still sent as of Android 13 for the above case.
        //
        // For other cases of ACTION_MULTIPLE, we will not report those as handled so hopefully
        // they will be passed to us again as regular singular key events.
        if (event.getKeyCode() != KeyEvent.KEYCODE_UNKNOWN || event.getCharacters() == null) {
            return false;
        }

        if (isStreamReady()) {
            conn.sendUtf8Text(event.getCharacters());
        }
        else {
            heldInput.text(event.getCharacters());
        }
        return true;
    }

    @Override
    public void toggleKeyboard() {
        LimeLog.info("Toggling keyboard overlay");
            dismissTextFieldProbe();
        if (isKeyboardVisible()) {
            InputMethodManager inputManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            flushTextInput();
            forgetKeyboard();
            inputManager.hideSoftInputFromWindow(streamView.getWindowToken(), 0);
        }
        else {
            showKeyboard();
        }
    }

    private boolean isKeyboardVisible() {
        WindowInsets insets = streamView.getRootWindowInsets();
        return insets != null && insets.isVisible(WindowInsets.Type.ime());
    }

    private void showKeyboard() {
        keyboardClosing = false;
        if (!isKeyboardVisible()) {
            InputMethodManager inputManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            streamView.requestFocus();
            inputManager.showSoftInput(streamView, 0);
        }
    }

    private byte getLiTouchTypeFromEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                return MoonBridge.LI_TOUCH_EVENT_DOWN;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    return MoonBridge.LI_TOUCH_EVENT_CANCEL;
                }
                else {
                    return MoonBridge.LI_TOUCH_EVENT_UP;
                }

            case MotionEvent.ACTION_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_MOVE;

            case MotionEvent.ACTION_CANCEL:
                // ACTION_CANCEL applies to *all* pointers in the gesture, so it maps to CANCEL_ALL
                // rather than CANCEL. For a single pointer cancellation, that's indicated via
                // FLAG_CANCELED on a ACTION_POINTER_UP.
                // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
                return MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL;

            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_HOVER;

            case MotionEvent.ACTION_HOVER_EXIT:
                return MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE;

            case MotionEvent.ACTION_BUTTON_PRESS:
            case MotionEvent.ACTION_BUTTON_RELEASE:
                return MoonBridge.LI_TOUCH_EVENT_BUTTON_ONLY;

            default:
               return -1;
        }
    }

    private float[] getStreamViewRelativeNormalizedXY(View view, MotionEvent event, int pointerIndex) {
        float normalizedX = event.getX(pointerIndex);
        float normalizedY = event.getY(pointerIndex);

        // Events for the StreamView itself are already video-relative, because Android
        // applies the inverse of the zoom for us. The background view is not zoomed.
        if (view != streamView) {
            normalizedX = viewport.toContentX(normalizedX);
            normalizedY = viewport.toContentY(normalizedY);
        }

        normalizedX = Math.max(normalizedX, 0.0f);
        normalizedY = Math.max(normalizedY, 0.0f);

        normalizedX = Math.min(normalizedX, streamView.getWidth());
        normalizedY = Math.min(normalizedY, streamView.getHeight());

        normalizedX /= streamView.getWidth();
        normalizedY /= streamView.getHeight();

        return new float[] { normalizedX, normalizedY };
    }

    private static float normalizeValueInRange(float value, InputDevice.MotionRange range) {
        return (value - range.getMin()) / range.getRange();
    }

    private static float getPressureOrDistance(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                // Hover events report distance
                if (dev != null) {
                    InputDevice.MotionRange distanceRange = dev.getMotionRange(MotionEvent.AXIS_DISTANCE, event.getSource());
                    if (distanceRange != null) {
                        return normalizeValueInRange(event.getAxisValue(MotionEvent.AXIS_DISTANCE, pointerIndex), distanceRange);
                    }
                }
                return 0.0f;

            default:
                // Other events report pressure
                return event.getPressure(pointerIndex);
        }
    }

    private static short getRotationDegrees(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) != null) {
                short rotationDegrees = (short) Math.toDegrees(event.getOrientation(pointerIndex));
                if (rotationDegrees < 0) {
                    rotationDegrees += 360;
                }
                return rotationDegrees;
            }
        }
        return MoonBridge.LI_ROT_UNKNOWN;
    }

    private static float[] polarToCartesian(float r, float theta) {
        return new float[] { (float)(r * Math.cos(theta)), (float)(r * Math.sin(theta)) };
    }

    private static float cartesianToR(float[] point) {
        return (float)Math.sqrt(Math.pow(point[0], 2) + Math.pow(point[1], 2));
    }

    private float[] getStreamViewNormalizedContactArea(MotionEvent event, int pointerIndex) {
        float orientation;

        // If the orientation is unknown, we'll just assume it's at a 45 degree angle and scale it by
        // X and Y scaling factors evenly.
        if (event.getDevice() == null || event.getDevice().getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) == null) {
            orientation = (float)(Math.PI / 4);
        }
        else {
            orientation = event.getOrientation(pointerIndex);
        }

        float contactAreaMajor, contactAreaMinor;
        switch (event.getActionMasked()) {
            // Hover events report the tool size
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                contactAreaMajor = event.getToolMajor(pointerIndex);
                contactAreaMinor = event.getToolMinor(pointerIndex);
                break;

            // Other events report contact area
            default:
                contactAreaMajor = event.getTouchMajor(pointerIndex);
                contactAreaMinor = event.getTouchMinor(pointerIndex);
                break;
        }

        // The contact area major axis is parallel to the orientation, so we simply convert
        // polar to cartesian coordinates using the orientation as theta.
        float[] contactAreaMajorCartesian = polarToCartesian(contactAreaMajor, orientation);

        // The contact area minor axis is perpendicular to the contact area major axis (and thus
        // the orientation), so rotate the orientation angle by 90 degrees.
        float[] contactAreaMinorCartesian = polarToCartesian(contactAreaMinor, (float)(orientation + (Math.PI / 2)));

        // Normalize the contact area to the stream view size
        contactAreaMajorCartesian[0] = Math.min(Math.abs(contactAreaMajorCartesian[0]), streamView.getWidth()) / streamView.getWidth();
        contactAreaMinorCartesian[0] = Math.min(Math.abs(contactAreaMinorCartesian[0]), streamView.getWidth()) / streamView.getWidth();
        contactAreaMajorCartesian[1] = Math.min(Math.abs(contactAreaMajorCartesian[1]), streamView.getHeight()) / streamView.getHeight();
        contactAreaMinorCartesian[1] = Math.min(Math.abs(contactAreaMinorCartesian[1]), streamView.getHeight()) / streamView.getHeight();

        // Convert the normalized values back into polar coordinates
        return new float[] { cartesianToR(contactAreaMajorCartesian), cartesianToR(contactAreaMinorCartesian) };
    }

    private boolean sendPenEventForPointer(View view, MotionEvent event, byte eventType, byte toolType, int pointerIndex) {
        byte penButtons = 0;
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_PRIMARY;
        }
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_SECONDARY;
        }

        byte tiltDegrees = MoonBridge.LI_TILT_UNKNOWN;
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_TILT, event.getSource()) != null) {
                tiltDegrees = (byte)Math.toDegrees(event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex));
            }
        }

        float[] normalizedCoords = getStreamViewRelativeNormalizedXY(view, event, pointerIndex);
        float[] normalizedContactArea = getStreamViewNormalizedContactArea(event, pointerIndex);
        return conn.sendPenEvent(eventType, toolType, penButtons,
                normalizedCoords[0], normalizedCoords[1],
                getPressureOrDistance(event, pointerIndex),
                normalizedContactArea[0], normalizedContactArea[1],
                getRotationDegrees(event, pointerIndex), tiltDegrees) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private static byte convertToolTypeToStylusToolType(MotionEvent event, int pointerIndex) {
        switch (event.getToolType(pointerIndex)) {
            case MotionEvent.TOOL_TYPE_ERASER:
                return MoonBridge.LI_TOOL_TYPE_ERASER;
            case MotionEvent.TOOL_TYPE_STYLUS:
                return MoonBridge.LI_TOOL_TYPE_PEN;
            default:
                return MoonBridge.LI_TOOL_TYPE_UNKNOWN;
        }
    }

    private boolean trySendPenEvent(View view, MotionEvent event) {
        byte eventType = getLiTouchTypeFromEvent(event);
        if (eventType < 0) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            boolean handledStylusEvent = false;
            for (int i = 0; i < event.getPointerCount(); i++) {
                byte toolType = convertToolTypeToStylusToolType(event, i);
                if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                    // Not a stylus pointer, so skip it
                    continue;
                }
                else {
                    // This pointer is a stylus, so we'll report that we handled this event
                    handledStylusEvent = true;
                }

                if (!sendPenEventForPointer(view, event, eventType, toolType, i)) {
                    // Pen events aren't supported by the host
                    return false;
                }
            }
            return handledStylusEvent;
        }
        else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            return conn.sendPenEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, MoonBridge.LI_TOOL_TYPE_UNKNOWN, (byte)0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN, MoonBridge.LI_TILT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        else {
            // Up, Down, and Hover events are specific to the action index
            byte toolType = convertToolTypeToStylusToolType(event, event.getActionIndex());
            if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                // Not a stylus event
                return false;
            }
            return sendPenEventForPointer(view, event, eventType, toolType, event.getActionIndex());
        }
    }

    private boolean sendTouchEventForPointer(View view, MotionEvent event, byte eventType, int pointerIndex) {
        float[] normalizedCoords = getStreamViewRelativeNormalizedXY(view, event, pointerIndex);
        float[] normalizedContactArea = getStreamViewNormalizedContactArea(event, pointerIndex);
        return conn.sendTouchEvent(eventType, event.getPointerId(pointerIndex),
                normalizedCoords[0], normalizedCoords[1],
                getPressureOrDistance(event, pointerIndex),
                normalizedContactArea[0], normalizedContactArea[1],
                getRotationDegrees(event, pointerIndex)) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private boolean trySendTouchEvent(View view, MotionEvent event) {
        byte eventType = getLiTouchTypeFromEvent(event);
        if (eventType < 0) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            for (int i = 0; i < event.getPointerCount(); i++) {
                if (!sendTouchEventForPointer(view, event, eventType, i)) {
                    return false;
                }
            }
            return true;
        }
        else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            return conn.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        else {
            // Up, Down, and Hover events are specific to the action index
            return sendTouchEventForPointer(view, event, eventType, event.getActionIndex());
        }
    }

    // In the black around the video, and not just next to its edge. Captured mice have no position.
    // NB: Without a view, the event has the coordinates of the window
    private boolean isOutsideVideo(View view, MotionEvent event) {
        if (view == streamView || (event.getSource() & InputDevice.SOURCE_CLASS_POINTER) == 0 ||
                inputCaptureProvider.eventHasRelativeMouseAxes(event)) {
            return false;
        }
        int[] position = new int[2];
        if (view == null) {
            backgroundTouchView.getLocationInWindow(position);
        }
        return viewport.isOutside(event.getX(0) - position[0], event.getY(0) - position[1],
                GestureController.OUTSIDE_DP * getResources().getDisplayMetrics().density);
    }

    // Returns true if the event was consumed
    // NB: View is only present if called from a view callback
    private boolean handleMotionEvent(View view, MotionEvent event) {
        // Pass through mouse/touch/joystick input if we're not grabbing
        if (!grabbedInput) {
            return false;
        }

        int eventSource = event.getSource();
        int deviceSources = event.getDevice() != null ? event.getDevice().getSources() : 0;
        if ((eventSource & InputDevice.SOURCE_CLASS_JOYSTICK) != 0) {
            if (controllerHandler.handleMotionEvent(event)) {
                return true;
            }
        }
        else if ((deviceSources & InputDevice.SOURCE_CLASS_JOYSTICK) != 0 && controllerHandler.tryHandleTouchpadEvent(event)) {
            return true;
        }
        else if ((eventSource & InputDevice.SOURCE_CLASS_POINTER) != 0 ||
                 (eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 ||
                 eventSource == InputDevice.SOURCE_MOUSE_RELATIVE)
        {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                boolean pen = event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
                        event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER;
                ignoringTouch = (!isStreamReady() && event.getToolType(0) != MotionEvent.TOOL_TYPE_MOUSE) ||
                        (pen && isOutsideVideo(view, event));
                // The first button of a new touch, so nothing is held from before
                ignoredButtons = 0;
                lastPressIgnored = false;
            }
            else if (ignoringTouch && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                ignoringTouch = false;
                lastButtonState = event.getButtonState();
                return true;
            }

            // This case is for mice and non-finger touch devices
            if (eventSource == InputDevice.SOURCE_MOUSE ||
                    (eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 || // SOURCE_TOUCHPAD
                    eventSource == InputDevice.SOURCE_MOUSE_RELATIVE ||
                    (event.getPointerCount() >= 1 &&
                            (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE ||
                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER)) ||
                    eventSource == 12290) // 12290 = Samsung DeX mode desktop mouse
            {
                int buttonState = event.getButtonState();
                int changedButtons = buttonState ^ lastButtonState;

                // The DeX touchpad on the Fold 4 sends proper right click events using BUTTON_SECONDARY,
                // but doesn't send BUTTON_PRIMARY for a regular click. Instead it sends ACTION_DOWN/UP,
                // so we need to fix that up to look like a sane input event to process it correctly.
                if (eventSource == 12290) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        buttonState |= MotionEvent.BUTTON_PRIMARY;
                    }
                    else if (event.getAction() == MotionEvent.ACTION_UP) {
                        buttonState &= ~MotionEvent.BUTTON_PRIMARY;
                    }
                    else {
                        // We may be faking the primary button down from a previous event,
                        // so be sure to add that bit back into the button state.
                        buttonState |= ((lastButtonState | ignoredButtons) & MotionEvent.BUTTON_PRIMARY);
                    }

                    changedButtons = buttonState ^ lastButtonState;
                }

                if (!isStreamReady() || ignoringTouch) {
                    // Don't click something the user can't see yet
                    lastButtonState = buttonState;
                    return true;
                }

                // A press in the black around the video would click the edge of the PC's screen.
                // Releases always count, or a button pressed on the video could stay down.
                int newButtons = buttonState & ~lastButtonState & ~ignoredButtons;
                ignoredButtons &= buttonState;
                if (newButtons != 0) {
                    boolean outside = isOutsideVideo(view, event);
                    if (outside) {
                        ignoredButtons |= newButtons;
                    }
                    lastPressIgnored = outside && buttonState == ignoredButtons;
                }
                buttonState &= ~ignoredButtons;
                changedButtons = buttonState ^ lastButtonState;

                if (!lastPressIgnored && (event.getActionMasked() == MotionEvent.ACTION_DOWN ||
                        event.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS)) {
                    dismissTextFieldProbe();
                    // Finish the syllable being composed before the text cursor moves
                    flushTextInput();
                    // Captured mice and touchpads don't report a position in the view
                    if (view != null && (eventSource & InputDevice.SOURCE_CLASS_POINTER) != 0 &&
                            !inputCaptureProvider.eventHasRelativeMouseAxes(event)) {
                        float x = view == streamView ? event.getX(0) : viewport.toContentX(event.getX(0));
                        float y = view == streamView ? event.getY(0) : viewport.toContentY(event.getY(0));
                        gestures.setLastContent(x, y);
                        padGestures.setLastContent(x, y);
                    }
                }

                // Ignore mouse input if we're not capturing from our input source
                if (!inputCaptureProvider.isCapturingActive()) {
                    // We return true here because otherwise the events may end up causing
                    // Android to synthesize d-pad events.
                    return true;
                }

                // Always update the position before sending any button events. If we're
                // dealing with a stylus without hover support, our position might be
                // significantly different than before.
                if (inputCaptureProvider.eventHasRelativeMouseAxes(event)) {
                    // Send the deltas straight from the motion event
                    short deltaX = (short)inputCaptureProvider.getRelativeAxisX(event);
                    short deltaY = (short)inputCaptureProvider.getRelativeAxisY(event);

                    if (deltaX != 0 || deltaY != 0) {
                        if (prefConfig.absoluteMouseMode) {
                            // NB: view may be null, but we can unconditionally use streamView because we don't need to adjust
                            // relative axis deltas for the position of the streamView within the parent's coordinate system.
                            conn.sendMouseMoveAsMousePosition(deltaX, deltaY, (short)streamView.getWidth(), (short)streamView.getHeight());
                        }
                        else {
                            conn.sendMouseMove(deltaX, deltaY);
                        }
                    }
                }
                else if ((eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0) {
                    // If this input device is not associated with the view itself (like a trackpad),
                    // we'll convert the device-specific coordinates to use to send the cursor position.
                    // This really isn't ideal but it's probably better than nothing.
                    //
                    // Trackpad on newer versions of Android (Oreo and later) should be caught by the
                    // relative axes case above. If we get here, we're on an older version that doesn't
                    // support pointer capture.
                    InputDevice device = event.getDevice();
                    if (device != null) {
                        InputDevice.MotionRange xRange = device.getMotionRange(MotionEvent.AXIS_X, eventSource);
                        InputDevice.MotionRange yRange = device.getMotionRange(MotionEvent.AXIS_Y, eventSource);

                        // All touchpads coordinate planes should start at (0, 0)
                        if (xRange != null && yRange != null && xRange.getMin() == 0 && yRange.getMin() == 0) {
                            int xMax = (int)xRange.getMax();
                            int yMax = (int)yRange.getMax();

                            // Touchpads must be smaller than (65535, 65535)
                            if (xMax <= Short.MAX_VALUE && yMax <= Short.MAX_VALUE) {
                                conn.sendMousePosition((short)event.getX(), (short)event.getY(),
                                                       (short)xMax, (short)yMax);
                            }
                        }
                    }
                }
                else if (view != null && trySendPenEvent(view, event)) {
                    // If our host supports pen events, send it directly
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        releaseToolbarModifiers();
                    }
                    return true;
                }
                else if (view != null) {
                    // Otherwise send absolute position based on the view for SOURCE_CLASS_POINTER
                    updateMousePosition(view, event);
                }

                if (event.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                    dismissTextFieldProbe();
                    // Send the vertical scroll packet
                    conn.sendMouseHighResScroll((short)(event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120));
                    conn.sendMouseHighResHScroll((short)(event.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120));
                }

                if ((changedButtons & MotionEvent.BUTTON_PRIMARY) != 0) {
                    if ((buttonState & MotionEvent.BUTTON_PRIMARY) != 0) {
                        sendMouseButton(MouseButtonPacket.BUTTON_LEFT, true);
                    }
                    else {
                        sendMouseButton(MouseButtonPacket.BUTTON_LEFT, false);
                    }
                }

                // Mouse secondary or stylus primary is right click (stylus down is left click)
                if ((changedButtons & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                        sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, true);
                    }
                    else {
                        sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, false);
                    }
                }

                // Mouse tertiary or stylus secondary is middle click
                if ((changedButtons & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                        sendMouseButton(MouseButtonPacket.BUTTON_MIDDLE, true);
                    }
                    else {
                        sendMouseButton(MouseButtonPacket.BUTTON_MIDDLE, false);
                    }
                }

                if (prefConfig.mouseNavButtons) {
                    if ((changedButtons & MotionEvent.BUTTON_BACK) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_BACK) != 0) {
                            sendMouseButton(MouseButtonPacket.BUTTON_X1, true);
                        }
                        else {
                            sendMouseButton(MouseButtonPacket.BUTTON_X1, false);
                        }
                    }

                    if ((changedButtons & MotionEvent.BUTTON_FORWARD) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_FORWARD) != 0) {
                            sendMouseButton(MouseButtonPacket.BUTTON_X2, true);
                        }
                        else {
                            sendMouseButton(MouseButtonPacket.BUTTON_X2, false);
                        }
                    }
                }

                // Handle stylus presses
                if (event.getPointerCount() == 1 && event.getActionIndex() == 0) {
                    // Must be in the same coordinate space as updateMousePosition()
                    float contentX = view == streamView ? event.getX(0) : viewport.toContentX(event.getX(0));
                    float contentY = view == streamView ? event.getY(0) : viewport.toContentY(event.getY(0));

                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = contentX;
                            lastAbsTouchDownY = contentY;

                            // Stylus is left click
                            sendMouseButton(MouseButtonPacket.BUTTON_LEFT, true);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = contentX;
                            lastAbsTouchDownY = contentY;

                            // Eraser is right click
                            sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, true);
                        }
                    }
                    else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = contentX;
                            lastAbsTouchUpY = contentY;

                            // Stylus is left click
                            sendMouseButton(MouseButtonPacket.BUTTON_LEFT, false);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = contentX;
                            lastAbsTouchUpY = contentY;

                            // Eraser is right click
                            sendMouseButton(MouseButtonPacket.BUTTON_RIGHT, false);
                        }
                    }
                }

                lastButtonState = buttonState;

                if (!lastPressIgnored && (event.getActionMasked() == MotionEvent.ACTION_UP ||
                        (event.getActionMasked() == MotionEvent.ACTION_BUTTON_RELEASE && buttonState == 0))) {
                    releaseToolbarModifiers();
                }
            }
            // This case is for fingers
            else
            {
                if (virtualController != null &&
                        (virtualController.getControllerMode() == VirtualController.ControllerMode.MoveButtons ||
                         virtualController.getControllerMode() == VirtualController.ControllerMode.ResizeButtons)) {
                    // Ignore presses when the virtual controller is being configured
                    return true;
                }

                return ignoringTouch || handleFingerEvent(gestures, event);
            }

            // Handled a known source
            return true;
        }

        // Unknown class
        return false;
    }

    // Coordinates are relative to the background view, which is not zoomed, or to the trackpad
    private boolean handleFingerEvent(GestureController gestures, MotionEvent event) {
        int index = event.getActionIndex();

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dismissTextFieldProbe();
                // Fingers left over from a touch that the S Pen took over
                gestures.cancelStalePointers();
                // fall-through
            case MotionEvent.ACTION_POINTER_DOWN:
                gestures.onDown(event.getPointerId(index), event.getX(index), event.getY(index), event.getEventTime());
                return true;

            case MotionEvent.ACTION_MOVE: {
                int count = event.getPointerCount();
                int[] ids = new int[count];
                float[] xs = new float[count];
                float[] ys = new float[count];
                for (int i = 0; i < count; i++) {
                    ids[i] = event.getPointerId(i);
                    xs[i] = event.getX(i);
                    ys[i] = event.getY(i);
                }
                gestures.onMove(ids, xs, ys, event.getEventTime());
                return true;
            }

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    gestures.onCancel();
                }
                else {
                    gestures.onUp(event.getPointerId(index), event.getX(index), event.getY(index), event.getEventTime());
                }
                return true;

            case MotionEvent.ACTION_CANCEL:
                gestures.onCancel();
                return true;

            default:
                return false;
        }
    }

    // The toolbar fills the window, so once it has one finger, it would get all of them
    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int index = event.getActionIndex();
        return touchSplitter.dispatch(event, toolbar.covers(event.getX(index), event.getY(index)));
    }

    private boolean dispatchToTools(MotionEvent event) {
        int[] position = new int[2];
        toolbar.getLocationInWindow(position);
        event.offsetLocation(-position[0], -position[1]);
        boolean handled = toolbar.dispatchTouchEvent(event);
        event.offsetLocation(position[0], position[1]);
        return handled;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return handleMotionEvent(null, event) || super.onGenericMotionEvent(event);

    }

    private void updateMousePosition(View touchedView, MotionEvent event) {
        // X and Y are already relative to the provided view object
        float eventX, eventY;

        // For our StreamView itself, we can use the coordinates unmodified.
        if (touchedView == streamView) {
            eventX = event.getX(0);
            eventY = event.getY(0);
        }
        else {
            // The background view is not zoomed, so convert to video-relative coordinates.
            eventX = viewport.toContentX(event.getX(0));
            eventY = viewport.toContentY(event.getY(0));
        }

        if (event.getPointerCount() == 1 && event.getActionIndex() == 0 &&
                (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS))
        {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_HOVER_ENTER:
                case MotionEvent.ACTION_HOVER_EXIT:
                case MotionEvent.ACTION_HOVER_MOVE:
                    if (event.getEventTime() - lastAbsTouchUpTime <= STYLUS_UP_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchUpX, 2) + Math.pow(eventY - lastAbsTouchUpY, 2)) <= STYLUS_UP_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch up and hover or touch down to allow more precise double-clicking
                        return;
                    }
                    break;

                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (event.getEventTime() - lastAbsTouchDownTime <= STYLUS_DOWN_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchDownX, 2) + Math.pow(eventY - lastAbsTouchDownY, 2)) <= STYLUS_DOWN_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch down and move or touch up to allow more precise double-clicking
                        return;
                    }
                    break;
            }
        }

        // We may get values slightly outside our view region on ACTION_HOVER_ENTER and ACTION_HOVER_EXIT.
        // Normalize these to the view size. We can't just drop them because we won't always get an event
        // right at the boundary of the view, so dropping them would result in our cursor never really
        // reaching the sides of the screen.
        eventX = Math.min(Math.max(eventX, 0), streamView.getWidth());
        eventY = Math.min(Math.max(eventY, 0), streamView.getHeight());

        sendContentPosition(eventX, eventY, streamView.getWidth(), streamView.getHeight());
    }

    @Override
    public boolean onGenericMotion(View view, MotionEvent event) {
        return handleMotionEvent(view, event);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            // Tell the OS not to buffer input events for us
            //
            // NB: This is still needed even when we call the newer requestUnbufferedDispatch()!
            view.requestUnbufferedDispatch(event);
        }

        return handleMotionEvent(view, event);
    }

    @Override
    public void stageStarting(final String stage) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.stage(stage);
                }
            }
        });
    }

    @Override
    public void stageComplete(String stage) {
    }

    @Override
    public void finish() {
        if (connected) {
            LastScreen.capture(streamView, pcUuid);
        }
        super.finish();
    }

    // True until the first frame of this PC's screen was shown, here or in an activity we took over from.
    // After that the previous picture stays visible and nothing may cover it or take the focus.
    private boolean isFirstConnection() {
        return !shownBefore && (decoderRenderer == null || !decoderRenderer.hasRenderedFrame());
    }

    // Text that was typed while reconnecting and never reached the PC, or null
    private String getUnsentText() {
        if (textInput != null) {
            // Not connected anymore, so the syllable being composed ends up in heldInput
            textInput.flushAndReset();
        }
        String held = heldInput.peekText();
        return staleText == null ? held : held == null ? staleText : staleText + "\n" + held;
    }

    private void stopConnection() {
        if (isStreamReady() && savedState == null) {
            // We may reconnect without another chance to look at the screen
            rememberState();
        }
        sentKeys.clear();
        sentButtons.clear();

        if (textFieldProbe != null) {
            textFieldProbe.close();
        }

        if (connecting || connected) {
            connecting = connected = false;
            toolbar.setLink(StreamToolbar.Link.BUSY);
            updatePipAutoEnter();

            controllerHandler.stop();

            // Update GameManager state to indicate we're no longer in game
            UiHelper.notifyStreamEnded(this);

            // Stop may take a few hundred ms to do some network I/O to tell
            // the server we're going away and clean up. Let it run in a separate
            // thread to keep things smooth for the UI. Inside moonlight-common,
            // we prevent another thread from starting a connection before and
            // during the process of stopping this one.
            new Thread() {
                public void run() {
                    conn.stop();
                }
            }.start();
        }
    }

    @Override
    public void stageFailed(final String stage, final int portFlags, final int errorCode) {
        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        // There's nobody to tell if we stopped the connection ourselves.
        final int portTestResult = displayedFailureDialog ? MoonBridge.ML_TEST_RESULT_INCONCLUSIVE :
                MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags);

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }

                connecting = false;

                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe(stage + " failed: " + errorCode);

                    // If video initialization failed and the surface is still valid, display extra information for the user
                    if (stage.contains("video") && streamView.getHolder().getSurface().isValid()) {
                        connectMessage = getResources().getString(R.string.video_decoder_init_failed);
                    }

                    GameFailure.start(Game.this, stage, portFlags, errorCode, portTestResult, connectMessage, getUnsentText(), !isFirstConnection());
                }
            }
        });
    }

    @Override
    public void connectionTerminated(final int errorCode) {
        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portFlags = MoonBridge.getPortFlagsFromTerminationErrorCode(errorCode);
        final int portTestResult = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER,443, portFlags);

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // Let the display go to sleep now
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Stop processing controller input
                controllerHandler.stop();

                // Ungrab input
                setInputGrabState(false);

                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe("Connection terminated: " + errorCode);
                    boolean wasConnected = connected;
                    stopConnection();

                    // Explain unexpected terminations. Otherwise, just finish the activity immediately.
                    if (!GameFailure.terminated(Game.this, errorCode, wasConnected, portFlags, portTestResult, getUnsentText(), !isFirstConnection())) {
                        finish();
                    }
                }
            }
        });
    }

    @Override
    public void connectionStatusUpdate(final int connectionStatus) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (connected) {
                    toolbar.setLink(connectionStatus == MoonBridge.CONN_STATUS_POOR ?
                            StreamToolbar.Link.WEAK : StreamToolbar.Link.OK);
                }
                if (prefConfig.disableWarnings) {
                    return;
                }

                if (connectionStatus == MoonBridge.CONN_STATUS_POOR) {
                    if (prefConfig.bitrate > 5000) {
                        notificationOverlayView.setText(getResources().getString(R.string.slow_connection_msg));
                    }
                    else {
                        notificationOverlayView.setText(getResources().getString(R.string.poor_connection_msg));
                    }

                    requestedNotificationOverlayVisibility = View.VISIBLE;
                }
                else if (connectionStatus == MoonBridge.CONN_STATUS_OKAY) {
                    requestedNotificationOverlayVisibility = View.GONE;
                }

                if (!isHidingOverlays) {
                    notificationOverlayView.setVisibility(requestedNotificationOverlayVisibility);
                }
            }
        });
    }

    @Override
    public void connectionStarted() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }

                // The activity state could have changed before our runnable was scheduled.
                // In that case, stopConnection() is already taking care of this connection.
                if (!connecting) {
                    return;
                }

                connected = true;
                connecting = false;

                if (isFinishing() || isDestroyed()) {
                    stopConnection();
                    return;
                }

                onStreamConnected();

                if (textFieldProbe != null) {
                    textFieldProbe.start();
                }

                updatePipAutoEnter();

                // Hide the mouse cursor now after a short delay.
                // Doing it before dismissing the spinner seems to be undone
                // when the spinner gets displayed. On Android Q, even now
                // is too early to capture. We will delay a second to allow
                // the spinner to dismiss before capturing.
                Handler h = new Handler();
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        setInputGrabState(true);
                    }
                }, 500);

                // Keep the display on
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Update GameManager state to indicate we're in game
                UiHelper.notifyStreamConnected(Game.this);

                hideSystemUi(1000);
            }
        });

        // Report this shortcut being used (off the main thread to prevent ANRs)
        ComputerDetails computer = new ComputerDetails();
        computer.name = pcName;
        computer.uuid = pcUuid;
        ShortcutHelper shortcutHelper = new ShortcutHelper(this);
        shortcutHelper.reportComputerShortcutUsed(computer);
        if (appName != null) {
            // This may be null if launched from the "Resume Session" PC context menu item
            shortcutHelper.reportGameLaunched(computer, app);
        }
    }

    @Override
    public void displayMessage(final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (connecting) {
                    // stageFailed() follows and shows this together with the rest
                    connectMessage = message;
                    return;
                }
                Toast.makeText(Game.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void displayTransientMessage(final String message) {
        if (!prefConfig.disableWarnings) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (connected) {
                        toolbar.showNotice(message);
                    }
                    else {
                        // The spinner covers our own messages
                        Toast.makeText(Game.this, message, Toast.LENGTH_LONG).show();
                    }
                }
            });
        }
    }

    @Override
    public void rumble(short controllerNumber, short lowFreqMotor, short highFreqMotor) {
        LimeLog.info(String.format((Locale)null, "Rumble on gamepad %d: %04x %04x", controllerNumber, lowFreqMotor, highFreqMotor));

        controllerHandler.handleRumble(controllerNumber, lowFreqMotor, highFreqMotor);
    }

    @Override
    public void rumbleTriggers(short controllerNumber, short leftTrigger, short rightTrigger) {
        LimeLog.info(String.format((Locale)null, "Rumble on gamepad triggers %d: %04x %04x", controllerNumber, leftTrigger, rightTrigger));

        controllerHandler.handleRumbleTriggers(controllerNumber, leftTrigger, rightTrigger);
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
        LimeLog.info("Display HDR mode: " + (enabled ? "enabled" : "disabled"));
        decoderRenderer.setHdrMode(enabled, hdrMetadata);
    }

    @Override
    public void setMotionEventState(short controllerNumber, byte motionType, short reportRateHz) {
        controllerHandler.handleSetMotionEventState(controllerNumber, motionType, reportRateHz);
    }

    @Override
    public void setControllerLED(short controllerNumber, byte r, byte g, byte b) {
        controllerHandler.handleSetControllerLED(controllerNumber, r, g, b);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (!surfaceCreated) {
            throw new IllegalStateException("Surface changed before creation!");
        }

        if (spinner != null) {
            // Nothing is sent to the PC for the first second, so it can simply be cancelled
            spinner.startAfterGrace(() -> startConnection(holder));
        }
        else {
            startConnection(holder);
        }
    }

    private void startConnection(SurfaceHolder holder) {
        // If the surface is gone, surfaceChanged() will bring us back here when there's a new one
        if (!attemptedConnection && !displayedFailureDialog && !isFinishing() && holder.getSurface().isValid()) {
            attemptedConnection = true;

            // Update GameManager state to indicate we're "loading" while connecting
            UiHelper.notifyStreamConnecting(Game.this);

            decoderRenderer.setRenderTarget(holder);
            connecting = true;
            conn.start(new AndroidAudioRenderer(Game.this, prefConfig.enableAudioFx),
                    decoderRenderer, Game.this);
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surfaceCreated = true;

        if (attemptedConnection && !connecting && !connected && !displayedFailureDialog) {
            // We lost the surface (and the stream) without being stopped
            uiHandler.post(this::restartStream);
        }

        applyFrameRate(holder.getSurface());

        // Disable producer throttling on the underlying surface for reduced latency
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            holder.getSurface().setProducerThrottlingEnabled(false);
        }
    }

    private void applyFrameRate(Surface surface) {
        float desiredFrameRate;

        if (!surface.isValid()) {
            // surfaceCreated() will do it for the next one
            return;
        }

        // Android will pick the lowest matching refresh rate for a given frame rate value, so we want
        // to report the true FPS value if refresh rate reduction is enabled. We also report the true
        // FPS value if there's no suitable matching refresh rate. In that case, Android could try to
        // select a lower refresh rate that avoids uneven pull-down (ex: 30 Hz for a 60 FPS stream on
        // a display that maxes out at 50 Hz).
        if (mayReduceRefreshRate() || desiredRefreshRate < prefConfig.fps) {
            desiredFrameRate = prefConfig.fps;
        }
        else {
            // Otherwise, we will pretend that our frame rate matches the refresh rate we picked in
            // prepareDisplayForRendering(). This will usually be the highest refresh rate that our
            // frame rate evenly divides into, which ensures the lowest possible display latency.
            desiredFrameRate = desiredRefreshRate;
        }

        // Tell the OS about our frame rate to allow it to adapt the display refresh rate appropriately
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // We want to change frame rate even if it's not seamless, since prepareDisplayForRendering()
            // will not set the display mode on S+ if it only differs by the refresh rate. It depends
            // on us to trigger the frame rate switch here.
            surface.setFrameRate(desiredFrameRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE,
                    Surface.CHANGE_FRAME_RATE_ALWAYS);
        }
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            surface.setFrameRate(desiredFrameRate,
                    Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE);
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (!surfaceCreated) {
            throw new IllegalStateException("Surface destroyed before creation!");
        }

        if (attemptedConnection) {
            // Let the decoder know immediately that the surface is gone
            decoderRenderer.prepareForStop();

            if (connected || connecting) {
                stopConnection();
            }
        }
    }

    @Override
    public void mouseMove(int deltaX, int deltaY) {
        if (!isStreamReady()) {
            return;
        }
        conn.sendMouseMove((short) deltaX, (short) deltaY);
    }

    @Override
    public void mouseButtonEvent(int buttonId, boolean down) {
        byte buttonIndex;

        switch (buttonId)
        {
        case EvdevListener.BUTTON_LEFT:
            buttonIndex = MouseButtonPacket.BUTTON_LEFT;
            break;
        case EvdevListener.BUTTON_MIDDLE:
            buttonIndex = MouseButtonPacket.BUTTON_MIDDLE;
            break;
        case EvdevListener.BUTTON_RIGHT:
            buttonIndex = MouseButtonPacket.BUTTON_RIGHT;
            break;
        case EvdevListener.BUTTON_X1:
            buttonIndex = MouseButtonPacket.BUTTON_X1;
            break;
        case EvdevListener.BUTTON_X2:
            buttonIndex = MouseButtonPacket.BUTTON_X2;
            break;
        default:
            LimeLog.warning("Unhandled button: "+buttonId);
            return;
        }

        sendMouseButton(buttonIndex, down);
    }

    @Override
    public void mouseVScroll(byte amount) {
        if (isStreamReady()) {
            conn.sendMouseScroll(amount);
        }
    }

    @Override
    public void mouseHScroll(byte amount) {
        if (isStreamReady()) {
            conn.sendMouseHScroll(amount);
        }
    }

    @Override
    public void keyboardEvent(boolean buttonDown, short keyCode) {
        short keyMap = keyboardTranslator.translate(keyCode, -1);
        if (keyMap != 0) {
            // handleSpecialKeys() takes the Android keycode
            if (handleSpecialKeys(keyCode, buttonDown)) {
                return;
            }

            if (buttonDown && !isStreamReady()) {
                int meta = (modifierFlags & KeyboardPacket.MODIFIER_SHIFT) != 0 ? KeyEvent.META_SHIFT_ON : 0;
                runOnUiThread(() -> holdKey(new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, keyCode, 0, meta), keyMap, (byte)0));
                return;
            }

            if (buttonDown) {
                sentKeys.add(keyMap);
                conn.sendKeyboardInput(keyMap, KeyboardPacket.KEY_DOWN, getModifierState(keyCode), (byte)0);
            }
            else if (sentKeys.remove(keyMap)) {
                conn.sendKeyboardInput(keyMap, KeyboardPacket.KEY_UP, getModifierState(keyCode), (byte)0);
            }
        }
    }

    @Override
    public void onSystemUiVisibilityChange(int visibility) {
        // Don't do anything if we're not connected
        if (!connected) {
            return;
        }

        // This flag is set for all devices
        if ((visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
            hideSystemUi(2000);
        }
        else if ((visibility & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0) {
            hideSystemUi(2000);
        }
    }

    @Override
    public void onPerfUpdate(final String text) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                performanceOverlayView.setText(text);
            }
        });
    }

    @Override
    public void onUsbPermissionPromptStarting() {
        // Disable PiP auto-enter while the USB permission prompt is on-screen. This prevents
        // us from entering PiP while the user is interacting with the OS permission dialog.
        suppressPipRefCount++;
        updatePipAutoEnter();
    }

    @Override
    public void onUsbPermissionPromptCompleted() {
        suppressPipRefCount--;
        updatePipAutoEnter();
    }

    @Override
    public boolean onKey(View view, int keyCode, KeyEvent keyEvent) {
        switch (keyEvent.getAction()) {
            case KeyEvent.ACTION_DOWN:
                return handleKeyDown(keyEvent);
            case KeyEvent.ACTION_UP:
                return handleKeyUp(keyEvent);
            case KeyEvent.ACTION_MULTIPLE:
                return handleKeyMultiple(keyEvent);
            default:
                return false;
        }
    }
}
