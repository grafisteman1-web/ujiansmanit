package com.exambrow.siswa;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;
import android.provider.Settings;
import android.webkit.CookieManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class ClientAttestation {

    private static final String KEY_CLIENT_COOKIE = "cfg_client_attest_cookie";
    private static final String CLIENT_VERSION_TAG = "APK-2.0";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static volatile String cachedCertSha256 = null;
    private static volatile String cachedDeviceHash = null;

    private ClientAttestation() {}

    @SuppressWarnings("deprecation")
    public static String getAppCertSha256Hex(Context ctx) {
        if (cachedCertSha256 != null) return cachedCertSha256;
        try {
            PackageManager pm = ctx.getPackageManager();
            String pkg = ctx.getPackageName();
            Signature[] sigs = null;
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                SigningInfo si = pi.signingInfo;
                if (si != null) {
                    sigs = si.hasMultipleSigners()
                        ? si.getApkContentsSigners()
                        : si.getSigningCertificateHistory();
                }
            } else {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
                sigs = pi.signatures;
            }
            if (sigs != null && sigs.length > 0 && sigs[0] != null) {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                cachedCertSha256 = VaultCrypto.bytesToHex(md.digest(sigs[0].toByteArray()));
                return cachedCertSha256;
            }
        } catch (Exception ignored) {}
        return "0000000000000000000000000000000000000000000000000000000000000000";
    }

    public static String getDeviceHash(Context ctx) {
        if (cachedDeviceHash != null) return cachedDeviceHash;
        try {
            String aid = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (aid == null || aid.trim().isEmpty()) aid = "eb_dev_unknown";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            String fullHex = VaultCrypto.bytesToHex(
                md.digest((ctx.getPackageName() + ":" + aid).getBytes(StandardCharsets.UTF_8))
            );
            cachedDeviceHash = fullHex.substring(0, 24);
            return cachedDeviceHash;
        } catch (Exception ignored) {
            return "eb_dev_fallback_00000000";
        }
    }

    private static byte[] deriveHmacKey(Context ctx) throws Exception {
        String certHex = getAppCertSha256Hex(ctx);
        String material = BuildConfig.CLIENT_SECRET + ":" + certHex;
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return md.digest(material.getBytes(StandardCharsets.UTF_8));
    }

    public static String signPayload(Context ctx, String method, String path, String ts, String nonce, String devId) {
        try {
            byte[] keyBytes = deriveHmacKey(ctx);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(keyBytes, "HmacSHA256"));
            String payload = method.toUpperCase(Locale.ROOT) + "|" + path + "|" + ts + "|" + nonce + "|" + devId;
            return VaultCrypto.bytesToHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ignored) {
            return "";
        }
    }

    public static String extractPathFromUrl(String urlStr) {
        try {
            URL u = new URL(urlStr);
            String p = u.getPath();
            return (p == null || p.isEmpty()) ? "/" : p;
        } catch (Exception ignored) {
            return "/";
        }
    }

    public static String extractOrigin(String anyUrl) {
        try {
            URL u = new URL(anyUrl);
            int port = u.getPort();
            StringBuilder sb = new StringBuilder();
            sb.append(u.getProtocol()).append("://").append(u.getHost());
            if (port != -1 && port != u.getDefaultPort()) {
                sb.append(":").append(port);
            }
            return sb.toString();
        } catch (Exception ignored) {
            String origin = anyUrl;
            int idx = origin.indexOf("/siswa");
            if (idx > 0) origin = origin.substring(0, idx);
            if (origin.endsWith("/")) origin = origin.substring(0, origin.length() - 1);
            return origin;
        }
    }

    public static void attachAuthHeaders(Context ctx, HttpURLConnection conn, String method, String fullUrl) {
        if (ctx == null || conn == null) return;
        String path = extractPathFromUrl(fullUrl);
        String ts = String.valueOf(System.currentTimeMillis() / 1000L);
        byte[] nonceBytes = new byte[16];
        SECURE_RANDOM.nextBytes(nonceBytes);
        String nonce = VaultCrypto.bytesToHex(nonceBytes);
        String devId = getDeviceHash(ctx);
        String sig = signPayload(ctx, method, path, ts, nonce, devId);

        conn.setRequestProperty("X-ExamBrow-Client", CLIENT_VERSION_TAG);
        conn.setRequestProperty("X-ExamBrow-Ts", ts);
        conn.setRequestProperty("X-ExamBrow-Nonce", nonce);
        conn.setRequestProperty("X-ExamBrow-Dev", devId);
        conn.setRequestProperty("X-ExamBrow-Sig", sig);

        String savedCookie = getSavedClientCookie(ctx);
        if (savedCookie != null && !savedCookie.isEmpty()) {
            conn.setRequestProperty("Cookie", savedCookie);
        }
    }

    public static String getSavedClientCookie(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(VaultCrypto.PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_CLIENT_COOKIE, "");
    }

    private static void saveClientCookie(Context ctx, String cookiePair, String targetUrl) {
        if (cookiePair == null || cookiePair.trim().isEmpty()) return;
        ctx.getSharedPreferences(VaultCrypto.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CLIENT_COOKIE, cookiePair.trim())
            .apply();
        syncClientCookieToWebView(ctx, targetUrl);
    }

    public static void syncClientCookieToWebView(Context ctx, String targetUrl) {
        String pair = getSavedClientCookie(ctx);
        if (pair == null || pair.isEmpty() || targetUrl == null || targetUrl.isEmpty()) return;
        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setCookie(targetUrl, pair + "; Path=/");
            if (Build.VERSION.SDK_INT >= 21) {
                cm.flush();
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Handshake HMAC-SHA256 + Sertifikat SHA-256 ke server.
     * - HTTP 200 (Server v2.0): simpan cookie exb_client_tok & hash PIN dinamis (jika ada).
     * - HTTP 404 (Server v4.9/lama): tetap diizinkan (Graceful Forward-Compatible).
     * - HTTP 401/403: ditolak server (sertifikat/secret tidak cocok).
     */
    public static boolean performHandshake(Context ctx, String siswaPageUrl, int timeoutMs, StringBuilder errOut) {
        String origin = extractOrigin(siswaPageUrl);
        String handshakeUrl = origin + "/api/client/handshake";
        HttpURLConnection conn = null;
        try {
            URL url = new URL(handshakeUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setUseCaches(false);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            attachAuthHeaders(ctx, conn, "POST", handshakeUrl);

            byte[] bodyBytes = "{}".getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bodyBytes);
                os.flush();
            }

            int code = conn.getResponseCode();
            if (code == 404 || code == 405) {
                // Server belum mengaktifkan endpoint handshake v2.0 -> lanjut normal (kompatibel mundur)
                return true;
            }
            if (code >= 200 && code < 300) {
                Map<String, List<String>> headers = conn.getHeaderFields();
                if (headers != null) {
                    for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                        String key = entry.getKey();
                        if (key != null && key.equalsIgnoreCase("Set-Cookie") && entry.getValue() != null) {
                            for (String rawCookie : entry.getValue()) {
                                if (rawCookie != null && rawCookie.contains("exb_client_tok=")) {
                                    String firstPart = rawCookie.split(";")[0].trim();
                                    saveClientCookie(ctx, firstPart, siswaPageUrl);
                                }
                            }
                        }
                    }
                }
                try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    if (sb.length() > 0) {
                        JSONObject json = new JSONObject(sb.toString());
                        String dynPinHash = json.optString("proctorPinHash", "");
                        if (dynPinHash != null && dynPinHash.startsWith("v2:")) {
                            VaultCrypto.saveDynamicProctorPinHash(ctx, dynPinHash);
                        }
                    }
                } catch (Exception ignored) {}
                return true;
            }
            if (code == 401 || code == 403) {
                if (errOut != null) errOut.append("Verifikasi APK ditolak (HTTP ").append(code).append(")");
                return false;
            }
            return true;
        } catch (Exception ignored) {
            return true;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
