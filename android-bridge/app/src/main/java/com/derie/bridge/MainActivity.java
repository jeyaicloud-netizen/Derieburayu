package com.derie.bridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private static final int REQ_MEDIA_PROJECTION = 1001;
    private static final int REQ_PERMISSIONS = 1002;
    private static final int REQ_BATTERY_OPT = 1003;
    private static final int REQ_OVERLAY_PERM = 1004;
    private static final String PREFS_NAME = "ussdcast_prefs";
    private static final String PREF_ROOM_ID = "room_id";
    private static final String PREF_SETUP_DONE = "setup_done";
    private static final String PREF_CACHED_LOGS = "cached_logs";
    private static final String DEFAULT_ROOM_ID = "demo1234";
    private static final String DEFAULT_PWA_URL = "https://nativeappderieburayu.vercel.app/#mode=sender&room=";

    private static volatile MainActivity activeInstance = null;
    private static final List<String> recentLogs = Collections.synchronizedList(new ArrayList<String>());

    private TextView statusText;
    private EditText roomInput;
    private TextView logView;
    private ScrollView logScrollView;
    private boolean launchedFromWeb = false;
    private boolean chainInProgress = false;
    private boolean overlayPromptShown = false;
    private String customPwaBase = null;

    public static void appendLog(final String log) {
        if (log == null || log.trim().isEmpty()) return;
        SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.US);
        final String entry = "[" + sdf.format(new Date()) + "] " + log.trim();
        synchronized (recentLogs) {
            recentLogs.add(entry);
            while (recentLogs.size() > 50) {
                recentLogs.remove(0);
            }
        }

        final MainActivity act = activeInstance;
        if (act != null) {
            act.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (act.logView != null) {
                        act.logView.setText(act.getCombinedLogs());
                        if (act.logScrollView != null) {
                            act.logScrollView.post(new Runnable() {
                                @Override
                                public void run() {
                                    act.logScrollView.fullScroll(View.FOCUS_DOWN);
                                }
                            });
                        }
                    }
                }
            });
            act.saveLogsToPrefs();
        }
    }

    private void saveLogsToPrefs() {
        try {
            StringBuilder sb = new StringBuilder();
            synchronized (recentLogs) {
                for (int i = Math.max(0, recentLogs.size() - 25); i < recentLogs.size(); i++) {
                    sb.append(recentLogs.get(i)).append("\n---\n");
                }
            }
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putString(PREF_CACHED_LOGS, sb.toString())
                    .apply();
        } catch (Throwable ignored) {}
    }

    private void loadLogsFromPrefs() {
        if (!recentLogs.isEmpty()) return;
        try {
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            String saved = prefs.getString(PREF_CACHED_LOGS, null);
            if (saved != null && !saved.trim().isEmpty()) {
                String[] items = saved.split("\n---\n");
                for (String item : items) {
                    if (item != null && !item.trim().isEmpty()) {
                        recentLogs.add(item.trim());
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private String getCombinedLogs() {
        StringBuilder sb = new StringBuilder();
        synchronized (recentLogs) {
            if (recentLogs.isEmpty()) {
                return "እስካሁን የመጣ USSD ውጤት የለም (No USSD results received yet).\n\n"
                        + "• ከController ላይ *804# ሲላክ ወይም ከላይ ያሉትን ቁልፎች ሲነኩ ውጤቱ እዚህ በቀጥታ ይታያል!\n"
                        + "• Results will appear here automatically in real time.";
            }
            for (String item : recentLogs) {
                sb.append(item).append("\n\n");
            }
        }
        return sb.toString();
    }

    public static class BootReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (context == null) return;
            boolean callGranted = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            boolean setupDone = prefs.getBoolean(PREF_SETUP_DONE, false);
            if (!callGranted && !setupDone) {
                return;
            }
            String room = prefs.getString(PREF_ROOM_ID, DEFAULT_ROOM_ID);
            Intent svc = new Intent(context, BridgeService.class);
            svc.putExtra("roomId", (room == null || room.trim().isEmpty()) ? DEFAULT_ROOM_ID : room.trim());
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(svc);
                } else {
                    context.startService(svc);
                }
            } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = this;
        loadLogsFromPrefs();

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 32, 32, 32);
        layout.setBackgroundColor(0xFF0F172A);

        statusText = new TextView(this);
        statusText.setTextSize(13f);
        statusText.setTextColor(0xFFE2E8F0);
        statusText.setPadding(0, 0, 0, 16);

        roomInput = new EditText(this);
        roomInput.setHint("Room ID (e.g. demo1234)");
        roomInput.setText(loadSavedRoomId());
        roomInput.setTextColor(0xFF38BDF8);
        roomInput.setHintTextColor(0xFF64748B);
        roomInput.setBackgroundColor(0xFF1E293B);
        roomInput.setPadding(24, 16, 24, 16);
        roomInput.setSingleLine(true);
        roomInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                String val = s != null ? s.toString().trim() : "";
                if (!val.isEmpty()) {
                    saveRoomId(val);
                    BridgeService.updateRoomId(MainActivity.this, val);
                }
            }
        });

        LinearLayout topBtnRow = new LinearLayout(this);
        topBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        topBtnRow.setPadding(0, 12, 0, 8);

        Button startBtn = new Button(this);
        startBtn.setText("1. Start / Allow");
        startBtn.setTextSize(11f);
        LinearLayout.LayoutParams btnP1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        btnP1.setMargins(0, 0, 8, 0);
        startBtn.setLayoutParams(btnP1);
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chainInProgress = false;
                overlayPromptShown = false;
                startChainedSetup();
            }
        });

        Button openWebBtn = new Button(this);
        openWebBtn.setText("2. Open PWA");
        openWebBtn.setTextSize(11f);
        LinearLayout.LayoutParams btnP2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        btnP2.setMargins(8, 0, 8, 0);
        openWebBtn.setLayoutParams(btnP2);
        openWebBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSenderPwa();
            }
        });

        Button stopBtn = new Button(this);
        stopBtn.setText("Stop");
        stopBtn.setTextSize(11f);
        LinearLayout.LayoutParams btnP3 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.8f);
        btnP3.setMargins(8, 0, 0, 0);
        stopBtn.setLayoutParams(btnP3);
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopService(new Intent(MainActivity.this, BridgeService.class));
                refreshStatus();
            }
        });

        topBtnRow.addView(startBtn);
        topBtnRow.addView(openWebBtn);
        topBtnRow.addView(stopBtn);

        LinearLayout ussdBtnRow = new LinearLayout(this);
        ussdBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        ussdBtnRow.setPadding(0, 4, 0, 12);

        Button dial804Btn = new Button(this);
        dial804Btn.setText("Dial *804#");
        dial804Btn.setTextSize(11f);
        dial804Btn.setLayoutParams(btnP1);
        dial804Btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerUssdExecution("*804#");
            }
        });

        Button dial111Btn = new Button(this);
        dial111Btn.setText("Dial *111#");
        dial111Btn.setTextSize(11f);
        dial111Btn.setLayoutParams(btnP2);
        dial111Btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerUssdExecution("*111#");
            }
        });

        Button clearBtn = new Button(this);
        clearBtn.setText("Clear Log");
        clearBtn.setTextSize(11f);
        clearBtn.setLayoutParams(btnP3);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                recentLogs.clear();
                saveLogsToPrefs();
                if (logView != null) logView.setText(getCombinedLogs());
            }
        });

        ussdBtnRow.addView(dial804Btn);
        ussdBtnRow.addView(dial111Btn);
        ussdBtnRow.addView(clearBtn);

        TextView logTitle = new TextView(this);
        logTitle.setText("Live USSD Output & Native Logs (የUSSD ውጤት እዚህ ይታያል):");
        logTitle.setTextSize(12f);
        logTitle.setTextColor(0xFF94A3B8);
        logTitle.setPadding(0, 8, 0, 8);

        logScrollView = new ScrollView(this);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f
        );
        logScrollView.setLayoutParams(scrollParams);
        logScrollView.setBackgroundColor(0xFF020617);
        logScrollView.setPadding(24, 24, 24, 24);

        logView = new TextView(this);
        logView.setTextSize(12f);
        logView.setTextColor(0xFF34D399);
        logView.setText(getCombinedLogs());
        logScrollView.addView(logView);

        layout.addView(statusText);
        layout.addView(roomInput);
        layout.addView(topBtnRow);
        layout.addView(ussdBtnRow);
        layout.addView(logTitle);
        layout.addView(logScrollView);
        setContentView(layout);

        handleIncomingIntent(getIntent());
        refreshStatus();

        if (!BridgeService.isProjectionActive() && !chainInProgress) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && !BridgeService.isProjectionActive() && !chainInProgress) {
                        startChainedSetup();
                    }
                }
            }, 300);
        }
    }

    private void triggerUssdExecution(final String code) {
        appendLog("⏳ Manual Dial: " + code + "...");
        BridgeService svc = BridgeService.instanceRef;
        if (svc != null) {
            svc.cmdExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    BridgeService currentSvc = BridgeService.instanceRef;
                    if (currentSvc != null) {
                        currentSvc.executeUssdAndReport(code);
                    }
                }
            });
        } else {
            Intent svcIntent = new Intent(this, BridgeService.class);
            svcIntent.putExtra("roomId", getActiveRoomId());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svcIntent);
            } else {
                startService(svcIntent);
            }
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    BridgeService runningSvc = BridgeService.instanceRef;
                    if (runningSvc != null) {
                        runningSvc.cmdExecutor.execute(new Runnable() {
                            @Override
                            public void run() {
                                BridgeService currentSvc = BridgeService.instanceRef;
                                if (currentSvc != null) {
                                    currentSvc.executeUssdAndReport(code);
                                }
                            }
                        });
                    }
                }
            }, 800);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeInstance = this;
        if (logView != null) {
            logView.setText(getCombinedLogs());
        }
        refreshStatus();
    }

    @Override
    protected void onDestroy() {
        if (activeInstance == this) {
            activeInstance = null;
        }
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private String loadSavedRoomId() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String saved = prefs.getString(PREF_ROOM_ID, DEFAULT_ROOM_ID);
        return (saved == null || saved.trim().isEmpty()) ? DEFAULT_ROOM_ID : saved.trim();
    }

    private void saveRoomId(String room) {
        if (room == null || room.trim().isEmpty()) return;
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putString(PREF_ROOM_ID, room.trim())
                .apply();
    }

    private void markSetupDone() {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_SETUP_DONE, true)
                .apply();
    }

    private String getActiveRoomId() {
        String val = roomInput != null ? roomInput.getText().toString().trim() : "";
        if (val.isEmpty()) val = loadSavedRoomId();
        saveRoomId(val);
        return val;
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data != null && roomInput != null) {
            launchedFromWeb = true;
            String room = data.getQueryParameter("room");
            if (room != null && !room.trim().isEmpty()) {
                String clean = room.trim();
                saveRoomId(clean);
                roomInput.setText(clean);
                BridgeService.updateRoomId(this, clean);
            }
            String pwa = data.getQueryParameter("pwa");
            if (pwa != null && (pwa.startsWith("https://") || pwa.startsWith("http://"))) {
                customPwaBase = pwa;
            }
            if ("1".equals(data.getQueryParameter("autostart")) && !BridgeService.isProjectionActive()) {
                startChainedSetup();
            }
        } else if (intent.getBooleanExtra("wakeCast", false) && !BridgeService.isProjectionActive()) {
            launchedFromWeb = true;
            startChainedSetup();
        }
    }

    private boolean isBatteryOptimizationIgnored() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private boolean canDrawOverlaysSafe() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        return Settings.canDrawOverlays(this);
    }

    private void refreshStatus() {
        boolean projOn = BridgeService.isProjectionActive();
        boolean svcOn = BridgeService.isServiceRunning();
        boolean callGranted = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        boolean batExempt = isBatteryOptimizationIgnored();
        boolean overlayOk = canDrawOverlaysSafe();
        if (statusText != null) {
            statusText.setText("UssdCast Bridge v1.0.6 (Live Native + Web Output)\n"
                    + "Room ID: " + getActiveRoomId() + "\n"
                    + "Screen Cast: " + (projOn ? "BACKGROUND ACTIVE" : "NEEDS 1-TAP START") + "\n"
                    + "Auto Background Bus: " + (svcOn ? "RUNNING" : "STOPPED") + "\n"
                    + "Direct USSD: " + (callGranted ? "GRANTED" : "NEEDS ALLOW") + "\n"
                    + "Battery: " + (batExempt ? "UNRESTRICTED" : "NEEDS ALLOW") + "\n"
                    + "Overlay: " + (overlayOk ? "GRANTED" : "RECOMMENDED"));
        }
    }

    private void openSenderPwa() {
        String room = getActiveRoomId();
        String base = customPwaBase != null ? customPwaBase : DEFAULT_PWA_URL;
        String target;
        if (base.contains("#mode=sender&room=")) {
            target = base + Uri.encode(room);
        } else {
            if (!base.endsWith("/")) base = base + "/";
            target = base + "#mode=sender&room=" + Uri.encode(room);
        }
        try {
            Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            startActivity(browser);
        } catch (Throwable ignored) {}
    }

    private void startChainedSetup() {
        if (chainInProgress) return;
        chainInProgress = true;

        boolean needCall = checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED;
        boolean needPhoneState = checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED;
        boolean needNotif = Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED;

        if (needCall || needPhoneState || needNotif) {
            List<String> perms = new ArrayList<>();
            if (needCall) perms.add(Manifest.permission.CALL_PHONE);
            if (needPhoneState) perms.add(Manifest.permission.READ_PHONE_STATE);
            if (needNotif) perms.add("android.permission.POST_NOTIFICATIONS");
            requestPermissions(perms.toArray(new String[0]), REQ_PERMISSIONS);
            return;
        }
        advanceToBatteryOrOverlay();
    }

    private void advanceToBatteryOrOverlay() {
        if (!isBatteryOptimizationIgnored() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent batIntent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                batIntent.setData(Uri.parse("package:" + getPackageName()));
                startActivityForResult(batIntent, REQ_BATTERY_OPT);
                return;
            } catch (Throwable ignored) {}
        }
        advanceToOverlayOrProjection();
    }

    private void advanceToOverlayOrProjection() {
        if (!canDrawOverlaysSafe() && !overlayPromptShown && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            overlayPromptShown = true;
            try {
                Intent ovIntent = new Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())
                );
                startActivityForResult(ovIntent, REQ_OVERLAY_PERM);
                return;
            } catch (Throwable ignored) {}
        }
        launchMediaProjectionPrompt();
    }

    private void launchMediaProjectionPrompt() {
        if (BridgeService.isProjectionActive()) {
            chainInProgress = false;
            finishOnboardingAndMoveBackground();
            return;
        }
        MediaProjectionManager mgr = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        if (mgr != null) {
            Intent captureIntent = null;
            if (Build.VERSION.SDK_INT >= 34) {
                try {
                    Class<?> cfgClass = Class.forName("android.media.projection.MediaProjectionConfig");
                    java.lang.reflect.Method createDefault = cfgClass.getMethod("createConfigForDefaultDisplay");
                    Object config = createDefault.invoke(null);
                    java.lang.reflect.Method createIntent = MediaProjectionManager.class.getMethod("createScreenCaptureIntent", cfgClass);
                    captureIntent = (Intent) createIntent.invoke(mgr, config);
                } catch (Throwable ignored) {}
            }
            if (captureIntent == null) {
                captureIntent = mgr.createScreenCaptureIntent();
            }
            startActivityForResult(captureIntent, REQ_MEDIA_PROJECTION);
        } else {
            chainInProgress = false;
        }
    }

    private void finishOnboardingAndMoveBackground() {
        markSetupDone();
        refreshStatus();
        moveTaskToBack(true);
        finish();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            refreshStatus();
            advanceToBatteryOrOverlay();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_BATTERY_OPT) {
            refreshStatus();
            advanceToOverlayOrProjection();
            return;
        }
        if (requestCode == REQ_OVERLAY_PERM) {
            refreshStatus();
            launchMediaProjectionPrompt();
            return;
        }
        if (requestCode == REQ_MEDIA_PROJECTION) {
            chainInProgress = false;
            String room = getActiveRoomId();
            if (resultCode == RESULT_OK && data != null) {
                Intent svc = new Intent(this, BridgeService.class);
                svc.putExtra("resultCode", resultCode);
                svc.putExtra("data", data);
                svc.putExtra("roomId", room);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
                finishOnboardingAndMoveBackground();
            } else if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                Intent svc = new Intent(this, BridgeService.class);
                svc.putExtra("roomId", room);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
                finishOnboardingAndMoveBackground();
            } else {
                refreshStatus();
            }
        }
    }

    public static class BridgeService extends Service {
        private static final String CHANNEL_ID = "ussdcast_bridge_channel";
        private static final int PORT = 8765;
        private static final String NTFY_BASE = "https://ntfy.sh";
        private static final String TOPIC_PREFIX = "tinybridge_v1_";

        public static volatile BridgeService instanceRef = null;
        private static volatile boolean serviceRunning = false;
        private static volatile boolean projectionActive = false;
        private static volatile String activeRoomId = DEFAULT_ROOM_ID;

        private volatile boolean running = false;
        private volatile boolean ntfyLoopStarted = false;
        private volatile boolean framePusherStarted = false;
        private volatile boolean networkCallbackRegistered = false;
        private volatile byte[] latestJpeg = null;
        private volatile int targetMaxWidth = 420;
        private volatile int targetQuality = 48;
        private volatile long lastEncodeMs = 0L;
        private volatile int lastEncodedWidth = 0;
        private volatile int lastEncodedQuality = 0;
        private volatile long lastLocalFramePollMs = 0L;
        private volatile long forceFrameBurstUntilMs = 0L;
        private volatile long lastNtfyFrameSentMs = 0L;
        private volatile long lastPushedFrameSig = 0L;
        private volatile HttpURLConnection activeNtfyStreamConn = null;

        private final Random random = new Random();
        public final ExecutorService cmdExecutor = Executors.newCachedThreadPool();
        private final Set<String> sentIds = Collections.newSetFromMap(
                Collections.synchronizedMap(new LinkedHashMap<String, Boolean>(256, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                        return size() > 200;
                    }
                })
        );
        private final Set<String> receivedIds = Collections.newSetFromMap(
                Collections.synchronizedMap(new LinkedHashMap<String, Boolean>(256, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                        return size() > 200;
                    }
                })
        );

        public static boolean isProjectionActive() {
            return projectionActive;
        }

        public static boolean isServiceRunning() {
            return serviceRunning;
        }

        public static void updateRoomId(Context ctx, String newRoom) {
            if (newRoom == null || newRoom.trim().isEmpty()) return;
            String clean = newRoom.trim();
            ctx.getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putString(PREF_ROOM_ID, clean)
                    .apply();
            if (!clean.equals(activeRoomId)) {
                activeRoomId = clean;
                BridgeService svc = instanceRef;
                if (svc != null) {
                    svc.reconnectNtfyStream();
                    svc.cmdExecutor.execute(new Runnable() {
                        @Override
                        public void run() {
                            svc.postDeviceInfo();
                        }
                    });
                }
            }
        }

        private ServerSocket serverSocket;
        private MediaProjection mediaProjection;
        private VirtualDisplay virtualDisplay;
        private ImageReader imageReader;
        private Handler mainHandler;
        private PowerManager.WakeLock wakeLock;
        private ConnectivityManager.NetworkCallback networkCallback;
        private int screenW = 0;
        private int screenH = 0;

        @Override
        public void onCreate() {
            super.onCreate();
            instanceRef = this;
            mainHandler = new Handler(Looper.getMainLooper());
            createNotificationChannel();
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            String saved = prefs.getString(PREF_ROOM_ID, DEFAULT_ROOM_ID);
            if (saved != null && !saved.trim().isEmpty()) {
                activeRoomId = saved.trim();
            }
            registerConnectivityWatcher();
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            serviceRunning = true;
            instanceRef = this;
            Notification notification = buildNotification();
            startForeground(101, notification);
            acquireWakeLock();

            if (intent != null) {
                String intentRoom = intent.getStringExtra("roomId");
                if (intentRoom != null && !intentRoom.trim().isEmpty()) {
                    updateRoomId(this, intentRoom.trim());
                }
                if (mediaProjection == null || !projectionActive) {
                    int resultCode = intent.getIntExtra("resultCode", Activity.RESULT_CANCELED);
                    Intent data = (Intent) intent.getParcelableExtra("data");
                    if (resultCode == Activity.RESULT_OK && data != null) {
                        startProjection(resultCode, data);
                    }
                }
            }

            if (!running) {
                running = true;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        runHttpServer();
                    }
                }, "BridgeHttpThread").start();
            }

            if (!ntfyLoopStarted) {
                ntfyLoopStarted = true;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        runNtfyListener();
                    }
                }, "BridgeNtfyListener").start();
            }

            if (!framePusherStarted) {
                framePusherStarted = true;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        runBackgroundFramePusher();
                    }
                }, "BridgeBgFramePusher").start();
            }

            cmdExecutor.execute(new Runnable() {
                @Override
                public void run() {
                    postDeviceInfo();
                    postUssdResult("🔗 Native Bridge ዝግጁ ነው · Room: " + activeRoomId
                            + (projectionActive ? " · Cast ON" : " · USSD ON"));
                    if (projectionActive) {
                        triggerFrameBurst(3000L);
                    }
                }
            });

            return START_STICKY;
        }

        @Override
        public void onTaskRemoved(Intent rootIntent) {
            super.onTaskRemoved(rootIntent);
            scheduleSelfRestart();
        }

        private void scheduleSelfRestart() {
            try {
                Intent restart = new Intent(getApplicationContext(), BridgeService.class);
                restart.putExtra("roomId", activeRoomId);
                PendingIntent pi;
                int flags = PendingIntent.FLAG_ONE_SHOT;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    flags |= PendingIntent.FLAG_IMMUTABLE;
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    pi = PendingIntent.getForegroundService(getApplicationContext(), 109, restart, flags);
                } else {
                    pi = PendingIntent.getService(getApplicationContext(), 109, restart, flags);
                }
                AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
                if (am != null) {
                    long triggerAt = SystemClock.elapsedRealtime() + 1800L;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
                    } else {
                        am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi);
                    }
                }
            } catch (Throwable ignored) {}
        }

        private void registerConnectivityWatcher() {
            if (networkCallbackRegistered || Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
            try {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                if (cm == null) return;
                networkCallback = new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(Network network) {
                        reconnectNtfyStream();
                        cmdExecutor.execute(new Runnable() {
                            @Override
                            public void run() {
                                try { Thread.sleep(600L); } catch (InterruptedException ignored) {}
                                postDeviceInfo();
                                if (projectionActive) {
                                    triggerFrameBurst(2500L);
                                }
                            }
                        });
                    }
                };
                cm.registerDefaultNetworkCallback(networkCallback);
                networkCallbackRegistered = true;
            } catch (Throwable ignored) {}
        }

        private void reconnectNtfyStream() {
            HttpURLConnection conn = activeNtfyStreamConn;
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {}
            }
        }

        private void acquireWakeLock() {
            try {
                if (wakeLock == null) {
                    PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                    if (pm != null) {
                        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "UssdCast::BridgeWakeLock");
                        wakeLock.setReferenceCounted(false);
                    }
                }
                if (wakeLock != null && !wakeLock.isHeld()) {
                    wakeLock.acquire();
                }
            } catch (Throwable ignored) {}
        }

        private void startProjection(int resultCode, Intent data) {
            try { if (virtualDisplay != null) { virtualDisplay.release(); virtualDisplay = null; } } catch (Throwable ignored) {}
            try { if (imageReader != null) { imageReader.close(); imageReader = null; } } catch (Throwable ignored) {}
            try { if (mediaProjection != null) { mediaProjection.stop(); mediaProjection = null; } } catch (Throwable ignored) {}

            MediaProjectionManager mgr = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
            if (mgr == null) return;
            mediaProjection = mgr.getMediaProjection(resultCode, data);
            if (mediaProjection == null) return;

            projectionActive = true;
            mediaProjection.registerCallback(new MediaProjection.Callback() {
                @Override
                public void onStop() {
                    projectionActive = false;
                    virtualDisplay = null;
                    mediaProjection = null;
                }
            }, mainHandler);

            DisplayMetrics dm = new DisplayMetrics();
            WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            int rawW = 1080;
            int rawH = 1920;
            if (wm != null) {
                wm.getDefaultDisplay().getRealMetrics(dm);
                if (dm.widthPixels > 0) rawW = dm.widthPixels;
                if (dm.heightPixels > 0) rawH = dm.heightPixels;
            }
            screenW = rawW;
            screenH = rawH;
            final int width = Math.max(360, rawW > 0 ? rawW / 2 : 540);
            final int height = Math.max(640, rawH > 0 ? rawH / 2 : 960);
            int density = dm.densityDpi > 0 ? dm.densityDpi : 320;

            imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
            imageReader.setOnImageAvailableListener(new ImageReader.OnImageAvailableListener() {
                @Override
                public void onImageAvailable(ImageReader reader) {
                    Image image = null;
                    try {
                        image = reader.acquireLatestImage();
                        if (image == null) return;

                        long now = System.currentTimeMillis();
                        int reqW = targetMaxWidth;
                        int reqQ = targetQuality;
                        boolean settingsChanged = (reqW != lastEncodedWidth || reqQ != lastEncodedQuality);
                        if (!settingsChanged && (now - lastEncodeMs) < 90L) {
                            return;
                        }
                        lastEncodeMs = now;
                        lastEncodedWidth = reqW;
                        lastEncodedQuality = reqQ;

                        Image.Plane[] planes = image.getPlanes();
                        ByteBuffer buffer = planes[0].getBuffer();
                        int pixelStride = planes[0].getPixelStride();
                        int rowStride = planes[0].getRowStride();
                        int rowPadding = rowStride - pixelStride * width;

                        Bitmap full = Bitmap.createBitmap(
                                width + rowPadding / pixelStride,
                                height,
                                Bitmap.Config.ARGB_8888
                        );
                        full.copyPixelsFromBuffer(buffer);
                        Bitmap cropped = Bitmap.createBitmap(full, 0, 0, width, height);
                        full.recycle();

                        Bitmap outputBmp = cropped;
                        if (reqW > 0 && reqW < width) {
                            int scaledH = Math.max(240, Math.round((float) height * reqW / (float) width));
                            outputBmp = Bitmap.createScaledBitmap(cropped, reqW, scaledH, true);
                            cropped.recycle();
                        }

                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        outputBmp.compress(Bitmap.CompressFormat.JPEG, reqQ, baos);
                        outputBmp.recycle();
                        latestJpeg = baos.toByteArray();
                    } catch (Throwable ignored) {
                    } finally {
                        if (image != null) {
                            try { image.close(); } catch (Throwable ignored) {}
                        }
                    }
                }
            }, mainHandler);

            virtualDisplay = mediaProjection.createVirtualDisplay(
                    "UssdCastProjection",
                    width,
                    height,
                    density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    imageReader.getSurface(),
                    null,
                    mainHandler
            );
        }

        private void triggerFrameBurst(long durationMs) {
            long until = System.currentTimeMillis() + durationMs;
            if (until > forceFrameBurstUntilMs) {
                forceFrameBurstUntilMs = until;
            }
        }

        private void runNtfyListener() {
            while (running) {
                String streamRoom = activeRoomId;
                HttpURLConnection conn = null;
                try {
                    URL url = new URL(NTFY_BASE + "/" + TOPIC_PREFIX + Uri.encode(streamRoom) + "/json?since=now");
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(95000);
                    activeNtfyStreamConn = conn;

                    int status = conn.getResponseCode();
                    if (status >= 200 && status < 300) {
                        BufferedReader reader = new BufferedReader(
                                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8)
                        );
                        String line;
                        while (running && streamRoom.equals(activeRoomId) && (line = reader.readLine()) != null) {
                            line = line.trim();
                            if (line.isEmpty()) continue;
                            handleNtfyLine(line);
                        }
                        try { reader.close(); } catch (Throwable ignored) {}
                    }
                } catch (Throwable ignored) {
                } finally {
                    activeNtfyStreamConn = null;
                    if (conn != null) {
                        try { conn.disconnect(); } catch (Throwable ignored) {}
                    }
                }
                if (running) {
                    try { Thread.sleep(1500L); } catch (InterruptedException ignored) {}
                }
            }
        }

        private void handleNtfyLine(String line) {
            try {
                JSONObject env = new JSONObject(line);
                if (!"message".equals(env.optString("event"))) return;
                if (env.has("attachment")) return;

                String rawMsg = env.optString("message", "");
                if (!rawMsg.startsWith("{")) return;

                final JSONObject msg = new JSONObject(rawMsg);
                final String id = msg.optString("id", "");
                final String action = msg.optString("action", "");
                if (id.isEmpty() || action.isEmpty()) return;
                if ("ack".equals(action) || "ussd-result".equals(action) || "device-info".equals(action) || "screenshot".equals(action)) {
                    return;
                }
                if (sentIds.contains(id)) return;
                synchronized (receivedIds) {
                    if (receivedIds.contains(id)) {
                        cmdExecutor.execute(new Runnable() {
                            @Override
                            public void run() {
                                postNtfyAck(id);
                            }
                        });
                        return;
                    }
                    receivedIds.add(id);
                }

                cmdExecutor.execute(new Runnable() {
                    @Override
                    public void run() {
                        postNtfyAck(id);
                        handleRemoteCommand(msg);
                    }
                });
            } catch (Throwable ignored) {}
        }

        private void handleRemoteCommand(JSONObject msg) {
            String action = msg.optString("action", "");
            try {
                if ("ussd".equals(action)) {
                    String code = msg.optString("code", "").trim();
                    if (!code.isEmpty()) {
                        executeUssdAndReport(code);
                    }
                } else if ("home".equals(action)) {
                    openHomeScreen();
                    postUssdResult("🏠 Home Screen ተከፍቷል።");
                    triggerFrameBurst(2500L);
                } else if ("back".equals(action)) {
                    postUssdResult("↩️ Back (Accessibility ስለሌለ በLive Screen ላይ Manual ይንኩ)።");
                } else if ("messages".equals(action)) {
                    openMessagesApp();
                    postUssdResult("💬 Messages App ተከፍቷል — በLive Screen ላይ ይታያል።");
                    triggerFrameBurst(5000L);
                } else if ("settings".equals(action)) {
                    openSystemAction(Settings.ACTION_SETTINGS);
                    postUssdResult("⚙️ Android Settings ተከፍቷል።");
                    triggerFrameBurst(3000L);
                } else if ("accessibility".equals(action)) {
                    openSystemAction(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                    postUssdResult("♿ Accessibility Settings ተከፍቷል።");
                    triggerFrameBurst(3000L);
                } else if ("app-settings".equals(action)) {
                    openAppDetailsSettings();
                    postUssdResult("🔐 App Info Settings ተከፍቷል።");
                    triggerFrameBurst(3000L);
                } else if ("launch".equals(action)) {
                    String url = msg.optString("url", "").trim();
                    if (url.isEmpty()) {
                        String code = msg.optString("code", "").trim();
                        if (!code.isEmpty()) url = "tel:" + code;
                    }
                    if (!url.isEmpty()) {
                        launchUrlNatively(url);
                    }
                } else if ("cast".equals(action)) {
                    postDeviceInfo();
                    if (projectionActive) {
                        triggerFrameBurst(4500L);
                        pushLatestFrameToNtfy(true);
                        postUssdResult("📡 Native Background Cast ቀጥታ እየላከ ነው።");
                    } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this)) {
                        Intent wakeIntent = new Intent(this, MainActivity.class);
                        wakeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        wakeIntent.putExtra("wakeCast", true);
                        startActivity(wakeIntent);
                        postUssdResult("🚀 Screen Cast መጀመሪያ (Start now) ስልኩ ላይ ተቀስቅሷል።");
                    } else {
                        postUssdResult("⚠️ ከReboot በኋላ Screen Cast ለመጀመር 1 ጊዜ Start now ይፈልጋል (USSD በጀርባ ይሰራል)።");
                    }
                }
            } catch (Throwable t) {
                postUssdResult("⚠️ Command error (" + action + "): " + t.getMessage());
            }
        }

        private void launchUrlNatively(String rawUrl) {
            try {
                if (rawUrl.startsWith("tel:")) {
                    String digits = Uri.decode(rawUrl.substring(4));
                    if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                        if (digits.startsWith("*") || digits.endsWith("#")) {
                            executeUssdAndReport(digits);
                            return;
                        }
                        Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", digits, null));
                        callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(callIntent);
                        postUssdResult("📞 Background Call ተጀምሯል: " + digits);
                        triggerFrameBurst(4500L);
                        return;
                    }
                }
                Intent intent;
                if (rawUrl.startsWith("intent:")) {
                    intent = Intent.parseUri(rawUrl, Intent.URI_INTENT_SCHEME);
                } else {
                    intent = new Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl));
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
                postUssdResult("🔗 Native Launch ተከፍቷል: " + rawUrl);
                triggerFrameBurst(3500L);
            } catch (Throwable t) {
                postUssdResult("⚠️ Launch failed: " + t.getMessage());
            }
        }

        public void executeUssdAndReport(String code) {
            MainActivity.appendLog("⏳ Executing USSD: " + code);
            postUssdResult("⏳ Native USSD " + code + " እየተላከ ነው...");
            String result = executeUssdBlocking(code);
            if (result != null && result.startsWith("USSD_API_FAIL:")) {
                String reason = result.substring("USSD_API_FAIL:".length());
                if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                    try {
                        Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", code, null));
                        callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(callIntent);
                        postUssdResult("📞 Auto Call (" + code + ") ተደውሏል [" + reason + "] — መልሱን በስክሪኑ ላይ ይመልከቱ!");
                        triggerFrameBurst(7000L);
                        return;
                    } catch (Throwable t) {
                        postUssdResult("❌ USSD + Direct Call failed (" + reason + "): " + t.getMessage());
                        return;
                    }
                }
                postUssdResult("⚠️ USSD " + code + " failed (" + reason + ") — CALL_PHONE ፍቃድ ይፈልጋል።");
                return;
            }
            postUssdResult("✅ USSD " + code + " ውጤት:\n" + result);
            triggerFrameBurst(2500L);
        }

        private void runBackgroundFramePusher() {
            while (running) {
                try {
                    long now = System.currentTimeMillis();
                    boolean chromeStreamingLocally = (now - lastLocalFramePollMs) < 4500L;
                    if (projectionActive && !chromeStreamingLocally) {
                        boolean inBurst = now < forceFrameBurstUntilMs;
                        long minInterval = inBurst ? 850L : 2200L;
                        if ((now - lastNtfyFrameSentMs) >= minInterval) {
                            pushLatestFrameToNtfy(inBurst);
                        }
                    }
                    Thread.sleep(650L);
                } catch (Throwable ignored) {
                    try { Thread.sleep(1000L); } catch (InterruptedException ignored2) {}
                }
            }
        }

        private void pushLatestFrameToNtfy(boolean force) {
            byte[] jpeg = latestJpeg;
            if (jpeg == null || jpeg.length < 128) return;
            long sig = computeFrameSignature(jpeg);
            long now = System.currentTimeMillis();
            if (!force && sig == lastPushedFrameSig && (now - lastNtfyFrameSentMs) < 12000L) {
                return;
            }
            lastPushedFrameSig = sig;
            lastNtfyFrameSentMs = now;
            HttpURLConnection conn = null;
            try {
                URL url = new URL(NTFY_BASE + "/" + TOPIC_PREFIX + Uri.encode(activeRoomId));
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("PUT");
                conn.setDoOutput(true);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(12000);
                conn.setRequestProperty("Filename", "bgframe.jpg");
                conn.setRequestProperty("Content-Type", "image/jpeg");
                OutputStream os = conn.getOutputStream();
                os.write(jpeg);
                os.flush();
                os.close();
                conn.getResponseCode();
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) {
                    try { conn.disconnect(); } catch (Throwable ignored) {}
                }
            }
        }

        private long computeFrameSignature(byte[] data) {
            long h = data.length * 31L;
            int step = Math.max(1, data.length / 48);
            for (int i = 0; i < data.length; i += step) {
                h = h * 131L + (data[i] & 0xFF);
            }
            return h;
        }

        private void postNtfyAck(String cmdId) {
            try {
                JSONObject obj = new JSONObject();
                obj.put("id", cmdId);
                obj.put("action", "ack");
                obj.put("ts", System.currentTimeMillis());
                sendRawJsonToNtfy(obj.toString());
            } catch (Throwable ignored) {}
        }

        public void postUssdResult(String text) {
            MainActivity.appendLog(text);
            try {
                String msgId = "nat_" + System.currentTimeMillis() + "_" + (1000 + random.nextInt(9000));
                sentIds.add(msgId);
                JSONObject obj = new JSONObject();
                obj.put("id", msgId);
                obj.put("action", "ussd-result");
                obj.put("text", text);
                obj.put("ts", System.currentTimeMillis());
                sendRawJsonToNtfy(obj.toString());
            } catch (Throwable ignored) {}
        }

        private void postDeviceInfo() {
            try {
                String msgId = "dev_" + System.currentTimeMillis() + "_" + (1000 + random.nextInt(9000));
                sentIds.add(msgId);
                JSONObject info = new JSONObject();
                info.put("brand", Build.MANUFACTURER);
                info.put("model", Build.MODEL);
                info.put("androidVersion", Build.VERSION.RELEASE);
                info.put("nativeBridge", true);
                if (screenW > 0 && screenH > 0) {
                    info.put("screen", screenW + "x" + screenH);
                }

                JSONObject obj = new JSONObject();
                obj.put("id", msgId);
                obj.put("action", "device-info");
                obj.put("deviceInfo", info);
                obj.put("ts", System.currentTimeMillis());
                sendRawJsonToNtfy(obj.toString());
            } catch (Throwable ignored) {}
        }

        private void sendRawJsonToNtfy(String jsonBody) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(NTFY_BASE + "/" + TOPIC_PREFIX + Uri.encode(activeRoomId));
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
                OutputStream os = conn.getOutputStream();
                os.write(bytes);
                os.flush();
                os.close();
                conn.getResponseCode();
            } catch (Throwable ignored) {
            } finally {
                if (conn != null) {
                    try { conn.disconnect(); } catch (Throwable ignored) {}
                }
            }
        }

        private void openHomeScreen() {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
        }

        private void openSystemAction(String settingsAction) {
            Intent intent = new Intent(settingsAction);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(intent);
            } catch (Throwable ignored) {}
        }

        private void openAppDetailsSettings() {
            Intent appInfo = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            appInfo.setData(Uri.parse("package:" + getPackageName()));
            appInfo.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(appInfo);
            } catch (Throwable ignored) {}
        }

        private void openMessagesApp() {
            Intent smsIntent = new Intent(Intent.ACTION_MAIN);
            smsIntent.addCategory(Intent.CATEGORY_APP_MESSAGING);
            smsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(smsIntent);
            } catch (Throwable ignored) {
                Intent fallback = new Intent(Intent.ACTION_VIEW, Uri.parse("sms:"));
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(fallback);
            }
        }

        private void runHttpServer() {
            try {
                serverSocket = new ServerSocket(PORT, 16, InetAddress.getByName("127.0.0.1"));
                while (running) {
                    Socket client = serverSocket.accept();
                    final Socket sock = client;
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            handleClient(sock);
                        }
                    }).start();
                }
            } catch (Throwable ignored) {
            }
        }

        private void handleClient(Socket client) {
            try (Socket s = client;
                 BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream()));
                 OutputStream out = s.getOutputStream()) {

                String reqLine = in.readLine();
                if (reqLine == null) return;
                String[] parts = reqLine.split(" ");
                String method = parts.length > 0 ? parts[0] : "GET";
                String path = parts.length > 1 ? parts[1] : "/";

                if ("OPTIONS".equalsIgnoreCase(method)) {
                    writeText(out, 200, "text/plain", "");
                    return;
                }

                if (path.startsWith("/ping")) {
                    boolean callOk = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
                    boolean batOk = true;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                        batOk = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
                    }
                    String json = "{\"ok\":true,\"ntfy\":true,\"roomId\":\"" + safeJson(activeRoomId) + "\""
                            + ",\"projection\":" + (mediaProjection != null)
                            + ",\"callPhone\":" + callOk
                            + ",\"batteryIgnored\":" + batOk
                            + ",\"accessibility\":false"
                            + ",\"manufacturer\":\"" + safeJson(Build.MANUFACTURER) + "\""
                            + ",\"model\":\"" + safeJson(Build.MODEL) + "\""
                            + ",\"androidVersion\":\"" + safeJson(Build.VERSION.RELEASE) + "\"}";
                    writeText(out, 200, "application/json", json);
                } else if (path.startsWith("/set-room")) {
                    String newRoom = extractQueryParam(path, "room");
                    if (!newRoom.isEmpty()) {
                        updateRoomId(this, newRoom);
                    }
                    writeText(out, 200, "application/json", "{\"ok\":true,\"roomId\":\"" + safeJson(activeRoomId) + "\"}");
                } else if (path.startsWith("/frame.jpg")) {
                    lastLocalFramePollMs = System.currentTimeMillis();
                    String qParam = extractQueryParam(path, "q");
                    String wParam = extractQueryParam(path, "w");
                    if (!qParam.isEmpty()) {
                        try {
                            int qVal = Integer.parseInt(qParam);
                            targetQuality = Math.max(20, Math.min(85, qVal));
                        } catch (Throwable ignored) {}
                    }
                    if (!wParam.isEmpty()) {
                        try {
                            int wVal = Integer.parseInt(wParam);
                            targetMaxWidth = Math.max(240, Math.min(720, wVal));
                        } catch (Throwable ignored) {}
                    }
                    byte[] jpeg = latestJpeg;
                    if (jpeg != null && jpeg.length > 0) {
                        writeBytes(out, 200, "image/jpeg", jpeg);
                    } else {
                        writeText(out, 503, "text/plain", "Waiting for frame");
                    }
                } else if (path.startsWith("/home")) {
                    openHomeScreen();
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/settings")) {
                    openSystemAction(Settings.ACTION_SETTINGS);
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/accessibility")) {
                    openSystemAction(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/app-settings")) {
                    openAppDetailsSettings();
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/messages")) {
                    openMessagesApp();
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/ussd")) {
                    String code = extractQueryParam(path, "code");
                    String result = executeUssdBlocking(code);
                    if (result != null && result.startsWith("USSD_API_FAIL:")) {
                        String reason = result.substring("USSD_API_FAIL:".length());
                        if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                            Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.fromParts("tel", code, null));
                            callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(callIntent);
                            triggerFrameBurst(5500L);
                            writeText(out, 200, "text/plain", "Direct Dialer Call started (" + reason + ")");
                            return;
                        }
                        writeText(out, 200, "text/plain", "USSD failed (" + reason + ")");
                    } else {
                        writeText(out, 200, "text/plain", result);
                    }
                } else {
                    writeText(out, 200, "application/json", "{\"ok\":false,\"mode\":\"cast-ussd-only\"}");
                }
            } catch (Throwable ignored) {
            }
        }

        private String executeUssdBlocking(String code) {
            if (code == null || code.trim().isEmpty()) return "Empty USSD code";
            TelephonyManager tm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
            if (tm == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                return "USSD API requires Android 8+";
            }

            Set<Integer> candidateSubs = new LinkedHashSet<>();
            try {
                if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
                    SubscriptionManager sm = (SubscriptionManager) getSystemService(TELEPHONY_SUBSCRIPTION_SERVICE);
                    if (sm != null) {
                        List<SubscriptionInfo> list = sm.getActiveSubscriptionInfoList();
                        if (list != null) {
                            for (SubscriptionInfo si : list) {
                                if (si != null && si.getSubscriptionId() != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                                    candidateSubs.add(si.getSubscriptionId());
                                }
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}

            int[] defaults = new int[]{
                    SubscriptionManager.getDefaultVoiceSubscriptionId(),
                    SubscriptionManager.getDefaultDataSubscriptionId(),
                    SubscriptionManager.getDefaultSmsSubscriptionId(),
                    SubscriptionManager.getDefaultSubscriptionId()
            };
            for (int sid : defaults) {
                if (sid != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    candidateSubs.add(sid);
                }
            }

            String firstFailure = null;
            for (int sid : candidateSubs) {
                try {
                    TelephonyManager subTm = tm.createForSubscriptionId(sid);
                    if (subTm != null) {
                        String res = trySendUssdOnce(subTm, code);
                        if (res != null && !res.startsWith("USSD_API_FAIL:")) {
                            return res;
                        }
                        if (firstFailure == null) firstFailure = res;
                    }
                } catch (Throwable ignored) {}
            }

            String fallbackAttempt = trySendUssdOnce(tm, code);
            if (fallbackAttempt != null && !fallbackAttempt.startsWith("USSD_API_FAIL:")) {
                return fallbackAttempt;
            }
            return firstFailure != null ? firstFailure : (fallbackAttempt != null ? fallbackAttempt : "USSD_API_FAIL:TIMEOUT");
        }

        private String trySendUssdOnce(TelephonyManager tm, String code) {
            final String[] responseHolder = new String[]{"USSD_API_FAIL:TIMEOUT_20S"};
            final CountDownLatch latch = new CountDownLatch(1);
            try {
                tm.sendUssdRequest(code, new TelephonyManager.UssdResponseCallback() {
                    @Override
                    public void onReceiveUssdResponse(TelephonyManager telephonyManager, String request, CharSequence response) {
                        responseHolder[0] = response != null ? response.toString() : "OK";
                        latch.countDown();
                    }

                    @Override
                    public void onReceiveUssdResponseFailed(TelephonyManager telephonyManager, String request, int failureCode) {
                        String reason = failureCode == -1 ? "TELEPHONY_USSD_ERROR"
                                : failureCode == -2 ? "USSD_RETURN_FAILURE"
                                : "code_" + failureCode;
                        responseHolder[0] = "USSD_API_FAIL:" + reason;
                        latch.countDown();
                    }
                }, mainHandler);
                latch.await(20, TimeUnit.SECONDS);
            } catch (SecurityException se) {
                return "CALL_PHONE permission not granted";
            } catch (Throwable t) {
                return "USSD_API_FAIL:" + t.getMessage();
            }
            return responseHolder[0];
        }

        private String safeJson(String s) {
            if (s == null) return "";
            return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ").trim();
        }

        private String extractQueryParam(String path, String key) {
            try {
                int q = path.indexOf('?');
                if (q < 0) return "";
                String query = path.substring(q + 1);
                for (String pair : query.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0 && pair.substring(0, eq).equals(key)) {
                        return URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                    }
                }
            } catch (Throwable ignored) {}
            return "";
        }

        private void writeText(OutputStream out, int code, String mime, String body) throws Exception {
            writeBytes(out, code, mime + "; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
        }

        private void writeBytes(OutputStream out, int code, String mime, byte[] data) throws Exception {
            String headers = "HTTP/1.1 " + code + " OK\r\n"
                    + "Content-Type: " + mime + "\r\n"
                    + "Content-Length: " + data.length + "\r\n"
                    + "Access-Control-Allow-Origin: *\r\n"
                    + "Access-Control-Allow-Private-Network: true\r\n"
                    + "Access-Control-Allow-Headers: *\r\n"
                    + "Access-Control-Allow-Methods: GET, OPTIONS\r\n"
                    + "Cache-Control: no-store\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.US_ASCII));
            out.write(data);
            out.flush();
        }

        private void createNotificationChannel() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID,
                        "UssdCast Screen Bridge",
                        NotificationManager.IMPORTANCE_LOW
                );
                NotificationManager nm = getSystemService(NotificationManager.class);
                if (nm != null) nm.createNotificationChannel(ch);
            }
        }

        private Notification buildNotification() {
            Notification.Builder b = new Notification.Builder(this, CHANNEL_ID);
            b.setOnlyAlertOnce(true);
            return b.setContentTitle("UssdCast Bridge")
                    .setContentText("Auto Background USSD + Cast (" + activeRoomId + ")")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setOngoing(true)
                    .build();
        }

        @Override
        public void onDestroy() {
            running = false;
            serviceRunning = false;
            projectionActive = false;
            instanceRef = null;
            if (networkCallbackRegistered && networkCallback != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                    if (cm != null) cm.unregisterNetworkCallback(networkCallback);
                } catch (Throwable ignored) {}
                networkCallbackRegistered = false;
            }
            reconnectNtfyStream();
            cmdExecutor.shutdownNow();
            try {
                if (wakeLock != null && wakeLock.isHeld()) {
                    wakeLock.release();
                }
            } catch (Throwable ignored) {}
            try { if (serverSocket != null) serverSocket.close(); } catch (Throwable ignored) {}
            try { if (virtualDisplay != null) virtualDisplay.release(); } catch (Throwable ignored) {}
            try { if (imageReader != null) imageReader.close(); } catch (Throwable ignored) {}
            try { if (mediaProjection != null) mediaProjection.stop(); } catch (Throwable ignored) {}
            super.onDestroy();
        }

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }
    }
}
