package com.exambrow.siswa;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class ManageSpaceActivity extends Activity {

    private LinearLayout pinPanel;
    private LinearLayout adminPanel;
    private TextView txtVaultInfo;
    private TextView txtSessionInfo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        );

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#0F172A"));
        root.setPadding(dp(24), dp(32), dp(24), dp(32));

        // ===== PANEL 1: GERBANG PIN PENGAWAS (MENCEGAH SISWA CLEAR DATA) =====
        pinPanel = new LinearLayout(this);
        pinPanel.setOrientation(LinearLayout.VERTICAL);
        pinPanel.setPadding(dp(22), dp(26), dp(22), dp(24));
        pinPanel.setBackground(makeRoundedBg("#FFFFFF", "#FCA5A5", 20));

        TextView lockTitle = new TextView(this);
        lockTitle.setText("Penyimpanan Dilindungi PIN");
        lockTitle.setTextSize(19);
        lockTitle.setTypeface(Typeface.DEFAULT_BOLD);
        lockTitle.setTextColor(Color.parseColor("#DC2626"));
        lockTitle.setGravity(Gravity.CENTER);
        pinPanel.addView(lockTitle);

        TextView lockDesc = new TextView(this);
        lockDesc.setText("Database soal, cookie sesi, dan progres ujian dienkripsi serta dikunci oleh sistem ExamBrow.\n\nMasukkan PIN Pengawas untuk mengelola atau menghapus ruang penyimpanan.");
        lockDesc.setTextSize(13);
        lockDesc.setTextColor(Color.parseColor("#334155"));
        lockDesc.setGravity(Gravity.CENTER);
        lockDesc.setPadding(0, dp(12), 0, dp(16));
        pinPanel.addView(lockDesc);

        EditText edtPin = new EditText(this);
        edtPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        edtPin.setHint("Masukkan PIN Pengawas");
        edtPin.setGravity(Gravity.CENTER);
        edtPin.setPadding(dp(14), dp(12), dp(14), dp(12));
        edtPin.setBackground(makeRoundedBg("#F8FAFC", "#CBD5E1", 12));
        pinPanel.addView(edtPin);

        Button btnVerify = makeButton("Buka Kelola Ruang (Pengawas)", "#2563EB", "#FFFFFF");
        btnVerify.setOnClickListener(v -> {
            if (VaultCrypto.PIN_PENGAWAS.equals(edtPin.getText().toString().trim())) {
                pinPanel.setVisibility(View.GONE);
                adminPanel.setVisibility(View.VISIBLE);
                refreshStorageInfo();
            } else {
                Toast.makeText(this, "PIN Pengawas salah! Penghapusan data ditolak.", Toast.LENGTH_SHORT).show();
            }
        });
        pinPanel.addView(btnVerify, marginTop(14));

        Button btnBack = makeButton("Kembali", "#E2E8F0", "#334155");
        btnBack.setOnClickListener(v -> finish());
        pinPanel.addView(btnBack, marginTop(10));

        // ===== PANEL 2: PANEL PENGAWAS (SETELAH PIN BENAR) =====
        adminPanel = new LinearLayout(this);
        adminPanel.setOrientation(LinearLayout.VERTICAL);
        adminPanel.setPadding(dp(22), dp(26), dp(22), dp(24));
        adminPanel.setBackground(makeRoundedBg("#FFFFFF", "#E2E8F0", 20));
        adminPanel.setVisibility(View.GONE);

        TextView admTitle = new TextView(this);
        admTitle.setText("Kelola Ruang ExamBrow (Pengawas)");
        admTitle.setTextSize(18);
        admTitle.setTypeface(Typeface.DEFAULT_BOLD);
        admTitle.setTextColor(Color.parseColor("#0F172A"));
        admTitle.setGravity(Gravity.CENTER);
        adminPanel.addView(admTitle);

        txtVaultInfo = new TextView(this);
        txtVaultInfo.setTextSize(13);
        txtVaultInfo.setTextColor(Color.parseColor("#334155"));
        txtVaultInfo.setPadding(0, dp(14), 0, dp(6));
        adminPanel.addView(txtVaultInfo);

        txtSessionInfo = new TextView(this);
        txtSessionInfo.setTextSize(13);
        txtSessionInfo.setTextColor(Color.parseColor("#334155"));
        txtSessionInfo.setPadding(0, 0, 0, dp(16));
        adminPanel.addView(txtSessionInfo);

        Button btnClearSession = makeButton("Hapus Cookie & Sesi Jawaban Saja", "#FEF3C7", "#B45309");
        btnClearSession.setOnClickListener(v -> {
            VaultCrypto.delete(this, VaultCrypto.STATE_FILE_NAME);
            clearWebViewStorage();
            refreshStorageInfo();
            Toast.makeText(this, "Cookie & Sesi Vault berhasil dibersihkan.", Toast.LENGTH_SHORT).show();
        });
        adminPanel.addView(btnClearSession, marginTop(6));

        Button btnClearAll = makeButton("Reset Semua Data Ujian (Vault + Sesi)", "#DC2626", "#FFFFFF");
        btnClearAll.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle("Konfirmasi Reset Total")
            .setMessage("Hapus permanen file ujian terenkripsi (siswa.html), cookie sesi, dan pengaturan?")
            .setNegativeButton("Batal", null)
            .setPositiveButton("Ya, Hapus Semua", (d, w) -> {
                VaultCrypto.delete(this, VaultCrypto.VAULT_FILE_NAME);
                VaultCrypto.delete(this, VaultCrypto.STATE_FILE_NAME);
                getSharedPreferences(VaultCrypto.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply();
                clearWebViewStorage();
                refreshStorageInfo();
                Toast.makeText(this, "Seluruh penyimpanan ujian berhasil direset.", Toast.LENGTH_SHORT).show();
            })
            .show());
        adminPanel.addView(btnClearAll, marginTop(10));

        Button btnDone = makeButton("Selesai & Tutup", "#0F172A", "#FFFFFF");
        btnDone.setOnClickListener(v -> finish());
        adminPanel.addView(btnDone, marginTop(14));

        root.addView(pinPanel, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        root.addView(adminPanel, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        setContentView(root);
    }

    private void refreshStorageInfo() {
        boolean hasVault = VaultCrypto.exists(this, VaultCrypto.VAULT_FILE_NAME);
        long vaultKb = hasVault ? (VaultCrypto.getFile(this, VaultCrypto.VAULT_FILE_NAME).length() / 1024) : 0;
        txtVaultInfo.setText("• Vault Soal Terenkripsi: " + (hasVault ? ("TERSIMPAN (" + Math.max(1, vaultKb) + " KB)") : "Kosong"));

        boolean hasState = VaultCrypto.exists(this, VaultCrypto.STATE_FILE_NAME);
        long stateKb = hasState ? (VaultCrypto.getFile(this, VaultCrypto.STATE_FILE_NAME).length() / 1024) : 0;
        txtSessionInfo.setText("• Vault Cookie & Jawaban: " + (hasState ? ("TERSIMPAN (" + Math.max(1, stateKb) + " KB)") : "Kosong"));
    }

    private void clearWebViewStorage() {
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.removeAllCookies(null);
            cm.flush();
            WebStorage.getInstance().deleteAllData();
        } catch (Exception ignored) {}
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
