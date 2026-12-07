package com.cyberportal.lite;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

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

    private static final String PREFS = "cyberportal_lite";
    private static final String WARP_API = "http://201.58.186.122:3100/api/warp";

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
    private EditText inputWarp;
    private ButtonLike btnWarpImport;
    private String generatedWarpRaw = null;

    private String selection = "auto";
    private final Map<String, Integer> countryCounts = new LinkedHashMap<>();
    private final Map<String, LinearLayout> countryRows = new LinkedHashMap<>();

    private int pendingAction = 0; // 0 none, 1 engine, 2 warp
    private String pendingSelection = "auto";
    private String pendingRaw = null;

    private boolean connecting = false;
    private String lastDetail = "";
    private String lastNode = "";

    private final Handler ui = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String msg = intent.getStringExtra(EXTRA_MSG);
            if (msg == null) return;
            lastDetail = msg;
            if (msg.startsWith("сервер:")) lastNode = msg.substring("сервер:".length()).trim();
            if (msg.contains("подключено") || msg.contains("отключено") || msg.startsWith("ошибка")) {
                connecting = false;
            }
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
        inputWarp = findViewById(R.id.input_warp);
        btnWarpImport = new ButtonLike((TextView) findViewById(R.id.btn_warp_import));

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

        findViewById(R.id.vpn_toggle).setOnClickListener(v -> toggle());
        findViewById(R.id.action_panel).setOnClickListener(v -> showTab(TAB_SERVERS));
        statusText.setOnClickListener(v -> showTab(TAB_SERVERS));

        navItems[TAB_VPN].setOnClickListener(v -> showTab(TAB_VPN));
        navItems[TAB_SERVERS].setOnClickListener(v -> showTab(TAB_SERVERS));
        navItems[TAB_WARP].setOnClickListener(v -> showTab(TAB_WARP));
        navItems[TAB_SETTINGS].setOnClickListener(v -> showTab(TAB_SETTINGS));

        setupServers();
        setupWarp();

        items.addAll(Store.load(this));
        if (items.isEmpty()) preloadDefaultWarp();
        adapter.notifyDataSetChanged();
        showTab(TAB_VPN);
        refreshStatus();
        refreshWarpUi();
        selfTest();

        IntentFilter filter = new IntentFilter(ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }

        handleIntent(getIntent());
    }

    /* ---------------- навигация ---------------- */

    private void showTab(int tab) {
        currentTab = tab;
        for (int i = 0; i < screens.length; i++) {
            screens[i].setVisibility(i == tab ? View.VISIBLE : View.GONE);
            navItems[i].setBackgroundResource(i == tab ? R.drawable.mode_tile_bg : R.drawable.bottom_nav_item_bg_land);
            tintNav(navItems[i], i == tab);
        }
        if (tab == TAB_SERVERS) refreshSelectionUi();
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
        btnGenWarp.setOnClickListener(v -> generateWarp());
        btnConnectWarp.setOnClickListener(v -> {
            if (generatedWarpRaw == null || generatedWarpRaw.trim().isEmpty()) {
                toast("сначала сгенерируй WARP");
                return;
            }
            connectWarp(generatedWarpRaw);
        });
        btnWarpImport.setOnClickListener(v -> {
            String raw = inputWarp.getText().toString().trim();
            if (raw.isEmpty()) {
                toast("вставь свой AWG/WireGuard конфиг");
                return;
            }
            if (!ConfigItem.TYPE_WARP.equals(ConfigParser.detect(raw))) {
                toast("это не WireGuard/AmneziaWG конфиг");
                return;
            }
            generatedWarpRaw = raw;
            saveWarp(raw);
            refreshWarpUi();
            toast("свой конфиг сохранён");
        });
    }

    private void generateWarp() {
        btnGenWarp.setEnabled(false);
        warpStatus.setText("генерация ключа...");
        new Thread(() -> {
            String cfg = null;
            String err = null;
            try {
                cfg = fetchWarpConfig();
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
            final String outCfg = cfg;
            final String outErr = err;
            runOnUiThread(() -> {
                btnGenWarp.setEnabled(true);
                if (outCfg == null) {
                    warpStatus.setText("не удалось сгенерировать" + (outErr != null ? ": " + outErr : ""));
                    return;
                }
                generatedWarpRaw = outCfg;
                saveWarp(outCfg);
                addConfigItem(new ConfigItem(ConfigItem.TYPE_WARP, "WARP (Cloudflare)", outCfg));
                refreshWarpUi();
                warpStatus.setText("ключ готов ✓" + (outErr != null && outErr.contains("встроенный") ? " (встроенный)" : ""));
                toast("WARP сгенерирован");
            });
        }, "warp-gen").start();
    }

    private String fetchWarpConfig() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(WARP_API).openConnection();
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
            return;
        }
        btnConnectWarp.setEnabled(true);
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
        lastDetail = "";
        lastNode = "";
        refreshStatus();
    }

    private void connectWarp(String raw) {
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
        lastDetail = "";
        lastNode = "";
        appendLog("остановка...");
        refreshStatus();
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
            trafficStatsText.setText(lastDetail.isEmpty() ? "соединение активно" : lastDetail);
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
        }
        nodeText.setText(lastNode.isEmpty() ? selectionTitle() : "сервер: " + lastNode);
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

    /* ---------------- служебное ---------------- */

    private void selfTest() {
        new Thread(() -> {
            String awg;
            try {
                awg = org.amnezia.awg.GoBackend.awgVersion();
            } catch (Throwable t) {
                awg = "FAIL " + t;
            }
            String hev;
            try {
                io.github.romanvht.byedpi.core.TProxyService.TProxyGetStats();
                hev = "ok";
            } catch (Throwable t) {
                hev = "FAIL " + t;
            }
            final String msg = "awg: " + awg + " | hev: " + hev;
            runOnUiThread(() -> appendLog(msg));
        }, "selftest").start();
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
    protected void onDestroy() {
        try {
            unregisterReceiver(receiver);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
