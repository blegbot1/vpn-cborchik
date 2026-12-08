package com.cyberportal.lite;

import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.cybportal.bs.NeonEdgeView;
import com.cybportal.bs.OrbitRingView;
import com.cybportal.bs.TrafficGraphView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

public class MainActivity extends Activity {

    public static final String ACTION_STATE = "com.cyberportal.lite.STATE";
    public static final String EXTRA_MSG = "msg";

    public static final String ACTION_STATS = "com.cyberportal.lite.STATS";
    public static final String EXTRA_RX = "rx";
    public static final String EXTRA_TX = "tx";
    public static final String EXTRA_PING = "ping";
    public static final String EXTRA_RX_TOTAL = "rx_total";
    public static final String EXTRA_TX_TOTAL = "tx_total";
    public static final String EXTRA_HS = "hs";
    public static final String EXTRA_PEER = "peer";

    private static final String PREFS = "cyberportal_lite";
    private static final String WARP_API = "http://201.58.186.122:3100/api/warp";
    private static final String SUBS_BASE = "https://warp-gen.cyb-portal.org/CP-";
    private static final int SUBS_MAX = 44;
    private static final int REQ_WARP_FILE = 91;

    private static final String[] WARP_COUNTRIES = {
            "DE", "US", "GB", "NL", "FR", "JP", "SG", "TR", "PL", "FI", "SE"
    };
    private static final String[] WARP_COUNTRY_NAMES = {
            "Германия", "США", "Британия", "Нидерланды", "Франция",
            "Япония", "Сингапур", "Турция", "Польша", "Финляндия", "Швеция"
    };

    private static final int TAB_VPN = 0;
    private static final int TAB_SERVERS = 1;
    private static final int TAB_WARP = 2;
    private static final int TAB_SETTINGS = 3;

    /* settings / configs */
    private EditText input;
    private ListView list;
    private TextView log;
    private final List<ConfigItem> items = new ArrayList<>();
    private ArrayAdapter<ConfigItem> adapter;
    private int selected = 0;

    /* nav */
    private LinearLayout[] screens;
    private LinearLayout[] navItems;
    private int currentTab = TAB_VPN;

    /* vpn screen */
    private LinearLayout vpnCard;
    private TextView statusText;
    private TextView connectionInstruction;
    private TextView actionPanelLabel;
    private TextView trafficStatsText;
    private TextView nodeText;
    private ImageView outerCircle;
    private ImageView middleCircle;
    private ImageView powerIcon;
    private OrbitRingView orbitRing;
    private NeonEdgeView neonEdge;
    private TrafficGraphView trafficGraph;
    private TextView brandTitle;

    /* анимации */
    private ValueAnimator ringPulse;
    private ValueAnimator statusPulse;
    private ValueAnimator brandGlow;
    private boolean ambientRunning;

    /* servers screen */
    private LinearLayout modeAutomatic;
    private LinearLayout modePerformance;
    private LinearLayout modeReliability;
    private LinearLayout modeWhitelist;
    private LinearLayout serverListContainer;
    private TextView selectedServerName;
    private TextView exitNodePing;

    /* warp screen */
    private ButtonLike btnGenWarp;
    private TextView warpStatus;
    private TextView warpConfigPreview;
    private ButtonLike btnConnectWarp;
    private ButtonLike btnWarpImport;
    private LinearLayout warpListContainer;
    private LinearLayout warpCountryRow;
    private String generatedWarpRaw = null;
    private String warpCountry = "random";
    private boolean warpMode = false;

    /* subscriptions */
    private TextView btnSubs;
    private TextView btnSubsAll;
    private TextView subsStatus;
    private LinearLayout subListContainer;

    private String selection = "auto";
    private final Map<String, Integer> countryCounts = new LinkedHashMap<>();
    private final Map<String, LinearLayout> countryRows = new LinkedHashMap<>();

    private int pendingAction = 0; // 0 none, 1 engine, 2 warp
    private String pendingSelection = "auto";
    private String pendingRaw = null;

    private boolean connecting = false;
    private String lastDetail = "";
    private String lastNode = "";

    /* статистика, приходит из сервисов */
    private long statRx = -1;
    private long statTx = -1;
    private long statPing = -1;
    private long statRxTotal = -1;
    private long statTxTotal = -1;

    /* телеметрия сессии */
    private TextView sessionState;
    private TextView sessionUptime;
    private TextView sessionChannel;
    private TextView sessionAvg;
    private TextView sessionRxTotal;
    private TextView sessionTxTotal;
    private TextView sessionPeak;
    private TextView sessionPeer;
    private long sessionStartMs = 0;
    private long peakRx = 0;
    private long peakTx = 0;
    private long lastHandshake = -1;
    private String lastPeer = "";

    private final Handler ui = new Handler(Looper.getMainLooper());

    /** Раз в секунду обновляет «часы» сессии и среднюю скорость. */
    private final Runnable sessionTicker = new Runnable() {
        @Override
        public void run() {
            updateSession();
            ui.postDelayed(this, 1000L);
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            if (ACTION_STATS.equals(intent.getAction())) {
                statRx = intent.getLongExtra(EXTRA_RX, -1);
                statTx = intent.getLongExtra(EXTRA_TX, -1);
                statPing = intent.getLongExtra(EXTRA_PING, -1);
                statRxTotal = intent.getLongExtra(EXTRA_RX_TOTAL, -1);
                statTxTotal = intent.getLongExtra(EXTRA_TX_TOTAL, -1);
                if (statRx > peakRx) peakRx = statRx;
                if (statTx > peakTx) peakTx = statTx;
                lastHandshake = intent.getLongExtra(EXTRA_HS, lastHandshake);
                String peer = intent.getStringExtra(EXTRA_PEER);
                if (peer != null && !peer.isEmpty()) lastPeer = peer;
                if (trafficGraph != null) trafficGraph.push(statRx, statTx);
                refreshStatus();
                return;
            }
            String msg = intent.getStringExtra(EXTRA_MSG);
            if (msg == null) return;
            lastDetail = msg;
            if (msg.startsWith("сервер:")) lastNode = msg.substring("сервер:".length()).trim();
            int pi = msg.indexOf("порт ");
            if (pi >= 0 && msg.contains("подключено")) {
                String tail = msg.substring(pi + 5).replaceAll("[^0-9].*$", "").trim();
                if (!tail.isEmpty()) lastPeer = "127.0.0.1:" + tail;
            }
            if (msg.contains("подключено") || msg.contains("отключено") || msg.startsWith("ошибка")) {
                connecting = false;
            }
            if (msg.startsWith("ошибка")) warpMode = false;
            appendLog(msg);
            refreshStatus();
        }
    };

    /* используем TextView как кнопку, чтобы не ловить артефакты Button-фона */
    private static final class ButtonLike {
        final TextView v;
        ButtonLike(TextView v) { this.v = v; }
        void setOnClickListener(View.OnClickListener l) { v.setOnClickListener(l); }
        void setEnabled(boolean e) { v.setEnabled(e); v.setAlpha(e ? 1f : 0.45f); }
        void setText(String s) { v.setText(s); }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Android 13+: без POST_NOTIFICATIONS уведомление со статистикой не показывается
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 90);
        }

        input = findViewById(R.id.input);
        list = findViewById(R.id.list);
        log = findViewById(R.id.log);

        vpnCard = findViewById(R.id.vpn_card);
        statusText = findViewById(R.id.status_text);
        connectionInstruction = findViewById(R.id.connection_instruction);
        actionPanelLabel = findViewById(R.id.action_panel_label);
        trafficStatsText = findViewById(R.id.traffic_stats_text);
        nodeText = findViewById(R.id.node_text);
        outerCircle = findViewById(R.id.outer_circle_background);
        middleCircle = findViewById(R.id.middle_circle_background);
        powerIcon = findViewById(R.id.power_icon);
        orbitRing = findViewById(R.id.orbit_ring);
        neonEdge = findViewById(R.id.neon_edge);
        trafficGraph = findViewById(R.id.traffic_graph);
        brandTitle = findViewById(R.id.brand_title);

        sessionState = findViewById(R.id.session_state);
        sessionUptime = findViewById(R.id.session_uptime);
        sessionChannel = findViewById(R.id.session_channel);
        sessionAvg = findViewById(R.id.session_avg);
        sessionRxTotal = findViewById(R.id.session_rx_total);
        sessionTxTotal = findViewById(R.id.session_tx_total);
        sessionPeak = findViewById(R.id.session_peak);
        sessionPeer = findViewById(R.id.session_peer);

        modeAutomatic = findViewById(R.id.mode_automatic);
        modePerformance = findViewById(R.id.mode_performance);
        modeReliability = findViewById(R.id.mode_reliability);
        modeWhitelist = findViewById(R.id.mode_whitelist);
        serverListContainer = findViewById(R.id.server_list_container);
        selectedServerName = findViewById(R.id.selected_server_name);
        exitNodePing = findViewById(R.id.exit_node_ping);

        btnGenWarp = new ButtonLike((TextView) findViewById(R.id.btn_gen_warp));
        warpStatus = findViewById(R.id.warp_status);
        warpConfigPreview = findViewById(R.id.warp_config_preview);
        btnConnectWarp = new ButtonLike((TextView) findViewById(R.id.btn_connect_warp));
        btnWarpImport = new ButtonLike((TextView) findViewById(R.id.btn_warp_import));
        warpListContainer = findViewById(R.id.warp_list_container);
        warpCountryRow = findViewById(R.id.warp_country_row);

        btnSubs = findViewById(R.id.btn_subs);
        btnSubsAll = findViewById(R.id.btn_subs_all);
        subsStatus = findViewById(R.id.subs_status);
        subListContainer = findViewById(R.id.sub_list_container);

        screens = new LinearLayout[]{
                findViewById(R.id.screen_vpn),
                findViewById(R.id.screen_servers),
                findViewById(R.id.screen_warp),
                findViewById(R.id.screen_settings)
        };
        navItems = new LinearLayout[]{
                findViewById(R.id.nav_vpn),
                findViewById(R.id.nav_servers),
                findViewById(R.id.nav_warp),
                findViewById(R.id.nav_settings)
        };

        selection = getSharedPreferences(PREFS, MODE_PRIVATE).getString("server_selection", "auto");
        generatedWarpRaw = getSharedPreferences(PREFS, MODE_PRIVATE).getString("warp_raw", null);

        adapter = new ArrayAdapter<>(this, R.layout.row, items);
        list.setAdapter(adapter);
        list.setOnItemClickListener((p, v, pos, id) -> {
            selected = pos;
            refreshStatus();
        });

        findViewById(R.id.btn_paste).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence t = clip.getItemAt(0).coerceToText(this);
                    input.setText(t);
                }
            }
        });

        findViewById(R.id.btn_add).setOnClickListener(v -> addFromInput());
        findViewById(R.id.btn_sub).setOnClickListener(v -> subscriptionDialog());
        findViewById(R.id.btn_delete).setOnClickListener(v -> deleteSelected());

        findViewById(R.id.vpn_toggle).setOnClickListener(v -> {
            bouncePower();
            toggle();
        });
        findViewById(R.id.action_panel).setOnClickListener(v -> showTab(TAB_SERVERS));
        statusText.setOnClickListener(v -> showTab(TAB_SERVERS));

        navItems[TAB_VPN].setOnClickListener(v -> showTab(TAB_VPN));
        navItems[TAB_SERVERS].setOnClickListener(v -> showTab(TAB_SERVERS));
        navItems[TAB_WARP].setOnClickListener(v -> showTab(TAB_WARP));
        navItems[TAB_SETTINGS].setOnClickListener(v -> showTab(TAB_SETTINGS));

        setupServers();
        setupWarp();
        setupSubs();

        items.addAll(Store.load(this));
        if (items.isEmpty()) preloadDefaultWarp();
        adapter.notifyDataSetChanged();
        rebuildWarpList();
        renderSubsCache();
        showTab(TAB_VPN);
        startAmbientAnimations();
        startBrandGlow();
        refreshStatus();
        refreshWarpUi();
        selfTest();
        ui.postDelayed(sessionTicker, 1000L);

        IntentFilter filter = new IntentFilter(ACTION_STATE);
        filter.addAction(ACTION_STATS);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }

        handleIntent(getIntent());
        playBootAnimation();
    }

    /** Заставка запуска: boot-оверлей гаснет, интерфейс мягко проявляется. */
    private void playBootAnimation() {
        final View boot = findViewById(R.id.boot_overlay);
        final View root = findViewById(R.id.app_root);
        if (root != null) {
            root.setAlpha(0f);
            root.setScaleX(0.985f);
            root.setScaleY(0.985f);
        }
        if (boot != null) {
            boot.postDelayed(() -> boot.animate().alpha(0f).setDuration(460)
                    .setInterpolator(new AccelerateDecelerateInterpolator())
                    .withEndAction(() -> boot.setVisibility(View.GONE)).start(), 1780L);
        }
        if (root != null) {
            root.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setStartDelay(1000L).setDuration(620L)
                    .setInterpolator(new AccelerateDecelerateInterpolator()).start();
        }
    }

    /* ---------------- навигация ---------------- */

    private void showTab(int tab) {
        currentTab = tab;
        for (int i = 0; i < screens.length; i++) {
            screens[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
            navItems[i].setBackgroundResource(i == tab ? R.drawable.mode_tile_bg : R.drawable.bottom_nav_item_bg_land);
            tintNav(navItems[i], i == tab);
            navItems[i].animate().scaleX(i == tab ? 1.04f : 1f).scaleY(i == tab ? 1.04f : 1f)
                    .setDuration(220).start();
        }
        View shown = screens[tab];
        shown.setAlpha(0f);
        shown.setTranslationY(22f);
        shown.animate().alpha(1f).translationY(0f).setDuration(260)
                .setInterpolator(new AccelerateDecelerateInterpolator()).start();
        if (tab == TAB_SERVERS) refreshSelectionUi();
    }

    /* ---------------- анимации ---------------- */

    private void startAmbientAnimations() {
        if (ringPulse == null) {
            ringPulse = ValueAnimator.ofFloat(0f, 1f);
            ringPulse.setDuration(2100L);
            ringPulse.setRepeatCount(ValueAnimator.INFINITE);
            ringPulse.setRepeatMode(ValueAnimator.REVERSE);
            ringPulse.setInterpolator(new AccelerateDecelerateInterpolator());
            ringPulse.addUpdateListener(a -> {
                float f = (float) a.getAnimatedValue();
                float mid = 1f + 0.055f * f;
                if (middleCircle != null) {
                    middleCircle.setScaleX(mid);
                    middleCircle.setScaleY(mid);
                }
                if (outerCircle != null) {
                    float out = 1f + 0.02f * f;
                    outerCircle.setScaleX(out);
                    outerCircle.setScaleY(out);
                    outerCircle.setAlpha(0.58f + 0.42f * (1f - f));
                }
            });
        }
        if (statusPulse == null) {
            statusPulse = ValueAnimator.ofFloat(0f, 1f);
            statusPulse.setDuration(1150L);
            statusPulse.setRepeatCount(ValueAnimator.INFINITE);
            statusPulse.setRepeatMode(ValueAnimator.REVERSE);
            statusPulse.addUpdateListener(a -> {
                float f = (float) a.getAnimatedValue();
                if (statusText != null) statusText.setAlpha(0.6f + 0.4f * (1f - f));
            });
        }
    }

    private void startBrandGlow() {
        if (brandTitle == null || brandGlow != null) return;
        brandGlow = ValueAnimator.ofFloat(0f, 1f);
        brandGlow.setDuration(2600L);
        brandGlow.setRepeatCount(ValueAnimator.INFINITE);
        brandGlow.setInterpolator(new AccelerateDecelerateInterpolator());
        brandGlow.addUpdateListener(a -> {
            float f = (float) a.getAnimatedValue();
            float s = 0.5f + 0.5f * (float) Math.sin(f * 6.2832f);
            int glow = (int) (4f + 9f * s);
            int alpha = (int) (90 + 120 * s);
            brandTitle.setShadowLayer(glow, 0f, 0f, Color.argb(alpha, 75, 255, 216));
            float scale = 1f + 0.014f * s;
            brandTitle.setScaleX(scale);
            brandTitle.setScaleY(scale);
        });
        brandGlow.start();
    }

    private void setAmbient(boolean on) {        if (ambientRunning == on) return;
        ambientRunning = on;
        if (on) {
            if (ringPulse != null && !ringPulse.isStarted()) ringPulse.start();
            if (statusPulse != null && !statusPulse.isStarted()) statusPulse.start();
        } else {
            if (ringPulse != null) ringPulse.cancel();
            if (statusPulse != null) statusPulse.cancel();
            resetAmbientViews();
        }
    }

    private void resetAmbientViews() {
        if (middleCircle != null) {
            middleCircle.setScaleX(1f);
            middleCircle.setScaleY(1f);
        }
        if (outerCircle != null) {
            outerCircle.setScaleX(1f);
            outerCircle.setScaleY(1f);
            outerCircle.setAlpha(1f);
        }
        if (statusText != null) statusText.setAlpha(1f);
    }

    private void bouncePower() {
        View v = findViewById(R.id.vpn_toggle);
        if (v == null) return;
        v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90)
                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f)
                        .setDuration(260).setInterpolator(new OvershootInterpolator(3f)).start())
                .start();
    }

    private void tintNav(LinearLayout item, boolean active) {
        int accent = Color.parseColor("#FF4ECDC4");
        int dim = Color.parseColor("#FF8AA0B0");
        for (int i = 0; i < item.getChildCount(); i++) {
            View c = item.getChildAt(i);
            if (c instanceof ImageView) {
                ((ImageView) c).setColorFilter(active ? accent : dim, PorterDuff.Mode.SRC_IN);
            } else if (c instanceof TextView) {
                ((TextView) c).setTextColor(active ? accent : dim);
            }
        }
    }

    /* ---------------- сервера ---------------- */

    private void setupServers() {
        modeAutomatic.setOnClickListener(v -> selectServerAndConnect("auto"));
        modePerformance.setOnClickListener(v -> selectServerAndConnect("performance"));
        modeReliability.setOnClickListener(v -> selectServerAndConnect("reliability"));
        modeWhitelist.setOnClickListener(v -> selectServerAndConnect("whitelist-ru"));
        findViewById(R.id.btn_random_server).setOnClickListener(v -> {
            if (countryCounts.isEmpty()) {
                selectServerAndConnect("auto");
                return;
            }
            List<String> keys = new ArrayList<>(countryCounts.keySet());
            String pick = keys.get(new Random().nextInt(keys.size()));
            toast("случайный сервер: " + countryLabel(pick));
            selectServerAndConnect(pick);
        });
        buildCountryList();
        refreshSelectionUi();
    }

    private void selectServerAndConnect(String code) {
        selection = code;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("server_selection", code).apply();
        refreshSelectionUi();
        showTab(TAB_VPN);
        lastDetail = "";
        lastNode = "";
        boolean running = EngineVpnService.isRunning() || WarpTunnelService.isRunning();
        if (running) {
            stopAll();
            ui.postDelayed(() -> startEngine(selection), 500);
        } else {
            startEngine(selection);
        }
    }

    private void buildCountryList() {
        if (serverListContainer == null) return;
        try (InputStream in = getAssets().open("gfvpn.server.selection.json")) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            JSONObject root = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            JSONObject countries = root.optJSONObject("countries");
            if (countries == null) return;

            List<String> keys = new ArrayList<>();
            for (java.util.Iterator<String> it = countries.keys(); it.hasNext(); ) keys.add(it.next());
            final Locale ru = new Locale("ru");
            keys.sort((a, b) -> countryName(a, ru).compareToIgnoreCase(countryName(b, ru)));

            for (String key : keys) {
                int count = countries.optInt(key, 0);
                countryCounts.put(key, count);
                addCountryRow(key, count);
            }
        } catch (Throwable ignored) {
        }
    }

    private void addCountryRow(final String key, int count) {
        Context ctx = this;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setPadding(dp(12), dp(11), dp(12), dp(11));
        row.setBackgroundResource(R.drawable.mode_tile_bg);
        row.setClickable(true);
        row.setFocusable(true);

        TextView flag = new TextView(ctx);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(dp(36), dp(36));
        fp.setMarginEnd(dp(12));
        flag.setLayoutParams(fp);
        flag.setText(countryFlag(key));
        flag.setTextSize(24);
        flag.setGravity(Gravity.CENTER);
        row.addView(flag);

        TextView name = new TextView(ctx);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        name.setLayoutParams(np);
        name.setText(countryLabel(key));
        name.setTextColor(Color.parseColor("#E8F4F6"));
        name.setTextSize(15);
        name.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(name);

        TextView cnt = new TextView(ctx);
        cnt.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        cnt.setText(serverCount(count));
        cnt.setTextColor(Color.parseColor("#9EB8BE"));
        cnt.setTextSize(12);
        cnt.setTypeface(Typeface.MONOSPACE);
        cnt.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(cnt);

        row.setOnClickListener(v -> selectServerAndConnect(key));
        serverListContainer.addView(row);
        countryRows.put(key, row);

        View divider = new View(ctx);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        dlp.setMarginStart(dp(48));
        dlp.setMarginEnd(dp(12));
        divider.setLayoutParams(dlp);
        divider.setBackgroundColor(Color.parseColor("#1A2226"));
        serverListContainer.addView(divider);
    }

    private void refreshSelectionUi() {
        if (selectedServerName == null) return;
        modeAutomatic.setSelected("auto".equals(selection));
        modePerformance.setSelected("performance".equals(selection));
        modeReliability.setSelected("reliability".equals(selection));
        modeWhitelist.setSelected("whitelist-ru".equals(selection));

        for (Map.Entry<String, LinearLayout> e : countryRows.entrySet()) {
            e.getValue().setSelected(e.getKey().equals(selection));
        }
        selectedServerName.setText(selectionTitle());
        exitNodePing.setText("—");
    }

    private String selectionTitle() {
        switch (selection) {
            case "performance": return "Быстрее";
            case "reliability": return "Надёжно";
            case "whitelist-ru": return "Белый список";
            case "auto": return "Автоматически";
            default: return countryLabel(selection);
        }
    }

    private String countryLabel(String key) {
        String name = countryName(key, new Locale("ru"));
        if (isRelay(key)) name += " (релай)";
        return name;
    }

    private static String baseCode(String key) {
        if (key == null) return "";
        String up = key.toUpperCase(Locale.ROOT);
        if (up.equals("UK")) return "GB";
        if (up.length() == 3 && up.endsWith("0")) return up.substring(0, 2);
        return up;
    }

    private static boolean isRelay(String key) {
        return key != null && key.toUpperCase(Locale.ROOT).length() == 3 && key.toUpperCase(Locale.ROOT).endsWith("0");
    }

    private String countryName(String key, Locale locale) {
        String name = new Locale("", baseCode(key)).getDisplayCountry(locale);
        return name == null || name.isEmpty() ? baseCode(key) : name;
    }

    private String countryFlag(String key) {
        String base = baseCode(key);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < base.length(); i++) {
            sb.appendCodePoint(0x1F1E6 + (base.charAt(i) - 'A'));
        }
        return sb.toString();
    }

    private String serverCount(int n) {
        int mod10 = n % 10;
        int mod100 = n % 100;
        String word;
        if (mod10 == 1 && mod100 != 11) word = "сервер";
        else if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) word = "сервера";
        else word = "серверов";
        return n + " " + word;
    }

    /* ---------------- WARP ---------------- */

    private void setupWarp() {
        setupWarpCountries();
        btnGenWarp.setOnClickListener(v -> generateWarp());
        btnConnectWarp.setOnClickListener(v -> {
            if (generatedWarpRaw == null || generatedWarpRaw.trim().isEmpty()) {
                toast("сначала сгенерируй WARP или загрузи конфиг");
                return;
            }
            connectWarp(generatedWarpRaw);
        });
        btnWarpImport.setOnClickListener(v -> pickWarpFile());
    }

    /* ---- выбор страны для генерации WARP ---- */

    private void setupWarpCountries() {
        if (warpCountryRow == null) return;
        warpCountry = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString("warp_country", "random");
        warpCountryRow.removeAllViews();
        addWarpCountryChip("random", "🎲 РАЗНЫЕ");
        for (int i = 0; i < WARP_COUNTRIES.length; i++) {
            String code = WARP_COUNTRIES[i];
            addWarpCountryChip(code, countryFlag(code) + " " + WARP_COUNTRY_NAMES[i]);
        }
        refreshWarpCountryChips();
    }

    private void addWarpCountryChip(final String code, String label) {
        TextView chip = new TextView(this);
        chip.setText(label);
        chip.setTextSize(10);
        chip.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(10), dp(6), dp(10), dp(6));
        chip.setBackgroundResource(R.drawable.settings_dns_chip);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setTag(code);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(6));
        chip.setLayoutParams(lp);
        chip.setOnClickListener(v -> {
            warpCountry = code;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString("warp_country", code).apply();
            refreshWarpCountryChips();
        });
        warpCountryRow.addView(chip);
    }

    private void refreshWarpCountryChips() {
        if (warpCountryRow == null) return;
        for (int i = 0; i < warpCountryRow.getChildCount(); i++) {
            View v = warpCountryRow.getChildAt(i);
            if (!(v instanceof TextView)) continue;
            TextView chip = (TextView) v;
            boolean on = String.valueOf(chip.getTag()).equals(warpCountry);
            chip.setSelected(on);
            chip.setTextColor(Color.parseColor(on ? "#FF7CFFE2" : "#FF7A9098"));
        }
    }

    private static String warpCountryName(String code) {
        for (int i = 0; i < WARP_COUNTRIES.length; i++) {
            if (WARP_COUNTRIES[i].equals(code)) return WARP_COUNTRY_NAMES[i];
        }
        return code;
    }

    /** WARP/AWG-конфиг загружается только из файла — без ручного ввода. */
    private void pickWarpFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_WARP_FILE);
        } catch (Throwable t) {
            toast("нет файлового менеджера: " + t);
        }
    }

    private String readUriText(android.net.Uri uri) throws Exception {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("пустой файл");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /* ---- список сохранённых WARP ---- */

    private JSONArray warpEntries() {
        try {
            String s = getSharedPreferences(PREFS, MODE_PRIVATE).getString("warp_saved", "");
            if (s == null || s.isEmpty()) return new JSONArray();
            return new JSONArray(s);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void persistWarpEntries(JSONArray arr) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("warp_saved", arr.toString()).apply();
    }

    private void addWarpEntry(String raw, String name) {
        if (raw == null || raw.trim().isEmpty()) return;
        JSONArray arr = warpEntries();
        JSONArray next = new JSONArray();
        try {
            next.put(new JSONObject()
                    .put("name", name)
                    .put("raw", raw)
                    .put("ts", System.currentTimeMillis()));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (raw.equals(o.optString("raw"))) continue;
                next.put(o);
            }
        } catch (Exception ignored) {
        }
        persistWarpEntries(next);
        rebuildWarpList();
    }

    private void deleteWarpEntry(int index) {
        JSONArray arr = warpEntries();
        JSONObject victim = arr.optJSONObject(index);
        String removed = victim == null ? null : victim.optString("raw");
        JSONArray next = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            if (i == index) continue;
            JSONObject o = arr.optJSONObject(i);
            if (o != null) next.put(o);
        }
        persistWarpEntries(next);
        // удалили активный конфиг — переключаемся на первый из оставшихся
        if (removed != null && removed.equals(generatedWarpRaw)) {
            JSONObject first = next.optJSONObject(0);
            generatedWarpRaw = first == null ? null : first.optString("raw");
            saveWarp(generatedWarpRaw == null ? "" : generatedWarpRaw);
            if (warpStatus != null) {
                warpStatus.setText(generatedWarpRaw == null ? "ключ не сгенерирован" : "ключ готов ✓");
            }
            refreshWarpUi();
        }
        rebuildWarpList();
    }

    private void rebuildWarpList() {
        if (warpListContainer == null) return;
        warpListContainer.removeAllViews();
        JSONArray arr = warpEntries();
        if (arr.length() == 0) {
            TextView empty = new TextView(this);
            empty.setText("пока пусто — сгенерируй или загрузи конфиг");
            empty.setTextColor(Color.parseColor("#FF6A7278"));
            empty.setTextSize(11);
            empty.setTypeface(Typeface.MONOSPACE);
            empty.setPadding(0, dp(8), 0, dp(8));
            warpListContainer.addView(empty);
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            final int index = i;
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final String raw = o.optString("raw");
            String name = o.optString("name", "WARP");
            String ep = fieldValue(raw, "endpoint");
            String addr = fieldValue(raw, "address");

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            row.setBackgroundResource(R.drawable.mode_tile_bg);
            row.setClickable(true);
            row.setFocusable(true);

            TextView title = new TextView(this);
            title.setText(name);
            title.setTextColor(Color.parseColor("#FFE8F4F6"));
            title.setTextSize(13);
            title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(title);

            TextView sub = new TextView(this);
            sub.setText("address: " + (addr.isEmpty() ? "—" : addr) + "   endpoint: " + (ep.isEmpty() ? "—" : ep));
            sub.setTextColor(Color.parseColor("#FF7A9098"));
            sub.setTextSize(10);
            sub.setTypeface(Typeface.MONOSPACE);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(sub);

            row.setOnClickListener(v -> {
                generatedWarpRaw = raw;
                saveWarp(raw);
                refreshWarpUi();
                toast("подключаю выбранный WARP");
                connectWarp(raw);
            });
            row.setOnLongClickListener(v -> {
                new android.app.AlertDialog.Builder(this)
                        .setTitle("удалить WARP?")
                        .setMessage(name)
                        .setPositiveButton("удалить", (d, w) -> deleteWarpEntry(index))
                        .setNegativeButton("отмена", null)
                        .show();
                return true;
            });

            warpListContainer.addView(row);

            View divider = new View(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            dlp.setMarginStart(dp(10));
            dlp.setMarginEnd(dp(10));
            divider.setLayoutParams(dlp);
            divider.setBackgroundColor(Color.parseColor("#1A2226"));
            warpListContainer.addView(divider);
        }
    }

    private static String fieldValue(String ini, String key) {
        if (ini == null) return "";
        for (String line : ini.split("\r?\n")) {
            String t = line.trim();
            int eq = t.indexOf('=');
            if (eq < 0) continue;
            if (t.substring(0, eq).trim().equalsIgnoreCase(key)) {
                return t.substring(eq + 1).trim();
            }
        }
        return "";
    }

    private static String warpEntryName(String raw) {
        String addr = fieldValue(raw, "address");
        String ep = fieldValue(raw, "endpoint");
        String label = "WARP";
        if (!addr.isEmpty()) label += " · " + addr;
        else if (!ep.isEmpty()) label += " · " + ep;
        return label;
    }

    private void generateWarp() {
        btnGenWarp.setEnabled(false);
        final String want = "random".equals(warpCountry)
                ? WARP_COUNTRIES[new Random().nextInt(WARP_COUNTRIES.length)]
                : warpCountry;
        warpStatus.setText("генерация ключа · " + countryFlag(want) + " " + warpCountryName(want) + "...");
        new Thread(() -> {
            String cfg = null;
            String err = null;
            try {
                cfg = fetchWarpConfig(want);
            } catch (Throwable t) {
                err = String.valueOf(t.getMessage());
            }
            if (cfg == null) {
                // фолбэк — встроенный рабочий конфиг
                try {
                    cfg = readAsset("warp_test.conf");
                    err = (err == null ? "" : err + " ") + "(взят встроенный)";
                } catch (Throwable ignored) {
                }
            }
            if (cfg != null) cfg = stampWarpCountry(cfg, want);
            final String outCfg = cfg;
            final String outErr = err;
            runOnUiThread(() -> {
                btnGenWarp.setEnabled(true);
                if (outCfg == null) {
                    warpStatus.setText("не удалось сгенерировать" + (outErr != null ? ": " + outErr : ""));
                    return;
                }
                String label = "WARP · " + countryFlag(want) + " " + warpCountryName(want);
                generatedWarpRaw = outCfg;
                saveWarp(outCfg);
                addWarpEntry(outCfg, label);
                addConfigItem(new ConfigItem(ConfigItem.TYPE_WARP, label, outCfg));
                refreshWarpUi();
                warpStatus.setText("готово ✓ " + countryFlag(want) + " " + warpCountryName(want)
                        + (outErr != null && outErr.contains("встроенный") ? " (встроенный)" : ""));
                toast("WARP: " + warpCountryName(want));
            });
        }, "warp-gen").start();
    }

    /** Помечаем конфиг страной и случайным хвостом, чтобы записи не схлопывались. */
    private static String stampWarpCountry(String cfg, String code) {
        return "# WARP " + code + " " + Long.toHexString(System.nanoTime()) + "\n" + cfg;
    }

    private String fetchWarpConfig(String country) throws Exception {
        String url = WARP_API + (country == null || country.isEmpty() ? "" : "?country=" + country);
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestMethod("GET");
        c.setRequestProperty("User-Agent", "CyberPortalLite/1.0");
        try {
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) throw new IllegalStateException("http " + code);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            InputStream in = c.getInputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            in.close();
            JSONObject root = new JSONObject(new String(bos.toByteArray(), StandardCharsets.UTF_8));
            JSONObject content = root.optJSONObject("content");
            if (content == null) throw new IllegalStateException("нет content");
            String b64 = content.optString("configBase64", "");
            if (b64.isEmpty()) throw new IllegalStateException("нет configBase64");
            byte[] dec = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            return new String(dec, StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    private void saveWarp(String raw) {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("warp_raw", raw).apply();
    }

    private void refreshWarpUi() {
        if (warpConfigPreview == null) return;
        if (generatedWarpRaw == null || generatedWarpRaw.trim().isEmpty()) {
            warpConfigPreview.setText("—");
            btnConnectWarp.setEnabled(false);
            if (warpStatus != null) warpStatus.setText("ключ не сгенерирован");
            return;
        }
        btnConnectWarp.setEnabled(true);
        if (warpStatus != null && warpStatus.getText().toString().contains("не сгенерирован")) {
            warpStatus.setText("ключ готов ✓");
        }
        String endpoint = "?";
        String address = "?";
        for (String line : generatedWarpRaw.split("\r?\n")) {
            String t = line.trim();
            int eq = t.indexOf('=');
            if (eq < 0) continue;
            String k = t.substring(0, eq).trim();
            String v = t.substring(eq + 1).trim();
            if (k.equalsIgnoreCase("Endpoint")) endpoint = v;
            else if (k.equalsIgnoreCase("Address")) address = v;
        }
        warpConfigPreview.setText("address: " + address + "\nendpoint: " + endpoint);
    }

    private void addConfigItem(ConfigItem item) {
        items.add(0, item);
        selected = 0;
        Store.save(this, items);
        adapter.notifyDataSetChanged();
    }

    private String readAsset(String name) throws Exception {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /* ---------------- подключение ---------------- */

    private void toggle() {
        if (WarpTunnelService.isRunning() || EngineVpnService.isRunning()) {
            stopAll();
            return;
        }
        startEngine(selection);
    }

    private void startEngine(String code) {
        pendingAction = 1;
        pendingSelection = code == null || code.isEmpty() ? "auto" : code;
        if (ensureVpnPermission()) startEngineNow();
    }

    private void startEngineNow() {
        Intent i = new Intent(this, EngineVpnService.class);
        i.setAction(EngineVpnService.ACTION_START);
        i.putExtra(EngineVpnService.EXTRA_SELECTION, pendingSelection);
        startFg(i);
        connecting = true;
        warpMode = false;
        resetStats();
        lastDetail = "";
        lastNode = "";
        refreshStatus();
    }

    private void connectWarp(String raw) {
        warpMode = true;
        boolean running = WarpTunnelService.isRunning() || EngineVpnService.isRunning();
        if (running) {
            stopAll();
            ui.postDelayed(() -> {
                pendingAction = 2;
                pendingRaw = raw;
                if (ensureVpnPermission()) startWarpNow();
            }, 500);
            return;
        }
        pendingAction = 2;
        pendingRaw = raw;
        if (ensureVpnPermission()) startWarpNow();
    }

    private void startWarpNow() {
        Intent i = new Intent(this, WarpTunnelService.class);
        i.setAction(WarpTunnelService.ACTION_START);
        i.putExtra(WarpTunnelService.EXTRA_RAW, pendingRaw);
        startFg(i);
        connecting = true;
        warpMode = true;
        resetStats();
        lastDetail = "";
        lastNode = "";
        showTab(TAB_VPN);
        refreshStatus();
    }

    private boolean ensureVpnPermission() {
        Intent prep = VpnService.prepare(this);
        if (prep != null) {
            startActivityForResult(prep, 77);
            return false;
        }
        return true;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == 77) {
            if (resultCode != RESULT_OK) {
                toast("vpn не разрешён");
                pendingAction = 0;
                return;
            }
            if (pendingAction == 1) startEngineNow();
            else if (pendingAction == 2) startWarpNow();
            pendingAction = 0;
        } else if (requestCode == REQ_WARP_FILE) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
            android.net.Uri uri = data.getData();
            new Thread(() -> {
                String raw = null;
                String err = null;
                try {
                    raw = readUriText(uri);
                    if (raw == null || !ConfigItem.TYPE_WARP.equals(ConfigParser.detect(raw))) {
                        err = "это не WireGuard/AmneziaWG конфиг";
                        raw = null;
                    }
                } catch (Throwable t) {
                    err = String.valueOf(t.getMessage());
                }
                final String fRaw = raw;
                final String fErr = err;
                runOnUiThread(() -> {
                    if (fRaw == null) {
                        toast("не удалось загрузить: " + fErr);
                        return;
                    }
                    generatedWarpRaw = fRaw;
                    saveWarp(fRaw);
                    addWarpEntry(fRaw, warpEntryName(fRaw));
                    addConfigItem(new ConfigItem(ConfigItem.TYPE_WARP, "WARP (из файла)", fRaw));
                    refreshWarpUi();
                    warpStatus.setText("конфиг загружен из файла ✓");
                    toast("конфиг из файла добавлен");
                });
            }, "warp-file").start();
        } else {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    private void stopAll() {
        Intent w = new Intent(this, WarpTunnelService.class);
        w.setAction(WarpTunnelService.ACTION_STOP);
        startService(w);
        Intent e = new Intent(this, EngineVpnService.class);
        e.setAction(EngineVpnService.ACTION_STOP);
        startService(e);
        stopService(new Intent(this, WarpTunnelService.class));
        stopService(new Intent(this, EngineVpnService.class));
        WarpTunnelService.markStopped();
        EngineVpnService.markStopped();
        connecting = false;
        warpMode = false;
        lastDetail = "";
        lastNode = "";
        resetStats();
        appendLog("остановка...");
        refreshStatus();
    }

    private void resetStats() {
        statRx = -1;
        statTx = -1;
        statPing = -1;
        statRxTotal = -1;
        statTxTotal = -1;
        sessionStartMs = 0;
        peakRx = 0;
        peakTx = 0;
        lastHandshake = -1;
        lastPeer = "";
        if (trafficGraph != null) trafficGraph.clear();
    }

    /** Живая сводка сессии: время, канал, средняя/пиковая скорость, объёмы. */
    private void updateSession() {
        if (sessionUptime == null) return;
        boolean on = WarpTunnelService.isRunning() || EngineVpnService.isRunning();
        boolean busy = connecting && !on;

        if (!on && !busy) {
            sessionState.setText("OFFLINE");
            sessionState.setTextColor(0xFF6A7278);
            sessionUptime.setText("—");
            sessionChannel.setText("—");
            sessionAvg.setText("—");
            sessionRxTotal.setText(Stats.size(statRxTotal));
            sessionTxTotal.setText(Stats.size(statTxTotal));
            sessionPeak.setText("—");
            sessionPeer.setText("—");
            return;
        }

        long sec = sessionStartMs > 0
                ? Math.max(0L, (SystemClock.elapsedRealtime() - sessionStartMs) / 1000L) : 0L;
        sessionState.setText(busy ? "LINK…" : "ONLINE");
        sessionState.setTextColor(busy ? 0xFFF3C969 : 0xFF4BFFD8);
        sessionUptime.setText(duration(sec));
        sessionChannel.setText(WarpTunnelService.isRunning() || warpMode ? "WARP / WG" : "BS-ENGINE");
        sessionRxTotal.setText(Stats.size(statRxTotal));
        sessionTxTotal.setText(Stats.size(statTxTotal));
        if (sec >= 2 && statRxTotal >= 0 && statTxTotal >= 0) {
            sessionAvg.setText("↓ " + Stats.rate(statRxTotal / sec)
                    + "  ↑ " + Stats.rate(statTxTotal / sec));
        } else {
            sessionAvg.setText("—");
        }
        sessionPeak.setText("↓ " + Stats.rate(peakRx) + "  ↑ " + Stats.rate(peakTx));
        sessionPeer.setText(peerLine());
    }

    private String peerLine() {
        if (lastPeer.isEmpty()) return "—";
        if (lastHandshake > 0) {
            long age = System.currentTimeMillis() / 1000L - lastHandshake;
            if (age >= 0) return lastPeer + " · hs " + age + "с";
        }
        return lastPeer;
    }

    private static String duration(long sec) {
        long h = sec / 3600L;
        long m = (sec % 3600L) / 60L;
        long s = sec % 60L;
        if (h > 0) return String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s);
        return String.format(Locale.ROOT, "%02d:%02d", m, s);
    }

    private void refreshStatus() {
        boolean on = WarpTunnelService.isRunning() || EngineVpnService.isRunning();
        boolean busy = connecting && !on;

        if (on) {
            statusText.setText("Подключено");
            statusText.setBackgroundResource(R.drawable.chip_status_on);
            vpnCard.setBackgroundResource(R.drawable.vpn_card_background_connected);
            outerCircle.setImageResource(R.drawable.outer_circle_background_connected);
            middleCircle.setImageResource(R.drawable.middle_circle_background_connected);
            powerIcon.setImageResource(R.drawable.power_icon_connected);
            actionPanelLabel.setText("СТАТУС");
            connectionInstruction.setText("Нажмите для отключения");
            String l1 = Stats.line(statRx, statTx, statPing);
            String l2 = Stats.total(statRxTotal, statTxTotal);
            trafficStatsText.setText(l1 + "\n" + l2);
            exitNodePing.setText(Stats.ping(statPing));
        } else if (busy) {
            statusText.setText("Подключение…");
            statusText.setBackgroundResource(R.drawable.chip_status_on);
            vpnCard.setBackgroundResource(R.drawable.vpn_card_background_connecting);
            outerCircle.setImageResource(R.drawable.outer_circle_background_connecting);
            middleCircle.setImageResource(R.drawable.middle_circle_background_connecting);
            powerIcon.setImageResource(R.drawable.power_icon_disconnected);
            actionPanelLabel.setText("СТАТУС");
            connectionInstruction.setText("идёт подключение...\nподожди несколько секунд");
            trafficStatsText.setText("—");
            exitNodePing.setText("—");
        } else {
            statusText.setText("Отключено");
            statusText.setBackgroundResource(R.drawable.chip_status_off);
            vpnCard.setBackgroundResource(R.drawable.vpn_card_background_disconnected);
            outerCircle.setImageResource(R.drawable.outer_circle_background_disconnected);
            middleCircle.setImageResource(R.drawable.middle_circle_background_disconnected);
            powerIcon.setImageResource(R.drawable.power_icon_disconnected);
            actionPanelLabel.setText("СТАТУС");
            connectionInstruction.setText("◀ Нажми кнопку слева");
            trafficStatsText.setText("—");
            exitNodePing.setText("—");
        }
        if (WarpTunnelService.isRunning() || (busy && warpMode)) {
            nodeText.setText("WARP");
        } else {
            nodeText.setText(lastNode.isEmpty() ? selectionTitle() : "сервер: " + lastNode);
        }
        if (on) {
            if (sessionStartMs == 0) sessionStartMs = SystemClock.elapsedRealtime();
        } else if (!busy) {
            sessionStartMs = 0;
            peakRx = 0;
            peakTx = 0;
        }
        updateSession();
        if (orbitRing != null) orbitRing.setActive(on || busy);
        if (neonEdge != null) neonEdge.setActive(on || busy);
        setAmbient(on || busy);
    }

    /* ---------------- конфиги / подписка ---------------- */

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String text = null;
        if (Intent.ACTION_SEND.equals(intent.getAction())) {
            text = intent.getStringExtra(Intent.EXTRA_TEXT);
        } else if (intent.getDataString() != null) {
            text = intent.getDataString();
        }
        if (text == null || text.trim().isEmpty()) return;
        input.setText(text);
        showTab(TAB_SETTINGS);
        addFromInput();
    }

    private void preloadDefaultWarp() {
        try {
            String raw = readAsset("warp_test.conf");
            items.add(new ConfigItem(ConfigItem.TYPE_WARP, "WARP (встроенный)", raw));
            if (generatedWarpRaw == null) generatedWarpRaw = raw;
            Store.save(this, items);
        } catch (Throwable ignored) {
        }
    }

    private void addFromInput() {
        String raw = input.getText().toString().trim();
        if (raw.isEmpty()) {
            toast("вставь конфиг");
            return;
        }
        try {
            List<ConfigItem> got = ConfigParser.parseMany(raw);
            if (got.isEmpty()) {
                toast("не понял конфиг");
                return;
            }
            items.addAll(got);
            selected = items.size() - got.size();
            Store.save(this, items);
            adapter.notifyDataSetChanged();
            input.setText("");
            appendLog("добавлено: " + got.size());
            refreshStatus();
        } catch (Throwable t) {
            toast("не понял конфиг: " + t.getMessage());
        }
    }

    private void deleteSelected() {
        if (items.isEmpty()) return;
        int pos = Math.max(0, Math.min(selected, items.size() - 1));
        items.remove(pos);
        selected = Math.max(0, pos - 1);
        Store.save(this, items);
        adapter.notifyDataSetChanged();
        refreshStatus();
    }

    private void subscriptionDialog() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        EditText et = new EditText(this);
        et.setText(sp.getString("sub_url", ""));
        et.setHint("https://.../sub/TOKEN");
        et.setTextSize(12);
        new android.app.AlertDialog.Builder(this)
                .setTitle("подписка (URL)")
                .setView(et)
                .setPositiveButton("загрузить", (d, w) -> loadSub(et.getText().toString().trim()))
                .setNegativeButton("отмена", null)
                .show();
    }

    private void loadSub(String url) {
        if (url.isEmpty()) return;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("sub_url", url).apply();
        appendLog("подписка: загрузка...");
        new Thread(() -> {
            try {
                String body = ConfigParser.httpGet(url);
                List<ConfigItem> got = ConfigParser.parseMany(body);
                runOnUiThread(() -> {
                    if (got.isEmpty()) {
                        toast("в подписке нет конфигов");
                        return;
                    }
                    items.addAll(got);
                    selected = items.size() - got.size();
                    Store.save(this, items);
                    adapter.notifyDataSetChanged();
                    appendLog("подписка: +" + got.size() + " конфигов");
                    refreshStatus();
                });
            } catch (Throwable t) {
                runOnUiThread(() -> toast("подписка: " + t));
            }
        }, "sub").start();
    }

    /* ---------------- подписки CP-001…CP-064 ---------------- */

    private void setupSubs() {
        if (btnSubs == null) return;
        btnSubs.setOnClickListener(v -> loadSubscriptions());
        btnSubsAll.setOnClickListener(v -> importAllSubs());
    }

    private String subCode(int n) {
        return "CP-" + String.format(Locale.ROOT, "%03d", n);
    }

    private String subUrl(int n) {
        return SUBS_BASE + String.format(Locale.ROOT, "%03d", n);
    }

    private JSONObject subsCache() {
        try {
            String s = getSharedPreferences(PREFS, MODE_PRIVATE).getString("subs_cache", "");
            if (s == null || s.isEmpty()) return new JSONObject();
            return new JSONObject(s);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private volatile boolean subsLoading = false;

    /** проверяем все CP-001…CP-064 и показываем, где сколько конфигов */
    private void loadSubscriptions() {
        if (subsLoading) {
            toast("списки уже проверяются");
            return;
        }
        subsLoading = true;
        subsStatus.setText("проверка подписок 001…" + SUBS_MAX + "...");
        btnSubs.setAlpha(0.5f);
        btnSubsAll.setAlpha(0.5f);
        new Thread(() -> {
            JSONObject out = new JSONObject();
            java.util.concurrent.ExecutorService pool =
                    java.util.concurrent.Executors.newFixedThreadPool(6);
            List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
            for (int n = 1; n <= SUBS_MAX; n++) {
                final int num = n;
                futures.add(pool.submit(() -> {
                    int count = -1;
                    try {
                        String body = ConfigParser.httpGet(subUrl(num));
                        count = ConfigParser.parseMany(body).size();
                        android.util.Log.i("CPLite/Subs", subCode(num) + " ok len=" + body.length() + " cfgs=" + count);
                    } catch (Throwable e) {
                        android.util.Log.w("CPLite/Subs", subCode(num) + " " + e);
                    }
                    synchronized (out) {
                        try {
                            out.put(subCode(num), count);
                        } catch (Exception ignored) {
                        }
                    }
                }));
            }
            pool.shutdown();
            try {
                pool.awaitTermination(180, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            final JSONObject res = out;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                    .putString("subs_cache", res.toString()).apply();
            runOnUiThread(() -> {
                subsLoading = false;
                btnSubs.setAlpha(1f);
                btnSubsAll.setAlpha(1f);
                renderSubs(res);
                subsStatus.setText("готово: " + res.length() + " проверено");
            });
        }, "subs-check").start();
    }

    private void renderSubsCache() {
        renderSubs(subsCache());
    }

    private void renderSubs(JSONObject cache) {
        if (subListContainer == null) return;
        subListContainer.removeAllViews();
        if (cache.length() == 0) {
            TextView hint = new TextView(this);
            hint.setText("нажми «ОБНОВИТЬ», чтобы подтянуть списки");
            hint.setTextColor(Color.parseColor("#FF6A7278"));
            hint.setTextSize(11);
            hint.setTypeface(Typeface.MONOSPACE);
            hint.setPadding(0, dp(6), 0, dp(6));
            subListContainer.addView(hint);
            return;
        }
        List<String> codes = new ArrayList<>();
        for (java.util.Iterator<String> it = cache.keys(); it.hasNext(); ) codes.add(it.next());
        codes.sort(String::compareTo);
        for (final String code : codes) {
            int count = cache.optInt(code, -1);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            row.setBackgroundResource(R.drawable.mode_tile_bg);
            row.setClickable(true);
            row.setFocusable(true);

            TextView name = new TextView(this);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            name.setText(code);
            name.setTextColor(Color.parseColor("#FFE8F4F6"));
            name.setTextSize(13);
            name.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            row.addView(name);

            TextView cnt = new TextView(this);
            cnt.setText(count < 0 ? "нет ответа" : (count == 0 ? "пусто" : count + " конфигов"));
            cnt.setTextColor(Color.parseColor(count < 0 ? "#FFB09090" : "#FF9EB8BE"));
            cnt.setTextSize(11);
            cnt.setTypeface(Typeface.MONOSPACE);
            row.addView(cnt);

            if (count > 0) {
                row.setOnClickListener(v -> importSub(code));
            }
            subListContainer.addView(row);
        }
    }

    private void importSub(final String code) {
        toast("загрузка " + code + "...");
        new Thread(() -> {
            int added = 0;
            String err = null;
            try {
                String body = ConfigParser.httpGet(SUBS_BASE + code.substring("CP-".length()));
                added = appendConfigs(ConfigParser.parseMany(body));
            } catch (Throwable t) {
                err = String.valueOf(t.getMessage());
            }
            final int n = added;
            final String e = err;
            runOnUiThread(() -> {
                if (e != null) toast(code + ": " + e);
                else toast(code + ": +" + n + " конфигов");
                refreshStatus();
            });
        }, "sub-import").start();
    }

    private void importAllSubs() {
        JSONObject cache = subsCache();
        if (cache.length() == 0) {
            toast("сначала нажми «ОБНОВИТЬ»");
            return;
        }
        toast("импорт всех живых подписок...");
        new Thread(() -> {
            int total = 0;
            int failed = 0;
            List<String> codes = new ArrayList<>();
            for (java.util.Iterator<String> it = cache.keys(); it.hasNext(); ) codes.add(it.next());
            codes.sort(String::compareTo);
            for (String code : codes) {
                if (cache.optInt(code, -1) <= 0) continue;
                try {
                    String body = ConfigParser.httpGet(SUBS_BASE + code.substring("CP-".length()));
                    total += appendConfigs(ConfigParser.parseMany(body));
                } catch (Throwable t) {
                    failed++;
                }
            }
            final int n = total;
            final int f = failed;
            runOnUiThread(() -> {
                toast("импортировано: " + n + " конфигов" + (f > 0 ? " (ошибок: " + f + ")" : ""));
                refreshStatus();
            });
        }, "subs-import-all").start();
    }

    /** добавляет конфиги без дублей, возвращает сколько реально добавилось */
    private synchronized int appendConfigs(List<ConfigItem> got) {
        if (got == null || got.isEmpty()) return 0;
        java.util.Set<String> have = new java.util.HashSet<>();
        for (ConfigItem it : items) have.add(it.raw);
        int added = 0;
        for (ConfigItem it : got) {
            if (items.size() >= 5000) break;
            if (!have.add(it.raw)) continue;
            items.add(it);
            added++;
        }
        if (added > 0) {
            Store.save(this, items);
            runOnUiThread(() -> adapter.notifyDataSetChanged());
        }
        return added;
    }


    private void selfTest() {
        // нативные пробы из UI небезопасны: движок и hev трогаем только из сервиса
        appendLog("интерфейс готов");
    }

    private void appendLog(String msg) {
        String cur = log.getText().toString();
        String next = msg + "\n" + cur;
        if (next.length() > 4000) next = next.substring(0, 4000);
        log.setText(next);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
        appendLog(s);
    }

    private int dp(int v) {
        return Math.round(getResources().getDisplayMetrics().density * v);
    }

    private void startFg(Intent i) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (brandGlow != null && !brandGlow.isStarted()) brandGlow.start();
        refreshStatus();
    }

    @Override
    protected void onPause() {
        if (ringPulse != null) ringPulse.cancel();
        if (statusPulse != null) statusPulse.cancel();
        if (brandGlow != null) brandGlow.cancel();
        if (orbitRing != null) orbitRing.setActive(false);
        if (neonEdge != null) neonEdge.setActive(false);
        ambientRunning = false;
        resetAmbientViews();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(receiver);
        } catch (Throwable ignored) {
        }
        if (ringPulse != null) ringPulse.cancel();
        if (statusPulse != null) statusPulse.cancel();
        if (brandGlow != null) brandGlow.cancel();
        ui.removeCallbacks(sessionTicker);
        super.onDestroy();
    }
}
