package com.exambrow.siswa;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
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
import android.widget.TextView;
import android.widget.Toast;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;

public class MainActivity extends Activity {

    private static final String PIN_PENGAWAS = "1234";
    private static final int SERVER_HTTP_PORT = 8080;
    private static final int DISCOVERY_UDP_PORT = 8081;
    private static final String DISCOVER_MSG = "EXAMBROW_DISCOVER_SERVER";
    private static final String DISCOVER_REPLY = "EXAMBROW_SERVER_ACTIVE";
    private static final String PREFS_NAME = "exambrow_prefs";
    private static final String KEY_LAST_URL = "last_server_url";

    private FrameLayout rootLayout;
    private LinearLayout setupPanel;
    private FrameLayout examContainer;
    private WebView webView;
    private TextView txtStatus;
    private EditText edtServerUrl;
    private ProgressBar progressBar;
    private Button btnDnd;

    private boolean isExamMode = false;
    private int previousInterruptionFilter = NotificationManager.INTERRUPTION_FILTER_ALL;
    private boolean dndActivatedByApp = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        );
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        buildUi();
        enterImmersiveMode();

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                () -> {
                    if (isExamMode) {
                        Toast.makeText(this, "Tombol Kembali dinonaktifkan selama ujian!", Toast.LENGTH_SHORT).show();
                    } else {
                        showExitPinDialog();
                    }
                }
            );
        }

        autoDiscoverServer();
    }

    private void buildUi() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.parseColor("#F1F5F9"));

        setupPanel = new LinearLayout(this);
        setupPanel.setOrientation(LinearLayout.VERTICAL);
        setupPanel.setGravity(Gravity.CENTER);
        setupPanel.setPadding(dp(24), dp(32), dp(24), dp(32));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(24), dp(22), dp(24));
        card.setBackground(makeRoundedBg("#FFFFFF", "#E2E8F0", 20));
        card.setElevation(dp(4));

        TextView title = new TextView(this);
        title.setText("ExamBrow Siswa");
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor("#0F172A"));
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        TextView sub = new TextView(this);
        sub.setText("CBT Lockdown Android • Auto-Connect");
        sub.setTextSize(13);
        sub.setTextColor(Color.parseColor("#64748B"));
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(4), 0, dp(16));
        card.addView(sub);

        progressBar = new ProgressBar(this);
        LinearLayout.LayoutParams pbParams = new LinearLayout.LayoutParams(dp(36), dp(36));
        pbParams.gravity = Gravity.CENTER;
        progressBar.setLayoutParams(pbParams);
        card.addView(progressBar);

        txtStatus = new TextView(this);
        txtStatus.setText("Mencari Server ExamBrow Guru di jaringan WiFi...");
        txtStatus.setTextSize(13);
        txtStatus.setTextColor(Color.parseColor("#2563EB"));
        txtStatus.setGravity(Gravity.CENTER);
        txtStatus.setPadding(0, dp(10), 0, dp(16));
        card.addView(txtStatus);

        edtServerUrl = new EditText(this);
        edtServerUrl.setHint("IP Server (cth: 192.168.1.10) atau Link Cloudflare");
        edtServerUrl.setSingleLine(true);
        edtServerUrl.setTextSize(14);
        edtServerUrl.setTextColor(Color.parseColor("#0F172A"));
        edtServerUrl.setPadding(dp(14), dp(12), dp(14), dp(12));
        edtServerUrl.setBackground(makeRoundedBg("#F8FAFC", "#CBD5E1", 12));
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        edtServerUrl.setText(prefs.getString(KEY_LAST_URL, ""));
        card.addView(edtServerUrl);

        Button btnConnect = makeButton("Hubungkan & Mulai Ujian", "#2563EB", "#FFFFFF");
        btnConnect.setOnClickListener(v -> {
            String raw = edtServerUrl.getText().toString().trim();
            if (raw.isEmpty()) autoDiscoverServer();
            else openExamUrl(normalizeUrl(raw));
        });
        card.addView(btnConnect, marginTop(12));

        Button btnScan = makeButton("Pindai Ulang Server LAN Otomatis", "#EFF6FF", "#1D4ED8");
        btnScan.setOnClickListener(v -> autoDiscoverServer());
        card.addView(btnScan, marginTop(10));

        btnDnd = makeButton("Izinkan Blokir Notifikasi WA (DND)", "#FEF3C7", "#B45309");
        btnDnd.setOnClickListener(v -> requestDndPermission());
        card.addView(btnDnd, marginTop(10));

        TextView note = new TextView(this);
        note.setText("Keamanan Aktif: Anti-Screenshot • Kunci Layar • Blokir Back");
        note.setTextSize(11);
        note.setTextColor(Color.parseColor("#64748B"));
        note.setGravity(Gravity.CENTER);
        note.setPadding(0, dp(14), 0, 0);
        card.addView(note);

        setupPanel.addView(card, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        examContainer = new FrameLayout(this);
        examContainer.setVisibility(View.GONE);

        webView = new WebView(this);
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
                    Toast.makeText(MainActivity.this,
                        "Koneksi ke server terputus. Cek WiFi/IP Server Guru.", Toast.LENGTH_LONG).show();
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

        rootLayout.addView(setupPanel);
        rootLayout.addView(examContainer);
        setContentView(rootLayout);
        updateDndButtonState();
    }

    private void autoDiscoverServer() {
        progressBar.setVisibility(View.VISIBLE);
        txtStatus.setText("Memindai Server ExamBrow Guru di WiFi/LAN...");
        txtStatus.setTextColor(Color.parseColor("#2563EB"));

        new Thread(() -> {
            String foundIp = null;
            DatagramSocket socket = null;
            try {
                socket = new DatagramSocket();
                socket.setBroadcast(true);
                socket.setSoTimeout(2200);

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
                    foundIp = recvPacket.getAddress().getHostAddress();
                }
            } catch (Exception ignored) {
            } finally {
                if (socket != null) socket.close();
            }

            final String finalIp = foundIp;
            runOnUiThread(() -> {
                progressBar.setVisibility(View.GONE);
                if (finalIp != null && !finalIp.isEmpty()) {
                    String url = "http://" + finalIp + ":" + SERVER_HTTP_PORT + "/siswa";
                    txtStatus.setText("Server ditemukan: " + finalIp);
                    txtStatus.setTextColor(Color.parseColor("#059669"));
                    edtServerUrl.setText(url);
                    openExamUrl(url);
                } else {
                    txtStatus.setText("Server LAN belum terdeteksi. Masukkan IP Server atau Link Cloudflare.");
                    txtStatus.setTextColor(Color.parseColor("#D97706"));
                }
            });
        }).start();
    }

    private String normalizeUrl(String raw) {
        String s = raw.trim();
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

    private void openExamUrl(String url) {
        if (isInMultiWindowMode()) {
            Toast.makeText(this, "Tutup mode Split-Screen terlebih dahulu!", Toast.LENGTH_LONG).show();
            return;
        }
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit().putString(KEY_LAST_URL, url).apply();
        isExamMode = true;
        setupPanel.setVisibility(View.GONE);
        examContainer.setVisibility(View.VISIBLE);
        activateDoNotDisturb();
        try { startLockTask(); } catch (Exception ignored) {}
        enterImmersiveMode();
        webView.loadUrl(url);
    }

    private void requestDndPermission() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && !nm.isNotificationPolicyAccessGranted()) {
            Toast.makeText(this, "Aktifkan izin untuk 'ExamBrow Siswa' lalu kembali.", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
        } else {
            Toast.makeText(this, "Izin blokir notifikasi WA (DND) sudah aktif!", Toast.LENGTH_SHORT).show();
        }
    }

    private void updateDndButtonState() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && nm.isNotificationPolicyAccessGranted()) {
            btnDnd.setText("Blokir Notifikasi WA (DND): AKTIF");
            btnDnd.setBackground(makeRoundedBg("#DCFCE7", "#86EFAC", 12));
            btnDnd.setTextColor(Color.parseColor("#166534"));
        }
    }

    private void activateDoNotDisturb() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null && nm.isNotificationPolicyAccessGranted()) {
                previousInterruptionFilter = nm.getCurrentInterruptionFilter();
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

        new AlertDialog.Builder(this)
            .setTitle("Keluar ExamBrow Siswa")
            .setMessage("Masukkan PIN Pengawas (Default: " + PIN_PENGAWAS + ").")
            .setView(input)
            .setCancelable(true)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Keluar", (dialog, which) -> {
                if (PIN_PENGAWAS.equals(input.getText().toString().trim())) {
                    isExamMode = false;
                    restoreDoNotDisturb();
                    try { stopLockTask(); } catch (Exception ignored) {}
                    finishAffinity();
                } else {
                    Toast.makeText(this, "PIN Pengawas salah!", Toast.LENGTH_SHORT).show();
                }
            })
            .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        enterImmersiveMode();
        updateDndButtonState();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) enterImmersiveMode();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (isExamMode) {
            Toast.makeText(this, "Tombol Kembali dinonaktifkan selama ujian!", Toast.LENGTH_SHORT).show();
        } else {
            showExitPinDialog();
        }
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
