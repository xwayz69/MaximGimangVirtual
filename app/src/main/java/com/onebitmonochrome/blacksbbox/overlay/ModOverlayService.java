package com.onebitmonochrome.blacksbbox.overlay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import com.onebitmonochrome.blacksbbox.data.ModCatalog;
import com.onebitmonochrome.blacksbbox.data.ModInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ModOverlayService extends Service {

    public static final String EXTRA_PKG = "pkg";

    private static final String CHANNEL_ID = "maxim_mod_overlay_channel";
    private static final int BRIDGE_PORT = 27052;

    private WindowManager wm;
    private EspCanvasView espView;
    private WindowManager.LayoutParams espParams;
    private boolean espFullScreen = false;
    private volatile float currentFov = 0f;
    private volatile boolean hasEspEntities = false;

    private View menuRoot;
    private WindowManager.LayoutParams menuParams;
    private LinearLayout featureMenuContainer;
    private LinearLayout lootListContainer;
    private TextView lootCountTv;
    private TextView titleTv;
    private TextView logView;
    private ScrollView logScroll;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final StringBuilder logBuffer = new StringBuilder();
    private final Map<String, String> configMap = new LinkedHashMap<>();

    private String targetPkg = "";
    private ServerSocket bridgeServer;
    private volatile OutputStream directClientOut = null;
    private volatile boolean running = true;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        startForegroundNotification();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        initEspOverlay();
        initFloatingMenu();
        startBridgeServer();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String pkg = intent.getStringExtra(EXTRA_PKG);
            if (pkg != null && !pkg.isEmpty()) {
                targetPkg = pkg;
            }
        }
        loadPresetForPackage(targetPkg);
        saveConfigToFile();
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    File diag = new File(getFilesDir(), "mods/last_load.txt");
                    if (diag.isFile()) {
                        String text = new String(java.nio.file.Files.readAllBytes(diag.toPath()), StandardCharsets.UTF_8).trim();
                        if (!text.isEmpty()) appendLog(text);
                    }
                } catch (Exception ignored) {}
            }
        }, 3500);
        return START_STICKY;
    }

    private void startForegroundNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "Maxim Mod Overlay",
                    NotificationManager.IMPORTANCE_LOW
            );
            if (nm != null) nm.createNotificationChannel(ch);
        }
        Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        Notification n = nb.setContentTitle("Maxim Mod Overlay Active")
                .setContentText("Bridge 127.0.0.1:" + BRIDGE_PORT)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(101, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(101, n);
        }
    }

    private int overlayWindowType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private void initEspOverlay() {
        espView = new EspCanvasView(this);
        espParams = new WindowManager.LayoutParams(
                1, 1,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
        );
        espParams.gravity = Gravity.TOP | Gravity.START;
        wm.addView(espView, espParams);
    }

    private void updateEspWindowBounds(final boolean fullScreen) {
        if (espFullScreen == fullScreen || espView == null || espParams == null) return;
        espFullScreen = fullScreen;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (espView == null || wm == null) return;
                espParams.width = fullScreen ? WindowManager.LayoutParams.MATCH_PARENT : 1;
                espParams.height = fullScreen ? WindowManager.LayoutParams.MATCH_PARENT : 1;
                try { wm.updateViewLayout(espView, espParams); } catch (Exception ignored) {}
            }
        });
    }

    private void initFloatingMenu() {
        final FrameLayout root = new FrameLayout(this);

        final TextView toggleBtn = new TextView(this);
        toggleBtn.setText("MOD");
        toggleBtn.setTextColor(Color.WHITE);
        toggleBtn.setTextSize(12);
        toggleBtn.setTypeface(Typeface.DEFAULT_BOLD);
        toggleBtn.setGravity(Gravity.CENTER);
        toggleBtn.setPadding(dp(12), dp(8), dp(12), dp(8));
        toggleBtn.setBackground(roundedBg(0xE62D7FF9, 0xFF60A5FA, 20));

        final LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(10), dp(10), dp(10), dp(10));
        panel.setBackground(roundedBg(0xEB0D1117, 0xFF2D7FF9, 12));
        panel.setVisibility(View.GONE);

        titleTv = new TextView(this);
        titleTv.setText("Maxim Mod Menu");
        titleTv.setTextColor(Color.parseColor("#60A5FA"));
        titleTv.setTextSize(14);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        panel.addView(titleTv);

        // Tabs: ESP | Fitur | TP & Loot | Log
        LinearLayout tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        tabBar.setPadding(0, dp(6), 0, dp(6));

        final LinearLayout tabEsp = new LinearLayout(this);
        tabEsp.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout tabFeat = new LinearLayout(this);
        tabFeat.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout tabTp = new LinearLayout(this);
        tabTp.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout tabLog = new LinearLayout(this);
        tabLog.setOrientation(LinearLayout.VERTICAL);

        String[] tabNames = new String[]{"ESP", "Fitur", "TP & Loot", "Log"};
        final LinearLayout[] tabContents = new LinearLayout[]{tabEsp, tabFeat, tabTp, tabLog};
        final Button[] tabBtns = new Button[4];

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Button tb = new Button(this);
            tb.setText(tabNames[i]);
            tb.setTextSize(10);
            tb.setTextColor(Color.WHITE);
            tb.setAllCaps(false);
            tb.setPadding(dp(4), 0, dp(4), 0);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(32), 1f);
            if (i < 3) tlp.rightMargin = dp(4);
            tb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (int j = 0; j < 4; j++) {
                        tabContents[j].setVisibility(j == idx ? View.VISIBLE : View.GONE);
                        tabBtns[j].setBackground(roundedBg(j == idx ? 0xFF2D7FF9 : 0xFF1E293B, 0, 6));
                    }
                }
            });
            tabBtns[i] = tb;
            tabBar.addView(tb, tlp);
        }
        panel.addView(tabBar);

        // Tab 1: ESP
        Switch espSwitch = new Switch(this);
        espSwitch.setText("ESP WorldToScreen  ");
        espSwitch.setTextColor(Color.WHITE);
        espSwitch.setChecked(true);
        espSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean isChecked) {
                if (espView != null) espView.setEspEnabled(isChecked);
            }
        });
        tabEsp.addView(espSwitch);

        Switch lineSwitch = new Switch(this);
        lineSwitch.setText("ESP Snaplines  ");
        lineSwitch.setTextColor(Color.WHITE);
        lineSwitch.setChecked(true);
        lineSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean isChecked) {
                if (espView != null) espView.setSnaplinesEnabled(isChecked);
            }
        });
        tabEsp.addView(lineSwitch);

        Switch skelSwitch = new Switch(this);
        skelSwitch.setText("ESP Skeleton  ");
        skelSwitch.setTextColor(Color.WHITE);
        skelSwitch.setChecked(true);
        skelSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean isChecked) {
                if (espView != null) espView.setSkeletonEnabled(isChecked);
            }
        });
        tabEsp.addView(skelSwitch);
        panel.addView(tabEsp);

        // Tab 2: Fitur
        ScrollView featScroll = new ScrollView(this);
        featureMenuContainer = new LinearLayout(this);
        featureMenuContainer.setOrientation(LinearLayout.VERTICAL);
        featScroll.addView(featureMenuContainer);
        tabFeat.addView(featScroll, new LinearLayout.LayoutParams(dp(260), dp(190)));
        tabFeat.setVisibility(View.GONE);
        panel.addView(tabFeat);

        // Tab 3: TP & Loot
        LinearLayout tpRow = new LinearLayout(this);
        tpRow.setOrientation(LinearLayout.HORIZONTAL);
        tpRow.setPadding(0, dp(2), 0, dp(6));
        tpRow.addView(actionBtn("TP Maju", 0xFF0F766E, "CMD:TP_FORWARD"), weightLp(4));
        tpRow.addView(actionBtn("TP Target", 0xFFB45309, "CMD:TP_TARGET"), weightLp(4));
        tpRow.addView(actionBtn("TP Loot", 0xFF1D4ED8, "CMD:TP_LOOT"), weightLp(0));
        tabTp.addView(tpRow);

        lootCountTv = new TextView(this);
        lootCountTv.setText("Loot Box (0) - Klik untuk TP:");
        lootCountTv.setTextColor(Color.parseColor("#FBBF24"));
        lootCountTv.setTextSize(11);
        lootCountTv.setPadding(0, 0, 0, dp(4));
        tabTp.addView(lootCountTv);

        ScrollView lootScroll = new ScrollView(this);
        lootListContainer = new LinearLayout(this);
        lootListContainer.setOrientation(LinearLayout.VERTICAL);
        lootScroll.addView(lootListContainer);
        tabTp.addView(lootScroll, new LinearLayout.LayoutParams(dp(260), dp(150)));
        tabTp.setVisibility(View.GONE);
        panel.addView(tabTp);

        // Tab 4: Log
        logScroll = new ScrollView(this);
        logView = new TextView(this);
        logView.setTextColor(Color.parseColor("#A7F3D0"));
        logView.setTextSize(10);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setText("[Overlay] Ready on 127.0.0.1:" + BRIDGE_PORT + "\n");
        logScroll.setBackground(roundedBg(0xFF020617, 0xFF1E293B, 6));
        logScroll.setPadding(dp(6), dp(6), dp(6), dp(6));
        logScroll.addView(logView);
        tabLog.addView(logScroll, new LinearLayout.LayoutParams(dp(260), dp(190)));
        tabLog.setVisibility(View.GONE);
        panel.addView(tabLog);

        tabBtns[1].performClick(); // Default to Fitur tab

        // Bottom buttons
        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, dp(8), 0, 0);

        Button applyBtn = new Button(this);
        applyBtn.setText("Apply");
        applyBtn.setTextColor(Color.WHITE);
        applyBtn.setTextSize(11);
        applyBtn.setAllCaps(false);
        applyBtn.setBackground(roundedBg(0xFF2D7FF9, 0, 6));
        applyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveConfigToFile();
                pushConfigToNative();
                appendLog("[Overlay] Config applied (" + configMap.size() + " keys)");
            }
        });

        Button hideBtn = new Button(this);
        hideBtn.setText("Minimize");
        hideBtn.setTextColor(Color.WHITE);
        hideBtn.setTextSize(11);
        hideBtn.setAllCaps(false);
        hideBtn.setBackground(roundedBg(0xFF334155, 0, 6));
        hideBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                panel.setVisibility(View.GONE);
                toggleBtn.setVisibility(View.VISIBLE);
            }
        });

        Button closeBtn = new Button(this);
        closeBtn.setText("Close");
        closeBtn.setTextColor(Color.WHITE);
        closeBtn.setTextSize(11);
        closeBtn.setAllCaps(false);
        closeBtn.setBackground(roundedBg(0xFFDC2626, 0, 6));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopSelf();
            }
        });

        btnRow.addView(applyBtn, weightLp(4));
        btnRow.addView(hideBtn, weightLp(4));
        btnRow.addView(closeBtn, weightLp(0));
        panel.addView(btnRow);

        root.addView(toggleBtn);
        root.addView(panel);

        menuParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayWindowType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
        );
        menuParams.gravity = Gravity.TOP | Gravity.START;
        menuParams.x = dp(16);
        menuParams.y = dp(110);

        toggleBtn.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float touchX, touchY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = menuParams.x;
                        startY = menuParams.y;
                        touchX = event.getRawX();
                        touchY = event.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - touchX;
                        float dy = event.getRawY() - touchY;
                        if (Math.abs(dx) > 8 || Math.abs(dy) > 8) moved = true;
                        menuParams.x = startX + (int) dx;
                        menuParams.y = startY + (int) dy;
                        try { wm.updateViewLayout(root, menuParams); } catch (Exception ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            toggleBtn.setVisibility(View.GONE);
                            panel.setVisibility(View.VISIBLE);
                        }
                        return true;
                }
                return false;
            }
        });

        menuRoot = root;
        wm.addView(menuRoot, menuParams);
    }

    private LinearLayout.LayoutParams weightLp(int rightDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1f);
        if (rightDp > 0) lp.rightMargin = dp(4);
        return lp;
    }

    private Button actionBtn(String text, int bg, final String cmd) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(10);
        b.setAllCaps(false);
        b.setBackground(roundedBg(bg, 0, 6));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                sendCommand(cmd);
            }
        });
        return b;
    }

    private void loadPresetForPackage(String pkg) {
        configMap.clear();
        String p = pkg == null ? "" : pkg.toLowerCase(Locale.ROOT);
        if (p.contains("gridpunk")) {
            configMap.put("ESP_OVERLAY", "true");
            configMap.put("ESP_PLAYER", "true");
            configMap.put("ESP_SKIP_TEAM", "true");
            configMap.put("ESP_MAX_DISTANCE", "120.0");
            configMap.put("AIM_ASSIST", "true");
            configMap.put("AIM_FOV", "0.30");
            configMap.put("AIM_MAX_DIST", "45.0");
            configMap.put("FIRE_SPEED", "true");
            configMap.put("FIRE_MULT", "2.0");
            configMap.put("MULTIPLE_DMG", "true");
            configMap.put("DAMAGE_MULT", "2.0");
            configMap.put("SKIP_ADS", "true");
            configMap.put("ANTI_REPORT", "true");
            configMap.put("UNLI_ENERGY", "true");
            configMap.put("UNLI_KEY_CASH", "true");
        } else if (p.contains("herostrike")) {
            configMap.put("ESP_OVERLAY", "true");
            configMap.put("ESP_PLAYER", "true");
            configMap.put("ESP_SKIP_TEAM", "true");
            configMap.put("ESP_MAX_DISTANCE", "120.0");
            configMap.put("AIM_ASSIST", "true");
            configMap.put("AIM_FOV", "0.45");
            configMap.put("CAM_FOV", "75.0");
            configMap.put("FIRE_SPEED", "true");
            configMap.put("FIRE_MULT", "2.0");
            configMap.put("MULTIPLE_DMG", "true");
            configMap.put("DAMAGE_MULT", "2.0");
            configMap.put("FAST_RELOAD", "true");
            configMap.put("RELOAD_MULT", "3.0");
            configMap.put("SKIP_ADS", "true");
            configMap.put("ANTI_REPORT", "true");
        } else if (p.contains("mechlegion")) {
            configMap.put("ESP_OVERLAY", "true");
            configMap.put("ESP_PLAYER", "true");
            configMap.put("ESP_SKIP_TEAM", "true");
            configMap.put("ESP_MAX_DISTANCE", "200.0");
            configMap.put("AIM_ASSIST", "true");
            configMap.put("AIM_FOV", "0.30");
            configMap.put("FIRE_SPEED", "true");
            configMap.put("FIRE_MULT", "2.0");
            configMap.put("FAST_RELOAD", "true");
            configMap.put("RELOAD_MULT", "3.0");
            configMap.put("MULTIPLE_DMG", "true");
            configMap.put("DAMAGE_MULT", "2.0");
            configMap.put("SKIP_ADS", "true");
            configMap.put("ANTI_REPORT", "true");
            configMap.put("NO_SPEND_CASH", "true");
        } else if (p.contains("survival") || p.contains("cos")) {
            configMap.put("ESP_OVERLAY", "true");
            configMap.put("ESP_MAX_DISTANCE", "120.0");
            configMap.put("FAST_GATHER", "true");
            configMap.put("FAST_LOOT", "true");
            configMap.put("MULTIPLE_DMG", "true");
            configMap.put("DAMAGE_MULT", "5.0");
            configMap.put("INF_STAMINA", "true");
            configMap.put("INF_DURABLE", "true");
            configMap.put("GOD_MODE", "false");
            configMap.put("SKIP_ADS", "true");
        } else if (p.contains("lonsea")) {
            configMap.put("ESP_OVERLAY", "true");
            configMap.put("ESP_MONSTER", "true");
            configMap.put("ESP_CHEST", "true");
            configMap.put("MULTIPLE_DMG", "true");
            configMap.put("DAMAGE_MULT", "5.0");
            configMap.put("SKIP_CUTSCENE", "true");
            configMap.put("SKIP_DIALOG", "true");
            configMap.put("SKIP_ADS", "true");
        } else if (p.contains("luvplace")) {
            configMap.put("AUTO_FILL", "true");
            configMap.put("ALWAYS_PERFECT", "true");
            configMap.put("NO_REVERSE", "true");
            configMap.put("ALWAYS_FEVER", "true");
            configMap.put("AUTO_STAGE", "false");
        } else if (p.contains("guardians")) {
            configMap.put("ESP_OVERLAY", "true");
            configMap.put("ESP_MAX_DISTANCE", "150.0");
            configMap.put("MULTIPLE_DMG", "true");
            configMap.put("DAMAGE_MULT", "5.0");
        } else {
            configMap.put("ESP_OVERLAY", "true");
            configMap.put("AIM_ASSIST", "true");
            configMap.put("MULTIPLE_DMG", "false");
            configMap.put("DAMAGE_MULT", "2.0");
            configMap.put("SKIP_ADS", "true");
        }

        final ModInfo info = ModCatalog.INSTANCE.find(pkg == null ? "" : pkg);
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (titleTv != null) {
                    String name = info != null ? info.getName() : (targetPkg.isEmpty() ? "Maxim Mod" : targetPkg);
                    titleTv.setText(name + " • Overlay");
                }
                rebuildFeatureMenu();
            }
        });
    }

    private void rebuildFeatureMenu() {
        if (featureMenuContainer == null) return;
        featureMenuContainer.removeAllViews();

        for (final Map.Entry<String, String> entry : configMap.entrySet()) {
            final String key = entry.getKey();
            final String val = entry.getValue();
            if ("true".equals(val) || "false".equals(val)) {
                Switch sw = new Switch(this);
                sw.setText(key + "  ");
                sw.setTextColor(Color.WHITE);
                sw.setTextSize(12);
                sw.setChecked("true".equals(val));
                sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton b, boolean isChecked) {
                        configMap.put(key, isChecked ? "true" : "false");
                        if ("ESP_OVERLAY".equals(key) && espView != null) {
                            espView.setEspEnabled(isChecked);
                        }
                        saveConfigToFile();
                        sendCommand("CFG:" + key + "=" + (isChecked ? "true" : "false"));
                    }
                });
                featureMenuContainer.addView(sw);
            } else {
                float num = 1f;
                try { num = Float.parseFloat(val); } catch (Exception ignored) {}
                final TextView lbl = new TextView(this);
                lbl.setText(key + ": " + val);
                lbl.setTextColor(Color.parseColor("#93C5FD"));
                lbl.setTextSize(11);
                featureMenuContainer.addView(lbl);

                final SeekBar sb = new SeekBar(this);
                final boolean isFov = key.contains("FOV") && num <= 2.0f;
                final boolean isDist = key.contains("DIST");
                final int max = isFov ? 100 : (isDist ? 300 : 100);
                sb.setMax(max);
                int prog = isFov ? Math.round(num * 100f) : (isDist ? Math.round(num) : Math.round(num * 10f));
                sb.setProgress(Math.max(0, Math.min(max, prog)));
                sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                    @Override
                    public void onProgressChanged(SeekBar seekBar, int p, boolean fromUser) {
                        float out = isFov ? (p / 100f) : (isDist ? (float) p : (p / 10f));
                        String formatted = String.format(Locale.US, isDist ? "%.0f" : "%.2f", out);
                        lbl.setText(key + ": " + formatted);
                        configMap.put(key, formatted);
                        if (fromUser) {
                            sendCommand("CFG:" + key + "=" + formatted);
                        }
                    }

                    @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                    @Override public void onStopTrackingTouch(SeekBar seekBar) { saveConfigToFile(); }
                });
                featureMenuContainer.addView(sb);
            }
        }
    }

    private void saveConfigToFile() {
        try {
            JSONObject obj = new JSONObject();
            obj.put("package", targetPkg);
            for (Map.Entry<String, String> e : configMap.entrySet()) {
                obj.put(e.getKey(), e.getValue());
            }
            File f = new File(getFilesDir(), "active_overlay_cfg.json");
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(obj.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {}
    }

    private void pushConfigToNative() {
        try {
            JSONObject obj = new JSONObject();
            for (Map.Entry<String, String> e : configMap.entrySet()) {
                obj.put(e.getKey(), e.getValue());
            }
            sendCommand("CFG_JSON:" + obj.toString());
        } catch (Exception ignored) {}
    }

    private void startBridgeServer() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                while (running) {
                    try {
                        bridgeServer = new ServerSocket();
                        bridgeServer.setReuseAddress(true);
                        bridgeServer.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), BRIDGE_PORT), 16);
                        appendLog("[Bridge] Listening 127.0.0.1:" + BRIDGE_PORT);
                        while (running) {
                            final Socket client = bridgeServer.accept();
                            new Thread(new Runnable() {
                                @Override
                                public void run() {
                                    handleBridgeClient(client);
                                }
                            }).start();
                        }
                    } catch (Exception e) {
                        try { if (bridgeServer != null) bridgeServer.close(); } catch (Exception ignored) {}
                        try { Thread.sleep(2000); } catch (InterruptedException ignored) {}
                    }
                }
            }
        }).start();
    }

    private void handleBridgeClient(Socket client) {
        try {
            directClientOut = client.getOutputStream();
            appendLog("[Bridge] Native client connected");
            pushConfigToNative();
            BufferedReader br = new BufferedReader(new InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8));
            String line;
            while (running && (line = br.readLine()) != null) {
                dispatchBridgeLine(line);
            }
        } catch (Exception ignored) {
        } finally {
            try { client.close(); } catch (Exception ignored) {}
        }
    }

    private void sendCommand(final String cmd) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    OutputStream out = directClientOut;
                    if (out == null) return;
                    synchronized (out) {
                        out.write((cmd + "\n").getBytes(StandardCharsets.UTF_8));
                        out.flush();
                    }
                } catch (Exception ignored) {}
            }
        }).start();
    }

    private void dispatchBridgeLine(String line) {
        if (line == null) return;
        if (line.startsWith("ESP:")) {
            applyEspJson(line.substring(4));
        } else if (line.startsWith("LOOTS:")) {
            updateLootListUi(line.substring(6));
        } else if (line.startsWith("HUD:")) {
            if (espView != null) espView.setHudText(line.substring(4));
        } else if (line.startsWith("FOV:")) {
            try {
                float fv = Float.parseFloat(line.substring(4).trim());
                currentFov = fv;
                updateEspWindowBounds(hasEspEntities || fv > 0.005f);
                if (espView != null) espView.setFovRadius(fv);
            } catch (Exception ignored) {}
        } else if (line.startsWith("LOG:")) {
            appendLog(line.substring(4));
        }
    }

    private void applyEspJson(String jsonStr) {
        try {
            JSONArray arr = new JSONArray(jsonStr);
            hasEspEntities = arr.length() > 0;
            updateEspWindowBounds(hasEspEntities || currentFov > 0.005f);
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int vw = (espView != null && espView.getWidth() > 0) ? espView.getWidth() : dm.widthPixels;
            int vh = (espView != null && espView.getHeight() > dp(60)) ? espView.getHeight() : dm.heightPixels;
            List<EspCanvasView.EspEntity> list = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                boolean norm = o.optBoolean("norm", false);
                float x = (float) o.optDouble("x", 0) * (norm ? vw : 1f);
                float y = (float) o.optDouble("y", 0) * (norm ? vh : 1f);
                float w = (float) o.optDouble("w", norm ? 0.05 : 60) * (norm ? vw : 1f);
                float h = (float) o.optDouble("h", norm ? 0.10 : 90) * (norm ? vh : 1f);
                String label = o.optString("label", "");
                int color = Color.RED;
                try { color = Color.parseColor(o.optString("color", "#EF4444")); } catch (Exception ignored) {}
                float[] bones = null;
                JSONArray bonesArr = o.optJSONArray("bones");
                if (bonesArr != null && bonesArr.length() >= 4) {
                    bones = new float[bonesArr.length()];
                    for (int b = 0; b < bonesArr.length(); b++) {
                        bones[b] = (float) bonesArr.optDouble(b, 0) * (norm ? (b % 2 == 0 ? vw : vh) : 1f);
                    }
                }
                list.add(new EspCanvasView.EspEntity(x, y, w, h, label, color, bones));
            }
            if (espView != null) espView.setEntities(list);
        } catch (Exception ignored) {}
    }

    private void updateLootListUi(final String payload) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (lootListContainer == null) return;
                lootListContainer.removeAllViews();
                if (payload == null || payload.trim().isEmpty()) {
                    if (lootCountTv != null) lootCountTv.setText("Loot Box (0) - Klik untuk TP:");
                    return;
                }
                String[] entries = payload.split(";");
                int count = 0;
                for (String entry : entries) {
                    if (entry.isEmpty()) continue;
                    String[] p = entry.split("\\|");
                    if (p.length < 5) continue;
                    final String name = p[0], sx = p[1], sy = p[2], sz = p[3], dist = p[4];
                    count++;
                    Button b = new Button(ModOverlayService.this);
                    b.setText("[" + dist + "m] " + name);
                    b.setTextColor(Color.WHITE);
                    b.setTextSize(10);
                    b.setAllCaps(false);
                    b.setBackground(roundedBg(0xFF1E293B, 0xFF334155, 6));
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            sendCommand("CMD:TP_COORD:" + sx + "," + sy + "," + sz);
                        }
                    });
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(32));
                    lp.bottomMargin = dp(4);
                    lootListContainer.addView(b, lp);
                }
                if (lootCountTv != null) lootCountTv.setText("Loot Box (" + count + ") - Klik untuk TP:");
            }
        });
    }

    private void appendLog(final String msg) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (logView == null) return;
                if (logBuffer.length() > 4000) logBuffer.delete(0, 1500);
                logBuffer.append(msg).append('\n');
                logView.setText(logBuffer.toString());
                if (logScroll != null) {
                    logScroll.post(new Runnable() {
                        @Override public void run() { logScroll.fullScroll(View.FOCUS_DOWN); }
                    });
                }
            }
        });
    }

    private GradientDrawable roundedBg(int fill, int stroke, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        if (stroke != 0) gd.setStroke(dp(1), stroke);
        gd.setCornerRadius(dp(radiusDp));
        return gd;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onDestroy() {
        running = false;
        try { if (bridgeServer != null) bridgeServer.close(); } catch (Exception ignored) {}
        try { if (menuRoot != null && wm != null) wm.removeView(menuRoot); } catch (Exception ignored) {}
        try { if (espView != null && wm != null) wm.removeView(espView); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
