package com.exambrow.siswa;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;

public class MainActivity extends Activity {

    // ===== PENGATURAN UTAMA (100% TERSEMBUNYI DARI SISWA) =====
    private static final String PIN_PENGAWAS = "1234";
    private static final String DEFAULT_OFFLINE_IP = "10.110.76.215";
    private static final String DEFAULT_ONLINE_URL = "https://discovery-everyone-servers-cards.trycloudflare.com/siswa";
    private static final String REMOTE_LINK_FILE_URL = "https://raw.githubusercontent.com/grafisteman1-web/ujiansmanit/refs/heads/main/server_url.txt";

    private static final int SERVER_HTTP_PORT = 8080;
    private static final int DISCOVERY_UDP_PORT = 8081;
    private static final String DISCOVER_MSG = "EXAMBROW_DISCOVER_SERVER";
    private static final String DISCOVER_REPLY = "EXAMBROW_SERVER_ACTIVE";

    private static final String PREFS_NAME = "exambrow_prefs";
    private static final String KEY_OFFLINE_IP = "cfg_offline_ip";
    private static final String KEY_ONLINE_URL = "cfg_online_url";
    private static final String KEY_REMOTE_CONFIG = "cfg_remote_link_file";

    private FrameLayout rootLayout;
    private LinearLayout setupPanel;
    private FrameLayout examContainer;
    private LinearLayout lockShieldOverlay;
    private WebView webView;

    private TextView txtStatus;
    private TextView txtPinBadge;
    private ProgressBar progressBar;
    private Button btnPinNow;
    private Button btnDnd;
    private Button btnSync;

    private TextView txtShieldTitle;
    private TextView txtShieldMsg;
    private Button btnShieldLock;
    private Button btnShieldSettings;

    private volatile boolean isActivityForeground = false;
    private boolean isExamMode = false;
    private boolean isSyncInProgress = false;
    private boolean isInternalDialogOpen = false;
    private boolean isLeavingForSettings = false;
    private boolean webViewLoaded = false;
    private boolean wasPinnedAtLeastOnce = false;
    private boolean autoBootTriggered = false;
    private String activeExamUrl = null;
    private int violationCount = 0;

    private int previousInterruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL;
    private boolean dndActivatedByApp = false;

    private final Handler securityHandler = new Handler(Looper.getMainLooper());
    private ToneGenerator toneGenerator;

    // Ketukan rahasia pengawas: 5x ketuk judul "ExamBrow Siswa" -> PIN Pengawas
    private int secretTapCount = 0;
    private long lastTapTime = 0;

    private final Runnable securityWatchdog = new Runnable() {
        @Override
        public void run() {
            if (isActivityForeground && !isInternalDialogOpen && !isLeavingForSettings) {
                refreshSetupSecurityChecklist();
                if (isExamMode) {
                    verifySecurityState();
                }
            }
            securityHandler.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 1. Keamanan Window: Anti-Screenshot, Anti-Rekam Layar, Layar Tetap Menyala
        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        );
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        try {
            toneGenerator = new ToneGenerator(AudioManager.STREAM_ALARM, 90);
        } catch (Exception ignored) {
            toneGenerator = null;
        }

        buildUi();
        enterImmersiveMode();
        configureDeviceOwnerLockTaskIfAvailable();

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                () -> {
                    if (isExamMode || isAppPinned()) {
                        Toast.makeText(this, "Tombol Kembali dinonaktifkan!", Toast.LENGTH_SHORT).show();
                    } else {
                        showExitPinDialog();
                    }
                }
            );
        }

        securityHandler.postDelayed(securityWatchdog, 500);

        // 2. OTOMATIS MEMINTA SCREEN PINNING DI 0.3 DETIK PERTAMA SEJAK APLIKASI DIBUKA!
        securityHandler.postDelayed(() -> {
            if (isActivityForeground && !isAppPinned()) {
                requestScreenPinningImmediate();
            }
            refreshSetupSecurityChecklist();
            tryAutoBootSync();
        }, 300);
    }

    /**
     * Jika perangkat milik sekolah didaftarkan sebagai Device Owner via ADB:
     *   adb shell dpm set-device-owner com.exambrow.siswa/.ExamDeviceAdminReceiver
     * Maka startLockTask() langsung mengunci layar 100% OTOMATIS TANPA DIALOG KONFIRMASI!
     */
    private void configureDeviceOwnerLockTaskIfAvailable() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm != null && dpm.isDeviceOwnerApp(getPackageName())) {
                ComponentName admin = ExamDeviceAdminReceiver.getComponentName(this);
                dpm.setLockTaskPackages(admin, new String[]{getPackageName()});
            }
        } catch (Exception ignored) {}
    }

    private void buildUi() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#F1F5F9"));

        // ===== LAYER 1: PANEL PERSIAPAN WAJIB TER-PIN (TANPA IP / LINK) =====
        setupPanel = new LinearLayout(this);
        setupPanel.setOrientation(LinearLayout.VERTICAL);
        setupPanel.setGravity(Gravity.CENTER);
        setupPanel.setPadding(dp(22), dp(28), dp(22), dp(28));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(24), dp(22), dp(22));
        card.setBackground(makeRoundedBg("#FFFFFF", "#E2E8F0", 22));
        card.setElevation(dp(4));

        TextView title = new TextView(this);
        title.setText("ExamBrow Siswa");
        title.setTextSize(23);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor("#0F172A"));
        title.setGravity(Gravity.CENTER);
        title.setOnClickListener(v -> {
            long now = System.currentTimeMillis();
            if (now - lastTapTime > 2000) secretTapCount = 0;
            lastTapTime = now;
            secretTapCount++;
            if (secretTapCount >= 5) {
                secretTapCount = 0;
                showProctorConfigPinDialog();
            }
        });
        card.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Mandatory Screen Pinning • Anti-Bypass");
        sub.setTextSize(12.5f);
        sub.setTextColor(Color.parseColor("#64748B"));
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(4), 0, dp(14));
        card.addView(sub);

        txtPinBadge = new TextView(this);
        txtPinBadge.setText("STATUS KUNCI LAYAR: BELUM AKTIF");
        txtPinBadge.setTextSize(12);
        txtPinBadge.setTypeface(Typeface.DEFAULT_BOLD);
        txtPinBadge.setTextColor(Color.parseColor("#B91C1C"));
        txtPinBadge.setBackground(makeRoundedBg("#FEE2E2", "#FCA5A5", 10));
        txtPinBadge.setGravity(Gravity.CENTER);
        txtPinBadge.setPadding(dp(10), dp(8), dp(10), dp(8));
        card.addView(txtPinBadge);

        progressBar = new ProgressBar(this);
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(dp(36), dp(36));
        pbParams.gravity = Gravity.CENTER;
        pbParams.topMargin = dp(12);
        progressBar.setLayoutParams(pbParams);
        progressBar.setVisibility(View.GONE);
        card.addView(progressBar);

        txtStatus = new TextView(this);
        txtStatus.setText("Wajib mengunci layar (Sematkan Aplikasi) terlebih dahulu sebelum Sync.");
        txtStatus.setTextSize(13);
        txtStatus.setTextColor(Color.parseColor("#334155"));
        txtStatus.setGravity(Gravity.CENTER);
        txtStatus.setPadding(0, dp(12), 0, dp(14));
        card.addView(txtStatus);

        btnPinNow = makeButton("1. Kunci Layar Sekarang (Wajib)", "#DC2626", "#FFFFFF");
        btnPinNow.setOnClickListener(v -> requestScreenPinningImmediate());
        card.addView(btnPinNow, marginTop(4));

        btnDnd = makeButton("2. Aktifkan Blokir Notifikasi WA (Wajib)", "#FEF3C7", "#B45309");
        btnDnd.setOnClickListener(v -> requestDndPermission());
        card.addView(btnDnd, marginTop(10));

        btnSync = makeButton("3. Sync & Masuk Ujian (Terkunci)", "#94A3B8", "#FFFFFF");
        btnSync.setEnabled(false);
        btnSync.setOnClickListener(v -> syncAndConnectSmart());
        card.addView(btnSync, marginTop(10));

        Button btnHelpBrand = makeButton("Panduan Aktifkan 'Sematkan Aplikasi' HP", "#EFF6FF", "#1D4ED8");
        btnHelpBrand.setOnClickListener(v -> showBrandPinningGuideDialog());
        card.addView(btnHelpBrand, marginTop(10));

        setupPanel.addView(card, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // ===== LAYER 2: PANEL WEBVIEW UJIAN =====
        examContainer = new FrameLayout(this);
        examContainer.setVisibility(View.GONE);

        webView = new WebView(this);
        webView.setVisibility(View.INVISIBLE);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);

        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return false;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    handleConnectionLost();
                }
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
                if (request.isForMainFrame() && errorResponse != null &&
                    (errorResponse.getStatusCode() >= 500 || errorResponse.getStatusCode() == 404)) {
                    handleConnectionLost();
                }
            }
        });
        examContainer.addView(webView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        Button btnExit = new Button(this);
        btnExit.setText("Keluar");
        btnExit.setAllCaps(false);
        btnExit.setTextSize(11);
        btnExit.setTextColor(Color.WHITE);
        btnExit.setBackground(makeRoundedBg("#DC2626", "#B91C1C", 20));
        btnExit.setPadding(dp(12), dp(4), dp(12), dp(4));
        btnExit.setOnClickListener(v -> showExitPinDialog());

        FrameLayout.LayoutParams exitParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)
        );
        exitParams.gravity = Gravity.TOP | Gravity.END;
        exitParams.setMargins(0, dp(8), dp(8), 0);
        examContainer.addView(btnExit, exitParams);

        // ===== LAYER 3: LOCK SHIELD OVERLAY (MENUTUP SOAL JIKA KUNCI DILEPAS) =====
        lockShieldOverlay = new LinearLayout(this);
        lockShieldOverlay.setOrientation(LinearLayout.VERTICAL);
        lockShieldOverlay.setGravity(Gravity.CENTER);
        lockShieldOverlay.setBackgroundColor(Color.parseColor("#0F172A"));
        lockShieldOverlay.setPadding(dp(26), dp(32), dp(26), dp(32));
        lockShieldOverlay.setVisibility(View.GONE);
        lockShieldOverlay.setClickable(true);
        lockShieldOverlay.setFocusable(true);

        LinearLayout shieldCard = new LinearLayout(this);
        shieldCard.setOrientation(LinearLayout.VERTICAL);
        shieldCard.setPadding(dp(22), dp(26), dp(22), dp(24));
        shieldCard.setBackground(makeRoundedBg("#FFFFFF", "#FCA5A5", 20));

        txtShieldTitle = new TextView(this);
        txtShieldTitle.setText("Kunci Layar Wajib Diaktifkan");
        txtShieldTitle.setTextSize(19);
        txtShieldTitle.setTypeface(Typeface.DEFAULT_BOLD);
        txtShieldTitle.setTextColor(Color.parseColor("#DC2626"));
        txtShieldTitle.setGravity(Gravity.CENTER);
        shieldCard.addView(txtShieldTitle);

        txtShieldMsg = new TextView(this);
        txtShieldMsg.setText("Soal disembunyikan sampai Kunci Layar (Sematkan Aplikasi) aktif.");
        txtShieldMsg.setTextSize(13.5f);
        txtShieldMsg.setTextColor(Color.parseColor("#334155"));
        txtShieldMsg.setGravity(Gravity.CENTER);
        txtShieldMsg.setPadding(0, dp(12), 0, dp(18));
        shieldCard.addView(txtShieldMsg);

        btnShieldLock = makeButton("Aktifkan Kunci Layar Sekarang", "#2563EB", "#FFFFFF");
        btnShieldLock.setOnClickListener(v -> {
            if (!isDndGranted()) {
                requestDndPermission();
            } else {
                requestScreenPinningImmediate();
            }
        });
        shieldCard.addView(btnShieldLock, marginTop(4));

        btnShieldSettings = makeButton("Panduan / Pengaturan 'Sematkan Aplikasi'", "#EFF6FF", "#1D4ED8");
        btnShieldSettings.setOnClickListener(v -> showBrandPinningGuideDialog());
        shieldCard.addView(btnShieldSettings, marginTop(10));

        Button btnShieldExit = makeButton("Keluar (PIN Pengawas)", "#FEE2E2", "#B91C1C");
        btnShieldExit.setOnClickListener(v -> showExitPinDialog());
        shieldCard.addView(btnShieldExit, marginTop(10));

        lockShieldOverlay.addView(shieldCard, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        rootLayout.addView(setupPanel);
        rootLayout.addView(examContainer);
        rootLayout.addView(lockShieldOverlay);
        setContentView(rootLayout);
        refreshSetupSecurityChecklist();
    }

    /**
     * Memperbarui status 2 syarat wajib di layar awal:
     * 1. Screen Pinning (Sematkan Aplikasi) HARUS AKTIF
     * 2. Do Not Disturb (Blokir WA/Notifikasi) HARUS AKTIF
     * Tombol Sync BARU BISA DITEKAN jika keduanya sudah hijau!
     */
    private void refreshSetupSecurityChecklist() {
        boolean pinned = isAppPinned();
        boolean dndOk = isDndGranted();

        if (pinned) {
            wasPinnedAtLeastOnce = true;
            txtPinBadge.setText("KUNCI LAYAR (SCREEN PINNING): AKTIF");
            txtPinBadge.setTextColor(Color.parseColor("#166534"));
            txtPinBadge.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 10));

            btnPinNow.setText("1. Kunci Layar Aktif");
            btnPinNow.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 12));
            btnPinNow.setTextColor(Color.parseColor("#166534"));
        } else {
            txtPinBadge.setText("STATUS KUNCI LAYAR: BELUM AKTIF (WAJIB)");
            txtPinBadge.setTextColor(Color.parseColor("#B91C1C"));
            txtPinBadge.setBackground(makeRoundedBg("#FEE2E2", "#FCA5A5", 10));

            btnPinNow.setText("1. Kunci Layar Sekarang (Wajib)");
            btnPinNow.setBackground(makeRoundedBg("#DC2626", "#DC2626", 12));
            btnPinNow.setTextColor(Color.WHITE);
        }

        if (dndOk) {
            btnDnd.setText("2. Blokir Notifikasi WA (DND): AKTIF");
            btnDnd.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 12));
            btnDnd.setTextColor(Color.parseColor("#166534"));
        } else {
            btnDnd.setText("2. Aktifkan Blokir Notifikasi WA (Wajib)");
            btnDnd.setBackground(makeRoundedBg("#FEF3C7", "#FCD34D", 12));
            btnDnd.setTextColor(Color.parseColor("#B45309"));
        }

        if (!isSyncInProgress) {
            if (pinned && dndOk) {
                btnSync.setEnabled(true);
                btnSync.setText("3. Sync & Masuk Ujian");
                btnSync.setBackground(makeRoundedBg("#2563EB", "#2563EB", 12));
                if (!isExamMode) {
                    txtStatus.setText("Layar terkunci & bebas gangguan! Siap masuk ujian.");
                    txtStatus.setTextColor(Color.parseColor("#059669"));
                }
            } else {
                btnSync.setEnabled(false);
                btnSync.setText("3. Sync & Masuk Ujian (Terkunci)");
                btnSync.setBackground(makeRoundedBg("#94A3B8", "#94A3B8", 12));
                if (!pinned) {
                    txtStatus.setText("Ketuk tombol merah '1. Kunci Layar Sekarang' lalu pilih YA / MENGERTI pada pesan sistem.");
                    txtStatus.setTextColor(Color.parseColor("#DC2626"));
                } else {
                    txtStatus.setText("Layar sudah terkunci! Sekarang ketuk '2. Aktifkan Blokir Notifikasi WA'.");
                    txtStatus.setTextColor(Color.parseColor("#B45309"));
                }
            }
        }
    }

    private void tryAutoBootSync() {
        if (!autoBootTriggered && !isExamMode && !isSyncInProgress && isAppPinned() && isDndGranted()) {
            autoBootTriggered = true;
            syncAndConnectSmart();
        }
    }

    private void requestScreenPinningImmediate() {
        if (!isActivityForeground) return;
        enterImmersiveMode();
        try {
            if (!isAppPinned()) {
                startLockTask();
            }
        } catch (Exception ignored) {}

        securityHandler.postDelayed(() -> {
            refreshSetupSecurityChecklist();
            if (isExamMode) {
                verifySecurityState();
            } else {
                tryAutoBootSync();
            }
        }, 450);
    }

    private void showBrandPinningGuideDialog() {
        String brand = Build.MANUFACTURER != null ? Build.MANUFACTURER.toLowerCase() : "";
        String customTip;
        if (brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco")) {
            customTip = "HP Xiaomi / Redmi / Poco:\nSetelan > Sandi & keamanan > Privasi > Sematkan layar (App pinning) > AKTIFKAN.";
        } else if (brand.contains("oppo") || brand.contains("realme")) {
            customTip = "HP Oppo / Realme:\nPengaturan > Kata sandi & keamanan > Keamanan sistem > Sematkan layar (Screen pinning) > AKTIFKAN.";
        } else if (brand.contains("vivo") || brand.contains("iqoo")) {
            customTip = "HP Vivo / iQOO:\nPengaturan > Keamanan > Pengaturan keamanan lainnya > Penyematan layar > AKTIFKAN.";
        } else if (brand.contains("samsung")) {
            customTip = "HP Samsung:\nPengaturan > Keamanan dan privasi > Pengaturan keamanan lainnya > Sematkan jendela (Pin windows) > AKTIFKAN.";
        } else {
            customTip = "Pengaturan HP > Keamanan & Privasi > Sematkan Aplikasi / Pin Windows > AKTIFKAN.";
        }

        isInternalDialogOpen = true;
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("Cara Mengaktifkan Kunci Layar")
            .setMessage("Jika dialog 'Sematkan aplikasi ini?' tidak muncul saat tombol Kunci Layar ditekan, fitur penyematan layar di HP ini masih nonaktif.\n\n" + customTip)
            .setNegativeButton("Tutup", null)
            .setPositiveButton("Buka Pengaturan HP", (d, w) -> openPinningSettings())
            .create();
        dlg.setOnDismissListener(d -> {
            isInternalDialogOpen = false;
            enterImmersiveMode();
        });
        dlg.show();
    }

    private void handleConnectionLost() {
        runOnUiThread(() -> {
            webView.stopLoading();
            webView.loadUrl("about:blank");
            webView.setVisibility(View.INVISIBLE);
            webViewLoaded = false;
            isExamMode = false;
            activeExamUrl = null;
            lockShieldOverlay.setVisibility(View.GONE);
            examContainer.setVisibility(View.GONE);
            setupPanel.setVisibility(View.VISIBLE);
            progressBar.setVisibility(View.GONE);
            refreshSetupSecurityChecklist();
            txtStatus.setText("Koneksi ke server terputus atau server baru saja diperbarui.\nKetuk Sync untuk menyambung ulang.");
            txtStatus.setTextColor(Color.parseColor("#D97706"));
        });
    }

    /**
     * AUTO-SYNC & AUTO-SWITCH SENYAP (WAJIB TER-PIN + DND AKTIF):
     */
    private void syncAndConnectSmart() {
        if (!isActivityForeground) return;
        if (isInMultiWindowMode()) {
            Toast.makeText(this, "Tutup mode Split-Screen terlebih dahulu!", Toast.LENGTH_LONG).show();
            return;
        }
        if (!isAppPinned()) {
            Toast.makeText(this, "Wajib mengunci layar (Sematkan Aplikasi) terlebih dahulu!", Toast.LENGTH_LONG).show();
            requestScreenPinningImmediate();
            return;
        }
        if (!isDndGranted()) {
            Toast.makeText(this, "Wajib mengaktifkan Blokir Notifikasi WA (DND) terlebih dahulu!", Toast.LENGTH_LONG).show();
            requestDndPermission();
            return;
        }
        if (isSyncInProgress) return;

        isSyncInProgress = true;
        progressBar.setVisibility(View.VISIBLE);
        btnSync.setEnabled(false);
        btnSync.setText("Menyinkronkan...");
        txtStatus.setText("Menyinkronkan jalur Server Ujian...");
        txtStatus.setTextColor(Color.parseColor("#2563EB"));

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        final String savedOfflineIp = prefs.getString(KEY_OFFLINE_IP, DEFAULT_OFFLINE_IP).trim();
        final String savedOnlineUrl = normalizeUrl(prefs.getString(KEY_ONLINE_URL, DEFAULT_ONLINE_URL));
        final String remoteConfigUrl = prefs.getString(KEY_REMOTE_CONFIG, REMOTE_LINK_FILE_URL).trim();

        new Thread(() -> {
            String targetUrl = null;
            String modeLabel = "";

            // 1. Cek UDP Auto-Discovery LAN
            String discoveredIp = discoverLanServerUdp();
            if (discoveredIp != null && !discoveredIp.isEmpty()) {
                String lanUrl = "http://" + discoveredIp + ":" + SERVER_HTTP_PORT + "/siswa";
                if (isUrlReachable(lanUrl, 1300)) {
                    targetUrl = lanUrl;
                    modeLabel = "Terhubung (Jaringan Sekolah)";
                }
            }

            // 2. Cek IP Offline Otomatis (http://10.110.76.215:8080/siswa)
            if (targetUrl == null && !savedOfflineIp.isEmpty()) {
                String fallbackLanUrl = normalizeUrl(savedOfflineIp);
                if (isUrlReachable(fallbackLanUrl, 1300)) {
                    targetUrl = fallbackLanUrl;
                    modeLabel = "Terhubung (Jaringan Lokal)";
                }
            }

            // 3. Ambil link Cloudflare terbaru dari server_url.txt (diam-diam)
            if (targetUrl == null && !remoteConfigUrl.isEmpty()) {
                runOnUiThread(() -> {
                    if (isSyncInProgress) txtStatus.setText("Mengambil data server terbaru...");
                });
                String freshOnline = fetchRemoteServerUrl(remoteConfigUrl);
                if (freshOnline != null && !freshOnline.isEmpty()) {
                    String normFresh = normalizeUrl(freshOnline);
                    if (isUrlReachable(normFresh, 4500)) {
                        targetUrl = normFresh;
                        modeLabel = "Terhubung (Server Online)";
                        prefs.edit().putString(KEY_ONLINE_URL, normFresh).apply();
                    }
                }
            }

            // 4. Fallback ke link Online terakhir yang tersimpan
            if (targetUrl == null && !savedOnlineUrl.isEmpty()) {
                runOnUiThread(() -> {
                    if (isSyncInProgress) txtStatus.setText("Menghubungkan ke Server Online...");
                });
                if (isUrlReachable(savedOnlineUrl, 3500)) {
                    targetUrl = savedOnlineUrl;
                    modeLabel = "Terhubung (Server Online)";
                }
            }

            final String finalUrl = targetUrl;
            final String finalMode = modeLabel;
            runOnUiThread(() -> {
                boolean wasCancelled = !isSyncInProgress;
                isSyncInProgress = false;
                progressBar.setVisibility(View.GONE);
                refreshSetupSecurityChecklist();

                if (wasCancelled || !isActivityForeground || !isAppPinned()) {
                    txtStatus.setText("Sinkronisasi dibatalkan karena kunci layar terlepas! Kunci layar kembali lalu Sync.");
                    txtStatus.setTextColor(Color.parseColor("#DC2626"));
                    return;
                }

                if (finalUrl != null) {
                    txtStatus.setText(finalMode);
                    txtStatus.setTextColor(Color.parseColor("#059669"));
                    enterLockedExamMode(finalUrl);
                } else {
                    txtStatus.setText("Server ujian belum aktif.\nPastikan WiFi sekolah atau kuota internet aktif, lalu ketuk Sync.");
                    txtStatus.setTextColor(Color.parseColor("#D97706"));
                }
            });
        }).start();
    }

    private void enterLockedExamMode(String url) {
        if (!isActivityForeground) return;
        activeExamUrl = url;
        webViewLoaded = false;
        isExamMode = true;

        setupPanel.setVisibility(View.GONE);
        examContainer.setVisibility(View.VISIBLE);
        webView.setVisibility(View.INVISIBLE);

        activateDoNotDisturb();
        enterImmersiveMode();
        if (!isAppPinned()) {
            requestScreenPinningImmediate();
        }
        verifySecurityState();
    }

    private void verifySecurityState() {
        if (!isExamMode) return;

        if (isInMultiWindowMode()) {
            webView.setVisibility(View.INVISIBLE);
            showShield(
                "Split-Screen Dilarang!",
                "Tutup mode Layar Belah (Split-Screen) untuk melanjutkan ujian.",
                false
            );
            playWarningBeep();
            return;
        }

        if (!isDndGranted()) {
            webView.setVisibility(View.INVISIBLE);
            showShield(
                "Blokir Notifikasi (DND) Nonaktif!",
                "Izin Jangan Ganggu dicabut. Aktifkan kembali agar notifikasi WA/luar terblokir.",
                false
            );
            return;
        } else if (!dndActivatedByApp) {
            activateDoNotDisturb();
        }

        if (!isAppPinned()) {
            webView.setVisibility(View.INVISIBLE);
            if (wasPinnedAtLeastOnce) {
                wasPinnedAtLeastOnce = false;
                violationCount++;
                playWarningBeep();
                showShield(
                    "PELANGGARAN #" + violationCount + " — Kunci Layar Terlepas!",
                    "Anda melepas kunci layar (Screen Pinning).\nSoal disembunyikan. Ketuk tombol di bawah untuk mengunci kembali.",
                    true
                );
            } else {
                showShield(
                    "Kunci Layar Wajib Diaktifkan",
                    "Soal hanya terbuka jika Screen Pinning aktif.\nKetuk tombol di bawah lalu pilih YA / MENGERTI.",
                    true
                );
            }
            return;
        }

        if (!hasWindowFocus() && !isInternalDialogOpen) {
            webView.setVisibility(View.INVISIBLE);
            showShield(
                "Gangguan Jendela Luar Terdeteksi!",
                "Tutup aplikasi melayang (Floating Window / Chat Head) atau panel notifikasi untuk melanjutkan ujian.",
                false
            );
            return;
        }

        wasPinnedAtLeastOnce = true;
        lockShieldOverlay.setVisibility(View.GONE);
        webView.setVisibility(View.VISIBLE);
        if (!webViewLoaded && activeExamUrl != null) {
            webViewLoaded = true;
            webView.loadUrl(activeExamUrl);
        }
    }

    private void showShield(String title, String message, boolean showSettingsBtn) {
        txtShieldTitle.setText(title);
        txtShieldMsg.setText(message);
        btnShieldSettings.setVisibility(showSettingsBtn ? View.VISIBLE : View.GONE);
        lockShieldOverlay.setVisibility(View.VISIBLE);
    }

    private boolean isAppPinned() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                return am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private boolean isDndGranted() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        return nm != null && nm.isNotificationPolicyAccessGranted();
    }

    private void playWarningBeep() {
        try {
            if (toneGenerator != null) {
                toneGenerator.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 350);
            }
        } catch (Exception ignored) {}
    }

    private void openPinningSettings() {
        isLeavingForSettings = true;
        try { stopLockTask(); } catch (Exception ignored) {}
        Toast.makeText(this, "Aktifkan 'Sematkan Aplikasi / Pin Windows', lalu kembali ke ExamBrow.", Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {}
        }
    }

    private String fetchRemoteServerUrl(String configUrl) {
        HttpURLConnection conn = null;
        try {
            String sep = configUrl.contains("?") ? "&" : "?";
            URL url = new URL(configUrl + sep + "t=" + System.currentTimeMillis());
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setUseCaches(false);
            conn.setRequestProperty("Cache-Control", "no-cache");
            if (conn.getResponseCode() == 200) {
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                String line;
                while ((line = br.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty() && !line.startsWith("#")) {
                        br.close();
                        return line;
                    }
                }
                br.close();
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private String discoverLanServerUdp() {
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(1200);

            byte[] sendData = DISCOVER_MSG.getBytes();
            DatagramPacket sendPacket = new DatagramPacket(
                sendData, sendData.length,
                InetAddress.getByName("255.255.255.255"), DISCOVERY_UDP_PORT
            );
            socket.send(sendPacket);

            byte[] recvBuf = new byte[256];
            DatagramPacket recvPacket = new DatagramPacket(recvBuf, recvBuf.length);
            socket.receive(recvPacket);
            String reply = new String(recvPacket.getData(), 0, recvPacket.getLength()).trim();
            if (reply.startsWith(DISCOVER_REPLY)) {
                return recvPacket.getAddress().getHostAddress();
            }
        } catch (Exception ignored) {
        } finally {
            if (socket != null) socket.close();
        }
        return null;
    }

    private boolean isUrlReachable(String urlStr, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("GET");
            conn.setInstanceFollowRedirects(true);
            int code = conn.getResponseCode();
            return (code >= 200 && code < 400);
        } catch (Exception ignored) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String normalizeUrl(String raw) {
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            if (s.contains("trycloudflare.com")) s = "https://" + s;
            else {
                s = "http://" + s;
                if (!s.contains(":" + SERVER_HTTP_PORT) && !s.contains("/")) s = s + ":" + SERVER_HTTP_PORT;
            }
        }
        if (!s.endsWith("/siswa") && !s.endsWith("/siswa/")) {
            s = s.endsWith("/") ? (s + "siswa") : (s + "/siswa");
        }
        return s;
    }

    private void showProctorConfigPinDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("Masukkan PIN Pengawas");

        isInternalDialogOpen = true;
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("Pengaturan Server (Pengawas)")
            .setView(input)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Buka", (d, w) -> {
                if (PIN_PENGAWAS.equals(input.getText().toString().trim())) {
                    showProctorServerEditDialog();
                } else {
                    Toast.makeText(this, "PIN salah!", Toast.LENGTH_SHORT).show();
                }
            })
            .create();
        dlg.setOnDismissListener(d -> {
            isInternalDialogOpen = false;
            enterImmersiveMode();
        });
        dlg.show();
    }

    private void showProctorServerEditDialog() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(4));

        EditText edtIp = new EditText(this);
        edtIp.setHint("IP Server Offline (cth: 10.110.76.215)");
        edtIp.setText(prefs.getString(KEY_OFFLINE_IP, DEFAULT_OFFLINE_IP));
        box.addView(edtIp);

        EditText edtRemote = new EditText(this);
        edtRemote.setHint("URL Raw GitHub server_url.txt");
        edtRemote.setText(prefs.getString(KEY_REMOTE_CONFIG, REMOTE_LINK_FILE_URL));
        box.addView(edtRemote);

        EditText edtOnline = new EditText(this);
        edtOnline.setHint("Link Cloudflare Cadangan");
        edtOnline.setText(prefs.getString(KEY_ONLINE_URL, DEFAULT_ONLINE_URL));
        box.addView(edtOnline);

        isInternalDialogOpen = true;
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("Ubah Sumber Sync Server")
            .setView(box)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan & Sync", (d, w) -> {
                prefs.edit()
                    .putString(KEY_OFFLINE_IP, edtIp.getText().toString().trim())
                    .putString(KEY_REMOTE_CONFIG, edtRemote.getText().toString().trim())
                    .putString(KEY_ONLINE_URL, edtOnline.getText().toString().trim())
                    .apply();
                Toast.makeText(this, "Sumber Sync diperbarui!", Toast.LENGTH_SHORT).show();
                syncAndConnectSmart();
            })
            .create();
        dlg.setOnDismissListener(d -> {
            isInternalDialogOpen = false;
            enterImmersiveMode();
        });
        dlg.show();
    }

    private void requestDndPermission() {
        if (!isDndGranted()) {
            isLeavingForSettings = true;
            try { stopLockTask(); } catch (Exception ignored) {}
            Toast.makeText(this, "Aktifkan izin untuk 'ExamBrow Siswa' lalu tekan Kembali.", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        } else {
            Toast.makeText(this, "Blokir Notifikasi WA (DND) sudah aktif!", Toast.LENGTH_SHORT).show();
        }
    }

    private void activateDoNotDisturb() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.isNotificationPolicyAccessGranted()) {
                if (!dndActivatedByApp) {
                    previousInterruptionFilter = nm.getCurrentInterruptionFilter();
                }
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE);
                dndActivatedByApp = true;
            }
        } catch (Exception ignored) {}
    }

    private void restoreDoNotDisturb() {
        try {
            if (dndActivatedByApp) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null && nm.isNotificationPolicyAccessGranted()) {
                    nm.setInterruptionFilter(previousInterruptionFilter);
                }
                dndActivatedByApp = false;
            }
        } catch (Exception ignored) {}
    }

    private void showExitPinDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("Masukkan PIN Pengawas");

        isInternalDialogOpen = true;
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("Keluar ExamBrow Siswa")
            .setMessage("Masukkan PIN Pengawas untuk keluar dengan aman.")
            .setView(input)
            .setCancelable(true)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Keluar", (dialog, which) -> {
                if (PIN_PENGAWAS.equals(input.getText().toString().trim())) {
                    isExamMode = false;
                    securityHandler.removeCallbacks(securityWatchdog);
                    restoreDoNotDisturb();
                    try { stopLockTask(); } catch (Exception ignored) {}
                    finishAffinity();
                } else {
                    Toast.makeText(this, "PIN Pengawas salah!", Toast.LENGTH_SHORT).show();
                }
            })
            .create();
        dlg.setOnDismissListener(d -> {
            isInternalDialogOpen = false;
            enterImmersiveMode();
            if (isExamMode) verifySecurityState();
        });
        dlg.show();
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (isLeavingForSettings) return;
        if (isSyncInProgress) isSyncInProgress = false;
        if (isExamMode) {
            webView.setVisibility(View.INVISIBLE);
            playWarningBeep();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        isActivityForeground = false;
        if (isExamMode && !isInternalDialogOpen) {
            webView.setVisibility(View.INVISIBLE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        isActivityForeground = true;
        isLeavingForSettings = false;
        enterImmersiveMode();

        if (!isAppPinned()) {
            requestScreenPinningImmediate();
        }
        refreshSetupSecurityChecklist();

        if (isExamMode) {
            verifySecurityState();
        } else {
            tryAutoBootSync();
        }
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode, Configuration newConfig) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig);
        if (isExamMode) verifySecurityState();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            enterImmersiveMode();
            refreshSetupSecurityChecklist();
            if (isExamMode) verifySecurityState();
            else tryAutoBootSync();
        } else if (isExamMode && !isInternalDialogOpen && !isLeavingForSettings) {
            webView.setVisibility(View.INVISIBLE);
            showShield(
                "Gangguan Jendela Luar Terdeteksi!",
                "Tutup aplikasi melayang (Floating Window / Chat Head) atau panel notifikasi untuk melanjutkan ujian.",
                false
            );
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isExamMode || isAppPinned()) {
            if (keyCode == KeyEvent.KEYCODE_APP_SWITCH ||
                keyCode == KeyEvent.KEYCODE_MENU ||
                keyCode == KeyEvent.KEYCODE_ASSIST ||
                keyCode == KeyEvent.KEYCODE_SEARCH ||
                keyCode == KeyEvent.KEYCODE_VOICE_ASSIST) {
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (isExamMode || isAppPinned()) {
            Toast.makeText(this, "Tombol Kembali dinonaktifkan!", Toast.LENGTH_SHORT).show();
        } else {
            showExitPinDialog();
        }
    }

    @Override
    protected void onDestroy() {
        securityHandler.removeCallbacks(securityWatchdog);
        restoreDoNotDisturb();
        if (toneGenerator != null) {
            try { toneGenerator.release(); } catch (Exception ignored) {}
            toneGenerator = null;
        }
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    private void enterImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable makeRoundedBg(String fillHex, String strokeHex, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setStroke(dp(1), Color.parseColor(strokeHex));
        gd.setCornerRadius(dp(radiusDp));
        return gd;
    }

    private Button makeButton(String text, String bgHex, String txtHex) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.parseColor(txtHex));
        b.setBackground(makeRoundedBg(bgHex, bgHex, 12));
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        return b;
    }

    private LinearLayout.LayoutParams marginTop(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.topMargin = dp(topDp);
        return lp;
    }
}
