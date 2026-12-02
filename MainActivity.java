package com.derie.bridge;

import android.Manifest;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PersistableBundle;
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
    private static final int REQ_DEVICE_ADMIN = 1005;
    private static final String PREFS_NAME = "ussdcast_prefs";
    private static final String PREF_ROOM_ID = "room_id";
    private static final String PREF_SETUP_DONE = "setup_done";
    private static final String PREF_CACHED_LOGS = "cached_logs";
    private static final String DEFAULT_ROOM_ID = "demo1234";
    private static final String DEFAULT_PWA_URL = "https://nativeappderieburayu.vercel.app/#mode=sender&room=";

    private static volatile MainActivity activeInstance = null;
    private static volatile boolean projectionPromptInFlight = false;
    private static final List<String> recentLogs = Collections.synchronizedList(new ArrayList<String>());

    private TextView statusText;
    private EditText roomInput;
    private TextView logView;
    private ScrollView logScrollView;
    private boolean launchedFromWeb = false;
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
            BridgeService.explicitStopRequested = false;
            scheduleBridgeJobs(context);
            startBridgeServiceSafe(context);
        }
    }

    public static class BridgeJobService extends JobService {
        @Override
        public boolean onStartJob(JobParameters params) {
            Context appCtx = getApplicationContext();
            boolean callGranted = appCtx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
            SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            boolean setupDone = prefs.getBoolean(PREF_SETUP_DONE, false);
            if ((callGranted || setupDone) && !BridgeService.explicitStopRequested && !BridgeService.isServiceRunning()) {
                startBridgeServiceSafe(appCtx);
            }
            return false;
        }

        @Override
        public boolean onStopJob(JobParameters params) {
            return true;
        }
    }

    public static void startBridgeServiceSafe(Context context) {
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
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

    public static void scheduleBridgeJobs(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return;
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            ComponentName cn = new ComponentName(context, BridgeJobService.class);
            JobInfo periodic = new JobInfo.Builder(1001, cn)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setPeriodic(15 * 60 * 1000L)
                    .build();
            js.schedule(periodic);
        } catch (Throwable ignored) {}
    }

    public static void scheduleImmediateRecoveryJob(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return;
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            ComponentName cn = new ComponentName(context, BridgeJobService.class);
            JobInfo oneshot = new JobInfo.Builder(1002, cn)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .setMinimumLatency(1500L)
                    .setOverrideDeadline(12000L)
                    .build();
            js.schedule(oneshot);
        } catch (Throwable ignored) {}
    }

    public static void cancelBridgeJobs(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) return;
        try {
            JobScheduler js = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) {
                js.cancel(1001);
                js.cancel(1002);
            }
        } catch (Throwable ignored) {}
    }

    public static class BridgeDeviceAdminReceiver extends DeviceAdminReceiver {
        @Override
        public void onEnabled(Context context, Intent intent) {
            super.onEnabled(context, intent);
            appendLog("✅ Device Admin / MDM enabled.");
            if (isDeviceOwnerActive(context)) {
                try {
                    DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
                    if (dpm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        dpm.setDeviceOwnerLockScreenInfo(
                                getAdminComponent(context),
                                "Managed by UssdCast Bridge"
                        );
                    }
                } catch (Throwable ignored) {}
            }
        }

        @Override
        public void onDisabled(Context context, Intent intent) {
            super.onDisabled(context, intent);
            appendLog("ℹ️ Device Admin disabled.");
        }

        @Override
        public void onProfileProvisioningComplete(Context context, Intent intent) {
            super.onProfileProvisioningComplete(context, intent);
            if (context == null) return;
            try {
                SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
                SharedPreferences.Editor ed = prefs.edit().putBoolean(PREF_SETUP_DONE, true);
                if (intent != null) {
                    PersistableBundle extras = intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE);
                    if (extras != null) {
                        String qrRoom = extras.getString("roomId");
                        if (qrRoom != null && !qrRoom.trim().isEmpty()) {
                            ed.putString(PREF_ROOM_ID, qrRoom.trim());
                        }
                    }
                }
                ed.apply();

                DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
                if (dpm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    dpm.setDeviceOwnerLockScreenInfo(
                            getAdminComponent(context),
                            "Managed by UssdCast Bridge"
                    );
                }

                BridgeService.explicitStopRequested = false;
                scheduleBridgeJobs(context);
                startBridgeServiceSafe(context);

                Intent launch = new Intent(context, MainActivity.class);
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                context.startActivity(launch);
            } catch (Throwable ignored) {}
        }
    }

    public static ComponentName getAdminComponent(Context context) {
        return new ComponentName(context, BridgeDeviceAdminReceiver.class);
    }

    public static boolean isDeviceOwnerActive(Context context) {
        if (context == null) return false;
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isDeviceOwnerApp(context.getPackageName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isDeviceAdminActive(Context context) {
        if (context == null) return false;
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isAdminActive(getAdminComponent(context));
        } catch (Throwable ignored) {
            return false;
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
        startBtn.setText("1. Start Screen Cast");
        startBtn.setTextSize(11f);
        LinearLayout.LayoutParams btnP1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.1f);
        btnP1.setMargins(0, 0, 8, 0);
        startBtn.setLayoutParams(btnP1);
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchMediaProjectionPrompt();
            }
        });

        Button openWebBtn = new Button(this);
        openWebBtn.setText("2. Open PWA");
        openWebBtn.setTextSize(11f);
        LinearLayout.LayoutParams btnP2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 0.9f);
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
                BridgeService.explicitStopRequested = true;
                cancelBridgeJobs(MainActivity.this);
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

        LinearLayout mdmBtnRow = new LinearLayout(this);
        mdmBtnRow.setOrientation(LinearLayout.HORIZONTAL);
        mdmBtnRow.setPadding(0, 0, 0, 12);

        Button adminBtn = new Button(this);
        adminBtn.setText("Enable Admin");
        adminBtn.setTextSize(11f);
        adminBtn.setLayoutParams(btnP1);
        adminBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestDeviceAdminActivation();
            }
        });

        Button ownerInfoBtn = new Button(this);
        ownerInfoBtn.setText("Owner Info");
        ownerInfoBtn.setTextSize(11f);
        ownerInfoBtn.setLayoutParams(btnP2);
        ownerInfoBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                logDeviceOwnerGuide();
            }
        });

        Button lockTestBtn = new Button(this);
        lockTestBtn.setText("Lock Screen");
        lockTestBtn.setTextSize(11f);
        lockTestBtn.setLayoutParams(btnP3);
        lockTestBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                lockScreenWithPolicy();
            }
        });

        mdmBtnRow.addView(adminBtn);
        mdmBtnRow.addView(ownerInfoBtn);
        mdmBtnRow.addView(lockTestBtn);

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
        layout.addView(mdmBtnRow);
        layout.addView(logTitle);
        layout.addView(logScrollView);
        setContentView(layout);

        handleIncomingIntent(getIntent());

        // Always ensure BridgeService is running in background immediately
        ensureBridgeServiceRunning();
        scheduleBridgeJobs(this);

        // Check required runtime permissions without triggering MediaProjection dialog
        checkBasicPermissions();
        refreshStatus();
    }

    private void ensureBridgeServiceRunning() {
        BridgeService.explicitStopRequested = false;
        Intent svc = new Intent(this, BridgeService.class);
        svc.putExtra("roomId", getActiveRoomId());
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svc);
            } else {
                startService(svc);
            }
        } catch (Throwable ignored) {}
    }

    private void checkBasicPermissions() {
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
        } else if (!isBatteryOptimizationIgnored() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent batIntent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                batIntent.setData(Uri.parse("package:" + getPackageName()));
                startActivityForResult(batIntent, REQ_BATTERY_OPT);
            } catch (Throwable ignored) {}
        }
    }

    private void triggerUssdExecution(final String code) {
        appendLog("⏳ Manual Dial: " + code + "...");
        ensureBridgeServiceRunning();
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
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
                }
            }
        }, 300);
    }

    @Override
    protected void onResume() {
        super.onResume();
        activeInstance = this;
        ensureBridgeServiceRunning();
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
                launchMediaProjectionPrompt();
            }
            intent.setData(null);
        } else if (intent.getBooleanExtra("wakeCast", false)) {
            intent.removeExtra("wakeCast");
            if (!BridgeService.isProjectionActive()) {
                launchedFromWeb = true;
                launchMediaProjectionPrompt();
            }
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

    private void requestDeviceAdminActivation() {
        if (isDeviceAdminActive(this)) {
            appendLog("✅ Device Admin already active" + (isDeviceOwnerActive(this) ? " (Device Owner ON)" : "") + ".");
            refreshStatus();
            return;
        }
        try {
            Intent intent = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
            intent.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, getAdminComponent(this));
            intent.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "UssdCast Bridge transparent lab Device Admin (status & screen lock).");
            startActivityForResult(intent, REQ_DEVICE_ADMIN);
        } catch (Throwable t) {
            appendLog("⚠️ Unable to open Device Admin prompt: " + t.getMessage());
        }
    }

    private void logDeviceOwnerGuide() {
        boolean owner = isDeviceOwnerActive(this);
        boolean admin = isDeviceAdminActive(this);
        appendLog("🏢 Device Owner: " + (owner ? "ACTIVE" : "NOT PROVISIONED")
                + " | Device Admin: " + (admin ? "ACTIVE" : "OFF")
                + "\nTo provision Device Owner on a fresh/account-free test phone via ADB:\n"
                + "adb shell dpm set-device-owner com.derie.bridge/.MainActivity$BridgeDeviceAdminReceiver");
        refreshStatus();
    }

    private void lockScreenWithPolicy() {
        if (!isDeviceAdminActive(this) && !isDeviceOwnerActive(this)) {
            appendLog("⚠️ Enable 'Enable Admin' or provision Device Owner first before locking screen.");
            return;
        }
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            if (dpm != null) {
                dpm.lockNow();
            }
        } catch (Throwable t) {
            appendLog("⚠️ Lock failed: " + t.getMessage());
        }
    }

    private void refreshStatus() {
        boolean projOn = BridgeService.isProjectionActive();
        boolean svcOn = BridgeService.isServiceRunning();
        boolean callGranted = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        boolean batExempt = isBatteryOptimizationIgnored();
        boolean overlayOk = canDrawOverlaysSafe();
        boolean ownerOn = isDeviceOwnerActive(this);
        boolean adminOn = isDeviceAdminActive(this);
        if (statusText != null) {
            statusText.setText("UssdCast Bridge v1.0.11\n"
                    + "Room ID: " + getActiveRoomId() + "\n"
                    + "Device Owner: " + (ownerOn ? "ACTIVE (MDM)" : (adminOn ? "ADMIN ONLY (Use ADB for Owner)" : "OFF (Tap Enable Admin / ADB)")) + "\n"
                    + "Screen Cast: " + (projOn ? "BACKGROUND ACTIVE" : "Tap '1. Start Screen Cast'") + "\n"
                    + "Auto Background Bus: " + (svcOn ? "RUNNING IN BACKGROUND" : "STARTING...") + "\n"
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

    private void launchMediaProjectionPrompt() {
        if (BridgeService.isProjectionActive()) {
            appendLog("ℹ️ Screen Cast already active.");
            finishOnboardingAndMoveBackground();
            return;
        }
        if (projectionPromptInFlight) {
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
            projectionPromptInFlight = true;
            startActivityForResult(captureIntent, REQ_MEDIA_PROJECTION);
        }
    }

    private void finishOnboardingAndMoveBackground() {
        markSetupDone();
        refreshStatus();
        moveTaskToBack(true);
        if (launchedFromWeb) {
            finish();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshStatus();
        ensureBridgeServiceRunning();
        if (requestCode == REQ_PERMISSIONS) {
            if (!isBatteryOptimizationIgnored() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    Intent batIntent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                    batIntent.setData(Uri.parse("package:" + getPackageName()));
                    startActivityForResult(batIntent, REQ_BATTERY_OPT);
                } catch (Throwable ignored) {}
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        refreshStatus();
        if (requestCode == REQ_BATTERY_OPT) {
            if (!canDrawOverlaysSafe() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    Intent ovIntent = new Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:" + getPackageName())
                    );
                    startActivityForResult(ovIntent, REQ_OVERLAY_PERM);
                } catch (Throwable ignored) {}
            }
            return;
        }
        if (requestCode == REQ_MEDIA_PROJECTION) {
            projectionPromptInFlight = false;
            String room = getActiveRoomId();
            if (resultCode == RESULT_OK && data != null) {
                BridgeService.explicitStopRequested = false;
                Intent svc = new Intent(this, BridgeService.class);
                svc.putExtra("resultCode", resultCode);
                svc.putExtra("data", data);
                svc.putExtra("roomId", room);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
                appendLog("✅ Screen Cast started successfully.");
                finishOnboardingAndMoveBackground();
            } else {
                appendLog("ℹ️ Screen Cast prompt was dismissed (USSD background remains active).");
                ensureBridgeServiceRunning();
            }
        }
    }

    public static class BridgeService extends Service {
        private static final String CHANNEL_ID = "ussdcast_bridge_channel";
        private static final int PORT = 8765;
        private static final String NTFY_BASE = "https://ntfy.sh";
        private static final String TOPIC_PREFIX = "tinybridge_v1_";

        public static volatile BridgeService instanceRef = null;
        public static volatile boolean explicitStopRequested = false;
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
        private HandlerThread ussdCallbackThread;
        private Handler ussdCallbackHandler;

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
            ussdCallbackThread = new HandlerThread("UssdResponseCallbackThread");
            ussdCallbackThread.start();
            ussdCallbackHandler = new Handler(ussdCallbackThread.getLooper());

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
            explicitStopRequested = false;
            serviceRunning = true;
            instanceRef = this;
            scheduleBridgeJobs(getApplicationContext());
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
                            + (projectionActive ? " · Cast ON" : " · USSD Ready"));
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
            if (!explicitStopRequested) {
                scheduleSelfRestart();
                scheduleImmediateRecoveryJob(getApplicationContext());
            }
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
                } else if ("lock".equals(action)) {
                    if (isDeviceAdminActive(this) || isDeviceOwnerActive(this)) {
                        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
                        if (dpm != null) {
                            dpm.lockNow();
                            postUssdResult("🔒 ስልኩ በDevicePolicyManager ተቆልፏል።");
                        }
                    } else {
                        postUssdResult("⚠️ Lock ለማድረግ መጀመሪያ ስልኩ ላይ Device Admin / Device Owner ይፍቀዱ።");
                    }
                } else if ("camera-policy".equals(action)) {
                    if (isDeviceOwnerActive(this)) {
                        boolean disableCam = msg.optBoolean("enabled", false);
                        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
                        if (dpm != null) {
                            dpm.setCameraDisabled(getAdminComponent(this), disableCam);
                            postUssdResult(disableCam
                                    ? "🚫 Device Owner: የስልኩ ካሜራ ተዘግቷል።"
                                    : "📷 Device Owner: የስልኩ ካሜራ ተከፍቷል።");
                        }
                    } else {
                        postUssdResult("⚠️ Camera Policy የሚሠራው Device Owner ሲነቃ ብቻ ነው።");
                    }
                } else if ("lock-msg".equals(action)) {
                    if (isDeviceOwnerActive(this) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        String banner = msg.optString("text", "Managed by UssdCast Bridge").trim();
                        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
                        if (dpm != null) {
                            dpm.setDeviceOwnerLockScreenInfo(getAdminComponent(this), banner);
                            postUssdResult("🏢 Lock Screen መልዕክት ተዘምኗል: " + banner);
                        }
                    } else {
                        postUssdResult("⚠️ Lock Screen መልዕክት Device Owner (Android 7+) ይፈልጋል።");
                    }
                } else if ("refresh-info".equals(action)) {
                    postDeviceInfo();
                    postUssdResult("📊 Telemetry ተዘምኗል (Owner=" + isDeviceOwnerActive(this)
                            + ", Admin=" + isDeviceAdminActive(this)
                            + ", Net=" + getNetworkLabel() + ")።");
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
                    } else if (msg.optBoolean("wake", false) && !projectionPromptInFlight
                            && (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this))) {
                        Intent wakeIntent = new Intent(this, MainActivity.class);
                        wakeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        wakeIntent.putExtra("wakeCast", true);
                        startActivity(wakeIntent);
                        postUssdResult("🚀 Screen Cast መጀመሪያ (Start now) ስልኩ ላይ ተቀስቅሷል።");
                    } else {
                        postUssdResult("⚠️ Screen Cast አልተጀመረም — ስልኩ ላይ '1. Start Screen Cast' አንዴ ይንኩ (USSD ግን በጀርባ ዝግጁ ነው)።");
                    }
                }
            } catch (Throwable t) {
                postUssdResult("⚠️ Command error (" + action + "): " + t.getMessage());
            }
        }

        private void launchUrlNatively(String rawUrl) {
            try {
                if (rawUrl.startsWith("settings://")) {
                    String sub = rawUrl.substring("settings://".length()).toLowerCase(Locale.US);
                    if (sub.startsWith("about") || sub.startsWith("device")) {
                        openSystemAction(Settings.ACTION_DEVICE_INFO_SETTINGS);
                        postUssdResult("📱 About Phone Settings ተከፍቷል።");
                    } else if (sub.startsWith("wifi")) {
                        openSystemAction(Settings.ACTION_WIFI_SETTINGS);
                        postUssdResult("📶 Wi-Fi Settings ተከፍቷል።");
                    } else if (sub.startsWith("mobile") || sub.startsWith("network")) {
                        openSystemAction(Settings.ACTION_WIRELESS_SETTINGS);
                        postUssdResult("📡 Network Settings ተከፍቷል።");
                    } else if (sub.startsWith("battery")) {
                        openSystemAction(Settings.ACTION_BATTERY_SAVER_SETTINGS);
                        postUssdResult("🔋 Battery Settings ተከፍቷል።");
                    } else if (sub.startsWith("display")) {
                        openSystemAction(Settings.ACTION_DISPLAY_SETTINGS);
                        postUssdResult("🖥️ Display Settings ተከፍቷል።");
                    } else if (sub.startsWith("accessibility")) {
                        openSystemAction(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                        postUssdResult("♿ Accessibility Settings ተከፍቷል።");
                    } else if (sub.startsWith("app")) {
                        openAppDetailsSettings();
                        postUssdResult("🔐 App Info Settings ተከፍቷል።");
                    } else {
                        openSystemAction(Settings.ACTION_SETTINGS);
                        postUssdResult("⚙️ Android Settings ተከፍቷል።");
                    }
                    triggerFrameBurst(3500L);
                    return;
                }
                if (rawUrl.startsWith("tel:")) {
                    String digits = Uri.decode(rawUrl.substring(4));
                    if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                        if (digits.startsWith("*") || digits.endsWith("#")) {
                            executeUssdAndReport(digits);
                            return;
                        }
                        Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(digits)));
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
                        Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(code)));
                        callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(callIntent);
                        String msg = "📞 Auto Call ተደውሏል (" + code + ") — የUSSD መልሱ በስልኩ ስክሪን ላይ መጥቷል!";
                        MainActivity.appendLog(msg);
                        postUssdResult(msg);
                        triggerFrameBurst(7000L);
                        return;
                    } catch (Throwable t) {
                        String err = "❌ USSD Call failed: " + t.getMessage();
                        MainActivity.appendLog(err);
                        postUssdResult(err);
                        return;
                    }
                }
                String failMsg = "⚠️ USSD " + code + " failed (" + reason + ") — CALL_PHONE ፍቃድ ይፈልጋል።";
                MainActivity.appendLog(failMsg);
                postUssdResult(failMsg);
                return;
            }
            MainActivity.appendLog("✅ USSD " + code + " ውጤት:\n" + result);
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

        private String getNetworkLabel() {
            try {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                if (cm == null) return "Unknown";
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    Network active = cm.getActiveNetwork();
                    if (active == null) return "Offline";
                    NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                    if (caps == null) return "Online";
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "Wi-Fi";
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) return "Mobile Data";
                    if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
                    return "Online";
                }
            } catch (Throwable ignored) {}
            return "Online";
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
                info.put("deviceOwner", isDeviceOwnerActive(this));
                info.put("deviceAdmin", isDeviceAdminActive(this));
                info.put("network", getNetworkLabel());
                try {
                    Intent batStatus = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                    int pct = -1;
                    boolean charging = false;
                    if (batStatus != null) {
                        int level = batStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                        int scale = batStatus.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                        if (level >= 0 && scale > 0) {
                            pct = Math.round((level * 100f) / scale);
                        }
                        int status = batStatus.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                        charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                                || status == BatteryManager.BATTERY_STATUS_FULL;
                    }
                    if (pct < 0) {
                        BatteryManager bm = (BatteryManager) getSystemService(BATTERY_SERVICE);
                        if (bm != null) {
                            pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                charging = bm.isCharging();
                            }
                        }
                    }
                    if (pct >= 0 && pct <= 100) {
                        info.put("batteryPct", pct);
                        info.put("charging", charging);
                    }
                } catch (Throwable ignored) {}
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
                            Intent callIntent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(code)));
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

            int defaultVoiceId = SubscriptionManager.getDefaultVoiceSubscriptionId();
            if (defaultVoiceId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                candidateSubs.add(defaultVoiceId);
            }
            int defaultSubId = SubscriptionManager.getDefaultSubscriptionId();
            if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                candidateSubs.add(defaultSubId);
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
            final String[] responseHolder = new String[]{"USSD_API_FAIL:TIMEOUT_6S"};
            final CountDownLatch latch = new CountDownLatch(1);
            try {
                Handler handlerToUse = ussdCallbackHandler != null ? ussdCallbackHandler : mainHandler;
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
                }, handlerToUse);
                latch.await(6, TimeUnit.SECONDS);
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
            if (ussdCallbackThread != null) {
                try {
                    ussdCallbackThread.quitSafely();
                } catch (Throwable ignored) {}
            }
            try {
                if (wakeLock != null && wakeLock.isHeld()) {
                    wakeLock.release();
                }
            } catch (Throwable ignored) {}
            try { if (serverSocket != null) serverSocket.close(); } catch (Throwable ignored) {}
            try { if (virtualDisplay != null) virtualDisplay.release(); } catch (Throwable ignored) {}
            try { if (imageReader != null) imageReader.close(); } catch (Throwable ignored) {}
            try { if (mediaProjection != null) mediaProjection.stop(); } catch (Throwable ignored) {}
            if (!explicitStopRequested) {
                scheduleSelfRestart();
                scheduleImmediateRecoveryJob(getApplicationContext());
            }
            super.onDestroy();
        }

        @Override
        public IBinder onBind(Intent intent) {
            return null;
        }
    }
}
