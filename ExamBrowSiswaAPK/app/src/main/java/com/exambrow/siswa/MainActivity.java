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
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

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
    private static final String KEY_VAULT_SYNC_TIME = "vault_last_sync_time";

    // Vault terenkripsi & tersembunyi di penyimpanan internal privat (/data/user/0/.../files/)
    private static final String VAULT_FILE_NAME = ".eb_vault.dat";
    private static final String VAULT_KEY_ALIAS = "exambrow_vault_aes256_key";
    private static final byte VAULT_MODE_KEYSTORE = 1;
    private static final byte VAULT_MODE_FALLBACK = 2;

    private static class VaultPayload {
        final String baseUrl;
        final String syncTime;
        final String html;

        VaultPayload(String baseUrl, String syncTime, String html) {
            this.baseUrl = baseUrl;
            this.syncTime = syncTime;
            this.html = html;
        }
    }

    private FrameLayout rootLayout;
    private FrameLayout setupContainer;
    private FrameLayout examContainer;
    private LinearLayout lockShieldOverlay;
    private WebView webView;

    private TextView txtVaultBadge;
    private TextView txtPinBadge;
    private TextView txtStatus;
    private ProgressBar progressBar;
    private Button btnSync;
    private Button btnPinNow;
    private Button btnDnd;
    private Button btnEnterExam;

    private TextView txtShieldTitle;
    private TextView txtShieldMsg;
    private Button btnShieldLock;
    private Button btnShieldSettings;

    private volatile boolean isActivityForeground = false;
    private volatile boolean isSyncInProgress = false;
    private volatile int syncRequestId = 0;
    private volatile HttpURLConnection activeSyncConn = null;

    private boolean isExamMode = false;
    private boolean isInternalDialogOpen = false;
    private boolean isLeavingForSettings = false;
    private boolean webViewLoaded = false;
    private boolean wasPinnedAtLeastOnce = false;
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

        // 2. Otomatis meminta Screen Pinning di 0.3 detik pertama saat aplikasi dibuka
        securityHandler.postDelayed(() -> {
            if (isActivityForeground && !isAppPinned()) {
                requestScreenPinningImmediate();
            }
            refreshSetupSecurityChecklist();
        }, 300);
    }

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

        // ===== LAYER 1: PANEL PERSIAPAN + VAULT TERENKRIPSI + KELUAR PIN SAAT SYNC =====
        setupContainer = new FrameLayout(this);

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);

        LinearLayout setupPanel = new LinearLayout(this);
        setupPanel.setOrientation(LinearLayout.VERTICAL);
        setupPanel.setGravity(Gravity.CENTER);
        setupPanel.setPadding(dp(20), dp(48), dp(20), dp(28));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(22), dp(20), dp(20));
        card.setBackground(makeRoundedBg("#FFFFFF", "#E2E8F0", 22));
        card.setElevation(dp(4));

        TextView title = new TextView(this);
        title.setText("ExamBrow Siswa");
        title.setTextSize(22);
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
        sub.setText("Encrypted Offline Vault • Mandatory Lock");
        sub.setTextSize(12);
        sub.setTextColor(Color.parseColor("#64748B"));
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(3), 0, dp(12));
        card.addView(sub);

        txtVaultBadge = new TextView(this);
        txtVaultBadge.setText("VAULT OFFLINE: BELUM DISINKRONKAN");
        txtVaultBadge.setTextSize(11.5f);
        txtVaultBadge.setTypeface(Typeface.DEFAULT_BOLD);
        txtVaultBadge.setTextColor(Color.parseColor("#B45309"));
        txtVaultBadge.setBackground(makeRoundedBg("#FEF3C7", "#FCD34D", 10));
        txtVaultBadge.setGravity(Gravity.CENTER);
        txtVaultBadge.setPadding(dp(10), dp(7), dp(10), dp(7));
        card.addView(txtVaultBadge);

        txtPinBadge = new TextView(this);
        txtPinBadge.setText("KUNCI LAYAR: BELUM AKTIF (WAJIB)");
        txtPinBadge.setTextSize(11.5f);
        txtPinBadge.setTypeface(Typeface.DEFAULT_BOLD);
        txtPinBadge.setTextColor(Color.parseColor("#B91C1C"));
        txtPinBadge.setBackground(makeRoundedBg("#FEE2E2", "#FCA5A5", 10));
        txtPinBadge.setGravity(Gravity.CENTER);
        txtPinBadge.setPadding(dp(10), dp(7), dp(10), dp(7));
        card.addView(txtPinBadge, marginTop(8));

        progressBar = new ProgressBar(this);
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(dp(34), dp(34));
        pbParams.gravity = Gravity.CENTER;
        pbParams.topMargin = dp(10);
        progressBar.setLayoutParams(pbParams);
        progressBar.setVisibility(View.GONE);
        card.addView(progressBar);

        txtStatus = new TextView(this);
        txtStatus.setText("Sync server untuk menyimpan siswa.html terenkripsi, lalu aktifkan 2 keamanan ujian.");
        txtStatus.setTextSize(12.5f);
        txtStatus.setTextColor(Color.parseColor("#334155"));
        txtStatus.setGravity(Gravity.CENTER);
        txtStatus.setPadding(0, dp(10), 0, dp(12));
        card.addView(txtStatus);

        btnSync = makeButton("1. Sync Server (Simpan Offline Terenkripsi)", "#0284C7", "#FFFFFF");
        btnSync.setOnClickListener(v -> syncAndSaveEncryptedVault());
        card.addView(btnSync, marginTop(4));

        btnPinNow = makeButton("2. Kunci Layar Sekarang (Wajib)", "#DC2626", "#FFFFFF");
        btnPinNow.setOnClickListener(v -> requestScreenPinningImmediate());
        card.addView(btnPinNow, marginTop(9));

        btnDnd = makeButton("3. Aktifkan Blokir Notifikasi WA (Wajib)", "#FEF3C7", "#B45309");
        btnDnd.setOnClickListener(v -> requestDndPermission());
        card.addView(btnDnd, marginTop(9));

        btnEnterExam = makeButton("4. Masuk Ujian (siswa.html Offline - Terkunci)", "#94A3B8", "#FFFFFF");
        btnEnterExam.setEnabled(false);
        btnEnterExam.setOnClickListener(v -> enterLockedExamModeFromVault());
        card.addView(btnEnterExam, marginTop(9));

        Button btnHelpBrand = makeButton("Panduan Aktifkan 'Sematkan Aplikasi' HP", "#EFF6FF", "#1D4ED8");
        btnHelpBrand.setOnClickListener(v -> showBrandPinningGuideDialog());
        card.addView(btnHelpBrand, marginTop(9));

        // Tombol Keluar (PIN Pengawas) selalu aktif bahkan saat proses Sync berjalan
        Button btnCardExit = makeButton("Keluar Aplikasi (PIN Pengawas)", "#FEE2E2", "#B91C1C");
        btnCardExit.setOnClickListener(v -> showExitPinDialog());
        card.addView(btnCardExit, marginTop(9));

        setupPanel.addView(card, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        scrollView.addView(setupPanel);
        setupContainer.addView(scrollView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // Tombol melayang cepat "Keluar" di pojok kanan atas panel Sync
        Button btnSetupTopExit = new Button(this);
        btnSetupTopExit.setText("Keluar (PIN)");
        btnSetupTopExit.setAllCaps(false);
        btnSetupTopExit.setTextSize(11);
        btnSetupTopExit.setTypeface(Typeface.DEFAULT_BOLD);
        btnSetupTopExit.setTextColor(Color.WHITE);
        btnSetupTopExit.setBackground(makeRoundedBg("#DC2626", "#B91C1C", 20));
        btnSetupTopExit.setPadding(dp(12), dp(4), dp(12), dp(4));
        btnSetupTopExit.setOnClickListener(v -> showExitPinDialog());
        FrameLayout.LayoutParams setupExitParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)
        );
        setupExitParams.gravity = Gravity.TOP | Gravity.END;
        setupExitParams.setMargins(0, dp(10), dp(10), 0);
        setupContainer.addView(btnSetupTopExit, setupExitParams);

        // ===== LAYER 2: PANEL WEBVIEW UJIAN =====
        examContainer = new FrameLayout(this);
        examContainer.setVisibility(View.GONE);

        webView = new WebView(this);
        webView.setVisibility(View.INVISIBLE);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_NO_CACHE);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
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
                // Jangan keluarkan siswa jika sedang menjalankan siswa.html dari Vault Offline
                if (request.isForMainFrame() && !hasEncryptedVault()) {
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

        rootLayout.addView(setupContainer);
        rootLayout.addView(examContainer);
        rootLayout.addView(lockShieldOverlay);
        setContentView(rootLayout);
        refreshSetupSecurityChecklist();
    }

    private void refreshSetupSecurityChecklist() {
        boolean vaultReady = hasEncryptedVault();
        boolean pinned = isAppPinned();
        boolean dndOk = isDndGranted();

        if (vaultReady) {
            String syncTime = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getString(KEY_VAULT_SYNC_TIME, "");
            String label = syncTime.isEmpty()
                ? "VAULT TERENKRIPSI (AES-256): SIAP OFFLINE"
                : "VAULT TERENKRIPSI (AES-256): SIAP • Sync " + syncTime;
            txtVaultBadge.setText(label);
            txtVaultBadge.setTextColor(Color.parseColor("#166534"));
            txtVaultBadge.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 10));
            if (!isSyncInProgress) {
                btnSync.setText("1. Perbarui Sync Server (Vault Sudah Siap)");
                btnSync.setBackground(makeRoundedBg("#E0F2FE", "#7DD3FC", 12));
                btnSync.setTextColor(Color.parseColor("#0369A1"));
            }
        } else {
            txtVaultBadge.setText("VAULT OFFLINE: BELUM DISINKRONKAN");
            txtVaultBadge.setTextColor(Color.parseColor("#B45309"));
            txtVaultBadge.setBackground(makeRoundedBg("#FEF3C7", "#FCD34D", 10));
            if (!isSyncInProgress) {
                btnSync.setText("1. Sync Server (Simpan Offline Terenkripsi)");
                btnSync.setBackground(makeRoundedBg("#0284C7", "#0284C7", 12));
                btnSync.setTextColor(Color.WHITE);
            }
        }

        if (pinned) {
            wasPinnedAtLeastOnce = true;
            txtPinBadge.setText("KUNCI LAYAR (SCREEN PINNING): AKTIF");
            txtPinBadge.setTextColor(Color.parseColor("#166534"));
            txtPinBadge.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 10));

            btnPinNow.setText("2. Kunci Layar Aktif");
            btnPinNow.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 12));
            btnPinNow.setTextColor(Color.parseColor("#166534"));
        } else {
            txtPinBadge.setText("KUNCI LAYAR: BELUM AKTIF (WAJIB)");
            txtPinBadge.setTextColor(Color.parseColor("#B91C1C"));
            txtPinBadge.setBackground(makeRoundedBg("#FEE2E2", "#FCA5A5", 10));

            btnPinNow.setText("2. Kunci Layar Sekarang (Wajib)");
            btnPinNow.setBackground(makeRoundedBg("#DC2626", "#DC2626", 12));
            btnPinNow.setTextColor(Color.WHITE);
        }

        if (dndOk) {
            btnDnd.setText("3. Blokir Notifikasi WA (DND): AKTIF");
            btnDnd.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 12));
            btnDnd.setTextColor(Color.parseColor("#166534"));
        } else {
            btnDnd.setText("3. Aktifkan Blokir Notifikasi WA (Wajib)");
            btnDnd.setBackground(makeRoundedBg("#FEF3C7", "#FCD34D", 12));
            btnDnd.setTextColor(Color.parseColor("#B45309"));
        }

        if (!isSyncInProgress) {
            btnSync.setEnabled(true);
            if (vaultReady && pinned && dndOk) {
                btnEnterExam.setEnabled(true);
                btnEnterExam.setText("4. Masuk Ujian (Buka siswa.html Offline)");
                btnEnterExam.setBackground(makeRoundedBg("#16A34A", "#16A34A", 12));
                if (!isExamMode) {
                    txtStatus.setText("Siap! siswa.html tersimpan terenkripsi & 2 keamanan aktif.\nBisa langsung masuk tanpa perlu konek server/internet.");
                    txtStatus.setTextColor(Color.parseColor("#059669"));
                }
            } else {
                btnEnterExam.setEnabled(false);
                btnEnterExam.setText("4. Masuk Ujian (Terkunci)");
                btnEnterExam.setBackground(makeRoundedBg("#94A3B8", "#94A3B8", 12));
                if (!vaultReady) {
                    txtStatus.setText("Langkah 1: Tekan Sync Server untuk mengunduh & mengenkripsi siswa.html ke HP.");
                    txtStatus.setTextColor(Color.parseColor("#0284C7"));
                } else if (!pinned) {
                    txtStatus.setText("Vault tersimpan! Sekarang aktifkan '2. Kunci Layar Sekarang (Wajib)'.");
                    txtStatus.setTextColor(Color.parseColor("#DC2626"));
                } else {
                    txtStatus.setText("Layar terkunci! Sekarang aktifkan '3. Blokir Notifikasi WA (Wajib)'.");
                    txtStatus.setTextColor(Color.parseColor("#B45309"));
                }
            }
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
            lockShieldOverlay.setVisibility(View.GONE);
            examContainer.setVisibility(View.GONE);
            setupContainer.setVisibility(View.VISIBLE);
            progressBar.setVisibility(View.GONE);
            refreshSetupSecurityChecklist();
            txtStatus.setText("Gagal memuat halaman ujian. Silakan Sync Server kembali.");
            txtStatus.setTextColor(Color.parseColor("#D97706"));
        });
    }

    private void cancelActiveSync() {
        syncRequestId++;
        isSyncInProgress = false;
        final HttpURLConnection connToClose = activeSyncConn;
        activeSyncConn = null;
        if (connToClose != null) {
            new Thread(() -> {
                try { connToClose.disconnect(); } catch (Exception ignored) {}
            }).start();
        }
    }

    /**
     * SYNC SERVER -> UNDUH siswa.html -> ENKRIPSI AES-256-GCM -> SIMPAN TERSEMBUNYI (.eb_vault.dat)
     * Tombol Keluar (PIN 1234) tetap aktif kapan saja selama proses ini berlangsung!
     */
    private void syncAndSaveEncryptedVault() {
        if (!isActivityForeground || isSyncInProgress) return;

        final int myReqId = ++syncRequestId;
        isSyncInProgress = true;
        progressBar.setVisibility(View.VISIBLE);
        btnSync.setEnabled(false);
        btnSync.setText("Menyinkronkan & Mengenkripsi...");
        btnEnterExam.setEnabled(false);
        txtStatus.setText("Menghubungi Server Ujian...\n(Gunakan tombol 'Keluar (PIN)' jika ingin membatalkan & keluar)");
        txtStatus.setTextColor(Color.parseColor("#2563EB"));

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        final String savedOfflineIp = prefs.getString(KEY_OFFLINE_IP, DEFAULT_OFFLINE_IP).trim();
        final String savedOnlineUrl = normalizeUrl(prefs.getString(KEY_ONLINE_URL, DEFAULT_ONLINE_URL));
        final String remoteConfigUrl = prefs.getString(KEY_REMOTE_CONFIG, REMOTE_LINK_FILE_URL).trim();

        new Thread(() -> {
            String targetUrl = null;
            String downloadedHtml = null;
            String modeLabel = "";

            // 1. Cek UDP Auto-Discovery LAN
            if (myReqId == syncRequestId) {
                String discoveredIp = discoverLanServerUdp();
                if (discoveredIp != null && !discoveredIp.isEmpty() && myReqId == syncRequestId) {
                    String lanUrl = "http://" + discoveredIp + ":" + SERVER_HTTP_PORT + "/siswa";
                    String html = downloadHtmlFromUrl(lanUrl, 2500);
                    if (html != null) {
                        targetUrl = lanUrl;
                        downloadedHtml = html;
                        modeLabel = "Jaringan Sekolah (LAN)";
                    }
                }
            }

            // 2. Cek IP Offline Default (http://10.110.76.215:8080/siswa)
            if (downloadedHtml == null && myReqId == syncRequestId && !savedOfflineIp.isEmpty()) {
                String fallbackLanUrl = normalizeUrl(savedOfflineIp);
                String html = downloadHtmlFromUrl(fallbackLanUrl, 2500);
                if (html != null) {
                    targetUrl = fallbackLanUrl;
                    downloadedHtml = html;
                    modeLabel = "Jaringan Lokal";
                }
            }

            // 3. Cek Link Online Terbaru dari GitHub Raw server_url.txt
            if (downloadedHtml == null && myReqId == syncRequestId && !remoteConfigUrl.isEmpty()) {
                runOnUiThread(() -> {
                    if (myReqId == syncRequestId && isSyncInProgress) {
                        txtStatus.setText("Mengambil data server terbaru...");
                    }
                });
                String freshOnline = fetchRemoteServerUrl(remoteConfigUrl);
                if (freshOnline != null && !freshOnline.isEmpty() && myReqId == syncRequestId) {
                    String normFresh = normalizeUrl(freshOnline);
                    String html = downloadHtmlFromUrl(normFresh, 6000);
                    if (html != null) {
                        targetUrl = normFresh;
                        downloadedHtml = html;
                        modeLabel = "Server Online";
                        prefs.edit().putString(KEY_ONLINE_URL, normFresh).apply();
                    }
                }
            }

            // 4. Fallback ke Link Online Terakhir
            if (downloadedHtml == null && myReqId == syncRequestId && !savedOnlineUrl.isEmpty()) {
                runOnUiThread(() -> {
                    if (myReqId == syncRequestId && isSyncInProgress) {
                        txtStatus.setText("Menghubungkan ke Server Online...");
                    }
                });
                String html = downloadHtmlFromUrl(savedOnlineUrl, 5000);
                if (html != null) {
                    targetUrl = savedOnlineUrl;
                    downloadedHtml = html;
                    modeLabel = "Server Online";
                }
            }

            boolean vaultSaved = false;
            String syncTimeNow = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
            if (downloadedHtml != null && targetUrl != null && myReqId == syncRequestId) {
                runOnUiThread(() -> {
                    if (myReqId == syncRequestId && isSyncInProgress) {
                        txtStatus.setText("Mengenkripsi & mengunci siswa.html ke Vault HP...");
                    }
                });
                vaultSaved = saveEncryptedHtmlVault(targetUrl, syncTimeNow, downloadedHtml);
                if (vaultSaved) {
                    prefs.edit().putString(KEY_VAULT_SYNC_TIME, syncTimeNow).apply();
                }
            }

            final boolean finalSaved = vaultSaved;
            final String finalMode = modeLabel;
            runOnUiThread(() -> {
                if (myReqId != syncRequestId) return;
                isSyncInProgress = false;
                progressBar.setVisibility(View.GONE);
                refreshSetupSecurityChecklist();

                if (finalSaved) {
                    Toast.makeText(this, "siswa.html tersimpan terenkripsi (" + finalMode + ")!", Toast.LENGTH_LONG).show();
                    if (isAppPinned() && isDndGranted()) {
                        txtStatus.setText("Sync & enkripsi selesai (" + finalMode + ").\nKetuk tombol hijau di bawah untuk langsung masuk ujian!");
                        txtStatus.setTextColor(Color.parseColor("#059669"));
                    }
                } else {
                    txtStatus.setText("Server belum terjangkau. Pastikan WiFi sekolah atau internet aktif, lalu coba Sync lagi.");
                    txtStatus.setTextColor(Color.parseColor("#D97706"));
                }
            });
        }).start();
    }

    /**
     * MASUK UJIAN LANGSUNG DARI VAULT TERENKRIPSI (TANPA PERLU KONEK SERVER / INTERNET)
     * Dekripsi hanya dilakukan di RAM setelah Screen Pinning & DND terverifikasi aktif.
     */
    private void enterLockedExamModeFromVault() {
        if (!isActivityForeground) return;
        if (isInMultiWindowMode()) {
            Toast.makeText(this, "Tutup mode Split-Screen terlebih dahulu!", Toast.LENGTH_LONG).show();
            return;
        }
        if (!hasEncryptedVault()) {
            Toast.makeText(this, "Belum ada data ujian tersimpan. Lakukan Sync Server dulu!", Toast.LENGTH_LONG).show();
            return;
        }
        if (!isAppPinned()) {
            Toast.makeText(this, "Wajib mengunci layar (Screen Pinning) terlebih dahulu!", Toast.LENGTH_LONG).show();
            requestScreenPinningImmediate();
            return;
        }
        if (!isDndGranted()) {
            Toast.makeText(this, "Wajib mengaktifkan Blokir Notifikasi WA (DND) terlebih dahulu!", Toast.LENGTH_LONG).show();
            requestDndPermission();
            return;
        }

        webViewLoaded = false;
        isExamMode = true;
        setupContainer.setVisibility(View.GONE);
        examContainer.setVisibility(View.VISIBLE);
        webView.setVisibility(View.INVISIBLE);

        activateDoNotDisturb();
        enterImmersiveMode();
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

        if (!webViewLoaded) {
            VaultPayload payload = loadEncryptedHtmlVault();
            if (payload != null && payload.html != null && !payload.html.isEmpty()) {
                webViewLoaded = true;
                webView.clearCache(true);
                webView.loadDataWithBaseURL(
                    payload.baseUrl,
                    payload.html,
                    "text/html",
                    "UTF-8",
                    null
                );
            } else {
                handleConnectionLost();
            }
        }
    }

    // =========================================================================
    // ENKRIPSI & PENYIMPANAN TERSEMBUNYI (AES-256-GCM + ANDROID KEYSTORE)
    // =========================================================================

    private File getVaultFile() {
        return new File(getFilesDir(), VAULT_FILE_NAME);
    }

    private boolean hasEncryptedVault() {
        File f = getVaultFile();
        return f.exists() && f.length() > 32;
    }

    private void deleteEncryptedVault() {
        try {
            File f = getVaultFile();
            if (f.exists()) f.delete();
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().remove(KEY_VAULT_SYNC_TIME).apply();
        } catch (Exception ignored) {}
    }

    private SecretKey getOrCreateKeyStoreKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(VAULT_KEY_ALIAS)) {
            KeyStore.Entry entry = ks.getEntry(VAULT_KEY_ALIAS, null);
            if (entry instanceof KeyStore.SecretKeyEntry) {
                return ((KeyStore.SecretKeyEntry) entry).getSecretKey();
            }
        }
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec spec = new KeyGenParameterSpec.Builder(
            VAULT_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build();
        kg.init(spec);
        return kg.generateKey();
    }

    private SecretKey getDeviceFallbackKey() throws Exception {
        String androidId = Settings.Secure.getString(getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null) androidId = "exambrow_fallback";
        String seed = getPackageName() + ":" + androidId + ":EB_AES256_VAULT_LOCK";
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] keyBytes = digest.digest(seed.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(keyBytes, "AES");
    }

    private boolean saveEncryptedHtmlVault(String baseUrl, String syncTime, String html) {
        try {
            ByteArrayOutputStream plainBaos = new ByteArrayOutputStream();
            DataOutputStream pdos = new DataOutputStream(plainBaos);
            pdos.writeUTF(baseUrl != null ? baseUrl : "");
            pdos.writeUTF(syncTime != null ? syncTime : "");
            byte[] htmlBytes = html.getBytes(StandardCharsets.UTF_8);
            pdos.writeInt(htmlBytes.length);
            pdos.write(htmlBytes);
            pdos.flush();
            byte[] plainBytes = plainBaos.toByteArray();

            byte mode;
            byte[] iv;
            byte[] cipherBytes;

            try {
                SecretKey key = getOrCreateKeyStoreKey();
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key);
                iv = cipher.getIV();
                cipherBytes = cipher.doFinal(plainBytes);
                mode = VAULT_MODE_KEYSTORE;
            } catch (Exception ksErr) {
                SecretKey fallbackKey = getDeviceFallbackKey();
                iv = new byte[12];
                new SecureRandom().nextBytes(iv);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, fallbackKey, new GCMParameterSpec(128, iv));
                cipherBytes = cipher.doFinal(plainBytes);
                mode = VAULT_MODE_FALLBACK;
            }

            File tmpFile = new File(getFilesDir(), VAULT_FILE_NAME + ".tmp");
            File finalFile = getVaultFile();
            try (DataOutputStream dos = new DataOutputStream(new FileOutputStream(tmpFile))) {
                dos.writeByte(mode);
                dos.writeInt(iv.length);
                dos.write(iv);
                dos.writeInt(cipherBytes.length);
                dos.write(cipherBytes);
                dos.flush();
            }
            if (finalFile.exists()) finalFile.delete();
            return tmpFile.renameTo(finalFile);
        } catch (Exception ignored) {
            return false;
        }
    }

    private VaultPayload loadEncryptedHtmlVault() {
        File f = getVaultFile();
        if (!f.exists()) return null;
        try (DataInputStream dis = new DataInputStream(new FileInputStream(f))) {
            byte mode = dis.readByte();
            int ivLen = dis.readInt();
            if (ivLen <= 0 || ivLen > 64) return null;
            byte[] iv = new byte[ivLen];
            dis.readFully(iv);

            int cipherLen = dis.readInt();
            if (cipherLen <= 0 || cipherLen > 20 * 1024 * 1024) return null;
            byte[] cipherBytes = new byte[cipherLen];
            dis.readFully(cipherBytes);

            SecretKey key = (mode == VAULT_MODE_KEYSTORE)
                ? getOrCreateKeyStoreKey()
                : getDeviceFallbackKey();

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            byte[] plainBytes = cipher.doFinal(cipherBytes);

            DataInputStream pdis = new DataInputStream(new ByteArrayInputStream(plainBytes));
            String baseUrl = pdis.readUTF();
            String syncTime = pdis.readUTF();
            int htmlLen = pdis.readInt();
            if (htmlLen <= 0 || htmlLen > 20 * 1024 * 1024) return null;
            byte[] htmlBytes = new byte[htmlLen];
            pdis.readFully(htmlBytes);
            String html = new String(htmlBytes, StandardCharsets.UTF_8);
            return new VaultPayload(baseUrl, syncTime, html);
        } catch (Exception ignored) {
            return null;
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
            activeSyncConn = conn;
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
            if (activeSyncConn == conn) activeSyncConn = null;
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

    private String downloadHtmlFromUrl(String urlStr, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            activeSyncConn = conn;
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs + 3000);
            conn.setRequestMethod("GET");
            conn.setInstanceFollowRedirects(true);
            conn.setUseCaches(false);
            int code = conn.getResponseCode();
            if (code >= 200 && code < 400) {
                InputStream is = conn.getInputStream();
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                int total = 0;
                while ((n = is.read(buf)) != -1) {
                    total += n;
                    if (total > 15 * 1024 * 1024) break;
                    baos.write(buf, 0, n);
                }
                is.close();
                String html = baos.toString("UTF-8");
                String low = html.toLowerCase(Locale.ROOT);
                if (low.contains("<html") || low.contains("<body") || low.contains("<!doctype")) {
                    return html;
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (activeSyncConn == conn) activeSyncConn = null;
            if (conn != null) conn.disconnect();
        }
        return null;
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
            .setTitle("Pengaturan Sync & Vault")
            .setView(box)
            .setNegativeButton("Batal", null)
            .setNeutralButton("Hapus Vault", (d, w) -> {
                deleteEncryptedVault();
                refreshSetupSecurityChecklist();
                Toast.makeText(this, "Vault offline terenkripsi dihapus!", Toast.LENGTH_SHORT).show();
            })
            .setPositiveButton("Simpan & Sync", (d, w) -> {
                prefs.edit()
                    .putString(KEY_OFFLINE_IP, edtIp.getText().toString().trim())
                    .putString(KEY_REMOTE_CONFIG, edtRemote.getText().toString().trim())
                    .putString(KEY_ONLINE_URL, edtOnline.getText().toString().trim())
                    .apply();
                Toast.makeText(this, "Sumber Sync diperbarui!", Toast.LENGTH_SHORT).show();
                syncAndSaveEncryptedVault();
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

        String msg = isSyncInProgress
            ? "Proses Sync sedang berjalan. Masukkan PIN Pengawas (1234) untuk membatalkan Sync & keluar."
            : "Masukkan PIN Pengawas untuk keluar dengan aman.";

        isInternalDialogOpen = true;
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("Keluar ExamBrow Siswa")
            .setMessage(msg)
            .setView(input)
            .setCancelable(true)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Keluar", (dialog, which) -> {
                if (PIN_PENGAWAS.equals(input.getText().toString().trim())) {
                    cancelActiveSync();
                    isExamMode = false;
                    securityHandler.removeCallbacks(securityWatchdog);
                    restoreDoNotDisturb();
                    try {
                        webView.clearCache(true);
                        webView.clearHistory();
                    } catch (Exception ignored) {}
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
        if (isSyncInProgress) {
            cancelActiveSync();
            progressBar.setVisibility(View.GONE);
            refreshSetupSecurityChecklist();
        }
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
        cancelActiveSync();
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
        b.setTextSize(13.5f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.parseColor(txtHex));
        b.setBackground(makeRoundedBg(bgHex, bgHex, 12));
        b.setPadding(dp(14), dp(11), dp(14), dp(11));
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
