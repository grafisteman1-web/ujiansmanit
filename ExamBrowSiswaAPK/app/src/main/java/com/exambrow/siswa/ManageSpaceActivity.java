package com.exambrow.siswa;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class ManageSpaceActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#0F172A"));
        root.setPadding(dp(24), dp(32), dp(24), dp(32));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(22), dp(26), dp(22), dp(24));
        card.setBackground(makeRoundedBg("#FFFFFF", "#FCA5A5", 20));

        TextView title = new TextView(this);
        title.setText("Penyimpanan Ujian Terkunci");
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.parseColor("#DC2626"));
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        TextView desc = new TextView(this);
        desc.setText("Data ujian, cookie sesi, dan jawaban siswa dienkripsi dengan AES-256-GCM.\nMasukkan PIN Pengawas untuk menghapus data penyimpanan.");
        desc.setTextSize(13);
        desc.setTextColor(Color.parseColor("#334155"));
        desc.setGravity(Gravity.CENTER);
        desc.setPadding(0, dp(10), 0, dp(16));
        card.addView(desc);

        EditText edtPin = new EditText(this);
        edtPin.setHint("Masukkan PIN Pengawas");
        edtPin.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        edtPin.setPadding(dp(14), dp(12), dp(14), dp(12));
        edtPin.setBackground(makeRoundedBg("#F8FAFC", "#CBD5E1", 12));
        card.addView(edtPin);

        Button btnClear = new Button(this);
        btnClear.setText("Hapus Data Ujian (Khusus Pengawas)");
        btnClear.setAllCaps(false);
        btnClear.setTypeface(Typeface.DEFAULT_BOLD);
        btnClear.setTextColor(Color.WHITE);
        btnClear.setBackground(makeRoundedBg("#DC2626", "#B91C1C", 12));
        btnClear.setPadding(dp(14), dp(12), dp(14), dp(12));
        btnClear.setOnClickListener(v -> {
            long waitSec = VaultCrypto.getPinLockoutRemainingSec(this);
            if (waitSec > 0) {
                Toast.makeText(this, "Terlalu banyak percobaan salah. Tunggu " + waitSec + " detik.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (VaultCrypto.verifyProctorPin(this, edtPin.getText().toString().trim())) {
                VaultCrypto.delete(this, VaultCrypto.VAULT_FILE_NAME);
                VaultCrypto.delete(this, VaultCrypto.STATE_FILE_NAME);
                getSharedPreferences(VaultCrypto.PREFS_NAME, MODE_PRIVATE).edit().clear().apply();
                try {
                    CookieManager.getInstance().removeAllCookies(null);
                    CookieManager.getInstance().flush();
                } catch (Exception ignored) {}
                Toast.makeText(this, "Seluruh data vault ujian berhasil dibersihkan.", Toast.LENGTH_LONG).show();
                finish();
            } else {
                long newWait = VaultCrypto.getPinLockoutRemainingSec(this);
                String msg = (newWait > 0)
                    ? "PIN salah 5x! Terkunci selama " + newWait + " detik."
                    : "PIN Pengawas salah! Data tetap dilindungi.";
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams lpClear = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lpClear.topMargin = dp(12);
        card.addView(btnClear, lpClear);

        Button btnCancel = new Button(this);
        btnCancel.setText("Batal & Kembali");
        btnCancel.setAllCaps(false);
        btnCancel.setTypeface(Typeface.DEFAULT_BOLD);
        btnCancel.setTextColor(Color.parseColor("#1E293B"));
        btnCancel.setBackground(makeRoundedBg("#E2E8F0", "#CBD5E1", 12));
        btnCancel.setPadding(dp(14), dp(12), dp(14), dp(12));
        btnCancel.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams lpCancel = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lpCancel.topMargin = dp(10);
        card.addView(btnCancel, lpCancel);

        root.addView(card, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ));
        setContentView(root);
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
}
