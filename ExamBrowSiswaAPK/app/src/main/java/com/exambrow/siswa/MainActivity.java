package com.exambrow.siswa;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.WindowMetrics;
import android.view.animation.LinearInterpolator;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {

    // ===== PENGATURAN UTAMA (100% TERSEMBUNYI DARI SISWA) =====
    private static final String DEFAULT_OFFLINE_IP = ExamAutoSyncJobService.DEFAULT_OFFLINE_IP;
    private static final String DEFAULT_ONLINE_URL = ExamAutoSyncJobService.DEFAULT_ONLINE_URL;
    private static final String REMOTE_LINK_FILE_URL = ExamAutoSyncJobService.REMOTE_LINK_FILE_URL;

    private static final String PREFS_NAME = VaultCrypto.PREFS_NAME;
    private static final String KEY_OFFLINE_IP = ExamAutoSyncJobService.KEY_OFFLINE_IP;
    private static final String KEY_ONLINE_URL = ExamAutoSyncJobService.KEY_ONLINE_URL;
    private static final String KEY_REMOTE_CONFIG = ExamAutoSyncJobService.KEY_REMOTE_CONFIG;
    private static final String KEY_VAULT_SYNC_TIME = VaultCrypto.KEY_VAULT_SYNC_TIME;
    private static final String KEY_SCREEN_BRIGHTNESS = "cfg_screen_brightness";
    private static final String KEY_ALLOW_3P_NON_AI_IME = "cfg_allow_3p_non_ai_ime";

    // View Kustom Indikator Baterai Animasi (0-100%) di Header
    private class BatteryBadgeView extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint wavePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final RectF cardRect = new RectF();
        private final RectF bodyRect = new RectF();
        private final RectF capRect = new RectF();
        private final RectF fillRect = new RectF();

        private float animatedLevel = 100f;
        private int targetLevel = 100;
        private boolean isCharging = false;
        private float animPhase = 0f;
        private ValueAnimator waveAnimator;

        BatteryBadgeView(Context context) {
            super(context);
            bgPaint.setColor(Color.WHITE);
            bgPaint.setStyle(Paint.Style.FILL);

            borderPaint.setColor(Color.parseColor("#CBD5E1"));
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(dp(1));

            shellPaint.setColor(Color.parseColor("#475569"));
            shellPaint.setStyle(Paint.Style.STROKE);
            shellPaint.setStrokeWidth(dp(1.5f));

            capPaint.setColor(Color.parseColor("#475569"));
            capPaint.setStyle(Paint.Style.FILL);

            fillPaint.setColor(Color.parseColor("#16A34A"));
            fillPaint.setStyle(Paint.Style.FILL);

            wavePaint.setColor(Color.argb(95, 255, 255, 255));
            wavePaint.setStyle(Paint.Style.FILL);

            float txtSize = 9.5f * getResources().getDisplayMetrics().scaledDensity;
            textStrokePaint.setColor(Color.WHITE);
            textStrokePaint.setStyle(Paint.Style.STROKE);
            textStrokePaint.setStrokeWidth(dp(2.2f));
            textStrokePaint.setTextSize(txtSize);
            textStrokePaint.setTypeface(Typeface.DEFAULT_BOLD);
            textStrokePaint.setTextAlign(Paint.Align.CENTER);

            textPaint.setColor(Color.parseColor("#0F172A"));
            textPaint.setStyle(Paint.Style.FILL);
            textPaint.setTextSize(txtSize);
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setTextAlign(Paint.Align.CENTER);
        }

        void setBatteryState(int pct, boolean charging) {
            int clamped = Math.max(0, Math.min(100, pct));
            this.targetLevel = clamped;
            this.isCharging = charging;
            ValueAnimator levelAnim = ValueAnimator.ofFloat(animatedLevel, clamped);
            levelAnim.setDuration(450);
            levelAnim.addUpdateListener(a -> {
                animatedLevel = (float) a.getAnimatedValue();
                invalidate();
            });
            levelAnim.start();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (waveAnimator == null) {
                waveAnimator = ValueAnimator.ofFloat(0f, 1f);
                waveAnimator.setDuration(1500);
                waveAnimator.setRepeatCount(ValueAnimator.INFINITE);
                waveAnimator.setRepeatMode(ValueAnimator.RESTART);
                waveAnimator.setInterpolator(new LinearInterpolator());
                waveAnimator.addUpdateListener(a -> {
                    animPhase = (float) a.getAnimatedValue();
                    if (isCharging || targetLevel <= 15) {
                        invalidate();
                    }
                });
                waveAnimator.start();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            if (waveAnimator != null) {
                waveAnimator.cancel();
                waveAnimator = null;
            }
            super.onDetachedFromWindow();
        }

        private float dp(float v) {
            return v * getResources().getDisplayMetrics().density;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            float pad = dp(1);
            cardRect.set(pad, pad, w - pad, h - pad);
            float pillRadius = h / 2f;
            canvas.drawRoundRect(cardRect, pillRadius, pillRadius, bgPaint);
            canvas.drawRoundRect(cardRect, pillRadius, pillRadius, borderPaint);

            float capW = dp(2.5f);
            float capH = dp(7.5f);
            float batW = w - dp(14) - capW;
            float batH = h - dp(11);
            float left = (w - (batW + capW + dp(1.5f))) / 2f;
            float top = (h - batH) / 2f;

            bodyRect.set(left, top, left + batW, top + batH);
            capRect.set(bodyRect.right + dp(1.2f), (h - capH) / 2f, bodyRect.right + dp(1.2f) + capW, (h + capH) / 2f);

            int baseColor;
            if (targetLevel <= 15) {
                int alpha = Math.round(165 + 90 * (float) Math.abs(Math.sin(animPhase * Math.PI)));
                baseColor = Color.argb(alpha, 220, 38, 38);
            } else if (targetLevel <= 30) {
                baseColor = Color.parseColor("#D97706");
            } else {
                baseColor = Color.parseColor("#16A34A");
            }
            fillPaint.setColor(baseColor);

            float inset = dp(2f);
            float maxFillW = Math.max(0f, bodyRect.width() - inset * 2f);
            float curFillW = maxFillW * (animatedLevel / 100f);
            if (curFillW > 0.5f) {
                fillRect.set(
                    bodyRect.left + inset,
                    bodyRect.top + inset,
                    bodyRect.left + inset + curFillW,
                    bodyRect.bottom - inset
                );
                canvas.drawRoundRect(fillRect, dp(2.2f), dp(2.2f), fillPaint);

                if (isCharging && curFillW > dp(4)) {
                    float bandW = dp(7);
                    float bandX = fillRect.left + (curFillW + bandW) * animPhase - bandW;
                    float clipLeft = Math.max(fillRect.left, bandX);
                    float clipRight = Math.min(fillRect.right, bandX + bandW);
                    if (clipRight > clipLeft) {
                        canvas.drawRect(clipLeft, fillRect.top, clipRight, fillRect.bottom, wavePaint);
                    }
                }
            }

            canvas.drawRoundRect(bodyRect, dp(3.5f), dp(3.5f), shellPaint);
            canvas.drawRoundRect(capRect, dp(1.2f), dp(1.2f), capPaint);

            String label = Math.round(animatedLevel) + "%";
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float textY = bodyRect.centerY() - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(label, bodyRect.centerX(), textY, textStrokePaint);
            canvas.drawText(label, bodyRect.centerX(), textY, textPaint);
        }
    }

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

    // JS Bridge untuk mencerminkan Cookie, localStorage, sessionStorage, isian & antrean submit offline ke brankas terenkripsi
    public class ExamVaultJsBridge {
        @JavascriptInterface
        public void saveSnapshot(String snapshotJson) {
            if (snapshotJson == null || snapshotJson.isEmpty()) return;
            try {
                JSONObject incoming = new JSONObject(snapshotJson);
                JSONObject merged = new JSONObject();

                String existingRaw = VaultCrypto.decryptStringFromFile(
                    MainActivity.this,
                    VaultCrypto.STATE_FILE_NAME
                );
                if (existingRaw != null && !existingRaw.isEmpty()) {
                    try {
                        JSONObject prev = new JSONObject(existingRaw);
                        if (prev.has("pendingSubmits")) {
                            merged.put("pendingSubmits", prev.getJSONArray("pendingSubmits"));
                        }
                    } catch (Exception ignored) {}
                }

                if (incoming.has("docCookies")) merged.put("docCookies", incoming.getString("docCookies"));
                if (incoming.has("local")) merged.put("local", incoming.getJSONObject("local"));
                if (incoming.has("session")) merged.put("session", incoming.getJSONObject("session"));
                if (incoming.has("inputs")) merged.put("inputs", incoming.getJSONObject("inputs"));
                if (incoming.has("pendingSubmits")) merged.put("pendingSubmits", incoming.getJSONArray("pendingSubmits"));

                String baseUrl = activeExamBaseUrl;
                if (baseUrl != null && !baseUrl.isEmpty()) {
                    String nativeCookies = CookieManager.getInstance().getCookie(baseUrl);
                    if (nativeCookies != null && !nativeCookies.isEmpty()) {
                        merged.put("nativeCookies", nativeCookies);
                    }
                    merged.put("cookieUrl", baseUrl);
                }
                merged.put("savedAt", System.currentTimeMillis());

                VaultCrypto.encryptStringToFile(
                    MainActivity.this,
                    VaultCrypto.STATE_FILE_NAME,
                    merged.toString()
                );
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public void queueOfflineSubmit(String submitPath, String payloadJson) {
            if (payloadJson == null || payloadJson.isEmpty()) return;
            try {
                JSONObject rootObj = new JSONObject();
                String existingRaw = VaultCrypto.decryptStringFromFile(
                    MainActivity.this,
                    VaultCrypto.STATE_FILE_NAME
                );
                if (existingRaw != null && !existingRaw.isEmpty()) {
                    try {
                        rootObj = new JSONObject(existingRaw);
                    } catch (Exception ignored) {}
                }

                JSONArray queue = rootObj.optJSONArray("pendingSubmits");
                if (queue == null) queue = new JSONArray();

                JSONObject item = new JSONObject();
                item.put("path", (submitPath != null && !submitPath.isEmpty()) ? submitPath : "/api/submit");
                item.put("payload", payloadJson);
                item.put("queuedAt", System.currentTimeMillis());
                queue.put(item);

                rootObj.put("pendingSubmits", queue);
                rootObj.put("savedAt", System.currentTimeMillis());

                VaultCrypto.encryptStringToFile(
                    MainActivity.this,
                    VaultCrypto.STATE_FILE_NAME,
                    rootObj.toString()
                );

                ExamAutoSyncJobService.triggerImmediateSync(MainActivity.this);
            } catch (Exception ignored) {}
        }

        @JavascriptInterface
        public String getPendingSubmitsJson() {
            try {
                String existingRaw = VaultCrypto.decryptStringFromFile(
                    MainActivity.this,
                    VaultCrypto.STATE_FILE_NAME
                );
                if (existingRaw != null && !existingRaw.isEmpty()) {
                    JSONObject rootObj = new JSONObject(existingRaw);
                    JSONArray queue = rootObj.optJSONArray("pendingSubmits");
                    if (queue != null) return queue.toString();
                }
            } catch (Exception ignored) {}
            return "[]";
        }

        @JavascriptInterface
        public void clearPendingSubmits() {
            try {
                String existingRaw = VaultCrypto.decryptStringFromFile(
                    MainActivity.this,
                    VaultCrypto.STATE_FILE_NAME
                );
                if (existingRaw != null && !existingRaw.isEmpty()) {
                    JSONObject rootObj = new JSONObject(existingRaw);
                    rootObj.remove("pendingSubmits");
                    rootObj.put("savedAt", System.currentTimeMillis());
                    VaultCrypto.encryptStringToFile(
                        MainActivity.this,
                        VaultCrypto.STATE_FILE_NAME,
                        rootObj.toString()
                    );
                }
            } catch (Exception ignored) {}
        }
    }

    private FrameLayout rootLayout;
    private FrameLayout setupContainer;
    private FrameLayout examContainer;
    private FrameLayout brightnessOverlay;
    private LinearLayout lockShieldOverlay;
    private WebView webView;

    private TextView txtVaultBadge;
    private TextView txtPinBadge;
    private TextView txtEnvBadge;
    private TextView txtStatus;
    private ProgressBar progressBar;
    private Button btnSync;
    private Button btnPinNow;
    private Button btnDnd;
    private Button btnSwitchKeyboard;
    private Button btnEnterExam;

    private SeekBar seekBrightness;
    private TextView txtBrightnessPct;
    private BatteryBadgeView setupBatteryView;
    private BatteryBadgeView examBatteryView;
    private Button btnSetupBright;
    private Button btnExamBright;

    private ConnectivityManager.NetworkCallback networkCallback;
    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBatteryFromIntent(intent);
        }
    };

    private TextView txtShieldTitle;
    private TextView txtShieldMsg;
    private Button btnShieldSwitchIme;
    private Button btnShieldResume;
    private Button btnShieldLock;
    private Button btnShieldSettings;

    private volatile boolean isActivityForeground = false;
    private volatile boolean isSyncInProgress = false;
    private volatile int syncRequestId = 0;
    private volatile HttpURLConnection activeSyncConn = null;
    private volatile String activeExamBaseUrl = DEFAULT_OFFLINE_IP;

    private boolean isExamMode = false;
    private boolean isInternalDialogOpen = false;
    private boolean isLeavingForSettings = false;
    private boolean webViewLoaded = false;
    private boolean wasPinnedAtLeastOnce = false;
    private boolean isStickyViolationLocked = false;
    private String stickyViolationReason = "";
    private long lastFocusViolationMs = 0;
    private long lastEnvViolationMs = 0;
    private long lastObscuredTouchMs = 0;
    private long lastObscuredToastMs = 0;
    private long imePickerGraceUntilMs = 0;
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
        // 1. Keamanan Window: Anti-Screenshot, Anti-Rekam Layar, Layar Tetap Menyala & Sembunyikan Overlay (Android 12+)
        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        );
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        enableHideOverlayWindows();

        try {
            toneGenerator = new ToneGenerator(AudioManager.STREAM_ALARM, 90);
        } catch (Exception ignored) {
            toneGenerator = null;
        }

        buildUi();
        registerBatteryAndNetworkMonitors();
        ExamAutoSyncJobService.schedulePeriodicSync(this);
        requestNotificationPermissionIfNeeded();
        applySavedBrightness();
        enterImmersiveMode();
        configureDeviceOwnerLockTaskIfAvailable();

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                () -> {
                    if (brightnessOverlay != null && brightnessOverlay.getVisibility() == View.VISIBLE) {
                        hideBrightnessPopup();
                        return;
                    }
                    if (isExamMode || isAppPinned()) {
                        Toast.makeText(this, "Tombol Kembali dinonaktifkan!", Toast.LENGTH_SHORT).show();
                    } else {
                        showExitPinDialog();
                    }
                }
            );
        }

        securityHandler.postDelayed(securityWatchdog, 500);

        // 2. Hanya otomatis meminta Screen Pinning jika Vault & DND sudah siap (agar tidak mengganggu proses Sync)
        securityHandler.postDelayed(() -> {
            if (isActivityForeground && hasEncryptedVault() && isDndGranted() && !isAppPinned()) {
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

    private boolean isAllowThirdPartyNonAiIme() {
        return getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getBoolean(KEY_ALLOW_3P_NON_AI_IME, false);
    }

    private void openSystemKeyboardPicker() {
        // Beri masa tenggang singkat agar dialog pemilih keyboard sistem tidak dihitung pelanggaran fokus
        imePickerGraceUntilMs = System.currentTimeMillis() + 7000L;

        // Smart Switcher v2.1.1: Jika HP sudah punya >= 2 keyboard aktif, langsung tampilkan dialog pilih cepat
        if (EnvironmentSecurity.hasMultipleEnabledImes(this)) {
            try {
                InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showInputMethodPicker();
                    return;
                }
            } catch (Exception ignored) {}
        }

        // Jika HP hanya mengaktifkan 1 keyboard, arahkan langsung ke Kelola Keyboard agar tidak buntu
        isInternalDialogOpen = true;
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("Kelola & Ganti Keyboard")
            .setMessage("Di HP ini hanya ada 1 keyboard yang aktif, sehingga dialog pilih cepat tidak menampilkan Gboard / Keyboard bawaan.\n\nKetuk 'Buka Kelola Keyboard' lalu aktifkan Gboard atau keyboard bawaan HP, kemudian kembali ke ExamBrow.")
            .setNegativeButton("Tutup", null)
            .setNeutralButton("Coba Pilih Cepat", (d, w) -> {
                imePickerGraceUntilMs = System.currentTimeMillis() + 7000L;
                try {
                    InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showInputMethodPicker();
                } catch (Exception ignored) {}
            })
            .setPositiveButton("Buka Kelola Keyboard", (d, w) -> openInputMethodSettings())
            .create();
        dlg.setOnDismissListener(d -> {
            isInternalDialogOpen = false;
            enterImmersiveMode();
            if (isExamMode) verifySecurityState();
        });
        dlg.show();
    }

    private void openInputMethodSettings() {
        isLeavingForSettings = true;
        try { stopLockTask(); } catch (Exception ignored) {}
        try {
            startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
        } catch (Exception ignored) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored2) {
                Toast.makeText(this, "Buka Setelan HP > Bahasa & Masukan > Kelola Keyboard.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private boolean isAllowedExamNavigation(Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        String lowScheme = scheme.toLowerCase(Locale.ROOT);
        if (!"http".equals(lowScheme) && !"https".equals(lowScheme)) {
            return false;
        }
        String path = uri.getPath();
        if (path != null) {
            String lowPath = path.toLowerCase(Locale.ROOT);
            if (lowPath.startsWith("/admin") || lowPath.startsWith("/pengawas")) {
                return false;
            }
        }
        try {
            URL allowed = new URL(activeExamBaseUrl);
            String targetHost = uri.getHost();
            return targetHost != null && targetHost.equalsIgnoreCase(allowed.getHost());
        } catch (Exception ignored) {
            return false;
        }
    }

    private void buildUi() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#F1F5F9"));
        rootLayout.setFilterTouchesWhenObscured(true);

        // ===== LAYER 1: PANEL PERSIAPAN + VAULT TERENKRIPSI + CEK ROOT & KEYBOARD AI =====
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
        sub.setText("Vault v2.1.1 • R8 + Cert HMAC + Anti-Root + Smart Keyboard AI");
        sub.setTextSize(11.5f);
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

        txtEnvBadge = new TextView(this);
        txtEnvBadge.setText("PERANGKAT & KEYBOARD: MEMERIKSA...");
        txtEnvBadge.setTextSize(11.5f);
        txtEnvBadge.setTypeface(Typeface.DEFAULT_BOLD);
        txtEnvBadge.setTextColor(Color.parseColor("#166534"));
        txtEnvBadge.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 10));
        txtEnvBadge.setGravity(Gravity.CENTER);
        txtEnvBadge.setPadding(dp(10), dp(7), dp(10), dp(7));
        card.addView(txtEnvBadge, marginTop(8));

        progressBar = new ProgressBar(this);
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(dp(34), dp(34));
        pbParams.gravity = Gravity.CENTER;
        pbParams.topMargin = dp(10);
        progressBar.setLayoutParams(pbParams);
        progressBar.setVisibility(View.GONE);
        card.addView(progressBar);

        txtStatus = new TextView(this);
        txtStatus.setText("Sync server untuk menyimpan siswa.html & sesi terenkripsi (kebal Clear Cache).");
        txtStatus.setTextSize(12.5f);
        txtStatus.setTextColor(Color.parseColor("#334155"));
        txtStatus.setGravity(Gravity.CENTER);
        txtStatus.setPadding(0, dp(10), 0, dp(12));
        card.addView(txtStatus);

        btnSwitchKeyboard = makeButton("Ganti Keyboard ke Gboard / Bawaan HP (Wajib)", "#EA580C", "#FFFFFF");
        btnSwitchKeyboard.setVisibility(View.GONE);
        btnSwitchKeyboard.setOnClickListener(v -> openSystemKeyboardPicker());
        card.addView(btnSwitchKeyboard, marginTop(4));

        btnSync = makeButton("1. Sync Server (Simpan Offline Terenkripsi)", "#0284C7", "#FFFFFF");
        btnSync.setOnClickListener(v -> syncAndSaveEncryptedVault());
        card.addView(btnSync, marginTop(6));

        btnPinNow = makeButton("2. Kunci Layar Sekarang (Wajib)", "#DC2626", "#FFFFFF");
        btnPinNow.setOnClickListener(v -> requestScreenPinningImmediate());
        card.addView(btnPinNow, marginTop(9));

        btnDnd = makeButton("3. Aktifkan Blokir Notifikasi WA (Wajib)", "#FEF3C7", "#B45309");
        btnDnd.setOnClickListener(v -> requestDndPermission());
        card.addView(btnDnd, marginTop(9));

        btnEnterExam = makeButton("4. Masuk Ujian (siswa.html Offline - Terkunci)", "#94A3B8", "#FFFFFF");
        btnEnterExam.setEnabled(false);
        btnEnterExam.setFilterTouchesWhenObscured(true);
        btnEnterExam.setOnClickListener(v -> enterLockedExamModeFromVault());
        card.addView(btnEnterExam, marginTop(9));

        Button btnHelpBrand = makeButton("Panduan Aktifkan 'Sematkan Aplikasi' HP", "#EFF6FF", "#1D4ED8");
        btnHelpBrand.setOnClickListener(v -> showBrandPinningGuideDialog());
        card.addView(btnHelpBrand, marginTop(9));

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

        // Toolbar Pojok Kanan Atas Layar Persiapan: [Baterai 0-100%] + [☀ Layar] + [Keluar (PIN)]
        LinearLayout setupTopBar = new LinearLayout(this);
        setupTopBar.setOrientation(LinearLayout.HORIZONTAL);
        setupTopBar.setGravity(Gravity.CENTER_VERTICAL);

        setupBatteryView = new BatteryBadgeView(this);
        setupBatteryView.setElevation(dp(2));
        LinearLayout.LayoutParams sBatLp = new LinearLayout.LayoutParams(dp(56), dp(32));
        sBatLp.rightMargin = dp(6);
        setupTopBar.addView(setupBatteryView, sBatLp);

        btnSetupBright = makeTopBrightnessButton();
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)
        );
        sbLp.rightMargin = dp(6);
        setupTopBar.addView(btnSetupBright, sbLp);

        Button btnSetupTopExit = new Button(this);
        btnSetupTopExit.setText("Keluar (PIN)");
        btnSetupTopExit.setAllCaps(false);
        btnSetupTopExit.setTextSize(11);
        btnSetupTopExit.setTypeface(Typeface.DEFAULT_BOLD);
        btnSetupTopExit.setTextColor(Color.WHITE);
        btnSetupTopExit.setBackground(makeRoundedBg("#DC2626", "#B91C1C", 20));
        btnSetupTopExit.setPadding(dp(12), dp(4), dp(12), dp(4));
        btnSetupTopExit.setOnClickListener(v -> showExitPinDialog());
        setupTopBar.addView(btnSetupTopExit, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)
        ));

        FrameLayout.LayoutParams setupTopBarParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        setupTopBarParams.gravity = Gravity.TOP | Gravity.END;
        setupTopBarParams.setMargins(0, dp(10), dp(10), 0);
        setupContainer.addView(setupTopBar, setupTopBarParams);

        // ===== LAYER 2: PANEL WEBVIEW UJIAN + JS BRIDGE COOKIE/SESSION VAULT + WHITELIST DOMAIN =====
        examContainer = new FrameLayout(this);
        examContainer.setVisibility(View.GONE);
        examContainer.setFilterTouchesWhenObscured(true);

        WebView.setWebContentsDebuggingEnabled(false);
        webView = new WebView(this);
        webView.setVisibility(View.INVISIBLE);
        webView.setFilterTouchesWhenObscured(true);

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= 21) {
            cm.setAcceptThirdPartyCookies(webView, true);
        }

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setSupportZoom(false);
        ws.setBuiltInZoomControls(false);

        webView.addJavascriptInterface(new ExamVaultJsBridge(), "ExamVaultBridge");
        webView.setWebChromeClient(new WebChromeClient());
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = (request != null) ? request.getUrl() : null;
                if (!isAllowedExamNavigation(uri)) {
                    Toast.makeText(MainActivity.this, "Tautan eksternal diblokir selama ujian!", Toast.LENGTH_SHORT).show();
                    return true;
                }
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                injectCookieAndSessionMirrorScript(view);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame() && !hasEncryptedVault()) {
                    handleConnectionLost();
                }
            }
        });
        examContainer.addView(webView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ));

        // Toolbar Pojok Kanan Atas Ruang Ujian: [Baterai 0-100%] + [☀ Kecerahan] + [Keluar]
        LinearLayout examTopBar = new LinearLayout(this);
        examTopBar.setOrientation(LinearLayout.HORIZONTAL);
        examTopBar.setGravity(Gravity.CENTER_VERTICAL);

        examBatteryView = new BatteryBadgeView(this);
        examBatteryView.setElevation(dp(2));
        LinearLayout.LayoutParams eBatLp = new LinearLayout.LayoutParams(dp(56), dp(32));
        eBatLp.rightMargin = dp(6);
        examTopBar.addView(examBatteryView, eBatLp);

        btnExamBright = makeTopBrightnessButton();
        LinearLayout.LayoutParams ebLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)
        );
        ebLp.rightMargin = dp(6);
        examTopBar.addView(btnExamBright, ebLp);

        Button btnExit = new Button(this);
        btnExit.setText("Keluar");
        btnExit.setAllCaps(false);
        btnExit.setTextSize(11);
        btnExit.setTypeface(Typeface.DEFAULT_BOLD);
        btnExit.setTextColor(Color.WHITE);
        btnExit.setBackground(makeRoundedBg("#DC2626", "#B91C1C", 20));
        btnExit.setPadding(dp(12), dp(4), dp(12), dp(4));
        btnExit.setOnClickListener(v -> showExitPinDialog());
        examTopBar.addView(btnExit, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)
        ));

        FrameLayout.LayoutParams examTopBarParams = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        examTopBarParams.gravity = Gravity.TOP | Gravity.END;
        examTopBarParams.setMargins(0, dp(8), dp(8), 0);
        examContainer.addView(examTopBar, examTopBarParams);

        // ===== LAYER 2.5: POPUP SLIDER KECERAHAN LAYAR (KLIK SEMBARANG TUTUP, ANTI-FALSE-ALARM) =====
        brightnessOverlay = buildBrightnessPopupOverlay();

        // ===== LAYER 3: LOCK SHIELD OVERLAY (MENUTUP SOAL JIKA KUNCI DILEPAS / FLOATING / ROOT / KEYBOARD AI) =====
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

        btnShieldSwitchIme = makeButton("Ganti Keyboard ke Gboard / Bawaan HP", "#EA580C", "#FFFFFF");
        btnShieldSwitchIme.setVisibility(View.GONE);
        btnShieldSwitchIme.setOnClickListener(v -> openSystemKeyboardPicker());
        shieldCard.addView(btnShieldSwitchIme, marginTop(4));

        btnShieldResume = makeButton("Saya Sudah Tutup Jendela Gantung — Lanjutkan", "#16A34A", "#FFFFFF");
        btnShieldResume.setVisibility(View.GONE);
        btnShieldResume.setOnClickListener(v -> handleShieldResumeClick());
        shieldCard.addView(btnShieldResume, marginTop(6));

        btnShieldLock = makeButton("Aktifkan Kunci Layar Sekarang", "#2563EB", "#FFFFFF");
        btnShieldLock.setOnClickListener(v -> {
            if (!isDndGranted()) {
                requestDndPermission();
            } else {
                requestScreenPinningImmediate();
            }
        });
        shieldCard.addView(btnShieldLock, marginTop(8));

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
        rootLayout.addView(brightnessOverlay);
        rootLayout.addView(lockShieldOverlay);
        setContentView(rootLayout);
        refreshSetupSecurityChecklist();
    }

    // =========================================================================
    // KONTROL KECERAHAN LAYAR (POPUP SLIDER IN-WINDOW — KLIK SEMBARANG TUTUP)
    // =========================================================================

    private Button makeTopBrightnessButton() {
        Button b = new Button(this);
        b.setText("\u2600 Layar");
        b.setAllCaps(false);
        b.setTextSize(11);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.parseColor("#0F172A"));
        b.setBackground(makeRoundedBg("#FFFFFF", "#CBD5E1", 20));
        b.setPadding(dp(10), dp(4), dp(10), dp(4));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setElevation(dp(2));
        b.setOnClickListener(v -> toggleBrightnessPopup());
        return b;
    }

    private FrameLayout buildBrightnessPopupOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.parseColor("#550F172A"));
        overlay.setVisibility(View.GONE);
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setOnClickListener(v -> hideBrightnessPopup());

        LinearLayout popCard = new LinearLayout(this);
        popCard.setOrientation(LinearLayout.VERTICAL);
        popCard.setPadding(dp(18), dp(16), dp(18), dp(14));
        popCard.setBackground(makeRoundedBg("#FFFFFF", "#CBD5E1", 18));
        popCard.setElevation(dp(10));
        popCard.setClickable(true);
        popCard.setFocusable(true);

        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView lblTitle = new TextView(this);
        lblTitle.setText("\u2600 Kecerahan Layar");
        lblTitle.setTextSize(14);
        lblTitle.setTypeface(Typeface.DEFAULT_BOLD);
        lblTitle.setTextColor(Color.parseColor("#0F172A"));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f
        );
        headerRow.addView(lblTitle, tLp);

        txtBrightnessPct = new TextView(this);
        txtBrightnessPct.setText("Default");
        txtBrightnessPct.setTextSize(12);
        txtBrightnessPct.setTypeface(Typeface.DEFAULT_BOLD);
        txtBrightnessPct.setTextColor(Color.parseColor("#2563EB"));
        txtBrightnessPct.setBackground(makeRoundedBg("#EFF6FF", "#BFDBFE", 8));
        txtBrightnessPct.setPadding(dp(8), dp(3), dp(8), dp(3));
        headerRow.addView(txtBrightnessPct);
        popCard.addView(headerRow);

        seekBrightness = new SeekBar(this);
        seekBrightness.setMax(95);
        seekBrightness.setProgress(65);
        seekBrightness.setProgressTintList(ColorStateList.valueOf(Color.parseColor("#2563EB")));
        seekBrightness.setThumbTintList(ColorStateList.valueOf(Color.parseColor("#1D4ED8")));
        seekBrightness.setPadding(dp(4), dp(14), dp(4), dp(8));
        seekBrightness.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    int pct = Math.max(5, Math.min(100, progress + 5));
                    applyScreenBrightness(pct / 100.0f, false);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int pct = Math.max(5, Math.min(100, seekBar.getProgress() + 5));
                applyScreenBrightness(pct / 100.0f, true);
            }
        });
        popCard.addView(seekBrightness, marginTop(4));

        TextView hint = new TextView(this);
        hint.setText("Geser untuk mengatur • Ketuk area luar untuk menutup");
        hint.setTextSize(11);
        hint.setTextColor(Color.parseColor("#94A3B8"));
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(4), 0, 0);
        popCard.addView(hint);

        FrameLayout.LayoutParams popParams = new FrameLayout.LayoutParams(
            dp(265), ViewGroup.LayoutParams.WRAP_CONTENT
        );
        popParams.gravity = Gravity.TOP | Gravity.END;
        popParams.setMargins(dp(12), dp(48), dp(10), 0);
        overlay.addView(popCard, popParams);
        return overlay;
    }

    private void toggleBrightnessPopup() {
        if (brightnessOverlay == null) return;
        if (brightnessOverlay.getVisibility() == View.VISIBLE) {
            hideBrightnessPopup();
        } else {
            brightnessOverlay.setVisibility(View.VISIBLE);
            enterImmersiveMode();
        }
    }

    private void hideBrightnessPopup() {
        if (brightnessOverlay != null && brightnessOverlay.getVisibility() == View.VISIBLE) {
            brightnessOverlay.setVisibility(View.GONE);
            enterImmersiveMode();
        }
    }

    private void applySavedBrightness() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        float saved = prefs.getFloat(KEY_SCREEN_BRIGHTNESS, WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        applyScreenBrightness(saved, false);
    }

    private void applyScreenBrightness(float brightness, boolean persist) {
        if (brightness >= 0f) {
            brightness = Math.max(0.05f, Math.min(1.0f, brightness));
        } else {
            brightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        }

        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = brightness;
        getWindow().setAttributes(lp);

        if (persist) {
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putFloat(KEY_SCREEN_BRIGHTNESS, brightness)
                .apply();
        }

        if (brightness < 0f) {
            if (txtBrightnessPct != null) txtBrightnessPct.setText("Default");
            if (seekBrightness != null) seekBrightness.setProgress(65);
            updateTopBrightnessLabel("\u2600 Layar");
        } else {
            int pct = Math.max(5, Math.min(100, Math.round(brightness * 100f)));
            if (txtBrightnessPct != null) txtBrightnessPct.setText(pct + "%");
            if (seekBrightness != null) seekBrightness.setProgress(Math.max(0, pct - 5));
            updateTopBrightnessLabel("\u2600 " + pct + "%");
        }
    }

    private void updateTopBrightnessLabel(String label) {
        if (btnSetupBright != null) btnSetupBright.setText(label);
        if (btnExamBright != null) btnExamBright.setText(label);
    }

    private void registerBatteryAndNetworkMonitors() {
        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            Intent sticky = registerReceiver(batteryReceiver, filter);
            if (sticky != null) {
                updateBatteryFromIntent(sticky);
            }
        } catch (Exception ignored) {}

        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                NetworkRequest req = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
                networkCallback = new ConnectivityManager.NetworkCallback() {
                    @Override
                    public void onAvailable(Network network) {
                        new Thread(() -> ExamAutoSyncJobService.runBackgroundSyncCycle(
                            getApplicationContext(),
                            true
                        )).start();
                    }
                };
                cm.registerNetworkCallback(req, networkCallback);
            }
        } catch (Exception ignored) {}
    }

    private void updateBatteryFromIntent(Intent intent) {
        if (intent == null) return;
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = (status == BatteryManager.BATTERY_STATUS_CHARGING ||
                            status == BatteryManager.BATTERY_STATUS_FULL);
        if (level >= 0 && scale > 0) {
            int pct = Math.round((level * 100f) / scale);
            if (setupBatteryView != null) setupBatteryView.setBatteryState(pct, charging);
            if (examBatteryView != null) examBatteryView.setBatteryState(pct, charging);
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 && !isExamMode) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 101);
            }
        }
    }

    private void refreshSetupSecurityChecklist() {
        boolean vaultReady = hasEncryptedVault();
        boolean sessionReady = hasEncryptedSession();
        boolean pinned = isAppPinned();
        boolean dndOk = isDndGranted();
        EnvironmentSecurity.Report env = EnvironmentSecurity.inspect(this, isAllowThirdPartyNonAiIme(), false);

        if (vaultReady) {
            String syncTime = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .getString(KEY_VAULT_SYNC_TIME, "");
            String label = "VAULT TERENKRIPSI: SIAP"
                + (syncTime.isEmpty() ? "" : " (" + syncTime + ")")
                + (sessionReady ? " + SESI TERSIMPAN" : "");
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

        // Badge status Root/Hook & Smart Keyboard AI (v2.1.1)
        if (env.rootOrHookDetected) {
            txtEnvBadge.setText("KEAMANAN HP: TERDETEKSI ROOT / HOOK!");
            txtEnvBadge.setTextColor(Color.parseColor("#B91C1C"));
            txtEnvBadge.setBackground(makeRoundedBg("#FEE2E2", "#FCA5A5", 10));
            btnSwitchKeyboard.setVisibility(View.GONE);
        } else if (env.keyboardBlocked) {
            String imeName = (env.activeImeLabel == null || env.activeImeLabel.isEmpty()) ? "Keyboard Luar" : env.activeImeLabel;
            txtEnvBadge.setText((env.keyboardIsExplicitAi ? "KEYBOARD AI DIBLOKIR: " : "KEYBOARD LUAR DIBLOKIR: ") + imeName);
            txtEnvBadge.setTextColor(Color.parseColor("#B91C1C"));
            txtEnvBadge.setBackground(makeRoundedBg("#FEE2E2", "#FCA5A5", 10));
            btnSwitchKeyboard.setVisibility(View.VISIBLE);
        } else if (env.keyboardWarningOnly) {
            String imeName = (env.activeImeLabel == null || env.activeImeLabel.isEmpty()) ? "Keyboard HP" : env.activeImeLabel;
            txtEnvBadge.setText("PERANGKAT AMAN • KEYBOARD: " + imeName + " (Diizinkan)");
            txtEnvBadge.setTextColor(Color.parseColor("#166534"));
            txtEnvBadge.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 10));
            btnSwitchKeyboard.setVisibility(View.GONE);
        } else {
            String imeName = (env.activeImeLabel == null || env.activeImeLabel.isEmpty()) ? "Bawaan HP" : env.activeImeLabel;
            txtEnvBadge.setText("PERANGKAT AMAN • KEYBOARD: " + imeName);
            txtEnvBadge.setTextColor(Color.parseColor("#166534"));
            txtEnvBadge.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 10));
            btnSwitchKeyboard.setVisibility(View.GONE);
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
            if (env.rootOrHookDetected) {
                btnEnterExam.setEnabled(false);
                btnEnterExam.setText("4. Diblokir (Perangkat Root / Hook)");
                btnEnterExam.setBackground(makeRoundedBg("#DC2626", "#DC2626", 12));
                if (!isExamMode) {
                    txtStatus.setText("PERANGKAT DITOLAK! " + env.rootReason + "\nGunakan HP non-root tanpa Magisk/Frida/Xposed/Cloner.");
                    txtStatus.setTextColor(Color.parseColor("#DC2626"));
                }
            } else if (env.keyboardBlocked) {
                btnEnterExam.setEnabled(false);
                btnEnterExam.setText("4. Diblokir (Ganti Keyboard ke Bawaan HP)");
                btnEnterExam.setBackground(makeRoundedBg("#EA580C", "#EA580C", 12));
                if (!isExamMode) {
                    txtStatus.setText(env.keyboardReason + "\nKetuk tombol oranye di atas untuk memilih Gboard / Keyboard Bawaan.");
                    txtStatus.setTextColor(Color.parseColor("#C2410C"));
                }
            } else if (isWindowShrunkOrSplit()) {
                btnEnterExam.setEnabled(false);
                btnEnterExam.setText("4. Masuk Ujian (Tutup 2 Layar / Jendela Kecil)");
                btnEnterExam.setBackground(makeRoundedBg("#DC2626", "#DC2626", 12));
                if (!isExamMode) {
                    txtStatus.setText("TERDETEKSI MODE 2 LAYAR / JENDELA KECIL! Perbesar ExamBrow ke layar penuh dulu.");
                    txtStatus.setTextColor(Color.parseColor("#DC2626"));
                }
            } else if (vaultReady && pinned && dndOk) {
                btnEnterExam.setEnabled(true);
                btnEnterExam.setText("4. Masuk Ujian (Buka siswa.html Offline)");
                btnEnterExam.setBackground(makeRoundedBg("#16A34A", "#16A34A", 12));
                if (!isExamMode) {
                    txtStatus.setText("Siap! Soal & sesi tersimpan terenkripsi (kebal Clear Cache/Data).\nBisa langsung masuk tanpa konek server/internet.");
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
        String brand = Build.MANUFACTURER != null ? Build.MANUFACTURER.toLowerCase(Locale.ROOT) : "";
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
            isStickyViolationLocked = false;
            stickyViolationReason = "";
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

    private void syncAndSaveEncryptedVault() {
        if (isFinishing() || isDestroyed() || isSyncInProgress) return;

        final int myReqId = ++syncRequestId;
        isSyncInProgress = true;
        progressBar.setVisibility(View.VISIBLE);
        btnSync.setEnabled(false);
        btnSync.setText("Memeriksa Pembaruan Server...");
        btnEnterExam.setEnabled(false);
        txtStatus.setText("Memeriksa pembaruan HTML server tanpa mengubah progres offline siswa...\n(Gunakan tombol 'Keluar (PIN)' jika ingin membatalkan & keluar)");
        txtStatus.setTextColor(Color.parseColor("#2563EB"));

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        final String savedOfflineIp = prefs.getString(KEY_OFFLINE_IP, DEFAULT_OFFLINE_IP).trim();
        final String savedOnlineUrl = normalizeUrl(prefs.getString(KEY_ONLINE_URL, DEFAULT_ONLINE_URL));
        final String remoteConfigUrl = prefs.getString(KEY_REMOTE_CONFIG, REMOTE_LINK_FILE_URL).trim();

        new Thread(() -> {
            String targetUrl = null;
            String downloadedHtml = null;
            String modeLabel = "";
            StringBuilder diagLog = new StringBuilder();

            // 1. Cek UDP Auto-Discovery LAN (dengan nomor port dinamis dari server)
            if (myReqId == syncRequestId) {
                String discoveredHostPort = discoverLanServerUdp();
                if (discoveredHostPort != null && !discoveredHostPort.isEmpty() && myReqId == syncRequestId) {
                    String lanUrl = "http://" + discoveredHostPort + "/siswa";
                    StringBuilder hsErr = new StringBuilder();
                    if (ClientAttestation.performHandshake(MainActivity.this, lanUrl, 3500, hsErr)) {
                        StringBuilder err = new StringBuilder();
                        String html = downloadHtmlFromUrl(lanUrl, 4500, err);
                        if (html != null) {
                            targetUrl = lanUrl;
                            downloadedHtml = html;
                            modeLabel = "Jaringan Sekolah (LAN)";
                        } else {
                            appendDiag(diagLog, "UDP " + discoveredHostPort, err.toString());
                        }
                    } else {
                        appendDiag(diagLog, "UDP " + discoveredHostPort, hsErr.toString());
                    }
                }
            }

            // 2. Cek IP Offline Default / Pengaturan Pengawas
            if (downloadedHtml == null && myReqId == syncRequestId && !savedOfflineIp.isEmpty()) {
                String fallbackLanUrl = normalizeUrl(savedOfflineIp);
                StringBuilder hsErr = new StringBuilder();
                if (ClientAttestation.performHandshake(MainActivity.this, fallbackLanUrl, 3500, hsErr)) {
                    StringBuilder err = new StringBuilder();
                    String html = downloadHtmlFromUrl(fallbackLanUrl, 4500, err);
                    if (html != null) {
                        targetUrl = fallbackLanUrl;
                        downloadedHtml = html;
                        modeLabel = "Jaringan Lokal";
                    } else {
                        appendDiag(diagLog, "LAN " + fallbackLanUrl, err.toString());
                    }
                } else {
                    appendDiag(diagLog, "LAN " + fallbackLanUrl, hsErr.toString());
                }
            }

            // 3. Cek Link Online Terbaru dari GitHub Raw server_url.txt
            if (downloadedHtml == null && myReqId == syncRequestId && !remoteConfigUrl.isEmpty()) {
                runOnUiThread(() -> {
                    if (myReqId == syncRequestId && isSyncInProgress) {
                        txtStatus.setText("Mengambil link server online terbaru...");
                    }
                });
                StringBuilder cfgErr = new StringBuilder();
                String freshOnline = fetchRemoteServerUrl(remoteConfigUrl, cfgErr);
                if (freshOnline != null && !freshOnline.isEmpty() && myReqId == syncRequestId) {
                    String normFresh = normalizeUrl(freshOnline);
                    StringBuilder hsErr = new StringBuilder();
                    if (ClientAttestation.performHandshake(MainActivity.this, normFresh, 5000, hsErr)) {
                        StringBuilder err = new StringBuilder();
                        String html = downloadHtmlFromUrl(normFresh, 7000, err);
                        if (html != null) {
                            targetUrl = normFresh;
                            downloadedHtml = html;
                            modeLabel = "Server Online";
                            prefs.edit().putString(KEY_ONLINE_URL, normFresh).apply();
                        } else {
                            appendDiag(diagLog, "Online " + normFresh, err.toString());
                        }
                    } else {
                        appendDiag(diagLog, "Online " + normFresh, hsErr.toString());
                    }
                } else if (cfgErr.length() > 0) {
                    appendDiag(diagLog, "server_url.txt", cfgErr.toString());
                }
            }

            // 4. Fallback ke Link Online Terakhir
            if (downloadedHtml == null && myReqId == syncRequestId && !savedOnlineUrl.isEmpty()) {
                runOnUiThread(() -> {
                    if (myReqId == syncRequestId && isSyncInProgress) {
                        txtStatus.setText("Menghubungkan ke Server Online cadangan...");
                    }
                });
                StringBuilder hsErr = new StringBuilder();
                if (ClientAttestation.performHandshake(MainActivity.this, savedOnlineUrl, 5000, hsErr)) {
                    StringBuilder err = new StringBuilder();
                    String html = downloadHtmlFromUrl(savedOnlineUrl, 6000, err);
                    if (html != null) {
                        targetUrl = savedOnlineUrl;
                        downloadedHtml = html;
                        modeLabel = "Server Online";
                    } else {
                        appendDiag(diagLog, "Cadangan " + savedOnlineUrl, err.toString());
                    }
                } else {
                    appendDiag(diagLog, "Cadangan " + savedOnlineUrl, hsErr.toString());
                }
            }

            boolean vaultReadyAfterSync = false;
            boolean htmlWasUpdated = false;
            int flushedSubmitsCount = 0;
            String syncTimeNow = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());

            if (downloadedHtml != null && targetUrl != null && myReqId == syncRequestId) {
                flushedSubmitsCount = flushPendingOfflineSubmissionsToServer(targetUrl);

                VaultPayload existingVault = loadEncryptedHtmlVault();
                String oldHash = (existingVault != null && existingVault.html != null)
                    ? sha256Hex(existingVault.html)
                    : null;
                String newHash = sha256Hex(downloadedHtml);

                if (oldHash != null && oldHash.equals(newHash)) {
                    vaultReadyAfterSync = true;
                    htmlWasUpdated = false;
                    prefs.edit().putString(KEY_VAULT_SYNC_TIME, syncTimeNow).apply();
                } else {
                    runOnUiThread(() -> {
                        if (myReqId == syncRequestId && isSyncInProgress) {
                            txtStatus.setText("Memperbarui HTML ujian baru ke Vault (progres siswa tetap aman)...");
                        }
                    });
                    vaultReadyAfterSync = saveEncryptedHtmlVault(targetUrl, syncTimeNow, downloadedHtml);
                    if (vaultReadyAfterSync) {
                        htmlWasUpdated = true;
                        prefs.edit().putString(KEY_VAULT_SYNC_TIME, syncTimeNow).apply();
                    }
                }
            }

            final boolean finalReady = vaultReadyAfterSync;
            final boolean finalUpdated = htmlWasUpdated;
            final int finalFlushed = flushedSubmitsCount;
            final boolean hasSavedProgress = hasEncryptedSession();
            final String finalMode = modeLabel;
            final String finalDiag = diagLog.toString();

            runOnUiThread(() -> {
                if (myReqId != syncRequestId) return;
                isSyncInProgress = false;
                progressBar.setVisibility(View.GONE);
                refreshSetupSecurityChecklist();

                if (finalReady) {
                    String extraProgressNote = hasSavedProgress
                        ? "\nProgres jawaban offline siswa tetap aman & terenkripsi."
                        : "";
                    String extraFlushNote = (finalFlushed > 0)
                        ? ("\n" + finalFlushed + " kiriman jawaban offline berhasil disinkronkan ke server!")
                        : "";

                    if (!ExamAutoSyncJobService.isDndBlockingNotifications(this)) {
                        ExamAutoSyncJobService.flushPostDndNotifications(this);
                    }

                    if (finalUpdated) {
                        Toast.makeText(this, "HTML ujian baru diperbarui (" + finalMode + ")!", Toast.LENGTH_LONG).show();
                        txtStatus.setText("Pembaruan HTML ujian berhasil disimpan (" + finalMode + ")." + extraProgressNote + extraFlushNote);
                    } else {
                        Toast.makeText(this, "HTML ujian sudah versi terbaru (" + finalMode + ")!", Toast.LENGTH_SHORT).show();
                        txtStatus.setText("HTML ujian sudah versi terbaru (tidak ada perubahan)." + extraProgressNote + extraFlushNote);
                    }
                    txtStatus.setTextColor(Color.parseColor("#059669"));
                } else {
                    String offlineNote = hasEncryptedVault()
                        ? "\nVault & progres offline Anda tetap aman dan bisa langsung dipakai ujian."
                        : "";
                    String diagNote = finalDiag.isEmpty() ? "" : ("\nDetail: " + finalDiag);
                    txtStatus.setText("Server belum terjangkau. Cek WiFi/Firewall/IP Server." + diagNote + offlineNote);
                    txtStatus.setTextColor(Color.parseColor("#D97706"));
                }
            });
        }).start();
    }

    private void appendDiag(StringBuilder sb, String label, String reason) {
        if (reason == null || reason.isEmpty()) return;
        if (sb.length() > 0) sb.append(" | ");
        sb.append(label).append(" (").append(reason).append(")");
    }

    private String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(text.getBytes(StandardCharsets.UTF_8));
            return VaultCrypto.bytesToHex(dig);
        } catch (Exception e) {
            return String.valueOf(text.hashCode());
        }
    }

    private int flushPendingOfflineSubmissionsToServer(String siswaPageUrl) {
        int sentCount = 0;
        try {
            String rawState = VaultCrypto.decryptStringFromFile(this, VaultCrypto.STATE_FILE_NAME);
            if (rawState == null || rawState.isEmpty()) return 0;

            JSONObject rootObj = new JSONObject(rawState);
            JSONArray queue = rootObj.optJSONArray("pendingSubmits");
            if (queue == null || queue.length() == 0) return 0;

            String origin = ClientAttestation.extractOrigin(siswaPageUrl);

            JSONArray remaining = new JSONArray();
            for (int i = 0; i < queue.length(); i++) {
                JSONObject item = queue.optJSONObject(i);
                if (item == null) continue;
                String path = item.optString("path", "/api/submit");
                if (!path.startsWith("/")) path = "/" + path;
                String payload = item.optString("payload", "");
                if (payload.isEmpty()) continue;

                boolean delivered = postJsonToServer(origin + path, payload, 5000);
                if (delivered) {
                    sentCount++;
                } else {
                    remaining.put(item);
                }
            }

            if (sentCount > 0) {
                if (remaining.length() > 0) {
                    rootObj.put("pendingSubmits", remaining);
                } else {
                    rootObj.remove("pendingSubmits");
                }
                rootObj.put("savedAt", System.currentTimeMillis());
                VaultCrypto.encryptStringToFile(this, VaultCrypto.STATE_FILE_NAME, rootObj.toString());
            }
        } catch (Exception ignored) {}
        return sentCount;
    }

    private boolean postJsonToServer(String endpointUrl, String jsonBody, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(endpointUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            ClientAttestation.attachAuthHeaders(this, conn, "POST", endpointUrl);
            byte[] outBytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(outBytes);
                os.flush();
            }
            int code = conn.getResponseCode();
            return (code >= 200 && code < 300);
        } catch (Exception ignored) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void enterLockedExamModeFromVault() {
        if (!isActivityForeground) return;

        // Pemeriksaan mendalam Root/Hook & Keyboard AI (v2.1) sebelum masuk ruang ujian
        EnvironmentSecurity.Report env = EnvironmentSecurity.inspect(this, isAllowThirdPartyNonAiIme(), true);
        if (env.rootOrHookDetected) {
            playWarningBeep();
            Toast.makeText(this, "DIBLOKIR! " + env.rootReason, Toast.LENGTH_LONG).show();
            refreshSetupSecurityChecklist();
            return;
        }
        if (env.keyboardBlocked) {
            playWarningBeep();
            Toast.makeText(this, "DIBLOKIR! " + env.keyboardReason, Toast.LENGTH_LONG).show();
            refreshSetupSecurityChecklist();
            openSystemKeyboardPicker();
            return;
        }

        if (isWindowShrunkOrSplit()) {
            Toast.makeText(this, "Tutup mode Split-Screen / 2 Layar / Jendela Kecil terlebih dahulu!", Toast.LENGTH_LONG).show();
            return;
        }
        if (!hasWindowFocus() || (System.currentTimeMillis() - lastObscuredTouchMs) < 3000) {
            Toast.makeText(this, "Terdeteksi aplikasi mengambang (WA / Pop-up View) di atas layar! Tutup terlebih dahulu.", Toast.LENGTH_LONG).show();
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
        isStickyViolationLocked = false;
        stickyViolationReason = "";
        setupContainer.setVisibility(View.GONE);
        examContainer.setVisibility(View.VISIBLE);
        webView.setVisibility(View.INVISIBLE);

        enableHideOverlayWindows();
        activateDoNotDisturb();
        enterImmersiveMode();
        verifySecurityState();
    }

    private void enableHideOverlayWindows() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                getWindow().setHideOverlayWindows(true);
            } catch (Exception ignored) {}
        }
    }

    @SuppressWarnings("deprecation")
    private boolean isWindowShrunkOrSplit() {
        if (isInMultiWindowMode()) return true;
        try {
            int curW = 0, curH = 0, fullW = 0, fullH = 0;
            if (Build.VERSION.SDK_INT >= 30) {
                WindowMetrics curMetrics = getWindowManager().getCurrentWindowMetrics();
                WindowMetrics maxMetrics = getWindowManager().getMaximumWindowMetrics();
                if (curMetrics != null && maxMetrics != null) {
                    Rect curB = curMetrics.getBounds();
                    Rect maxB = maxMetrics.getBounds();
                    curW = curB.width();
                    curH = curB.height();
                    fullW = maxB.width();
                    fullH = maxB.height();
                }
            } else {
                View decor = getWindow().getDecorView();
                Display display = getWindowManager().getDefaultDisplay();
                if (decor != null && display != null) {
                    Point realSize = new Point();
                    display.getRealSize(realSize);
                    curW = decor.getWidth();
                    curH = decor.getHeight();
                    fullW = realSize.x;
                    fullH = realSize.y;
                }
            }
            if (curW > 0 && curH > 0 && fullW > 0 && fullH > 0) {
                int curMin = Math.min(curW, curH);
                int curMax = Math.max(curW, curH);
                int fullMin = Math.min(fullW, fullH);
                int fullMax = Math.max(fullW, fullH);
                float ratioMin = (float) curMin / (float) fullMin;
                float ratioMax = (float) curMax / (float) fullMax;
                if (ratioMin < 0.85f || ratioMax < 0.85f) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void reportNativeViolationToWebView(String reason) {
        if (webView == null || !webViewLoaded) return;
        String safeReason = (reason == null ? "Gangguan aplikasi luar" : reason)
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\n", " ")
            .replace("\r", " ");
        String js = "(function(){" +
            "try{" +
            "var now=Date.now();" +
            "if(window.__EB_LAST_NATIVE_VIOL_MS__&&(now-window.__EB_LAST_NATIVE_VIOL_MS__)<2000)return;" +
            "window.__EB_LAST_NATIVE_VIOL_MS__=now;" +
            "if(typeof catatPelanggaran==='function'){catatPelanggaran('" + safeReason + "');}" +
            "else{window.dispatchEvent(new Event('blur'));}" +
            "}catch(e){}" +
            "})();";
        runOnUiThread(() -> {
            try {
                webView.evaluateJavascript(js, null);
            } catch (Exception ignored) {}
        });
    }

    private void triggerFloatingWindowViolation(String reason) {
        if (!isExamMode) return;
        webView.setVisibility(View.INVISIBLE);

        long now = System.currentTimeMillis();
        boolean shouldCountNew = (!isStickyViolationLocked) || ((now - lastFocusViolationMs) > 2500);
        if (shouldCountNew) {
            lastFocusViolationMs = now;
            violationCount++;
            playWarningBeep();
            reportNativeViolationToWebView(reason);
        }

        isStickyViolationLocked = true;
        stickyViolationReason = reason;

        String extraLockNote = (violationCount >= 3)
            ? "\n\nPelanggaran berulang (" + violationCount + "x). Wajib PIN Pengawas untuk membuka layar soal kembali."
            : "\n\nTutup penuh aplikasi mengambang / WA gantung lalu ketuk tombol hijau di bawah untuk melanjutkan.";

        btnShieldResume.setText(violationCount >= 3
            ? "Buka Kunci Ujian (Wajib PIN Pengawas)"
            : "Saya Sudah Tutup Jendela Gantung — Lanjutkan");

        showShield(
            "PELANGGARAN #" + violationCount + " — Jendela Mengambang / 2 Layar!",
            reason + extraLockNote,
            false,
            false,
            true,
            false
        );
    }

    private void handleShieldResumeClick() {
        EnvironmentSecurity.Report env = EnvironmentSecurity.inspect(this, isAllowThirdPartyNonAiIme(), true);
        if (env.rootOrHookDetected) {
            playWarningBeep();
            Toast.makeText(this, "Perangkat masih terdeteksi Root/Hook! " + env.rootReason, Toast.LENGTH_LONG).show();
            return;
        }
        if (env.keyboardBlocked) {
            playWarningBeep();
            Toast.makeText(this, "Keyboard AI/pihak ketiga masih aktif! Ganti dulu ke Gboard / Keyboard bawaan.", Toast.LENGTH_LONG).show();
            openSystemKeyboardPicker();
            return;
        }
        if (isWindowShrunkOrSplit()) {
            playWarningBeep();
            Toast.makeText(this, "Layar masih terbelah / mengecil! Kembalikan ExamBrow ke layar penuh dulu.", Toast.LENGTH_LONG).show();
            return;
        }
        if (!isAppPinned()) {
            requestScreenPinningImmediate();
            return;
        }
        if (!hasWindowFocus() || (System.currentTimeMillis() - lastObscuredTouchMs) < 1200) {
            playWarningBeep();
            Toast.makeText(this, "MASIH TERDETEKSI jendela mengambang (WA/Pop-up)! Tutup penuh aplikasi gantung dulu.", Toast.LENGTH_LONG).show();
            return;
        }
        if (violationCount >= 3) {
            showUnlockStickyViolationPinDialog();
            return;
        }
        isStickyViolationLocked = false;
        stickyViolationReason = "";
        enterImmersiveMode();
        verifySecurityState();
    }

    private void showUnlockStickyViolationPinDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("Masukkan PIN Pengawas");

        isInternalDialogOpen = true;
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("Buka Kunci Pelanggaran Berulang")
            .setMessage("Siswa tercatat melakukan " + violationCount + "x pelanggaran keamanan. Masukkan PIN Pengawas untuk melanjutkan.")
            .setView(input)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Buka Kunci", (d, w) -> {
                long waitSec = VaultCrypto.getPinLockoutRemainingSec(this);
                if (waitSec > 0) {
                    Toast.makeText(this, "PIN terkunci sementara. Tunggu " + waitSec + " detik.", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (VaultCrypto.verifyProctorPin(this, input.getText().toString().trim())) {
                    isStickyViolationLocked = false;
                    stickyViolationReason = "";
                    lastObscuredTouchMs = 0;
                    enterImmersiveMode();
                    verifySecurityState();
                } else {
                    playWarningBeep();
                    long nw = VaultCrypto.getPinLockoutRemainingSec(this);
                    Toast.makeText(this, nw > 0 ? ("PIN salah 5x! Tunggu " + nw + " detik.") : "PIN Pengawas salah!", Toast.LENGTH_SHORT).show();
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

    private void verifySecurityState() {
        if (!isExamMode) return;

        // 1. Cek Root / Hook / Frida / Debugger & Keyboard AI secara real-time (v2.1)
        EnvironmentSecurity.Report env = EnvironmentSecurity.inspect(this, isAllowThirdPartyNonAiIme(), false);
        if (env.rootOrHookDetected) {
            webView.setVisibility(View.INVISIBLE);
            long now = System.currentTimeMillis();
            if (now - lastEnvViolationMs > 4000L) {
                lastEnvViolationMs = now;
                violationCount++;
                playWarningBeep();
                reportNativeViolationToWebView("Perangkat Root/Hook terdeteksi: " + env.rootReason);
            }
            showShield(
                "PELANGGARAN #" + violationCount + " — Perangkat Root / Hook!",
                env.rootReason + "\n\nUjian dikunci demi keamanan. Hubungi pengawas ruangan.",
                false,
                false,
                false,
                false
            );
            return;
        }

        if (env.keyboardBlocked) {
            webView.setVisibility(View.INVISIBLE);
            long now = System.currentTimeMillis();
            if (now - lastEnvViolationMs > 4000L) {
                lastEnvViolationMs = now;
                violationCount++;
                playWarningBeep();
                reportNativeViolationToWebView(
                    (env.keyboardIsExplicitAi ? "Menggunakan Keyboard AI: " : "Menggunakan Keyboard pihak ketiga: ")
                        + env.activeImeLabel
                );
            }
            showShield(
                "PELANGGARAN #" + violationCount + " — " + (env.keyboardIsExplicitAi ? "Keyboard AI Diblokir!" : "Keyboard Luar Diblokir!"),
                env.keyboardReason + "\n\nKetuk tombol oranye di bawah untuk mengganti ke Gboard / Keyboard bawaan HP.",
                false,
                false,
                false,
                true
            );
            return;
        }

        if (isWindowShrunkOrSplit()) {
            triggerFloatingWindowViolation("Mode 2 Layar / Split-Screen / Jendela Kecil terdeteksi! Kembalikan ExamBrow ke layar penuh.");
            return;
        }

        if (!isDndGranted()) {
            webView.setVisibility(View.INVISIBLE);
            btnShieldLock.setText("Aktifkan Blokir Notifikasi WA (DND)");
            showShield(
                "Blokir Notifikasi (DND) Nonaktif!",
                "Izin Jangan Ganggu dicabut. Aktifkan kembali agar notifikasi WA/luar terblokir.",
                true,
                false,
                false,
                false
            );
            return;
        } else if (!dndActivatedByApp) {
            activateDoNotDisturb();
        }

        if (!isAppPinned()) {
            webView.setVisibility(View.INVISIBLE);
            btnShieldLock.setText("Aktifkan Kunci Layar Sekarang");
            if (wasPinnedAtLeastOnce) {
                wasPinnedAtLeastOnce = false;
                violationCount++;
                playWarningBeep();
                reportNativeViolationToWebView("Melepas kunci layar (Screen Pinning)");
                showShield(
                    "PELANGGARAN #" + violationCount + " — Kunci Layar Terlepas!",
                    "Anda melepas kunci layar (Screen Pinning).\nSoal disembunyikan. Ketuk tombol di bawah untuk mengunci kembali.",
                    true,
                    true,
                    false,
                    false
                );
            } else {
                showShield(
                    "Kunci Layar Wajib Diaktifkan",
                    "Soal hanya terbuka jika Screen Pinning aktif.\nKetuk tombol di bawah lalu pilih YA / MENGERTI.",
                    true,
                    true,
                    false,
                    false
                );
            }
            return;
        }

        boolean withinImeGrace = System.currentTimeMillis() < imePickerGraceUntilMs;
        if (!hasWindowFocus() && !isInternalDialogOpen && !withinImeGrace) {
            triggerFloatingWindowViolation(
                "Gangguan jendela luar / WA mode gantung (Floating Window / Panel Notifikasi) terdeteksi!"
            );
            return;
        }

        if (isStickyViolationLocked) {
            webView.setVisibility(View.INVISIBLE);
            String reason = stickyViolationReason.isEmpty()
                ? "Gangguan jendela mengambang / fokus keluar terdeteksi."
                : stickyViolationReason;
            String extraLockNote = (violationCount >= 3)
                ? "\n\nPelanggaran berulang (" + violationCount + "x). Wajib PIN Pengawas untuk membuka layar soal kembali."
                : "\n\nTutup penuh aplikasi mengambang / WA gantung lalu ketuk tombol hijau di bawah untuk melanjutkan.";
            btnShieldResume.setText(violationCount >= 3
                ? "Buka Kunci Ujian (Wajib PIN Pengawas)"
                : "Saya Sudah Tutup Jendela Gantung — Lanjutkan");
            showShield(
                "PELANGGARAN #" + violationCount + " — Jendela Mengambang / 2 Layar!",
                reason + extraLockNote,
                false,
                false,
                true,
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
                activeExamBaseUrl = payload.baseUrl;

                // 1. Pulihkan Cookie Attestation & Sesi dari brankas terenkripsi (.eb_state.dat) meskipun habis Clear Cache!
                ClientAttestation.syncClientCookieToWebView(this, payload.baseUrl);
                String restoredStateJson = restoreCookiesFromVault(payload.baseUrl);
                String preparedHtml = prepareHtmlWithVaultRestore(payload.html, restoredStateJson);

                webView.loadDataWithBaseURL(
                    payload.baseUrl,
                    preparedHtml,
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
    // ENKRIPSI & PEMULIHAN VAULT SOAL + COOKIE/SESSION STATE (KEBAL CLEAR CACHE)
    // =========================================================================

    private boolean hasEncryptedVault() {
        return VaultCrypto.exists(this, VaultCrypto.VAULT_FILE_NAME);
    }

    private boolean hasEncryptedSession() {
        return VaultCrypto.exists(this, VaultCrypto.STATE_FILE_NAME);
    }

    private boolean saveEncryptedHtmlVault(String baseUrl, String syncTime, String html) {
        try {
            byte[] packed = VaultCrypto.packVaultPayload(baseUrl, syncTime, html);
            return VaultCrypto.encryptBytesToFile(this, VaultCrypto.VAULT_FILE_NAME, packed);
        } catch (Exception ignored) {
            return false;
        }
    }

    private VaultPayload loadEncryptedHtmlVault() {
        byte[] plainBytes = VaultCrypto.decryptBytesFromFile(this, VaultCrypto.VAULT_FILE_NAME);
        String[] parts = VaultCrypto.unpackVaultPayload(plainBytes);
        if (parts == null) return null;
        return new VaultPayload(parts[0], parts[1], parts[2]);
    }

    private String restoreCookiesFromVault(String baseUrl) {
        String stateJson = VaultCrypto.decryptStringFromFile(this, VaultCrypto.STATE_FILE_NAME);
        if (stateJson == null || stateJson.isEmpty()) return null;

        try {
            JSONObject obj = new JSONObject(stateJson);
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);

            String targetUrl = obj.optString("cookieUrl", baseUrl);
            if (targetUrl == null || targetUrl.isEmpty()) targetUrl = baseUrl;

            String[] cookieSources = new String[]{
                obj.optString("nativeCookies", ""),
                obj.optString("docCookies", "")
            };
            for (String rawCookies : cookieSources) {
                if (rawCookies != null && !rawCookies.isEmpty()) {
                    String[] pairs = rawCookies.split(";");
                    for (String pair : pairs) {
                        String trimmed = pair.trim();
                        if (!trimmed.isEmpty()) {
                            cm.setCookie(targetUrl, trimmed);
                        }
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= 21) {
                cm.flush();
            }
            return stateJson;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String prepareHtmlWithVaultRestore(String html, String restoredStateJson) {
        if (restoredStateJson == null || restoredStateJson.isEmpty()) {
            return html;
        }
        String safeJson = restoredStateJson
            .replace("</", "<\\/")
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029");

        String bootstrapScript = "<script>" +
            "(function(){" +
            "try{" +
            "var st=" + safeJson + ";" +
            "window.__EB_RESTORED_STATE__=st;" +
            "if(st.docCookies){" +
            "st.docCookies.split(';').forEach(function(c){" +
            "var t=c.trim();if(t)document.cookie=t+'; path=/';" +
            "});" +
            "}" +
            "if(st.local){" +
            "Object.keys(st.local).forEach(function(k){" +
            "try{localStorage.setItem(k,st.local[k]);}catch(e){}" +
            "});" +
            "}" +
            "if(st.session){" +
            "Object.keys(st.session).forEach(function(k){" +
            "try{sessionStorage.setItem(k,st.session[k]);}catch(e){}" +
            "});" +
            "}" +
            "}catch(e){}" +
            "})();" +
            "</script>";

        String lower = html.toLowerCase(Locale.ROOT);
        int headIdx = lower.indexOf("<head>");
        if (headIdx != -1) {
            return html.substring(0, headIdx + 6) + bootstrapScript + html.substring(headIdx + 6);
        }
        int htmlIdx = lower.indexOf("<html");
        if (htmlIdx != -1) {
            int closeBracket = html.indexOf('>', htmlIdx);
            if (closeBracket != -1) {
                return html.substring(0, closeBracket + 1) + bootstrapScript + html.substring(closeBracket + 1);
            }
        }
        return bootstrapScript + html;
    }

    // Menyuntikkan perekam otomatis Cookie, Storage, Isian Jawaban, & Antrean Submit Offline ke Vault terenkripsi
    private void injectCookieAndSessionMirrorScript(WebView view) {
        String js = "(function(){" +
            "if(window.__EB_VAULT_INSTALLED__)return;" +
            "window.__EB_VAULT_INSTALLED__=true;" +
            "function restoreInputs(){" +
            "try{" +
            "var st=window.__EB_RESTORED_STATE__;" +
            "if(!st||!st.inputs)return;" +
            "Object.keys(st.inputs).forEach(function(key){" +
            "var rec=st.inputs[key];" +
            "var el=document.getElementById(key)||document.querySelector('[name=\"'+key+'\"]');" +
            "if(!el)return;" +
            "if(typeof rec==='object'&&rec!==null){" +
            "if(el.type==='checkbox'||el.type==='radio'){el.checked=!!rec.checked;}" +
            "else if(!el.value&&rec.value){el.value=rec.value;}" +
            "}else if(!el.value&&rec){el.value=rec;}" +
            "el.dispatchEvent(new Event('input',{bubbles:true}));" +
            "el.dispatchEvent(new Event('change',{bubbles:true}));" +
            "});" +
            "}catch(e){}" +
            "}" +
            "restoreInputs();" +
            "setTimeout(restoreInputs,600);" +
            "function captureVault(){" +
            "try{" +
            "var l={},s={},inp={};" +
            "for(var i=0;i<localStorage.length;i++){var k=localStorage.key(i);l[k]=localStorage.getItem(k);}" +
            "for(var j=0;j<sessionStorage.length;j++){var k2=sessionStorage.key(j);s[k2]=sessionStorage.getItem(k2);}" +
            "var els=document.querySelectorAll('input,textarea,select');" +
            "for(var m=0;m<els.length;m++){" +
            "var el=els[m];" +
            "if(el.type==='password')continue;" +
            "var id=el.id||el.name;" +
            "if(!id)continue;" +
            "if(el.type==='checkbox'||el.type==='radio'){" +
            "if(el.checked){inp[id]={checked:true,value:el.value};}" +
            "}else if(el.value){" +
            "inp[id]={value:el.value};" +
            "}" +
            "}" +
            "var payload=JSON.stringify({docCookies:document.cookie||'',local:l,session:s,inputs:inp});" +
            "if(window.ExamVaultBridge&&window.ExamVaultBridge.saveSnapshot){" +
            "window.ExamVaultBridge.saveSnapshot(payload);" +
            "}" +
            "}catch(e){}" +
            "}" +
            "if(window.fetch){" +
            "var origFetch=window.fetch;" +
            "window.fetch=function(resource,init){" +
            "var urlStr=(typeof resource==='string')?resource:(resource&&resource.url?resource.url:'');" +
            "var method=(init&&init.method)?init.method.toUpperCase():'GET';" +
            "var bodyStr=(init&&typeof init.body==='string')?init.body:'';" +
            "return origFetch.apply(this,arguments).catch(function(err){" +
            "if(method==='POST'&&urlStr.indexOf('/api/submit')!==-1&&bodyStr){" +
            "captureVault();" +
            "if(window.ExamVaultBridge&&window.ExamVaultBridge.queueOfflineSubmit){" +
            "window.ExamVaultBridge.queueOfflineSubmit('/api/submit',bodyStr);" +
            "}" +
            "return new Response(JSON.stringify({ok:true,offlineQueued:true,nilaiAkhir:'Tersimpan Offline (Menunggu Sync)'}),{status:200,headers:{'Content-Type':'application/json'}});" +
            "}" +
            "throw err;" +
            "});" +
            "};" +
            "}" +
            "document.addEventListener('change',captureVault,true);" +
            "document.addEventListener('input',captureVault,true);" +
            "document.addEventListener('click',function(){setTimeout(captureVault,350);},true);" +
            "document.addEventListener('visibilitychange',captureVault,true);" +
            "setInterval(captureVault,2500);" +
            "setTimeout(captureVault,700);" +
            "})();";

        view.evaluateJavascript(js, null);
    }

    private void showShield(String title, String message, boolean showPinLockBtn, boolean showSettingsBtn, boolean showResumeBtn, boolean showSwitchImeBtn) {
        hideBrightnessPopup();
        txtShieldTitle.setText(title);
        txtShieldMsg.setText(message);
        if (btnShieldLock != null) btnShieldLock.setVisibility(showPinLockBtn ? View.VISIBLE : View.GONE);
        if (btnShieldSettings != null) btnShieldSettings.setVisibility(showSettingsBtn ? View.VISIBLE : View.GONE);
        if (btnShieldResume != null) btnShieldResume.setVisibility(showResumeBtn ? View.VISIBLE : View.GONE);
        if (btnShieldSwitchIme != null) btnShieldSwitchIme.setVisibility(showSwitchImeBtn ? View.VISIBLE : View.GONE);
        lockShieldOverlay.setVisibility(View.VISIBLE);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev != null) {
            int flags = ev.getFlags();
            boolean obscured = (flags & MotionEvent.FLAG_WINDOW_IS_OBSCURED) != 0;
            if (Build.VERSION.SDK_INT >= 29) {
                obscured = obscured || ((flags & MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0);
            }
            if (obscured && !isInternalDialogOpen) {
                long now = System.currentTimeMillis();
                lastObscuredTouchMs = now;
                if (isExamMode) {
                    triggerFloatingWindowViolation(
                        "Layar soal tertutupi jendela mengambang (WA Pop-up / Floating Window / Bubble) saat disentuh!"
                    );
                    if (now - lastObscuredToastMs > 1800) {
                        lastObscuredToastMs = now;
                        Toast.makeText(this,
                            "TERBLOKIR! Tutup penuh jendela mengambang (WA / Pop-up View) terlebih dahulu!",
                            Toast.LENGTH_SHORT).show();
                    }
                    return true;
                } else if (now - lastObscuredToastMs > 1800) {
                    lastObscuredToastMs = now;
                    Toast.makeText(this,
                        "Terdeteksi aplikasi mengambang di layar! Tutup WA / Floating Window sebelum masuk ujian.",
                        Toast.LENGTH_SHORT).show();
                }
            }
        }
        return super.dispatchTouchEvent(ev);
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
        try {
            startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception ignored) {}
        }
    }

    private String fetchRemoteServerUrl(String configUrl, StringBuilder errOut) {
        String sep = configUrl.contains("?") ? "&" : "?";
        String currentUrl = configUrl + sep + "t=" + System.currentTimeMillis();
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                activeSyncConn = conn;
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setInstanceFollowRedirects(false);
                conn.setUseCaches(false);
                conn.setRequestProperty("Cache-Control", "no-cache");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.trim().isEmpty()) {
                        if (errOut != null) errOut.append("Redirect kosong");
                        return null;
                    }
                    currentUrl = new URL(url, loc.trim()).toString();
                    continue;
                }
                if (code >= 200 && code < 300) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                    String line;
                    while ((line = br.readLine()) != null) {
                        line = line.trim();
                        if (!line.isEmpty() && !line.startsWith("#")) {
                            br.close();
                            return line;
                        }
                    }
                    br.close();
                    if (errOut != null) errOut.append("File kosong");
                    return null;
                } else {
                    if (errOut != null) errOut.append("HTTP ").append(code);
                    return null;
                }
            } catch (Exception e) {
                if (errOut != null) errOut.append(describeNetworkError(e));
                return null;
            } finally {
                if (activeSyncConn == conn) activeSyncConn = null;
                if (conn != null) conn.disconnect();
            }
        }
        if (errOut != null) errOut.append("Terlalu banyak redirect");
        return null;
    }

    private String discoverLanServerUdp() {
        return ExamAutoSyncJobService.discoverLanServerHostPort();
    }

    private String downloadHtmlFromUrl(String urlStr, int timeoutMs, StringBuilder errOut) {
        String currentUrl = urlStr;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                activeSyncConn = conn;
                conn.setConnectTimeout(timeoutMs);
                conn.setReadTimeout(timeoutMs + 3500);
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(false);
                conn.setUseCaches(false);
                conn.setRequestProperty("Cache-Control", "no-cache");
                ClientAttestation.attachAuthHeaders(this, conn, "GET", currentUrl);
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.trim().isEmpty()) {
                        if (errOut != null) errOut.append("Redirect kosong");
                        return null;
                    }
                    currentUrl = new URL(url, loc.trim()).toString();
                    continue;
                }
                if (code >= 200 && code < 300) {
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
                    if (errOut != null) errOut.append("Respon bukan HTML");
                    return null;
                } else {
                    if (errOut != null) errOut.append("HTTP ").append(code);
                    return null;
                }
            } catch (Exception e) {
                if (errOut != null) errOut.append(describeNetworkError(e));
                return null;
            } finally {
                if (activeSyncConn == conn) activeSyncConn = null;
                if (conn != null) conn.disconnect();
            }
        }
        if (errOut != null) errOut.append("Terlalu banyak redirect");
        return null;
    }

    private String describeNetworkError(Exception e) {
        if (e instanceof java.net.SocketTimeoutException) return "Timeout";
        if (e instanceof java.net.ConnectException) return "Ditolak/Firewall";
        if (e instanceof java.net.UnknownHostException) return "Host tidak ditemukan";
        String msg = e.getMessage();
        if (msg == null || msg.trim().isEmpty()) return e.getClass().getSimpleName();
        return msg.length() > 40 ? msg.substring(0, 40) : msg;
    }

    private String normalizeUrl(String raw) {
        return ExamAutoSyncJobService.normalizeUrl(raw);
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
                long waitSec = VaultCrypto.getPinLockoutRemainingSec(this);
                if (waitSec > 0) {
                    Toast.makeText(this, "PIN terkunci sementara. Tunggu " + waitSec + " detik.", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (VaultCrypto.verifyProctorPin(this, input.getText().toString().trim())) {
                    showProctorServerEditDialog();
                } else {
                    long nw = VaultCrypto.getPinLockoutRemainingSec(this);
                    Toast.makeText(this, nw > 0 ? ("PIN salah 5x! Tunggu " + nw + " detik.") : "PIN salah!", Toast.LENGTH_SHORT).show();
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

        CheckBox chkAllow3pIme = new CheckBox(this);
        chkAllow3pIme.setText("Izinkan keyboard pihak ketiga non-AI (Darurat)");
        chkAllow3pIme.setTextSize(12);
        chkAllow3pIme.setChecked(isAllowThirdPartyNonAiIme());
        box.addView(chkAllow3pIme);

        EnvironmentSecurity.Report env = EnvironmentSecurity.inspect(this, isAllowThirdPartyNonAiIme(), true);
        TextView diagInfo = new TextView(this);
        String certHex = ClientAttestation.getAppCertSha256Hex(this);
        String shortCert = certHex.length() >= 16 ? certHex.substring(0, 16) + "..." : certHex;
        diagInfo.setText(
            "Cert SHA-256: " + shortCert + "\n" +
            "Root/Hook: " + (env.rootOrHookDetected ? env.rootReason : "Aman (Non-Root)") + "\n" +
            "Keyboard: " + env.activeImeLabel + " (" + env.activeImePackage + ")"
        );
        diagInfo.setTextSize(11);
        diagInfo.setTextColor(Color.parseColor("#64748B"));
        diagInfo.setPadding(0, dp(8), 0, 0);
        box.addView(diagInfo);

        isInternalDialogOpen = true;
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("Pengaturan Sync, Vault & Keamanan")
            .setView(box)
            .setNegativeButton("Batal", null)
            .setNeutralButton("Reset Vault & Sesi", (d, w) -> {
                VaultCrypto.delete(this, VaultCrypto.VAULT_FILE_NAME);
                VaultCrypto.delete(this, VaultCrypto.STATE_FILE_NAME);
                prefs.edit().remove(KEY_VAULT_SYNC_TIME).apply();
                try {
                    CookieManager.getInstance().removeAllCookies(null);
                    CookieManager.getInstance().flush();
                } catch (Exception ignored) {}
                refreshSetupSecurityChecklist();
                Toast.makeText(this, "Vault soal & cookie sesi terenkripsi dihapus!", Toast.LENGTH_SHORT).show();
            })
            .setPositiveButton("Simpan & Sync", (d, w) -> {
                prefs.edit()
                    .putString(KEY_OFFLINE_IP, edtIp.getText().toString().trim())
                    .putString(KEY_REMOTE_CONFIG, edtRemote.getText().toString().trim())
                    .putString(KEY_ONLINE_URL, edtOnline.getText().toString().trim())
                    .putBoolean(KEY_ALLOW_3P_NON_AI_IME, chkAllow3pIme.isChecked())
                    .apply();
                refreshSetupSecurityChecklist();
                Toast.makeText(this, "Pengaturan diperbarui!", Toast.LENGTH_SHORT).show();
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
            ExamAutoSyncJobService.setExamDndLocked(this, true);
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
            ExamAutoSyncJobService.setExamDndLocked(this, false);
            if (dndActivatedByApp) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null && nm.isNotificationPolicyAccessGranted()) {
                    nm.setInterruptionFilter(previousInterruptionFilter);
                }
                dndActivatedByApp = false;
            }
            ExamAutoSyncJobService.flushPostDndNotifications(this);
        } catch (Exception ignored) {}
    }

    private void showExitPinDialog() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("Masukkan PIN Pengawas");

        String msg = isSyncInProgress
            ? "Proses Sync sedang berjalan. Masukkan PIN Pengawas untuk membatalkan Sync & keluar."
            : "Masukkan PIN Pengawas untuk keluar dengan aman.";

        isInternalDialogOpen = true;
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("Keluar ExamBrow Siswa")
            .setMessage(msg)
            .setView(input)
            .setCancelable(true)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Keluar", (dialog, which) -> {
                long waitSec = VaultCrypto.getPinLockoutRemainingSec(this);
                if (waitSec > 0) {
                    Toast.makeText(this, "PIN terkunci sementara. Tunggu " + waitSec + " detik.", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (VaultCrypto.verifyProctorPin(this, input.getText().toString().trim())) {
                    cancelActiveSync();
                    isExamMode = false;
                    isStickyViolationLocked = false;
                    stickyViolationReason = "";
                    securityHandler.removeCallbacks(securityWatchdog);
                    restoreDoNotDisturb();
                    try { stopLockTask(); } catch (Exception ignored) {}
                    finishAffinity();
                } else {
                    long nw = VaultCrypto.getPinLockoutRemainingSec(this);
                    Toast.makeText(this, nw > 0 ? ("PIN salah 5x! Tunggu " + nw + " detik.") : "PIN Pengawas salah!", Toast.LENGTH_SHORT).show();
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
        enableHideOverlayWindows();
        enterImmersiveMode();

        if ((isExamMode || (hasEncryptedVault() && isDndGranted())) && !isAppPinned()) {
            requestScreenPinningImmediate();
        }
        refreshSetupSecurityChecklist();

        if (isExamMode) {
            verifySecurityState();
        } else {
            ExamAutoSyncJobService.setExamDndLocked(this, false);
            ExamAutoSyncJobService.flushPostDndNotifications(this);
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
            enableHideOverlayWindows();
            enterImmersiveMode();
            refreshSetupSecurityChecklist();
            if (isExamMode) verifySecurityState();
        } else if (isExamMode && !isInternalDialogOpen && !isLeavingForSettings && System.currentTimeMillis() >= imePickerGraceUntilMs) {
            triggerFloatingWindowViolation(
                "Fokus layar teralihkan ke aplikasi luar / WA mode gantung (Floating Window / Panel Notifikasi)!"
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
        if (brightnessOverlay != null && brightnessOverlay.getVisibility() == View.VISIBLE) {
            hideBrightnessPopup();
            return;
        }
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
        try { unregisterReceiver(batteryReceiver); } catch (Exception ignored) {}
        try {
            if (networkCallback != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(networkCallback);
            }
        } catch (Exception ignored) {}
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
