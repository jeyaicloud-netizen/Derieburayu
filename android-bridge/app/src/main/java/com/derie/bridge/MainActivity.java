package com.derie.bridge;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.telephony.TelephonyManager;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private static final int REQ_MEDIA_PROJECTION = 1001;
    private static final int REQ_PERMISSIONS = 1002;
    private static final int REQ_BATTERY_OPT = 1003;
    private static final String DEFAULT_PWA_URL = "https://nativeappderieburayu.vercel.app/#mode=sender&room=";

    private TextView statusText;
    private EditText roomInput;
    private boolean launchedFromWeb = false;
    private boolean chainInProgress = false;
    private String customPwaBase = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(48, 48, 48, 48);

        statusText = new TextView(this);
        statusText.setTextSize(14f);
        statusText.setPadding(0, 0, 0, 24);

        roomInput = new EditText(this);
        roomInput.setHint("Room ID (e.g. demo1234)");
        roomInput.setText("demo1234");
        roomInput.setSingleLine(true);

        Button startBtn = new Button(this);
        startBtn.setText("1. Auto Setup + Entire Screen Cast");
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                chainInProgress = false;
                startChainedSetup();
            }
        });

        Button openWebBtn = new Button(this);
        openWebBtn.setText("2. Open Web PWA (Sender)");
        openWebBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSenderPwa();
            }
        });

        Button stopBtn = new Button(this);
        stopBtn.setText("Stop Bridge");
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopService(new Intent(MainActivity.this, BridgeService.class));
                refreshStatus();
            }
        });

        layout.addView(statusText);
        layout.addView(roomInput);
        layout.addView(startBtn);
        layout.addView(openWebBtn);
        layout.addView(stopBtn);
        setContentView(layout);

        handleIncomingIntent(getIntent());
        refreshStatus();

        // Automatically start chained permission onboarding on launch if not yet active
        if (!BridgeService.isProjectionActive() && !chainInProgress) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && !BridgeService.isProjectionActive() && !chainInProgress) {
                        startChainedSetup();
                    }
                }
            }, 350);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data != null && roomInput != null) {
            launchedFromWeb = true;
            String room = data.getQueryParameter("room");
            if (room != null && !room.trim().isEmpty()) {
                roomInput.setText(room.trim());
            }
            String pwa = data.getQueryParameter("pwa");
            if (pwa != null && (pwa.startsWith("https://") || pwa.startsWith("http://"))) {
                customPwaBase = pwa;
            }
            if ("1".equals(data.getQueryParameter("autostart")) && !BridgeService.isProjectionActive()) {
                startChainedSetup();
            }
        }
    }

    private boolean isBatteryOptimizationIgnored() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true;
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void refreshStatus() {
        boolean projOn = BridgeService.isProjectionActive();
        boolean svcOn = BridgeService.isServiceRunning();
        boolean callGranted = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED;
        boolean batExempt = isBatteryOptimizationIgnored();
        if (statusText != null) {
            statusText.setText("UssdCast Bridge (Background USSD + Adaptive Cast)\n"
                    + "Screen Cast: " + (projOn ? "BACKGROUND ACTIVE" : "NEEDS START NOW") + "\n"
                    + "USSD Service: " + (svcOn ? "RUNNING IN BACKGROUND" : "STOPPED") + "\n"
                    + "Direct USSD (CALL_PHONE): " + (callGranted ? "PERMANENTLY GRANTED" : "NEEDS ALLOW") + "\n"
                    + "Battery Unrestricted: " + (batExempt ? "PERMANENTLY EXEMPT" : "NEEDS ALLOW"));
        }
    }

    private void openSenderPwa() {
        String room = roomInput.getText().toString().trim();
        if (room.isEmpty()) room = "demo1234";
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
        boolean needNotif = Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED;

        if (needCall || needNotif) {
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{
                        Manifest.permission.CALL_PHONE,
                        "android.permission.POST_NOTIFICATIONS"
                }, REQ_PERMISSIONS);
            } else {
                requestPermissions(new String[]{Manifest.permission.CALL_PHONE}, REQ_PERMISSIONS);
            }
            return;
        }
        advanceToBatteryOrProjection();
    }

    private void advanceToBatteryOrProjection() {
        if (!isBatteryOptimizationIgnored() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Intent batIntent = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                batIntent.setData(Uri.parse("package:" + getPackageName()));
                startActivityForResult(batIntent, REQ_BATTERY_OPT);
                return;
            } catch (Throwable ignored) {
                // Fallback directly to MediaProjection if device blocks direct battery prompt
            }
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
        refreshStatus();
        if (launchedFromWeb) {
            moveTaskToBack(true);
            finish();
        } else {
            openSenderPwa();
            moveTaskToBack(true);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            refreshStatus();
            advanceToBatteryOrProjection();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_BATTERY_OPT) {
            refreshStatus();
            launchMediaProjectionPrompt();
            return;
        }
        if (requestCode == REQ_MEDIA_PROJECTION) {
            chainInProgress = false;
            if (resultCode == RESULT_OK && data != null) {
                Intent svc = new Intent(this, BridgeService.class);
                svc.putExtra("resultCode", resultCode);
                svc.putExtra("data", data);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
                finishOnboardingAndMoveBackground();
            } else if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                // Start USSD-only background service even if screen cast prompt was canceled
                Intent svc = new Intent(this, BridgeService.class);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(svc);
                } else {
                    startService(svc);
                }
                refreshStatus();
            } else {
                refreshStatus();
            }
        }
    }

    public static class BridgeService extends Service {
        private static final String CHANNEL_ID = "ussdcast_bridge_channel";
        private static final int PORT = 8765;

        private static volatile boolean serviceRunning = false;
        private static volatile boolean projectionActive = false;

        private volatile boolean running = false;
        private volatile byte[] latestJpeg = null;
        private volatile int targetMaxWidth = 540;
        private volatile int targetQuality = 55;
        private volatile long lastEncodeMs = 0L;
        private volatile int lastEncodedWidth = 0;
        private volatile int lastEncodedQuality = 0;

        public static boolean isProjectionActive() {
            return projectionActive;
        }

        public static boolean isServiceRunning() {
            return serviceRunning;
        }

        private ServerSocket serverSocket;
        private MediaProjection mediaProjection;
        private VirtualDisplay virtualDisplay;
        private ImageReader imageReader;
        private Handler mainHandler;
        private PowerManager.WakeLock wakeLock;

        @Override
        public void onCreate() {
            super.onCreate();
            mainHandler = new Handler(Looper.getMainLooper());
            createNotificationChannel();
        }

        @Override
        public int onStartCommand(Intent intent, int flags, int startId) {
            serviceRunning = true;
            Notification notification = buildNotification();
            startForeground(101, notification);
            acquireWakeLock();

            if (intent != null && (mediaProjection == null || !projectionActive)) {
                int resultCode = intent.getIntExtra("resultCode", Activity.RESULT_CANCELED);
                Intent data = (Intent) intent.getParcelableExtra("data");
                if (resultCode == Activity.RESULT_OK && data != null) {
                    startProjection(resultCode, data);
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
            return START_STICKY;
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
                        if (!settingsChanged && (now - lastEncodeMs) < 75L) {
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
                    String json = "{\"ok\":true,\"projection\":" + (mediaProjection != null)
                            + ",\"callPhone\":" + callOk
                            + ",\"batteryIgnored\":" + batOk
                            + ",\"accessibility\":false"
                            + ",\"manufacturer\":\"" + safeJson(Build.MANUFACTURER) + "\""
                            + ",\"model\":\"" + safeJson(Build.MODEL) + "\""
                            + ",\"androidVersion\":\"" + safeJson(Build.VERSION.RELEASE) + "\"}";
                    writeText(out, 200, "application/json", json);
                } else if (path.startsWith("/frame.jpg")) {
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
                    Intent home = new Intent(Intent.ACTION_MAIN);
                    home.addCategory(Intent.CATEGORY_HOME);
                    home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(home);
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/settings")) {
                    Intent settingsIntent = new Intent(Settings.ACTION_SETTINGS);
                    settingsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(settingsIntent);
                    } catch (Throwable ignored) {}
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/accessibility")) {
                    Intent a11y = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                    a11y.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(a11y);
                    } catch (Throwable ignored) {}
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/app-settings")) {
                    Intent appInfo = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    appInfo.setData(Uri.parse("package:" + getPackageName()));
                    appInfo.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        startActivity(appInfo);
                    } catch (Throwable ignored) {}
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/messages")) {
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
                    writeText(out, 200, "application/json", "{\"ok\":true}");
                } else if (path.startsWith("/ussd")) {
                    String code = extractQueryParam(path, "code");
                    String result = executeUssdBlocking(code);
                    writeText(out, 200, "text/plain", result);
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
            final String[] responseHolder = new String[]{"USSD request timed out (20s)"};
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
                                : "code " + failureCode;
                        responseHolder[0] = "USSD failed (" + reason + ")";
                        latch.countDown();
                    }
                }, mainHandler);
                latch.await(20, TimeUnit.SECONDS);
            } catch (SecurityException se) {
                return "CALL_PHONE permission not granted";
            } catch (Throwable t) {
                return "Error: " + t.getMessage();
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
                    .setContentText("Background USSD + Adaptive Cast Ready")
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setOngoing(true)
                    .build();
        }

        @Override
        public void onDestroy() {
            running = false;
            serviceRunning = false;
            projectionActive = false;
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
