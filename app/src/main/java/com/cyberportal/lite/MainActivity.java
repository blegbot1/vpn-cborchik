package com.cyberportal.lite;

import android.Manifest;
import android.annotation.SuppressLint;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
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
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.cybportal.bs.ConnectRingView;
import com.cybportal.bs.NeonEdgeView;
import com.cybportal.bs.OrbitRingView;
import com.cybportal.bs.TrafficGraphView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    public static final String ACTION_STATE = "com.cyberportal.lite.STATE";
    /** signature-permission: только этот пакет может слать наши broadcast'ы. */
    public static final String INTERNAL_PERM = "com.cyberportal.lite.permission.INTERNAL";
    public static final String EXTRA_MSG = "msg";
    /** кто прислал состояние: сервисы живут в разных процессах, и без метки
     *  «отключено» от старого туннеля гасило бы статус нового */
    public static final String EXTRA_SRC = "src";
    public static final String SRC_ENGINE = "engine";
    public static final String SRC_WARP = "warp";

    public static final String ACTION_STATS = "com.cyberportal.lite.STATS";
    public static final String EXTRA_RX = "rx";
    public static final String EXTRA_TX = "tx";
    public static final String EXTRA_PING = "ping";
    public static final String EXTRA_RX_TOTAL = "rx_total";
    public static final String EXTRA_TX_TOTAL = "tx_total";
    public static final String EXTRA_HS = "hs";
    public static final String EXTRA_PEER = "peer";

    private static final String PREFS = "cyberportal_lite";
    private static final int REQ_WARP_FILE = 91;
    private static final int REQ_EXPORT_ZIP = 92;
    private File pendingExportZip = null;

    private static final String[] WARP_COUNTRIES = {
            "DE", "US", "GB", "NL", "FR", "JP", "SG", "TR", "PL", "FI",
            "SE", "NO", "CA", "CH", "AT", "IT", "ES", "PT", "CZ", "RO",
            "BG", "RS", "UA", "KZ", "GE", "AM", "AE", "IL", "IN", "KR"
    };
    private static final String[] WARP_COUNTRY_NAMES = {
            "Германия", "США", "Британия", "Нидерланды", "Франция",
            "Япония", "Сингапур", "Турция", "Польша", "Финляндия",
            "Швеция", "Норвегия", "Канада", "Швейцария", "Австрия",
            "Италия", "Испания", "Португалия", "Чехия", "Румыния",
            "Болгария", "Сербия", "Украина", "Казахстан", "Грузия",
            "Армения", "ОАЭ", "Израиль", "Индия", "Корея"
    };

    private static final int TAB_VPN = 0;
    private static final int TAB_SERVERS = 1;
    private static final int TAB_WARP = 2;
    private static final int TAB_SETTINGS = 3;

    /* servers / configs */
    private TextView log;
    private LinearLayout extraServerContainer;
    private TextView extraPingStatus;
    private TextView btnPingExtra;
    private final List<ConfigItem> items = new ArrayList<>();
    private final Map<String, Long> extraPings =
            java.util.Collections.synchronizedMap(new LinkedHashMap<>());
    private boolean pinging = false;
    private int selected = 0;
    private boolean extraPicked = false;

    /* nav */
    private LinearLayout[] screens;
    private LinearLayout[] navItems;
    private int currentTab = TAB_VPN;

    /* vpn screen */
    private LinearLayout vpnCard;
    private TextView statusText;
    private TextView connectionInstruction;
    private TextView trafficStatsText;
    private TextView nodeText;
    private ImageView outerCircle;
    private ImageView middleCircle;
    private ImageView powerIcon;
    private ImageView powerHalo;
    private OrbitRingView orbitRing;
    private NeonEdgeView neonEdge;
    private ConnectRingView connectRing;
    private TrafficGraphView trafficGraph;

    /* анимации (ValueAnimator-ы создаются лениво) */
    private ValueAnimator ringPulse;
    private ValueAnimator statusPulse;
    private ValueAnimator idlePulse;
    private boolean ambientRunning = false;
    private static final Typeface TF_MONO = Typeface.MONOSPACE;
    private static final Typeface TF_MONO_BOLD = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
    private static final int CACHE_DENSITY_INIT = -1;
    private float displayDensity = CACHE_DENSITY_INIT;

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
    private ButtonLike btnGenAll;
    private ButtonLike btnExportWarp;
    private ButtonLike btnWarpParams;
    private TextView warpStatus;
    private TextView warpParamsSummary;
    private TextView warpConfigPreview;
    private ButtonLike btnConnectWarp;
    private ButtonLike btnWarpImport;
    private LinearLayout warpListContainer;
    private LinearLayout warpCountryRow;
    private String generatedWarpRaw = null;
    private String warpCountry = "random";
    private boolean warpMode = false;

    /* автообновление */
    private TextView updateStatus;
    private boolean updateBusy = false;

    private final Map<String, TextView> extraPingViews = new LinkedHashMap<>();
    private final Map<String, LinearLayout> extraRows = new LinkedHashMap<>();
    private final Map<String, String> countryCache = new HashMap<>();
    private static final int EXTRA_PAGE = 80;
    private int extraVisible = EXTRA_PAGE;

    private String selection = "auto";
    private final Map<String, LinearLayout> countryRows = new LinkedHashMap<>();
    /** backend group tag -> «Страна N» */
    private final Map<String, String> serverTitles = new LinkedHashMap<>();
    private final List<String> serverSelections = new ArrayList<>();

    private int pendingAction = 0; // 0 none, 1 engine, 2 warp
    private String pendingSelection = "auto";
    private String pendingRaw = null;

    private boolean connecting = false;
    private String lastDetail = "";
    private String lastNode = "";

    /* сервисы живут в отдельных процессах (:engine / :warp) — их static-флаги
       в этом процессе не видны, поэтому состояние ведём по broadcast'ам.
       Свежесть подтверждаем статистикой: сервис шлёт её раз в секунду. */
    private volatile boolean engineUp = false;
    private volatile boolean warpUp = false;
    private volatile long engineBeat = 0;
    private volatile long warpBeat = 0;
    private static final long BEAT_TTL = 12000L;
    /** после явного стопа гасим запоздавшие broadcast'ы старой сессии. */
    private long ignoreBroadcastsUntil = 0;
    /** один автоматический откат на автовыбор после ошибки конкретного сервера */
    private boolean fallbackTried = false;

    /** хотим ли держать соединение: false только после явного «стоп».
     *  Нужен сторожевому таймеру, чтобы поднимать туннель, если его убила
     *  система или движок молча отвалился. */
    private boolean wantOn = false;
    /** автореконнект из watchdog'а возможен только пока экран открыт:
     *  в фоне startService(ctx, svc) кидает BackgroundServiceStartNotAllowedException. */
    private volatile boolean resumed = false;
    private int reconnectCount = 0;
    private long lastWatchdogAt = 0;
    private int lostTicks = 0;
    private long connectStartedAt = 0;
    /** какому сервису принадлежит текущая попытка: сообщения от второго
     *  (только что погашенного) процесса не должны сбрасывать её состояние. */
    private volatile String activeSrc = "";
    private static final long CONNECT_TIMEOUT_MS = 45000L;

    /* kill switch: неожиданный обрыв туннеля → тревожный режим, без защиты не работаем. */
    private KillSwitchManager killSwitch;

    private static final long WATCHDOG_MS = 3000L;
    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            long now = SystemClock.elapsedRealtime();
            // если сам сторож не тикал дольше TTL, процесс был заморожен/вытеснен:
            // это не потеря соединения, статистика просто не успела дойти
            boolean delayed = lastWatchdogAt > 0 && now - lastWatchdogAt > BEAT_TTL;
            lastWatchdogAt = now;
            // живой сеанс обнуляет бюджет реконнектов: иначе после двух потерь
            // за всё время приложение навсегда сдаётся и выключает VPN
            if (!connecting && vpnOn()) {
                reconnectCount = 0;
                lostTicks = 0;
            }
            // долгое «подключение...» — не оставляем человека гадать: гасим и
            // либо уходим на автовыбор, либо честно говорим, что не вышло.
            // connectStartedAt может быть 0 (сбросили по ошибке/fallback) —
            // тогда отсчёт начинаем сейчас, иначе таймаут не сработает никогда
            // и «Подключение…» останется навсегда.
            if (connecting && connectStartedAt <= 0) connectStartedAt = now;
            // в фоне таймаут не обрабатываем: обработка дёргает startService,
            // а Android 12+ запрещает старт FGS из фона → шторм ошибок в TG.
            // Вернёмся на экран — resumed=true и следующий тик всё разрулит.
            if (resumed && connecting && connectStartedAt > 0
                    && now - connectStartedAt > CONNECT_TIMEOUT_MS) {
                boolean wasWarp = warpMode;
                String failed = selectionTitle();
                if (!wasWarp && isServerTag(selection) && !fallbackTried) {
                    fallbackTried = true;
                    reconnectCount = 0;
                    // нативный start мёртвого сервера может висеть минутами и
                    // держать nativeLock — без убийства процесса новый запуск
                    // (в том числе автовыбор) просто встанет в очередь
                    abortEngine();
                    connectStartedAt = now;
                    toast("«" + failed + "» не отвечает — включаю автовыбор");
                    ui.postDelayed(() -> {
                        // пользователь мог нажать «стоп» за эти 1.5 с — не поднимаем VPN заново
                        if (resumed && wantOn && !isFinishing() && !isDestroyed()) {
                            applyAutoSelection();
                            startEngine("auto");
                        }
                    }, 1500L);
                } else {
                    // зависший WARP (нативный awgTurnOn под nativeLock) обычным
                    // ACTION_STOP не прервать — иначе следующий запуск встанет в очередь
                    if (wasWarp) abortWarp();
                    stopAll();
                    toast("не удалось подключиться за " + (CONNECT_TIMEOUT_MS / 1000) + " с");
                }
            }
            // в фоне реконнект не поднимать: API 31+ запрещает startService из фона
            if (resumed && wantOn && !connecting && !vpnOn()) {
                // две подряд проверки: единичный пропуск статистики (сеть,
                // заморозка процесса, очередь broadcast) не должен рвать сеанс
                if (delayed) lostTicks = 0; else lostTicks++;
                if (lostTicks >= 2 && reconnectCount < 2) {
                    lostTicks = 0;
                    reconnectCount++;
                    toast("соединение потеряно — переподключаюсь");
                    if (warpMode) {
                        if (pendingRaw != null && ensureVpnPermission()) startWarpNow();
                    } else {
                        startEngine(selection);
                    }
                } else if (lostTicks >= 2) {
                    lostTicks = 0;
                    wantOn = false;
                    toast("не удалось удержать соединение — нажми «подключить»");
                }
            } else {
                lostTicks = 0;
            }
            ui.postDelayed(this, WATCHDOG_MS);
        }
    };

    /* статистика, приходит из сервисов */
    private long statRx = -1;
    private long statTx = -1;
    private long statPing = -1;
    private long statRxTotal = -1;
    private long statTxTotal = -1;
    private int lastVisualState = -1;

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

    /** Авто-пинг списка, пока открыта вкладка «СЕРВЕРЫ» и приложение на экране. */
    private static final long AUTO_PING_MS = 45000L;
    private final Runnable autoPing = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            if (currentTab == TAB_SERVERS && !pinging && !items.isEmpty()) {
                pingExtraServers();
            }
            ui.postDelayed(this, AUTO_PING_MS);
        }
    };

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
            if (SystemClock.elapsedRealtime() < ignoreBroadcastsUntil) return;
            if (ACTION_STATS.equals(intent.getAction())) {
                // статистика чужого (только что погашенного) сервиса не должна
                // оживлять его в UI при переключении WARP <-> движок
                String statsSrc = intent.getStringExtra(EXTRA_SRC);
                if (!activeSrc.isEmpty() && statsSrc != null && !statsSrc.equals(activeSrc)) {
                    return;
                }
                statRx = intent.getLongExtra(EXTRA_RX, -1);
                statTx = intent.getLongExtra(EXTRA_TX, -1);
                statPing = intent.getLongExtra(EXTRA_PING, -1);
                statRxTotal = intent.getLongExtra(EXTRA_RX_TOTAL, -1);
                statTxTotal = intent.getLongExtra(EXTRA_TX_TOTAL, -1);
                // WARP шлёт handshake из UAPI, движок — нет: по этому признаку
                // понимаем, какой именно сервис жив, не имея доступа к его static
                long beat = SystemClock.elapsedRealtime();
                if (intent.hasExtra(EXTRA_HS)) {
                    warpUp = true;
                    warpBeat = beat;
                } else {
                    engineUp = true;
                    engineBeat = beat;
                }
                // свежая статистика = туннель реально работает; снимаем «подключение»,
                // даже если сам broadcast «подключено» был подавлен после стопа
                connecting = false;
                connectStartedAt = 0;
                if (statRx > peakRx) peakRx = statRx;
                if (statTx > peakTx) peakTx = statTx;
                lastHandshake = intent.getLongExtra(EXTRA_HS, lastHandshake);
                String peer = intent.getStringExtra(EXTRA_PEER);
                if (peer != null && !peer.isEmpty()) lastPeer = peer;
                // скрытая вкладка не должна дёргать график и перекрашивать карточку
                if (currentTab == TAB_VPN) {
                    if (trafficGraph != null) trafficGraph.push(statRx, statTx);
                    refreshStatus();
                }
                return;
            }
            String msg = intent.getStringExtra(EXTRA_MSG);
            if (msg == null) return;
            String src = intent.getStringExtra(EXTRA_SRC);
            boolean srcWarp = SRC_WARP.equals(src);
            boolean srcEngine = SRC_ENGINE.equals(src);
            // при переключении WARP <-> движок старый сервис успевает прислать
            // «отключено» уже после старта нового. Если принять его, connecting
            // сбрасывается и watchdog тут же запускает вторую сессию поверх
            // первой (а нативный start держит lock и вторая висит минутами).
            if (!src.isEmpty() && !activeSrc.isEmpty() && !src.equals(activeSrc)) {
                appendLog(msg);
                return;
            }
            lastDetail = msg;
            if (msg.startsWith("сервер:")) lastNode = msg.substring("сервер:".length()).trim();
            int pi = msg.indexOf("порт ");
            if (pi >= 0 && msg.contains("подключено")) {
                String tail = msg.substring(pi + 5).replaceAll("[^0-9].*$", "").trim();
                if (!tail.isEmpty()) {
                    lastPeer = "127.0.0.1:" + tail;
                    try {
                        Telemetry.setProxyPort(Integer.parseInt(tail));
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (msg.contains("подключено") || msg.contains("отключено") || msg.startsWith("ошибка")
                    || msg.startsWith("движок: ошибка")) {
                connecting = false;
                connectStartedAt = 0;
            }
            if (msg.startsWith("статус: подключено")) {
                Telemetry.connected();
                if (srcWarp || msg.contains("(warp")) {
                    warpUp = true;
                    warpBeat = SystemClock.elapsedRealtime();
                } else {
                    engineUp = true;
                    engineBeat = SystemClock.elapsedRealtime();
                }
                if (killSwitch != null) killSwitch.deactivate();
            } else if (msg.startsWith("статус: отключено") || msg.startsWith("ошибка")) {
                // туннель мог и не подниматься (start failed): до сброса флагов
                // запоминаем, был ли живой сеанс — иначе Kill Switch орёт зря
                boolean wasUp = warpOn() || engineOn();
                // гасим только тот сервис, который это прислал: в соседнем
                // процессе может уже работать новый туннель
                if (srcWarp) {
                    warpUp = false;
                    warpBeat = 0;
                } else if (srcEngine) {
                    engineUp = false;
                    engineBeat = 0;
                    Telemetry.setProxyPort(-1);
                } else {
                    warpUp = false;
                    engineUp = false;
                    warpBeat = 0;
                    engineBeat = 0;
                    Telemetry.setProxyPort(-1);
                }
                // Kill Switch: неожиданный обрыв (не ручной стоп) → тревожный режим.
                // wantOn=true значит пользователь хочет держать туннель; при ручном
                // stopAll() он уже false и тревога не поднимается.
                if (wasUp && wantOn && !connecting && killSwitch != null) {
                    killSwitch.activate();
                }
            }
            if (msg.startsWith("ошибка")) {
                warpMode = false;
                // WARP-ошибку не ретраим автоматически: обычно это мёртвый конфиг
                if (srcWarp) wantOn = false;
            }
            if (msg.startsWith("движок: ошибка") || msg.startsWith("ошибка failed after")
                    || msg.contains("failed after")
                    || (srcEngine && msg.startsWith("ошибка"))) {
                fallbackToAuto();
            }
            appendLog(msg);
            refreshStatus();
        }
    };

    /** Сервер-группа может быть мёртвой: движок отдаёт «failed after 100 attempts»
     *  через пару минут. Не оставляем человека без VPN — один раз пробуем автовыбор. */
    private void fallbackToAuto() {
        if (fallbackTried) return;
        if (warpMode || vpnOn()) return;
        if (!isServerTag(selection)) return;
        fallbackTried = true;
        reconnectCount = 0;
        String failed = selectionTitle();
        // держим «connecting», иначе сторожевой таймер успеет перезапустить
        // тот же мёртвый сервер до срабатывания отката. connectStartedAt обязателен:
        // без него таймаут не сработает и «Подключение…» зависнет навсегда
        connecting = true;
        connectStartedAt = SystemClock.elapsedRealtime();
        ui.postDelayed(() -> {
            if (!wantOn || isFinishing() || isDestroyed()) return;
            toast("«" + failed + "» не отвечает — включаю автовыбор");
            applyAutoSelection();
            startEngine("auto");
        }, 700L);
    }

    /** после отката на автовыбор в списке не должен гореть мёртвый сервер:
     *  иначе следующий тумблер снова уйдёт в те же 75 секунд ожидания. */
    private void applyAutoSelection() {
        selection = "auto";
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString("server_selection", "auto").apply();
        refreshSelectionUi();
    }

    private static boolean isServerTag(String code) {
        if (code == null) return false;
        switch (code) {
            case "auto":
            case "performance":
            case "reliability":
            case "whitelist-ru":
                return false;
            default:
                return true;
        }
    }

    /* используем TextView как кнопку, чтобы не ловить артефакты Button-фона */
    private static final class ButtonLike {
        final TextView v;
        ButtonLike(TextView v) { this.v = v; }
        void setOnClickListener(View.OnClickListener l) { v.setOnClickListener(l); }
        void setEnabled(boolean e) { v.setEnabled(e); v.setAlpha(e ? 1f : 0.45f); }
        void setText(String s) { v.setText(s); }
    }

    @Override
    // 3-аргументный registerReceiver в ветке SDK < 33 — флаг не нужен,
    // lint не видит guard и ругается на строку ниже
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Android 13+: без POST_NOTIFICATIONS уведомление со статистикой не показывается
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 90);
        }

        log = findViewById(R.id.log);
        extraServerContainer = findViewById(R.id.extra_server_container);
        extraPingStatus = findViewById(R.id.extra_ping_status);
        btnPingExtra = findViewById(R.id.btn_ping_extra);

        vpnCard = findViewById(R.id.vpn_card);
        statusText = findViewById(R.id.status_text);
        connectionInstruction = findViewById(R.id.connection_instruction);
        trafficStatsText = findViewById(R.id.traffic_stats_text);
        nodeText = findViewById(R.id.node_text);
        outerCircle = findViewById(R.id.outer_circle_background);
        middleCircle = findViewById(R.id.middle_circle_background);
        powerIcon = findViewById(R.id.power_icon);
        powerHalo = findViewById(R.id.power_halo);
        orbitRing = findViewById(R.id.orbit_ring);
        neonEdge = findViewById(R.id.neon_edge);
        connectRing = findViewById(R.id.connect_ring);
        trafficGraph = findViewById(R.id.traffic_graph);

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
        btnGenAll = new ButtonLike((TextView) findViewById(R.id.btn_gen_all));
        btnExportWarp = new ButtonLike((TextView) findViewById(R.id.btn_export_warp));
        btnWarpParams = new ButtonLike((TextView) findViewById(R.id.btn_warp_params));
        warpStatus = findViewById(R.id.warp_status);
        warpParamsSummary = findViewById(R.id.warp_params_summary);
        warpConfigPreview = findViewById(R.id.warp_config_preview);
        btnConnectWarp = new ButtonLike((TextView) findViewById(R.id.btn_connect_warp));
        btnWarpImport = new ButtonLike((TextView) findViewById(R.id.btn_warp_import));
        warpListContainer = findViewById(R.id.warp_list_container);
        warpCountryRow = findViewById(R.id.warp_country_row);

        View logCopy = findViewById(R.id.btn_log_copy);
        if (logCopy != null) logCopy.setOnClickListener(v -> copyLog());
        View logClear = findViewById(R.id.btn_log_clear);
        if (logClear != null) logClear.setOnClickListener(v -> clearLog());

        TextView core = findViewById(R.id.settings_core);
        if (core != null) {
            core.setText("CORE  BS-ENGINE + AMNEZIAWG\nTUN   TUN → SOCKS / WARP\nUI    vpn-cborchik  //  v"
                    + BuildConfig.VERSION_NAME);
        }
        updateStatus = findViewById(R.id.update_status);
        View btnUpdate = findViewById(R.id.btn_update);
        if (btnUpdate != null) btnUpdate.setOnClickListener(v -> checkUpdates(true));
        // авто-проверка релиза на GitHub: раз в 6 часов, тихо
        UpdateManager.dropStaleCache(this);
        ui.postDelayed(() -> checkUpdates(false), 7000L);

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

        if (btnPingExtra != null) btnPingExtra.setOnClickListener(v -> pingExtraServers());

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

        items.addAll(Store.load(this));
        if (items.isEmpty()) preloadDefaultWarp();
        // разовая чистка осиротевших WARP в списке серверов: старые сборки
        // удаляли WARP только из «МОИ WARP», а во вкладке СЕРВЕРЫ он оставался
        pruneOrphanWarpItems();
        // после перезапуска приложения проводник WARP из prefs может быть пуст
        // (старые сборки не сохраняли его) — берём конфиг из списка, иначе
        // кнопка «подключиться к WARP» молча ничего не делает
        if (generatedWarpRaw == null || generatedWarpRaw.trim().isEmpty()) {
            for (ConfigItem it : items) {
                if (ConfigItem.TYPE_WARP.equals(it.type) && it.raw != null && !it.raw.trim().isEmpty()) {
                    generatedWarpRaw = it.raw;
                    saveWarp(it.raw);
                    break;
                }
            }
        }
        rebuildExtraServers();
        rebuildWarpList();
        startAmbientAnimations();
        showTab(TAB_VPN);
        refreshStatus();
        refreshWarpUi();
        if (savedInstanceState == null) maybeAutoGenCountries();
        selfTest();
        ui.postDelayed(sessionTicker, 1000L);
        ui.removeCallbacks(watchdog);
        ui.postDelayed(watchdog, WATCHDOG_MS);

        IntentFilter filter = new IntentFilter(ACTION_STATE);
        filter.addAction(ACTION_STATS);
        // на 33+ обязателен флаг exported/not-exported; на старых API кастомные
        // broadcast'ы защищаем signature-permission, иначе любое приложение
        // может подделать «статус»/«статистику» нашему UI
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, INTERNAL_PERM, null,
                    Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter, INTERNAL_PERM, null);
        }
        killSwitch = new KillSwitchManager(this);
        displayDensity = getResources().getDisplayMetrics().density;
        if (savedInstanceState == null) askNameForLogs();

        // заставка — только на холодном старте; при пересоздании активити сразу прячем
        if (savedInstanceState == null) {
            playBootAnimation();
        } else {
            View boot = findViewById(R.id.boot_overlay);
            if (boot != null) boot.setVisibility(View.GONE);
        }
    }

    /** Первый запуск: имя для логов. Дальше каждый старт отправляет отчёт в Telegram. */
    private void askNameForLogs() {
        Telemetry.init(this);
        if (Telemetry.hasName()) {
            Telemetry.appStart();
            return;
        }
        final EditText input = new EditText(this);
        input.setHint("например, kindmops");
        input.setSingleLine(true);
        input.setPadding(dp(18), dp(10), dp(18), dp(10));
        new AlertDialog.Builder(this)
                .setTitle("как тебя зовут?")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("ок", (d, w) -> {
                    Telemetry.setUserName(input.getText().toString());
                    Telemetry.appStart();
                    appendLog("логи: " + Telemetry.userName());
                })
                .setNegativeButton("гость", (d, w) -> {
                    Telemetry.setUserName("гость");
                    Telemetry.appStart();
                })
                .show();
    }

    /** Заставка запуска: чёрный оверлей плавно гаснет, интерфейс остаётся под ним. */    private void playBootAnimation() {
        final View boot = findViewById(R.id.boot_overlay);
        final View root = findViewById(R.id.app_root);
        if (root != null) {
            root.setAlpha(1f);
            root.setScaleX(1f);
            root.setScaleY(1f);
        }
        if (boot == null) return;
        boot.setAlpha(1f);
        boot.setVisibility(View.VISIBLE);
        boot.animate().alpha(0f)
                .setStartDelay(1500L)
                .setDuration(700L)
                .setInterpolator(new AccelerateDecelerateInterpolator())
                .withEndAction(() -> boot.setVisibility(View.GONE))
                .start();
    }

    /* ---------------- навигация ---------------- */

    private void showTab(int tab) {
        currentTab = tab;
        // гало дышит только на активной вкладке VPN; скрытые экраны не анимируем
        if (tab == TAB_VPN) { startIdlePulse(); setAmbient(true); }
        else { stopIdlePulse(); setAmbient(false); }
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
        if (tab == TAB_SERVERS) {
            refreshSelectionUi();
            // как только открыли список — пингуем, дальше раз в 45 с
            ui.removeCallbacks(autoPing);
            ui.postDelayed(autoPing, 1200L);
        }
        if (tab == TAB_VPN) refreshStatus();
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
        if (idlePulse == null) {
            // «дыхание» неонового гало под кнопкой: анимация только трансформаций,
            // ничего не аллоцирует в кадре и глохнет вместе с экраном
            idlePulse = ValueAnimator.ofFloat(0f, 1f);
            idlePulse.setDuration(2400L);
            idlePulse.setRepeatCount(ValueAnimator.INFINITE);
            idlePulse.setRepeatMode(ValueAnimator.REVERSE);
            idlePulse.setInterpolator(new AccelerateDecelerateInterpolator());
            idlePulse.addUpdateListener(a -> {
                if (powerHalo == null) return;
                float f = (float) a.getAnimatedValue();
                powerHalo.setAlpha(0.26f + 0.52f * f);
                float s = 0.94f + 0.12f * f;
                powerHalo.setScaleX(s);
                powerHalo.setScaleY(s);
            });
        }
    }

    private void startIdlePulse() {
        if (idlePulse != null && !idlePulse.isStarted()) idlePulse.start();
    }

    private void stopIdlePulse() {
        if (idlePulse != null) idlePulse.cancel();
        if (powerHalo != null) {
            powerHalo.setAlpha(0.55f);
            powerHalo.setScaleX(1f);
            powerHalo.setScaleY(1f);
        }
    }

    private void setAmbient(boolean on) {
        if (ambientRunning == on) return;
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
            if (serverSelections.isEmpty()) {
                selectServerAndConnect("auto");
                return;
            }
            String pick = serverSelections.get(new Random().nextInt(serverSelections.size()));
            toast("случайный сервер: " + serverTitle(pick));
            selectServerAndConnect(pick);
        });
        buildCountryList();
        refreshSelectionUi();
    }

    private void selectServerAndConnect(String code) {
        String prevSelection = selection;
        boolean stuckEngine = connecting && !warpMode && SRC_ENGINE.equals(activeSrc)
                && connectStartedAt > 0
                && SystemClock.elapsedRealtime() - connectStartedAt > 10000L
                && !code.equals(prevSelection);
        extraPicked = false;
        selection = code;
        fallbackTried = false;
        reconnectCount = 0;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("server_selection", code).apply();
        refreshSelectionUi();
        showTab(TAB_VPN);
        lastDetail = "";
        lastNode = "";
        if (stuckEngine) {
            // прошлый сервер всё ещё «подключается» в нативном движке: снимаем
            // зависший процесс, иначе новая сессия встанет в очередь навсегда
            abortEngine();
            ui.postDelayed(() -> {
                if (wantOn && !isFinishing() && !isDestroyed()) startEngine(selection);
            }, 1200L);
            return;
        }
        // если сейчас живёт WARP — startEngineNow сам его погасит; повторный
        // запуск движка поверх движка безопасен (gen-логика в сервисе)
        startEngine(selection);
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

            final Locale ru = new Locale("ru");
            Map<String, List<String>> byBase = new LinkedHashMap<>();
            JSONArray groups = root.optJSONArray("backendGroups");
            if (groups != null) {
                for (int i = 0; i < groups.length(); i++) {
                    String tag = groups.optString(i, "");
                    if (tag.isEmpty()) continue;
                    String base = tagBase(tag);
                    if (base.isEmpty()) continue;
                    List<String> list = byBase.get(base);
                    if (list == null) {
                        list = new ArrayList<>();
                        byBase.put(base, list);
                    }
                    if (!list.contains(tag)) list.add(tag);
                }
            }

            if (byBase.isEmpty()) {
                /* нет списка backend-групп — по одной строке на страну, как раньше */
                List<String> keys = new ArrayList<>();
                for (java.util.Iterator<String> it = countries.keys(); it.hasNext(); ) keys.add(it.next());
                keys.sort((a, b) -> countryName(a, ru).compareToIgnoreCase(countryName(b, ru)));
                for (String key : keys) {
                    serverSelections.add(key);
                    serverTitles.put(key, countryLabel(key));
                    addServerRow(key, countryLabel(key));
                }
                return;
            }

            List<String> bases = new ArrayList<>(byBase.keySet());
            bases.sort((a, b) -> countryName(a, ru).compareToIgnoreCase(countryName(b, ru)));

            for (String base : bases) {
                List<String> tags = byBase.get(base);
                tags.sort((a, b) -> {
                    int na = tagNumber(a);
                    int nb = tagNumber(b);
                    if (na != nb) return Integer.compare(na, nb);
                    return a.compareTo(b);
                });
                String name = countryName(base, ru);
                for (int i = 0; i < tags.size(); i++) {
                    String tag = tags.get(i);
                    String title = name + " " + (i + 1);
                    serverSelections.add(tag);
                    serverTitles.put(tag, title);
                    addServerRow(tag, title);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** «RU010» -> «RU», «SG0» -> «SG». */
    private static String tagBase(String tag) {
        int i = tag == null ? 0 : tag.length();
        while (i > 0 && Character.isDigit(tag.charAt(i - 1))) i--;
        return i <= 0 ? "" : tag.substring(0, i).toUpperCase(Locale.ROOT);
    }

    /** Числовой хвост тега для сортировки: «RU02» -> 2, «RU1» -> 1. */
    private static int tagNumber(String tag) {
        int i = tag == null ? 0 : tag.length();
        while (i > 0 && Character.isDigit(tag.charAt(i - 1))) i--;
        if (i >= tag.length()) return 0;
        try {
            return Integer.parseInt(tag.substring(i));
        } catch (Throwable t) {
            return 0;
        }
    }

    private void addServerRow(final String key, String title) {
        Context ctx = this;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(8);
        row.setLayoutParams(rlp);
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(14), dp(14), dp(14), dp(14));
        row.setBackgroundResource(R.drawable.mode_tile_bg);
        row.setClickable(true);
        row.setFocusable(true);

        TextView flag = new TextView(ctx);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(dp(42), dp(42));
        fp.setMarginEnd(dp(14));
        flag.setLayoutParams(fp);
        flag.setText(countryFlag(tagBase(key)));
        flag.setTextSize(24);
        flag.setIncludeFontPadding(false);
        flag.setGravity(Gravity.CENTER);
        row.addView(flag);

        TextView name = new TextView(ctx);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        name.setLayoutParams(np);
        name.setText(title);
        name.setTextColor(Color.parseColor("#E8F4F6"));
        name.setTextSize(17);
        name.setTypeface(TF_MONO_BOLD);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(name);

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
            default: return serverTitle(selection);
        }
    }

    private String serverTitle(String code) {
        String title = serverTitles.get(code);
        return title != null ? title : countryLabel(code);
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

    /* ---------------- ручные серверы ---------------- */

    private static final Pattern NAME_CODE =
            Pattern.compile("(?<![A-Z])([A-Z]{2})(?![A-Z])");
    private static Set<String> isoCache;

    private static boolean isIsoCountry(String code) {
        if (code == null || code.length() != 2) return false;
        if (isoCache == null) {
            isoCache = new HashSet<>();
            for (String c : Locale.getISOCountries()) isoCache.add(c);
        }
        return isoCache.contains(code);
    }

    /** Строки «дополнительных серверов»: флаг/страна, хост, пинг. */
    private void rebuildExtraServers() {
        if (extraServerContainer == null) return;
        extraServerContainer.removeAllViews();
        extraPingViews.clear();
        extraRows.clear();
        if (items.isEmpty()) {
            if (extraPingStatus != null) extraPingStatus.setText("свои конфиги — во вкладке WARP");
            return;
        }
        if (selected < 0) selected = 0;
        if (selected >= items.size()) selected = items.size() - 1;
        if (extraVisible < EXTRA_PAGE) extraVisible = EXTRA_PAGE;

        final int limit = Math.min(items.size(), extraVisible);
        for (int i = 0; i < limit; i++) {
            final int index = i;
            final ConfigItem item = items.get(i);
            final String code = countryCache.containsKey(item.raw)
                    ? countryCache.get(item.raw) : cacheCountry(item);
            final String[] hp = hostPort(item);
            Long ping = extraPings.get(item.raw);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams erlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            erlp.bottomMargin = dp(8);
            row.setLayoutParams(erlp);
            row.setMinimumHeight(dp(64));
            row.setPadding(dp(12), dp(14), dp(12), dp(14));
            row.setBackgroundResource(R.drawable.mode_tile_bg);
            row.setSelected(i == selected);
            row.setClickable(true);
            row.setFocusable(true);

            TextView flag = new TextView(this);
            LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(dp(42), dp(42));
            fp.setMarginEnd(dp(12));
            flag.setLayoutParams(fp);
            flag.setText(code == null ? "\uD83C\uDF10" : countryFlag(code));
            flag.setTextSize(24);
            flag.setIncludeFontPadding(false);
            flag.setGravity(Gravity.CENTER);
            row.addView(flag);

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView title = new TextView(this);
            String where = code == null ? "Сервер" : countryName(code, new Locale("ru"));
            title.setText(where + "   ·   " + itemProtocol(item));
            title.setTextColor(0xFFE8F4F6);
            title.setTextSize(16);
            title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(title);

            TextView sub = new TextView(this);
            String host = hp[0].isEmpty() ? item.name : hp[0];
            String port = hp[1];
            String tail = host + (port.isEmpty() ? "" : ":" + port);
            if (!item.name.isEmpty() && !item.name.equalsIgnoreCase(host)
                    && !item.name.equalsIgnoreCase(tail)) {
                tail += "   —   " + item.name;
            }
            sub.setText(tail);
            sub.setTextColor(0xFF7A9098);
            sub.setTextSize(12);
            sub.setTypeface(Typeface.MONOSPACE);
            sub.setMaxLines(1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sub);

            row.addView(col);

            TextView pingView = new TextView(this);
            pingView.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            pingView.setGravity(Gravity.CENTER_VERTICAL);
            pingView.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            pingView.setTextSize(12);
            stylePing(pingView, ping);
            extraPingViews.put(item.raw, pingView);
            extraRows.put(item.raw, row);
            row.addView(pingView);

            row.setOnClickListener(v -> selectExtra(index));
            extraServerContainer.addView(row);
            // лёгкий стаггер на первых строках: список «оживает», но без нагрузки на 5000 строк
            if (i < 12) {
                row.setAlpha(0f);
                row.setTranslationX(dp(16));
                row.animate().alpha(1f).translationX(0f)
                        .setStartDelay(28L * i).setDuration(240)
                        .setInterpolator(new AccelerateDecelerateInterpolator()).start();
            }

            View divider = new View(this);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            dlp.setMarginStart(dp(44));
            dlp.setMarginEnd(dp(10));
            divider.setLayoutParams(dlp);
            divider.setBackgroundColor(0x1A2226);
            extraServerContainer.addView(divider);
        }

        if (limit < items.size()) {
            TextView more = new TextView(this);
            more.setText("ПОКАЗАТЬ ЕЩЁ");
            more.setTextColor(0xFF8AC8A8);
            more.setTextSize(10);
            more.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            more.setGravity(Gravity.CENTER);
            more.setPadding(0, dp(10), 0, dp(10));
            more.setClickable(true);
            more.setFocusable(true);
            more.setOnClickListener(v -> {
                extraVisible = Math.min(items.size(), extraVisible + EXTRA_PAGE);
                rebuildExtraServers();
            });
            extraServerContainer.addView(more);
        }

        if (extraPingStatus != null) {
            extraPingStatus.setText("тап — выбрать сервер · «ПИНГ ВСЕХ» — задержка");
        }
    }

    /** Тап по строке: выбрать сервер и сразу подключиться (движок умеет только WARP). */
    private void selectExtra(int index) {
        if (index < 0 || index >= items.size()) return;
        extraPicked = true;
        ConfigItem prev = (selected >= 0 && selected < items.size()) ? items.get(selected) : null;
        selected = index;
        if (prev != null) {
            LinearLayout old = extraRows.get(prev.raw);
            if (old != null) old.setSelected(false);
        }
        ConfigItem now = items.get(index);
        LinearLayout row = extraRows.get(now.raw);
        if (row != null) row.setSelected(true);
        refreshStatus();

        if (!ConfigItem.TYPE_WARP.equals(now.type)) {
            toast(itemProtocol(now) + ": движок пока не подключает этот протокол — "
                    + "работает WARP/WireGuard");
            return;
        }
        if (warpOn() && now.raw.equals(pendingRaw)) {
            toast("этот WARP уже подключён");
            return;
        }
        generatedWarpRaw = now.raw;
        saveWarp(now.raw);
        refreshWarpUi();
        connectWarp(now.raw);
    }

    /** Кэшируемое определение страны: detectCountry делает regex+lookup, дорого на 5000 строк. */
    private String cacheCountry(ConfigItem item) {
        String code;
        try {
            code = detectCountry(item);
        } catch (Throwable t) {
            code = null;
        }
        if (countryCache.size() > 6000) countryCache.clear();
        countryCache.put(item.raw, code);
        return code;
    }

    /** Отрисовка значения пинга без пересоздания строки. */
    private void stylePing(TextView v, Long ping) {
        if (v == null) return;
        if (ping == null) {
            v.setText("—");
            v.setTextColor(Color.parseColor("#FF5A6470"));
        } else if (ping < 0) {
            v.setText("нет");
            v.setTextColor(Color.parseColor("#FFB09090"));
        } else {
            v.setText(ping + " мс");
            v.setTextColor(Color.parseColor(ping < 120 ? "#FF4BFFD8"
                    : (ping < 260 ? "#FFF3C969" : "#FFE09080")));
        }
    }

    /**
     * Пингует ВСЕ серверы списка (WARP + ручные + из подписок) параллельно.
     * Результат прилетает построчно, без пересборки списка — так нет дёрганья
     * и лагов на экране серверов.
     */
    private void pingExtraServers() {
        if (pinging) {
            toast("пинг уже проверяется");
            return;
        }
        if (items.isEmpty()) {
            toast("нет серверов");
            return;
        }
        pinging = true;
        if (btnPingExtra != null) btnPingExtra.setAlpha(0.5f);
        if (extraPingStatus != null) extraPingStatus.setText("проверка пинга: 0/" + items.size());
        final List<ConfigItem> snapshot = new ArrayList<>(items);
        final Set<String> visible = new HashSet<>(extraPingViews.keySet());
        new Thread(() -> {
            final int total = snapshot.size();
            final java.util.concurrent.atomic.AtomicInteger done =
                    new java.util.concurrent.atomic.AtomicInteger();
            final java.util.concurrent.atomic.AtomicInteger ok =
                    new java.util.concurrent.atomic.AtomicInteger();
            final int threads = Math.min(32, Math.max(2, total));
            java.util.concurrent.ExecutorService pool =
                    java.util.concurrent.Executors.newFixedThreadPool(threads);
            try {
                for (final ConfigItem item : snapshot) {
                    pool.submit(() -> {
                        String[] hp = hostPort(item);
                        long ms = -1;
                        if (!hp[0].isEmpty()) {
                            int port = 443;
                            try {
                                if (!hp[1].isEmpty()) port = Integer.parseInt(hp[1]);
                            } catch (Exception ignored) {
                            }
                            // WARP endpoint-порт UDP (2408/500/4500/1701) — TCP на него не ответит.
                            // меряем задержку до хоста по TCP/443 (Cloudflare/любой хост отвечает).
                            if (ConfigItem.TYPE_WARP.equals(item.type)) {
                                int epPort = port;
                                if (epPort == 2408 || epPort == 500 || epPort == 4500 || epPort == 1701 || epPort == 0) {
                                    port = 443;
                                }
                            }
                            ms = Stats.pingTcp(hp[0], port, 1200);
                            // запасной вариант: если нестандартный порт не ответил, пробуем 443
                            if (ms < 0 && port != 443) {
                                ms = Stats.pingTcp(hp[0], 443, 1200);
                            }
                        }
                        if (ms >= 0) ok.incrementAndGet();
                        extraPings.put(item.raw, ms);
                        final int n = done.incrementAndGet();
                        // UI трогаем только для видимых строк и редкого прогресса,
                        // иначе 5000 сообщений в main looper = фризы
                        final boolean onScreen = visible.contains(item.raw);
                        if (onScreen || n % 25 == 0 || n == total) {
                            final long result = ms;
                            runOnUiThread(() -> {
                                if (onScreen) stylePing(extraPingViews.get(item.raw), result);
                                if (extraPingStatus != null && (n % 25 == 0 || n == total)) {
                                    extraPingStatus.setText("проверка пинга: " + n + "/" + total);
                                }
                            });
                        }
                    });
                }
            } finally {
                pool.shutdown();
            }
            // каждый pingTcp ограничен 1.2с; ждём по худшему случаю, потом рубим хвост,
            // иначе после таймаута pinging=false при живом пуле → второй пинг поверх первого
            long waitMs = ((long) (total / threads) + 2L) * 1500L + 5000L;
            try {
                if (!pool.awaitTermination(waitMs, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                    pool.shutdownNow();
                }
            } catch (InterruptedException e) {
                pool.shutdownNow();
            }
            final int answered = ok.get();
            runOnUiThread(() -> {
                pinging = false;
                if (btnPingExtra != null) btnPingExtra.setAlpha(1f);
                if (extraPingStatus != null) {
                    extraPingStatus.setText("пинг: ответили " + answered + " из " + total);
                }
            });
        }, "extra-ping").start();
    }

    /** пинг всех серверов при подключении (в фоне, не блокирует установку туннеля) */
    private void pingAllOnConnect() {
        if (pinging || items.isEmpty()) return;
        pingExtraServers();
    }

    private static String itemProtocol(ConfigItem item) {
        if (ConfigItem.TYPE_WARP.equals(item.type)) return "WARP";
        String low = item.raw == null ? "" : item.raw.toLowerCase(Locale.ROOT);
        if (low.startsWith("vless://")) return "VLESS";
        if (low.startsWith("vmess://")) return "VMESS";
        if (low.startsWith("trojan://")) return "TROJAN";
        if (low.startsWith("ss://")) return "SS";
        if (low.startsWith("socks://")) return "SOCKS";
        return "CONFIG";
    }

    /** Автоопределение страны: флаг в имени, TLD хоста, затем код в имени. */
    private String detectCountry(ConfigItem item) {
        String fromFlag = emojiCountry(item.name);
        if (fromFlag != null) return fromFlag;

        String host = hostPort(item)[0];
        int dot = host.lastIndexOf('.');
        if (dot > 0 && dot < host.length() - 1) {
            String tld = host.substring(dot + 1).toUpperCase(Locale.ROOT);
            if (tld.equals("UK")) return "GB";
            if (isIsoCountry(tld)) return tld;
        }

        String name = item.name == null ? "" : item.name.toUpperCase(Locale.ROOT);
        Matcher m = NAME_CODE.matcher(name);
        while (m.find()) {
            String code = m.group(1);
            if (code.equals("UK")) return "GB";
            if (isIsoCountry(code)) return code;
        }
        return null;
    }

    private static String emojiCountry(String s) {
        if (s == null) return null;
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            int step = Character.charCount(cp);
            if (cp >= 0x1F1E6 && cp <= 0x1F1FF && i + step < s.length()) {
                int cp2 = s.codePointAt(i + step);
                if (cp2 >= 0x1F1E6 && cp2 <= 0x1F1FF) {
                    return "" + (char) ('A' + cp - 0x1F1E6)
                            + (char) ('A' + cp2 - 0x1F1E6);
                }
            }
            i += step;
        }
        return null;
    }

    /** host/port конфига (WARP — Endpoint, vmess — base64 add/port). */
    private static String[] hostPort(ConfigItem item) {
        String host = "";
        String port = "";
        String raw = item.raw == null ? "" : item.raw.trim();
        if (ConfigItem.TYPE_WARP.equals(item.type)) {
            String ep = fieldValue(raw, "endpoint");
            if (ep.startsWith("[")) {
                int end = ep.indexOf(']');
                if (end > 0) {
                    host = ep.substring(1, end);
                    if (end + 2 <= ep.length() && ep.charAt(end + 1) == ':') {
                        port = ep.substring(end + 2);
                    }
                }
            } else {
                int colon = ep.lastIndexOf(':');
                if (colon > 0) {
                    host = ep.substring(0, colon);
                    port = ep.substring(colon + 1);
                } else {
                    host = ep;
                }
            }
            return new String[]{host, port};
        }
        String low = raw.toLowerCase(Locale.ROOT);
        if (low.startsWith("vmess://")) {
            try {
                String b = raw.substring("vmess://".length());
                int hash = b.indexOf('#');
                if (hash >= 0) b = b.substring(0, hash);
                while (b.length() % 4 != 0) b += "=";
                JSONObject v = new JSONObject(new String(
                        android.util.Base64.decode(b, android.util.Base64.DEFAULT),
                        StandardCharsets.UTF_8));
                host = v.optString("add", "");
                port = String.valueOf(v.optInt("port", 443));
            } catch (Throwable ignored) {
            }
            return new String[]{host, port};
        }
        String body = raw;
        int scheme = body.indexOf("://");
        if (scheme >= 0) body = body.substring(scheme + 3);
        int hash = body.indexOf('#');
        if (hash >= 0) body = body.substring(0, hash);
        int q = body.indexOf('?');
        if (q >= 0) body = body.substring(0, q);
        int at = body.lastIndexOf('@');
        if (at >= 0) body = body.substring(at + 1);
        if (body.startsWith("[")) {
            int end = body.indexOf(']');
            if (end > 0) {
                host = body.substring(1, end);
                if (end + 2 <= body.length() && body.charAt(end + 1) == ':') {
                    port = body.substring(end + 2);
                }
            }
        } else {
            int colon = body.lastIndexOf(':');
            if (colon > 0 && body.indexOf(':') == colon) {
                host = body.substring(0, colon);
                port = body.substring(colon + 1);
            } else {
                host = body;
            }
        }
        return new String[]{host, port};
    }

    /* ---------------- WARP ---------------- */

    private void setupWarp() {
        setupWarpCountries();
        btnGenWarp.setOnClickListener(v -> generateWarp());
        if (btnGenAll != null) btnGenAll.setOnClickListener(v -> generateAllWarps());
        if (btnExportWarp != null) btnExportWarp.setOnClickListener(v -> exportWarpsDialog());
        if (btnWarpParams != null) btnWarpParams.setOnClickListener(v -> warpParamsDialog());
        btnConnectWarp.setOnClickListener(v -> {
            if (generatedWarpRaw == null || generatedWarpRaw.trim().isEmpty()) {
                toast("сначала сгенерируй WARP или загрузи конфиг");
                return;
            }
            connectWarp(generatedWarpRaw);
        });
        btnWarpImport.setOnClickListener(v -> pickWarpFile());
        updateWarpParamsSummary();
    }

    /* ---- параметры генерации WARP ---- */

    private int warpMtu() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt("warp_mtu", WarpRegistrar.DEFAULT_MTU);
    }

    private int warpPort() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt("warp_port", WarpRegistrar.DEFAULT_PORT);
    }

    private String warpDns() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString("warp_dns", WarpRegistrar.DEFAULT_DNS);
    }

    private int warpKeepalive() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt("warp_keepalive", WarpRegistrar.DEFAULT_KEEPALIVE);
    }

    private boolean warpMasking() {
        return getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean("warp_mask", true);
    }

    private void updateWarpParamsSummary() {
        if (warpParamsSummary == null) return;
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        StringBuilder s = new StringBuilder("параметры: MTU ").append(warpMtu())
                .append(" · порт ").append(warpPort())
                .append(" · keepalive ").append(warpKeepalive())
                .append(" · маскировка ").append(warpMasking() ? "вкл" : "выкл");
        if (warpMasking()) {
            s.append(" (Jc ").append(sp.getInt("warp_jc", 6))
                    .append(", обманок ").append(sp.getInt("warp_decoys", 5))
                    .append(", разброс ").append(sp.getInt("warp_jitter", 20)).append("%");
            StringBuilder mix = new StringBuilder();
            if (sp.getBoolean("warp_fq", true)) mix.append("QUIC/");
            if (sp.getBoolean("warp_ft", true)) mix.append("TLS/");
            if (sp.getBoolean("warp_fd", true)) mix.append("DNS/");
            if (sp.getBoolean("warp_fike", true)) mix.append("IKE/");
            if (sp.getBoolean("warp_fstun", true)) mix.append("STUN/");
            if (sp.getBoolean("warp_fdtls", false)) mix.append("DTLS/");
            if (sp.getBoolean("warp_fntp", false)) mix.append("NTP/");
            if (mix.length() > 0) {
                mix.setLength(mix.length() - 1);
                s.append(", ").append(mix);
            }
            if (sp.getBoolean("warp_aggr", false)) s.append(", агрессив");
            if (sp.getBoolean("warp_rhost", true)) s.append(", ротация IP");
            if (sp.getBoolean("warp_shuf", true)) s.append(", мешать обманки");
            if (sp.getBoolean("warp_sni", true)) s.append(", SNI");
            s.append(")");
        }
        s.append(" · DNS ").append(warpDns());
        warpParamsSummary.setText(s.toString());
    }

    private interface ParamPick {
        void onPick(String value);
    }

    private void addParamRow(LinearLayout box, String title, String[] options,
                             String current, ParamPick pick) {
        TextView head = new TextView(this);
        head.setText(title);
        head.setTextSize(10);
        head.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        head.setTextColor(Color.parseColor("#FF8AA0B0"));
        head.setPadding(0, dp(8), 0, dp(4));
        box.addView(head);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(row);

        for (final String opt : options) {
            final TextView chip = new TextView(this);
            chip.setText(opt);
            chip.setTextSize(11);
            chip.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setBackgroundResource(R.drawable.settings_dns_chip);
            chip.setClickable(true);
            chip.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(6));
            chip.setLayoutParams(lp);
            chip.setSelected(opt.equals(current));
            chip.setTextColor(Color.parseColor(opt.equals(current) ? "#FF7CFFE2" : "#FF7A9098"));
            chip.setOnClickListener(v -> {
                for (int i = 0; i < row.getChildCount(); i++) {
                    TextView other = (TextView) row.getChildAt(i);
                    boolean on = other == chip;
                    other.setSelected(on);
                    other.setTextColor(Color.parseColor(on ? "#FF7CFFE2" : "#FF7A9098"));
                }
                pick.onPick(opt);
            });
            row.addView(chip);
        }
        box.addView(hs);
    }

    /** Диалог «Параметры WARP»: MTU / порт / keepalive / маскировка / DNS. */
    private void warpParamsDialog() {
        final SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        final int[] mtu = {warpMtu()};
        final int[] port = {warpPort()};
        final int[] ka = {warpKeepalive()};
        final boolean[] mask = {warpMasking()};
        final String[] dns = {warpDns()};
        final int[] jc = {sp.getInt("warp_jc", 6)};
        final int[] dec = {sp.getInt("warp_decoys", 5)};
        final int[] jit = {sp.getInt("warp_jitter", 20)};
        final boolean[] fq = {sp.getBoolean("warp_fq", true)};
        final boolean[] ft = {sp.getBoolean("warp_ft", true)};
        final boolean[] fd = {sp.getBoolean("warp_fd", true)};
        final boolean[] fike = {sp.getBoolean("warp_fike", true)};
        final boolean[] fstun = {sp.getBoolean("warp_fstun", true)};
        final boolean[] fdtls = {sp.getBoolean("warp_fdtls", false)};
        final boolean[] fntp = {sp.getBoolean("warp_fntp", false)};
        final boolean[] aggr = {sp.getBoolean("warp_aggr", false)};
        final boolean[] mtuAuto = {sp.getBoolean("warp_mtuauto", false)};
        final boolean[] rhost = {sp.getBoolean("warp_rhost", true)};
        final boolean[] shuf = {sp.getBoolean("warp_shuf", true)};
        final boolean[] sni = {sp.getBoolean("warp_sni", true)};

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(4), dp(18), dp(4));

        TextView note = new TextView(this);
        note.setText("WARP — anycast: страна влияет только на метку конфига. "
                + "MTU 1280 — стабильнее, 1360 — быстрее, 1420 — риск фрагментации. "
                + "keepalive 25 держит NAT открытым. Маскировка = AmneziaWG-обманки "
                + "(QUIC/TLS/DNS-пакеты + рандомный мусор) + перебор портов 443/500/4500/53. "
                + "Jc — сколько мусорных пакетов идёт перед handshake; обманки I — "
                + "сколько спец-пакетов слать; разброс J — на сколько % «пляшут» размеры. "
                + "Агрессивный режим льёт больше мусора (заметнее в логах провайдера).");
        note.setTextSize(10);
        note.setTypeface(Typeface.MONOSPACE);
        note.setTextColor(Color.parseColor("#FF7A9098"));
        box.addView(note);

        addParamRow(box, "MTU", new String[]{"1280", "1360", "1420"},
                String.valueOf(mtu[0]), v -> mtu[0] = parseIntSafe(v, WarpRegistrar.DEFAULT_MTU));
        addParamRow(box, "ПОРТ", new String[]{"443", "500", "4500", "1701", "53", "2408"},
                String.valueOf(port[0]), v -> port[0] = parseIntSafe(v, WarpRegistrar.DEFAULT_PORT));
        addParamRow(box, "KEEPALIVE (С)", new String[]{"0", "15", "25", "50"},
                String.valueOf(ka[0]), v -> ka[0] = parseIntSafe(v, WarpRegistrar.DEFAULT_KEEPALIVE));
        addParamRow(box, "МАСКИРОВКА DPI", new String[]{"вкл", "выкл"},
                mask[0] ? "вкл" : "выкл", v -> mask[0] = "вкл".equals(v));
        addParamRow(box, "МУСОР Jc (ПАКЕТОВ)", new String[]{"4", "6", "8", "12"},
                String.valueOf(jc[0]), v -> jc[0] = parseIntSafe(v, 6));
        addParamRow(box, "ОБМАНОК I (2..5)", new String[]{"2", "3", "4", "5"},
                String.valueOf(dec[0]), v -> dec[0] = parseIntSafe(v, 5));
        addParamRow(box, "РАЗБРОС J, %", new String[]{"0", "10", "20", "35", "50"},
                String.valueOf(jit[0]), v -> jit[0] = parseIntSafe(v, 20));
        addParamRow(box, "QUIC-ОБМАНКА", new String[]{"вкл", "выкл"},
                fq[0] ? "вкл" : "выкл", v -> fq[0] = "вкл".equals(v));
        addParamRow(box, "TLS-ОБМАНКА", new String[]{"вкл", "выкл"},
                ft[0] ? "вкл" : "выкл", v -> ft[0] = "вкл".equals(v));
        addParamRow(box, "TLS С ЖИВЫМ SNI (правдоподобнее)", new String[]{"вкл", "выкл"},
                sni[0] ? "вкл" : "выкл", v -> sni[0] = "вкл".equals(v));
        addParamRow(box, "МЕШАТЬ ПОРЯДОК ОБМАНОК", new String[]{"вкл", "выкл"},
                shuf[0] ? "вкл" : "выкл", v -> shuf[0] = "вкл".equals(v));
        addParamRow(box, "DNS-ОБМАНКА", new String[]{"вкл", "выкл"},
                fd[0] ? "вкл" : "выкл", v -> fd[0] = "вкл".equals(v));
        addParamRow(box, "IKE/IPsec-ОБМАНКА (порт 500)", new String[]{"вкл", "выкл"},
                fike[0] ? "вкл" : "выкл", v -> fike[0] = "вкл".equals(v));
        addParamRow(box, "STUN-ОБМАНКА (звонки/WebRTC)", new String[]{"вкл", "выкл"},
                fstun[0] ? "вкл" : "выкл", v -> fstun[0] = "вкл".equals(v));
        addParamRow(box, "DTLS-ОБМАНКА (медиа)", new String[]{"вкл", "выкл"},
                fdtls[0] ? "вкл" : "выкл", v -> fdtls[0] = "вкл".equals(v));
        addParamRow(box, "NTP-ОБМАНКА (порт 123, живёт дольше всех)", new String[]{"вкл", "выкл"},
                fntp[0] ? "вкл" : "выкл", v -> fntp[0] = "вкл".equals(v));
        addParamRow(box, "АГРЕССИВНЫЙ РЕЖИМ", new String[]{"вкл", "выкл"},
                aggr[0] ? "вкл" : "выкл", v -> aggr[0] = "вкл".equals(v));
        addParamRow(box, "MTU АВТО (1280/1360/1420)", new String[]{"вкл", "выкл"},
                mtuAuto[0] ? "вкл" : "выкл", v -> mtuAuto[0] = "вкл".equals(v));
        addParamRow(box, "РОТАЦИЯ ANYCAST-IP", new String[]{"вкл", "выкл"},
                rhost[0] ? "вкл" : "выкл", v -> rhost[0] = "вкл".equals(v));
        addParamRow(box, "DNS", new String[]{"1.1.1.1, 1.0.0.1", "8.8.8.8, 8.8.4.4", "1.1.1.1"},
                dns[0], v -> dns[0] = v);

        new android.app.AlertDialog.Builder(this)
                .setTitle("Параметры WARP")
                .setView(box)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Принять", (d, w) -> {
                    sp.edit()
                            .putInt("warp_mtu", mtu[0])
                            .putInt("warp_port", port[0])
                            .putInt("warp_keepalive", ka[0])
                            .putBoolean("warp_mask", mask[0])
                            .putInt("warp_jc", jc[0])
                            .putInt("warp_decoys", dec[0])
                            .putInt("warp_jitter", jit[0])
                            .putBoolean("warp_fq", fq[0])
                            .putBoolean("warp_ft", ft[0])
                            .putBoolean("warp_fd", fd[0])
                            .putBoolean("warp_fike", fike[0])
                            .putBoolean("warp_fstun", fstun[0])
                            .putBoolean("warp_fdtls", fdtls[0])
                            .putBoolean("warp_fntp", fntp[0])
                            .putBoolean("warp_aggr", aggr[0])
                            .putBoolean("warp_mtuauto", mtuAuto[0])
                            .putBoolean("warp_rhost", rhost[0])
                            .putBoolean("warp_shuf", shuf[0])
                            .putBoolean("warp_sni", sni[0])
                            .putString("warp_dns", dns[0])
                            .apply();
                    updateWarpParamsSummary();
                    toast("параметры WARP: MTU " + mtu[0] + ", порт " + port[0]
                            + ", keepalive " + ka[0]);
                })
                .show();
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return fallback;
        }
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

    /* ---- экспорт WARP в другие приложения ---- */

    private List<String[]> collectWarpExportEntries() {
        List<String[]> out = new ArrayList<>();
        Set<String> seenRaw = new HashSet<>();
        JSONArray arr = warpEntries();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String raw = o.optString("raw");
            if (raw.isEmpty() || !seenRaw.add(raw)) continue;
            out.add(new String[]{o.optString("name"), raw});
        }
        for (ConfigItem it : items) {
            if (it == null || !ConfigItem.TYPE_WARP.equals(it.type)) continue;
            if (it.raw == null || it.raw.isEmpty() || !seenRaw.add(it.raw)) continue;
            out.add(new String[]{it.name, it.raw});
        }
        // страновые — первыми в каноническом порядке кнопки «ВСЕ СТРАНЫ»
        List<String[]> sorted = new ArrayList<>();
        for (String code : WARP_COUNTRIES) {
            for (int i = 0; i < out.size(); i++) {
                String[] e = out.get(i);
                if (e != null && e[1] != null
                        && Pattern.compile("(?m)^#\\s*" + code + "\\s*$").matcher(e[1]).find()) {
                    sorted.add(e);
                    out.set(i, null);
                    break;
                }
            }
        }
        for (String[] e : out) if (e != null) sorted.add(e);
        return sorted;
    }

    private void exportWarpsDialog() {
        final List<String[]> entries = collectWarpExportEntries();
        if (entries.isEmpty()) {
            toast("пока нет WARP — нажми «WARP · ВСЕ СТРАНЫ»");
            return;
        }
        String msg = "Найдено WARP: " + entries.size() + "\n\n"
                + "AmneziaWG (iPhone/Android): ZIP с маскировкой. На Android файл скачивается в «Загрузки», "
                + "в AmneziaWG нажми + → «Импорт из файла или архива». На iPhone открой ZIP в AmneziaWG.\n\n"
                + "WG Tunnel / WireGuard: чистый ZIP без маскировки (WG Tunnel принимает ZIP прямо из «Поделиться»).";
        String[] itemsTxt = {
                "AmneziaWG · скачать ZIP в «Загрузки» (с маскировкой)",
                "AmneziaWG · поделиться ZIP (Telegram, файлы, другие)",
                "WG Tunnel / WireGuard · скачать чистый ZIP",
                "WG Tunnel · отправить ZIP прямо в приложение",
        };
        new AlertDialog.Builder(this)
                .setTitle("Экспорт WARP")
                .setMessage(msg)
                .setItems(itemsTxt, (d, which) -> {
                    if (which == 0) prepareWarpZip(true, false, "WARP-AmneziaWG.zip");
                    else if (which == 1) prepareWarpZip(true, true, "WARP-AmneziaWG.zip");
                    else if (which == 2) prepareWarpZip(false, false, "WARP-WireGuard.zip");
                    else prepareWarpZip(false, true, "WARP-WireGuard.zip");
                })
                .setNegativeButton("отмена", null)
                .show();
    }

    private void prepareWarpZip(boolean keepMask, boolean share, String fileName) {
        final List<String[]> entries = collectWarpExportEntries();
        toast("собираю ZIP…");
        new Thread(() -> {
            File out = new File(new File(getCacheDir(), "exports"), fileName);
            try {
                int count = WarpExport.buildZip(entries, keepMask, out, WARP_COUNTRIES, WARP_COUNTRY_NAMES);
                final int n = count;
                runOnUiThread(() -> {
                    if (share) shareWarpZip(out);
                    else saveWarpZip(out);
                    warpStatus.setText("экспортировано конфигов: " + n + " · " + out.getName());
                });
            } catch (Throwable t) {
                runOnUiThread(() -> toast("экспорт не удался: " + t.getMessage()));
            }
        }, "warp-export-build").start();
    }

    private void saveWarpZip(File zip) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, zip.getName());
                cv.put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/zip");
                cv.put(android.provider.MediaStore.Downloads.RELATIVE_PATH,
                        android.os.Environment.DIRECTORY_DOWNLOADS);
                android.net.Uri uri = getContentResolver().insert(
                        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) throw new java.io.IOException("MediaStore вернул null");
                try (InputStream in = new java.io.FileInputStream(zip);
                     OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new java.io.IOException("нет доступа к Downloads");
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.flush();
                } catch (Throwable t) {
                    try { getContentResolver().delete(uri, null, null); } catch (Throwable ignored) { }
                    throw t;
                }
                toast("Сохранено в Загрузки: " + zip.getName()
                        + "\nAmneziaWG → + → импорт из файла или архива");
            } catch (Throwable t) {
                toast("не удалось сохранить в Загрузки: " + t.getMessage());
            }
            return;
        }
        pendingExportZip = zip;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("application/zip");
        i.putExtra(Intent.EXTRA_TITLE, zip.getName());
        try {
            startActivityForResult(i, REQ_EXPORT_ZIP);
        } catch (Throwable t) {
            pendingExportZip = null;
            shareWarpZip(zip);
        }
    }

    private void shareWarpZip(File zip) {
        try {
            android.net.Uri uri = ExportProvider.uriFor(zip);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/zip");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.putExtra(Intent.EXTRA_SUBJECT, zip.getName());
            send.setClipData(ClipData.newRawUri(zip.getName(), uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, "Отправить WARP ZIP в…");
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(chooser);
        } catch (Throwable t) {
            toast("не удалось открыть отправку: " + t.getMessage());
        }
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
        final int max = 8 * 1024 * 1024;
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) throw new IllegalStateException("пустой файл");
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > max) throw new IllegalStateException("файл больше 8 МБ");
                bos.write(buf, 0, n);
            }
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

    /** профиль создан кнопкой «ВСЕ СТРАНЫ»: имя оканчивается на страну. */
    private static boolean isCountryWarpName(String name) {
        if (name == null) return false;
        for (String ru : WARP_COUNTRY_NAMES) {
            if (name.endsWith(" " + ru)) return true;
        }
        return false;
    }

    /**
     * «МОИ WARP» (warp_saved) — источник истины. WARP-записи в items (вкладка
     * СЕРВЕРЫ), которых там уже нет, — мусор от старых удалений: убираем.
     * Если warp_saved пуст (старая сборка/первый запуск) — не трогаем.
     */
    private void pruneOrphanWarpItems() {
        try {
            JSONArray arr = warpEntries();
            if (arr.length() == 0) return;
            java.util.Set<String> raws = new java.util.HashSet<>();
            java.util.Set<String> names = new java.util.HashSet<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String r = o.optString("raw");
                String n = o.optString("name");
                if (r != null && !r.isEmpty()) raws.add(r);
                if (n != null && !n.isEmpty()) names.add(n);
            }
            ConfigItem selBefore = (selected >= 0 && selected < items.size()) ? items.get(selected) : null;
            boolean changed = false;
            for (int i = items.size() - 1; i >= 0; i--) {
                ConfigItem it = items.get(i);
                if (it == null || !ConfigItem.TYPE_WARP.equals(it.type)) continue;
                if (raws.contains(it.raw) || names.contains(it.name)) continue;
                items.remove(i);
                changed = true;
            }
            if (changed) {
                if (selBefore != null) {
                    int ns = items.indexOf(selBefore);
                    if (ns >= 0) selected = ns;
                    else { selected = 0; extraPicked = false; }
                }
                if (selected >= items.size()) selected = items.size() - 1;
                if (selected < 0) selected = 0;
                Store.save(this, items);
            }
        } catch (Throwable ignored) {
        }
    }

    /** убирает прежние страновые WARP-профили из списка и из серверов. */
    private void pruneCountryWarps() {
        JSONArray arr = warpEntries();
        JSONArray next = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (!isCountryWarpName(o.optString("name"))) next.put(o);
        }
        persistWarpEntries(next);
        boolean changed = false;
        for (int i = items.size() - 1; i >= 0; i--) {
            ConfigItem it = items.get(i);
            if (ConfigItem.TYPE_WARP.equals(it.type) && isCountryWarpName(it.name)) {
                items.remove(i);
                changed = true;
            }
        }
        if (changed) {
            selected = 0;
            extraPicked = false;
            Store.save(this, items);
        }
    }

    /** пачка новых серверов: один Store.save и один rebuild вместо 30. */
    private void addConfigItemsBatch(List<ConfigItem> batch) {
        for (ConfigItem item : batch) {
            for (int i = items.size() - 1; i >= 0; i--) {
                ConfigItem old = items.get(i);
                if (old.raw.equals(item.raw)
                        || (ConfigItem.TYPE_WARP.equals(old.type) && old.name.equals(item.name))) {
                    items.remove(i);
                }
            }
        }
        items.addAll(0, batch);
        selected = 0;
        extraPicked = false;
        Store.save(this, items);
        rebuildExtraServers();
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
                if (name.equals(o.optString("name"))) continue;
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
        String removedName = victim == null ? null : victim.optString("name");
        ConfigItem selBefore = (selected >= 0 && selected < items.size()) ? items.get(selected) : null;
        JSONArray next = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            if (i == index) continue;
            JSONObject o = arr.optJSONObject(i);
            if (o != null) next.put(o);
        }
        persistWarpEntries(next);
        // тот же WARP лежит ещё и в списке серверов (items, вкладка СЕРВЕРЫ):
        // без синхронного удаления он оставался там после удаления из «МОИ WARP»
        boolean itemsChanged = false;
        for (int i = items.size() - 1; i >= 0; i--) {
            ConfigItem it = items.get(i);
            if (it == null || !ConfigItem.TYPE_WARP.equals(it.type)) continue;
            boolean sameRaw = removed != null && !removed.isEmpty() && removed.equals(it.raw);
            boolean sameName = removedName != null && !removedName.isEmpty() && removedName.equals(it.name);
            if (sameRaw || sameName) {
                items.remove(i);
                itemsChanged = true;
            }
        }
        if (itemsChanged) {
            if (selBefore != null) {
                int ns = items.indexOf(selBefore);
                if (ns >= 0) selected = ns;
                else { selected = 0; extraPicked = false; }
            }
            if (selected >= items.size()) selected = items.size() - 1;
            if (selected < 0) selected = 0;
            Store.save(this, items);
            rebuildExtraServers();
        }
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
        final int mtu = warpMtu();
        final int port = warpPort();
        final int ka = warpKeepalive();
        final boolean mask = warpMasking();
        final String dns = warpDns();
        final WarpRegistrar.MaskOpts mo =
                WarpRegistrar.MaskOpts.fromPrefs(getSharedPreferences(PREFS, MODE_PRIVATE));
        warpStatus.setText("собираю WARP · " + countryFlag(want) + " "
                + warpCountryName(want) + " · MTU " + mtu + " · порт " + port + "...");
        new Thread(() -> {
            String cfg = null;
            String err = null;
            try {
                String template = null;
                try {
                    template = readAsset("warp_test.conf");
                } catch (Throwable ignored) {
                }
                cfg = WarpRegistrar.register(mtu, port, dns, ka, template, mask, mo,
                        getSharedPreferences(PREFS, MODE_PRIVATE));
                if (cfg != null && !"random".equals(want)) {
                    int ci = 0;
                    for (int i = 0; i < WARP_COUNTRIES.length; i++) {
                        if (WARP_COUNTRIES[i].equals(want)) { ci = i; break; }
                    }
                    cfg = WarpRegistrar.retarget(cfg,
                            WarpRegistrar.ANYCAST_HOSTS[ci % WarpRegistrar.ANYCAST_HOSTS.length]);
                }
                // метка страны: конфиги разных стран с одинаковым anycast-хостом
                // иначе совпадают байт в байт и затирают друг друга
                if (cfg != null) cfg = "# " + want + "\n" + cfg;
            } catch (Throwable t) {
                err = t.getMessage() == null ? t.toString() : t.getMessage();
            }
            final String outCfg = cfg;
            final String outErr = err;
            runOnUiThread(() -> {
                btnGenWarp.setEnabled(true);
                if (outCfg == null) {
                    warpStatus.setText("не удалось сгенерировать: " + outErr);
                    toast("WARP: " + outErr);
                    return;
                }
                String label = "WARP · " + countryFlag(want) + " " + warpCountryName(want);
                generatedWarpRaw = outCfg;
                saveWarp(outCfg);
                addWarpEntry(outCfg, label);
                addConfigItem(new ConfigItem(ConfigItem.TYPE_WARP, label, outCfg));
                refreshWarpUi();
                warpStatus.setText("готово ✓ " + countryFlag(want) + " " + warpCountryName(want)
                        + " · MTU " + mtu + " · порт " + port);
                toast("WARP: " + warpCountryName(want));
            });
        }, "warp-gen").start();
    }

    /** Первый запуск (человек скачал APK с гитхаба): сразу готовим 30 стран,
     * чтобы он не искал кнопку «ВСЕ СТРАНЫ». Один раз; если стран нет —
     * пробуем снова на следующем холодном старте. */
    private void maybeAutoGenCountries() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        // 2.8: Россия убрана, Норвегия добавлена. У кого уже есть 30 стран,
        // одной не хватает — пересобираем набор целиком.
        boolean migrated = pruneRussiaWarps();
        if (p.getBoolean("warp_auto_gen", false)) {
            if (!migrated) return;
            appendLog("миграция стран: Россия → Норвегия");
            generateAllWarps();
            return;
        }
        JSONArray entries = warpEntries();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject o = entries.optJSONObject(i);
            if (o != null && isCountryWarpName(o.optString("name", ""))) {
                p.edit().putBoolean("warp_auto_gen", true).apply();
                return;
            }
        }
        appendLog("первый запуск: готовлю 30 стран WARP");
        generateAllWarps();
    }

    /** выкидывает старые профили «WARP · Россия» из списка и серверов. */
    private boolean pruneRussiaWarps() {
        JSONArray arr = warpEntries();
        JSONArray next = new JSONArray();
        boolean changed = false;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (o.optString("name", "").endsWith(" Россия")) { changed = true; continue; }
            next.put(o);
        }
        if (changed) persistWarpEntries(next);
        for (int i = items.size() - 1; i >= 0; i--) {
            ConfigItem it = items.get(i);
            if (ConfigItem.TYPE_WARP.equals(it.type) && it.name.endsWith(" Россия")) {
                items.remove(i);
                changed = true;
            }
        }
        if (changed) {
            selected = 0;
            extraPicked = false;
            Store.save(this, items);
        }
        return changed;
    }

    /**
     * Один свежий ключ + пул anycast-хостов Cloudflare = набор WARP-профилей
     * «по странам» в списке серверов. Ключ один, поэтому не долбим API на каждую страну.
     */
    private void generateAllWarps() {
        if (btnGenAll != null) btnGenAll.setEnabled(false);
        btnGenWarp.setEnabled(false);
        final int mtu = warpMtu();
        final int port = warpPort();
        final int ka = warpKeepalive();
        final boolean mask = warpMasking();
        final String dns = warpDns();
        final WarpRegistrar.MaskOpts mo =
                WarpRegistrar.MaskOpts.fromPrefs(getSharedPreferences(PREFS, MODE_PRIVATE));
        warpStatus.setText("собираю WARP для всех стран...");
        new Thread(() -> {
            String base = null;
            String err = null;
            try {
                String template = null;
                try {
                    template = readAsset("warp_test.conf");
                } catch (Throwable ignored) {
                }
                base = WarpRegistrar.register(mtu, port, dns, ka, template, mask, mo,
                        getSharedPreferences(PREFS, MODE_PRIVATE));
            } catch (Throwable t) {
                err = t.getMessage() == null ? t.toString() : t.getMessage();
            }
            final String baseCfg = base;
            final String outErr = err;
            runOnUiThread(() -> {
                btnGenWarp.setEnabled(true);
                if (btnGenAll != null) btnGenAll.setEnabled(true);
                if (baseCfg == null) {
                    warpStatus.setText("не удалось сгенерировать: " + outErr);
                    toast("WARP: " + outErr);
                    return;
                }
                String last = null;
                // «ВСЕ СТРАНЫ» заменяет прежние страновые профили: иначе список
                // копит по 30 дублей при каждом нажатии
                pruneCountryWarps();
                JSONArray saved = warpEntries();
                JSONArray next = new JSONArray();
                List<ConfigItem> batch = new java.util.ArrayList<>();
                for (int i = 0; i < WARP_COUNTRIES.length; i++) {
                    String code = WARP_COUNTRIES[i];
                    String host = WarpRegistrar.ANYCAST_HOSTS[
                            i % WarpRegistrar.ANYCAST_HOSTS.length];
                    // метка страны делает конфиг уникальным: без неё профили
                    // с одинаковым anycast-хостом совпадали и затирали друг друга
                    String cfg = "# " + code + "\n" + WarpRegistrar.retarget(baseCfg, host);
                    String label = "WARP · " + countryFlag(code) + " " + warpCountryName(code);
                    last = cfg;
                    batch.add(new ConfigItem(ConfigItem.TYPE_WARP, label, cfg));
                    try {
                        next.put(new JSONObject()
                                .put("name", label)
                                .put("raw", cfg)
                                .put("ts", System.currentTimeMillis()));
                    } catch (Exception ignored) {
                    }
                }
                for (int i = 0; i < saved.length(); i++) {
                    JSONObject o = saved.optJSONObject(i);
                    if (o != null) next.put(o);
                }
                persistWarpEntries(next);
                addConfigItemsBatch(batch);
                rebuildWarpList();
                if (last != null) {
                    generatedWarpRaw = last;
                    saveWarp(last);
                }
                refreshWarpUi();
                getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putBoolean("warp_auto_gen", true).apply();
                warpStatus.setText("готово ✓ " + WARP_COUNTRIES.length + " WARP · все страны");
                toast("WARP: " + WARP_COUNTRIES.length + " стран");
            });
        }, "warp-all").start();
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
        // не плодим одинаковые строки: старую версию убираем, новую кладём наверх
        for (int i = items.size() - 1; i >= 0; i--) {
            ConfigItem old = items.get(i);
            if (old.raw.equals(item.raw)
                    || (ConfigItem.TYPE_WARP.equals(old.type) && old.name.equals(item.name))) {
                items.remove(i);
            }
        }
        items.add(0, item);
        selected = 0;
        extraPicked = false;
        Store.save(this, items);
        rebuildExtraServers();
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
        // «Подключение…» тоже гасим: иначе повторный тап во время нативного
        // start просто запускал ещё одну сессию поверх зависшей.
        // wantOn — то, что пользователь уже нажал «подключить»: по нему тап
        // ВСЕГДА отменяет, даже если UI успел потерять connecting/статистику
        // (сервис завис в нативном start) — раньше это выглядело как вечное
        // «Подключение…», которое нельзя отменить.
        if (wantOn || vpnOn() || connecting) {
            stopAll();
            return;
        }
        fallbackTried = false;
        reconnectCount = 0;
        if (extraPicked && selected >= 0 && selected < items.size()) {
            ConfigItem it = items.get(selected);
            if (ConfigItem.TYPE_WARP.equals(it.type)) {
                connectWarp(it.raw);
                return;
            }
            toast("движок не умеет " + itemProtocol(it) + " — выбери WARP или страну");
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
        // сначала гасим WARP: два VpnService одновременно дерутся за tun и
        // система рвёт предыдущий туннель (раньше это выглядело как вылет).
        // stopService тут не годится: система держит сервис через bind, и без
        // ACTION_STOP его tun/уведомление жили бы до принудительного отзыва.
        // Шлём всегда — activeSrc/beat могут быть пусты после перезапуска UI.
        sendStop(WarpTunnelService.class, WarpTunnelService.ACTION_STOP);
        activeSrc = SRC_ENGINE;
        stopService(new Intent(this, WarpTunnelService.class));
        warpUp = false;
        warpBeat = 0;
        wantOn = true;
        Intent i = new Intent(this, EngineVpnService.class);
        i.setAction(EngineVpnService.ACTION_START);
        i.putExtra(EngineVpnService.EXTRA_SELECTION, pendingSelection);
        if (!startFg(i)) {
            toast("система не дала запустить VPN");
            stopAll();
            return;
        }
        connecting = true;
        connectStartedAt = SystemClock.elapsedRealtime();
        warpMode = false;
        resetStats();
        lastDetail = "";
        lastNode = "";
        refreshStatus();
        pingAllOnConnect();
    }

    private void connectWarp(String raw) {
        warpMode = true;
        fallbackTried = false;
        pendingAction = 2;
        pendingRaw = raw;
        if (ensureVpnPermission()) startWarpNow();
    }

    private void startWarpNow() {
        // гасим обычный движок, иначе он останется держать свой tun и Go-рантайм
        sendStop(EngineVpnService.class, EngineVpnService.ACTION_STOP);
        activeSrc = SRC_WARP;
        stopService(new Intent(this, EngineVpnService.class));
        engineUp = false;
        engineBeat = 0;
        wantOn = true;
        Intent i = new Intent(this, WarpTunnelService.class);
        i.setAction(WarpTunnelService.ACTION_START);
        i.putExtra(WarpTunnelService.EXTRA_RAW, pendingRaw);
        if (!startFg(i)) {
            toast("система не дала запустить VPN");
            stopAll();
            return;
        }
        connecting = true;
        connectStartedAt = SystemClock.elapsedRealtime();
        warpMode = true;
        resetStats();
        lastDetail = "";
        lastNode = "";
        showTab(TAB_VPN);
        refreshStatus();
        pingAllOnConnect();
    }

    /** Зависший нативный start нельзя прервать иначе как сняв процесс :engine:
     *  иначе он держит nativeLock и блокирует любой следующий запуск движка. */
    private void abortEngine() {
        sendStop(EngineVpnService.class, EngineVpnService.ACTION_ABORT);
    }

    /** То же для WARP: нативный awgTurnOn на мёртвом endpoint'е может висеть
     *  минутами под nativeLock — обычный ACTION_STOP его не прервёт, поэтому
     *  снимаем процесс :warp. */
    private void abortWarp() {
        sendStop(WarpTunnelService.class, WarpTunnelService.ACTION_ABORT);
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
        } else if (requestCode == REQ_EXPORT_ZIP) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null
                    || pendingExportZip == null) {
                pendingExportZip = null;
                return;
            }
            final File src = pendingExportZip;
            pendingExportZip = null;
            android.net.Uri dst = data.getData();
            new Thread(() -> {
                try (InputStream in = new java.io.FileInputStream(src);
                     OutputStream out = getContentResolver().openOutputStream(dst, "wt")) {
                    if (out == null) throw new java.io.IOException("нет доступа к файлу");
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    out.flush();
                    runOnUiThread(() -> toast("ZIP сохранён: " + dst.getLastPathSegment()
                            + "\nВ AmneziaWG: + → импорт из файла или архива"));
                } catch (Throwable t) {
                    runOnUiThread(() -> toast("не удалось сохранить ZIP: " + t.getMessage()));
                }
            }, "warp-export-copy").start();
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

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    private void stopAll() {
        // если WARP ещё «подключается», нативный awgTurnOn мог зависнуть под
        // nativeLock: обычный ACTION_STOP его не прервёт — снимаем процесс :warp
        if (connecting && warpMode) abortWarp();
        // stopService() не вызывает onDestroy у VpnService, пока систему держит
        // bind (VPN поднят): туннель и уведомление остаются жить, а статистика
        // продолжает приходить — UI снова показывает «Подключено». Настоящая
        // остановка — явный ACTION_STOP внутри сервиса.
        activeSrc = "";
        ignoreBroadcastsUntil = SystemClock.elapsedRealtime() + 500L;
        // шлём ACTION_STOP всегда, не полагаясь на свежесть статистики:
        // после перезапуска процесса beat ещё не пришёл, а туннель уже живой —
        // иначе stopService не закрывает bind'нутый VpnService
        sendStop(WarpTunnelService.class, WarpTunnelService.ACTION_STOP);
        sendStop(EngineVpnService.class, EngineVpnService.ACTION_STOP);
        stopService(new Intent(this, WarpTunnelService.class));
        stopService(new Intent(this, EngineVpnService.class));
        wantOn = false;
        reconnectCount = 0;
        connectStartedAt = 0;
        warpUp = false;
        engineUp = false;
        warpBeat = 0;
        engineBeat = 0;
        connecting = false;
        warpMode = false;
        lastDetail = "";
        lastNode = "";
        if (killSwitch != null) killSwitch.deactivate();
        resetStats();
        appendLog("остановка...");
        refreshStatus();
    }

    /** Отправляет сервису его ACTION_STOP/ABORT. Если сервис уже дох или
     *  система не пускает фоновый start — пробуем foreground, затем stopService.
     *  НЕ логируем: Telemetry считает 'fail' ошибкой и шлёт ⚠️ в Telegram. */
    private void sendStop(Class<?> svc, String action) {
        Intent i = new Intent(this, svc);
        i.setAction(action);
        try {
            startService(i);
            return;
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                startForegroundService(i);
                return;
            } catch (Throwable ignored) {
            }
        }
        try {
            stopService(new Intent(this, svc));
        } catch (Throwable ignored) {
        }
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

    /** Живой ли WARP-сервис: подтверждаем по свежей статистике, а не по static-флагу
     *  (сервис в отдельном процессе, его статики здесь не видны). */
    private boolean warpOn() {
        if (warpUp && SystemClock.elapsedRealtime() - warpBeat > BEAT_TTL) warpUp = false;
        return warpUp;
    }

    private boolean engineOn() {
        if (engineUp && SystemClock.elapsedRealtime() - engineBeat > BEAT_TTL) engineUp = false;
        return engineUp;
    }

    private boolean vpnOn() {
        return warpOn() || engineOn();
    }

    /** Живая сводка сессии: время, канал, средняя/пиковая скорость, объёмы. */
    private void updateSession() {
        if (sessionUptime == null) return;
        if (currentTab != TAB_VPN) return;
        boolean on = vpnOn();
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
        sessionChannel.setText(warpOn() || warpMode ? "WARP / WG" : "BS-ENGINE");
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
        boolean on = vpnOn();
        boolean busy = connecting && !on;
        int visual = on ? 2 : (busy ? 1 : 0);
        boolean repaint = visual != lastVisualState;
        lastVisualState = visual;

        if (on) {
            statusText.setText("Подключено");
            connectionInstruction.setText("Нажмите для отключения");
            String l1 = Stats.line(statRx, statTx, statPing);
            String l2 = Stats.total(statRxTotal, statTxTotal);
            trafficStatsText.setText(l1 + "\n" + l2);
            exitNodePing.setText(Stats.ping(statPing));
            if (repaint) {
                statusText.setBackgroundResource(R.drawable.chip_status_on);
                vpnCard.setBackgroundResource(R.drawable.vpn_card_background_connected);
                outerCircle.setImageResource(R.drawable.outer_circle_background_connected);
                middleCircle.setImageResource(R.drawable.middle_circle_background_connected);
                powerIcon.setImageResource(R.drawable.power_icon_connected);
            }
        } else if (busy) {
            statusText.setText("Подключение…");
            connectionInstruction.setText("устанавливаю защищённый канал...");
            trafficStatsText.setText("—");
            exitNodePing.setText("—");
            if (repaint) {
                statusText.setBackgroundResource(R.drawable.chip_status_on);
                vpnCard.setBackgroundResource(R.drawable.vpn_card_background_connecting);
                outerCircle.setImageResource(R.drawable.outer_circle_background_connecting);
                middleCircle.setImageResource(R.drawable.middle_circle_background_connecting);
                powerIcon.setImageResource(R.drawable.power_icon_disconnected);
            }
        } else {
            statusText.setText("Отключено");
            connectionInstruction.setText("нажми кнопку, чтобы подключиться");
            trafficStatsText.setText("—");
            exitNodePing.setText("—");
            if (repaint) {
                statusText.setBackgroundResource(R.drawable.chip_status_off);
                vpnCard.setBackgroundResource(R.drawable.vpn_card_background_disconnected);
                outerCircle.setImageResource(R.drawable.outer_circle_background_disconnected);
                middleCircle.setImageResource(R.drawable.middle_circle_background_disconnected);
                powerIcon.setImageResource(R.drawable.power_icon_disconnected);
            }
        }
        if (warpOn() || (busy && warpMode)) {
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
        if (connectRing != null) {
            connectRing.setState(on ? ConnectRingView.CONNECTED
                    : (busy ? ConnectRingView.CONNECTING : ConnectRingView.IDLE));
        }
        setAmbient(on || busy);
    }

    /* ---------------- встроенный WARP ---------------- */

    private void preloadDefaultWarp() {
        try {
            String raw = readAsset("warp_test.conf");
            items.add(new ConfigItem(ConfigItem.TYPE_WARP, "WARP (встроенный)", raw));
            if (generatedWarpRaw == null) {
                generatedWarpRaw = raw;
                saveWarp(raw);
            }
            Store.save(this, items);
        } catch (Throwable ignored) {
        }
    }

    private void selfTest() {
        // нативные пробы из UI небезопасны: движок и hev трогаем только из сервиса
        appendLog("интерфейс готов");
    }

    private void appendLog(String msg) {
        AppLog.i("CPLite/UI", msg);
        String cur = log == null ? "" : log.getText().toString();
        String next = msg + "\n" + cur;
        if (next.length() > 4000) next = next.substring(0, 4000);
        if (log != null) log.setText(next);
    }

    /** копирует файловый лог в буфер — можно отдать без adb */
    private void copyLog() {
        String t = AppLog.tail(120000);
        if (t.isEmpty() && log != null) t = log.getText().toString();
        if (t == null || t.isEmpty()) {
            toast("лог пуст");
            return;
        }
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("vpn-cborchik log", t));
        toast("лог скопирован (" + t.length() + " симв.)");
    }

    private void clearLog() {
        AppLog.clear();
        if (log != null) log.setText("");
        toast("лог очищен");
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
        appendLog(s);
    }

    private int dp(int v) {
        // displayDensity ставится в конце onCreate, а списки строятся раньше:
        // без ленивой инициализации dp() возвращал отрицательные миллиметры,
        // padding становился отрицательным и строки налезали друг на друга
        if (displayDensity <= 0f) displayDensity = getResources().getDisplayMetrics().density;
        return Math.round(displayDensity * v);
    }

    private boolean startFg(Intent i) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(i);
            } else {
                startService(i);
            }
            return true;
        } catch (Throwable t) {
            // Android 12+ может запретить старт FGS из фона (замороженный UI,
            // watchdog): без перехвата это ForegroundServiceStartNotAllowedException
            AppLog.w("CPLite/UI", "start service failed: " + t);
            return false;
        }
    }

    /** Проверка последнего релиза: качает apk и предлагает установку. */
    private void checkUpdates(boolean manual) {
        if (updateBusy) {
            if (manual) toast("обновления уже проверяются");
            return;
        }
        updateBusy = true;
        if (updateStatus != null) updateStatus.setText("обновления: проверка...");
        if (manual) toast("проверяю обновления...");
        UpdateManager.check(this, manual, r -> {
            updateBusy = false;
            if (updateStatus != null) updateStatus.setText(r.status);
            AppLog.i("CPLite/UI", r.status);
            if (r.ready) {
                promptInstall(r.version);
            } else if (r.mismatch) {
                if (manual) promptReinstall(r.version, r.downloadUrl);
            } else if (manual && !r.update) {
                toast(r.status);
            }
        });
    }

    private void promptInstall(String version) {
        if (isFinishing() || isDestroyed()) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("обновления " + version)
                .setMessage("новый apk уже скачан. установить сейчас?")
                .setNegativeButton("ПОЗЖЕ", (d, w) -> { })
                .setPositiveButton("УСТАНОВИТЬ", (d, w) -> {
                    if (!UpdateManager.install(this)) {
                        toast("разреши установку из этого источника");
                    }
                })
                .show();
    }

    /**
     * Старая версия подписана другим ключом. В новом apk есть v3-lineage
     * со старым ключом, поэтому на android 9+ его можно поставить поверх
     * без удаления и потери данных. Если прошивка старая и установщик
     * ругается — тогда удалить и поставить заново.
     */
    private void promptReinstall(String version, String url) {
        if (isFinishing() || isDestroyed()) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("обновления " + version)
                .setMessage("версия подписана другим ключом, автообновление невозможно.\n\n"
                        + "1. скачай новый apk\n"
                        + "2. установи его поверх — на android 9+ данные сохранятся\n"
                        + "3. если установщик не даёт — удали приложение и поставь apk заново")
                .setNegativeButton("ПОЗЖЕ", (d, w) -> { })
                .setNeutralButton("УДАЛИТЬ", (d, w) -> uninstallSelf())
                .setPositiveButton("СКАЧАТЬ APK", (d, w) -> openApkPage(url))
                .show();
    }

    private void openApkPage(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            toast("скачай apk и установи поверх — данные сохранятся");
        } catch (Throwable t) {
            AppLog.w("CPLite/UI", "открыть apk: " + t);
            toast("не открылось — скачай apk вручную");
        }
    }

    private void uninstallSelf() {
        try {
            Intent i = new Intent(Intent.ACTION_UNINSTALL_PACKAGE,
                    android.net.Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            AppLog.w("CPLite/UI", "удаление: " + t);
            toast("удали приложение через настройки");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        startAmbientAnimations();
        if (currentTab == TAB_VPN) { startIdlePulse(); setAmbient(true); }
        else { stopIdlePulse(); setAmbient(false); }
        // тикер сессии не должен крутиться в фоне: только на экране
        ui.removeCallbacks(sessionTicker);
        ui.postDelayed(sessionTicker, 1000L);
        ui.removeCallbacks(autoPing);
        if (currentTab == TAB_SERVERS) ui.postDelayed(autoPing, 2000L);
        refreshStatus();
        AppLog.i("CPLite/UI", "resumed");
    }

    @Override
    protected void onPause() {
        resumed = false;
        setAmbient(false);
        stopIdlePulse();
        ui.removeCallbacks(sessionTicker);
        ui.removeCallbacks(autoPing);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(receiver);
        } catch (Throwable ignored) {
        }
        setAmbient(false);
        stopIdlePulse();
        ui.removeCallbacks(sessionTicker);
        ui.removeCallbacks(autoPing);
        ui.removeCallbacks(watchdog);
        // снимаем и отложенные checkUpdates/fallback-лямбды: иначе они
        // срабатывали на уже уничтоженной Activity (лишний поток/утечка)
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
