package com.exambrow.siswa;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class ExamAutoSyncJobService extends JobService {

    public static final String DEFAULT_OFFLINE_IP = "http://10.110.76.215:8080/siswa";
    public static final String DEFAULT_ONLINE_URL = "https://discovery-everyone-servers-cards.trycloudflare.com/siswa";
    public static final String REMOTE_LINK_FILE_URL = "https://raw.githubusercontent.com/grafisteman1-web/ujiansmanit/refs/heads/main/server_url.txt";

    public static final String KEY_OFFLINE_IP = "cfg_offline_ip";
    public static final String KEY_ONLINE_URL = "cfg_online_url";
    public static final String KEY_REMOTE_CONFIG = "cfg_remote_link_file";

    private static final String KEY_EXAM_DND_LOCKED = "exam_dnd_locked_flag";
    private static final String KEY_PENDING_RECEIPT_COUNT = "pending_receipt_count";
    private static final String KEY_PENDING_RECEIPT_TIME = "pending_receipt_time";
    private static final String KEY_PENDING_SYNC_NOTICE = "pending_sync_notice";
    private static final String KEY_PENDING_SYNC_TIME = "pending_sync_time";

    private static final String CHANNEL_ID = "exambrow_receipt_channel";
    private static final int JOB_ID_PERIODIC = 7101;
    private static final int JOB_ID_IMMEDIATE = 7102;
    private static final int NOTIF_ID_RECEIPT = 8801;
    private static final int NOTIF_ID_SYNC = 8802;

    private static final int SERVER_HTTP_PORT = 8080;
    private static final int DISCOVERY_UDP_PORT = 8081;
    private static final String DISCOVER_MSG = "EXAMBROW_DISCOVER_SERVER";
    private static final String DISCOVER_REPLY = "EXAMBROW_SERVER_ACTIVE";

    public static class SyncOutcome {
        public boolean serverReachable = false;
        public boolean htmlUpdated = false;
        public int flushedCount = 0;
        public String modeLabel = "";
        public String targetUrl = "";
        public String syncTime = "";
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(() -> {
            try {
                runBackgroundSyncCycle(getApplicationContext(), true);
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    public static void schedulePeriodicSync(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            ComponentName comp = new ComponentName(ctx, ExamAutoSyncJobService.class);
            JobInfo info = new JobInfo.Builder(JOB_ID_PERIODIC, comp)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build();
            js.schedule(info);
        } catch (Exception ignored) {}
    }

    public static void triggerImmediateSync(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            ComponentName comp = new ComponentName(ctx, ExamAutoSyncJobService.class);
            JobInfo info = new JobInfo.Builder(JOB_ID_IMMEDIATE, comp)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(1500L)
                .setOverrideDeadline(60 * 60 * 1000L)
                .setPersisted(true)
                .build();
            js.schedule(info);
        } catch (Exception ignored) {}
    }

    public static void setExamDndLocked(Context ctx, boolean locked) {
        ctx.getSharedPreferences(VaultCrypto.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_EXAM_DND_LOCKED, locked)
            .apply();
    }

    public static boolean isDndBlockingNotifications(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(VaultCrypto.PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.getBoolean(KEY_EXAM_DND_LOCKED, false)) {
            return true;
        }
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                int filter = nm.getCurrentInterruptionFilter();
                if (filter == NotificationManager.INTERRUPTION_FILTER_NONE ||
                    filter == NotificationManager.INTERRUPTION_FILTER_ALARMS) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static synchronized SyncOutcome runBackgroundSyncCycle(Context ctx, boolean notifyIfSilentAllowed) {
        SyncOutcome out = new SyncOutcome();
        SharedPreferences prefs = ctx.getSharedPreferences(VaultCrypto.PREFS_NAME, Context.MODE_PRIVATE);
        String savedOfflineIp = prefs.getString(KEY_OFFLINE_IP, DEFAULT_OFFLINE_IP).trim();
        String savedOnlineUrl = normalizeUrl(prefs.getString(KEY_ONLINE_URL, DEFAULT_ONLINE_URL));
        String remoteConfigUrl = prefs.getString(KEY_REMOTE_CONFIG, REMOTE_LINK_FILE_URL).trim();

        String targetUrl = null;
        String downloadedHtml = null;
        String modeLabel = "";

        // 1. Cek UDP Auto-Discovery LAN (mendukung port dinamis 8080/8082/8088/8090)
        String discoveredHostPort = discoverLanServerHostPort();
        if (discoveredHostPort != null && !discoveredHostPort.isEmpty()) {
            String lanUrl = "http://" + discoveredHostPort + "/siswa";
            if (ClientAttestation.performHandshake(ctx, lanUrl, 3500, null)) {
                String html = downloadHtmlFromUrl(ctx, lanUrl, 4500);
                if (html != null) {
                    targetUrl = lanUrl;
                    downloadedHtml = html;
                    modeLabel = "Jaringan Sekolah (LAN)";
                }
            }
        }

        // 2. Cek IP Offline Default
        if (downloadedHtml == null && !savedOfflineIp.isEmpty()) {
            String fallbackLanUrl = normalizeUrl(savedOfflineIp);
            if (ClientAttestation.performHandshake(ctx, fallbackLanUrl, 3500, null)) {
                String html = downloadHtmlFromUrl(ctx, fallbackLanUrl, 4500);
                if (html != null) {
                    targetUrl = fallbackLanUrl;
                    downloadedHtml = html;
                    modeLabel = "Jaringan Lokal";
                }
            }
        }

        // 3. Cek Link Online Terbaru dari GitHub Raw server_url.txt
        if (downloadedHtml == null && !remoteConfigUrl.isEmpty()) {
            String freshOnline = fetchRemoteServerUrl(remoteConfigUrl);
            if (freshOnline != null && !freshOnline.isEmpty()) {
                String normFresh = normalizeUrl(freshOnline);
                if (ClientAttestation.performHandshake(ctx, normFresh, 5000, null)) {
                    String html = downloadHtmlFromUrl(ctx, normFresh, 7000);
                    if (html != null) {
                        targetUrl = normFresh;
                        downloadedHtml = html;
                        modeLabel = "Server Online";
                        prefs.edit().putString(KEY_ONLINE_URL, normFresh).apply();
                    }
                }
            }
        }

        // 4. Fallback Link Online Terakhir
        if (downloadedHtml == null && !savedOnlineUrl.isEmpty()) {
            if (ClientAttestation.performHandshake(ctx, savedOnlineUrl, 5000, null)) {
                String html = downloadHtmlFromUrl(ctx, savedOnlineUrl, 6000);
                if (html != null) {
                    targetUrl = savedOnlineUrl;
                    downloadedHtml = html;
                    modeLabel = "Server Online";
                }
            }
        }

        if (downloadedHtml != null && targetUrl != null) {
            out.serverReachable = true;
            out.targetUrl = targetUrl;
            out.modeLabel = modeLabel;
            String nowStr = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
            out.syncTime = nowStr;

            // Kirim antrean jawaban offline yang tertunda di .eb_state.dat
            int sent = flushPendingOfflineSubmissions(ctx, targetUrl);
            out.flushedCount = sent;
            if (sent > 0) {
                int prevCount = prefs.getInt(KEY_PENDING_RECEIPT_COUNT, 0);
                prefs.edit()
                    .putInt(KEY_PENDING_RECEIPT_COUNT, prevCount + sent)
                    .putString(KEY_PENDING_RECEIPT_TIME, nowStr)
                    .apply();
            }

            // Cek pembaruan SHA-256 HTML tanpa merusak .eb_state.dat
            byte[] existingBytes = VaultCrypto.decryptBytesFromFile(ctx, VaultCrypto.VAULT_FILE_NAME);
            String[] existingParts = VaultCrypto.unpackVaultPayload(existingBytes);
            String oldHash = (existingParts != null && existingParts[2] != null)
                ? sha256Hex(existingParts[2])
                : null;
            String newHash = sha256Hex(downloadedHtml);

            if (oldHash == null || !oldHash.equals(newHash)) {
                try {
                    byte[] packed = VaultCrypto.packVaultPayload(targetUrl, nowStr, downloadedHtml);
                    if (VaultCrypto.encryptBytesToFile(ctx, VaultCrypto.VAULT_FILE_NAME, packed)) {
                        out.htmlUpdated = true;
                        prefs.edit()
                            .putString(VaultCrypto.KEY_VAULT_SYNC_TIME, nowStr)
                            .putBoolean(KEY_PENDING_SYNC_NOTICE, true)
                            .putString(KEY_PENDING_SYNC_TIME, nowStr)
                            .apply();
                    }
                } catch (Exception ignored) {}
            } else {
                prefs.edit().putString(VaultCrypto.KEY_VAULT_SYNC_TIME, nowStr).apply();
            }

            // Jika DND sedang TIDAK aktif dan dipanggil dari background, langsung tampilkan tanda terima
            if (notifyIfSilentAllowed && !isDndBlockingNotifications(ctx)) {
                flushPostDndNotifications(ctx);
            }
        }
        return out;
    }

    public static void flushPostDndNotifications(Context ctx) {
        if (isDndBlockingNotifications(ctx)) return;

        SharedPreferences prefs = ctx.getSharedPreferences(VaultCrypto.PREFS_NAME, Context.MODE_PRIVATE);
        int receiptCount = prefs.getInt(KEY_PENDING_RECEIPT_COUNT, 0);
        String receiptTime = prefs.getString(KEY_PENDING_RECEIPT_TIME, "");
        boolean hasSyncNotice = prefs.getBoolean(KEY_PENDING_SYNC_NOTICE, false);
        String syncTime = prefs.getString(KEY_PENDING_SYNC_TIME, "");

        if (receiptCount <= 0 && !hasSyncNotice) return;

        ensureNotificationChannel(ctx);
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Intent launchIntent = new Intent(ctx, MainActivity.class);
        launchIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(ctx, 0, launchIntent, piFlags);

        if (receiptCount > 0) {
            String timePart = receiptTime.isEmpty() ? "" : (" pada pukul " + receiptTime);
            String msg = "Tanda Terima: " + receiptCount + " jawaban ujian offline Anda telah berhasil diterima server guru" + timePart + ".";
            Notification notif = buildNotification(
                ctx,
                "ExamBrow Siswa — Jawaban Terkirim!",
                msg,
                pi
            );
            try {
                nm.notify(NOTIF_ID_RECEIPT, notif);
            } catch (SecurityException ignored) {}
        }

        if (hasSyncNotice) {
            String timePart = syncTime.isEmpty() ? "" : (" (" + syncTime + ")");
            String msg = "Paket soal ujian terbaru telah tersinkronisasi otomatis ke brankas terenkripsi HP" + timePart + ".";
            Notification notif = buildNotification(
                ctx,
                "ExamBrow Siswa — Soal Ujian Siap",
                msg,
                pi
            );
            try {
                nm.notify(NOTIF_ID_SYNC, notif);
            } catch (SecurityException ignored) {}
        }

        prefs.edit()
            .remove(KEY_PENDING_RECEIPT_COUNT)
            .remove(KEY_PENDING_RECEIPT_TIME)
            .remove(KEY_PENDING_SYNC_NOTICE)
            .remove(KEY_PENDING_SYNC_TIME)
            .apply();
    }

    private static void ensureNotificationChannel(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID,
                "Tanda Terima & Sinkronisasi Ujian",
                NotificationManager.IMPORTANCE_HIGH
            );
            ch.setDescription("Menampilkan tanda terima pengiriman jawaban offline setelah mode DND ujian selesai");
            ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(ch);
        }
    }

    @SuppressWarnings("deprecation")
    private static Notification buildNotification(Context ctx, String title, String text, PendingIntent pi) {
        Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            ? new Notification.Builder(ctx, CHANNEL_ID)
            : new Notification.Builder(ctx);
        b.setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .setContentIntent(pi)
            .setAutoCancel(true);
        if (Build.VERSION.SDK_INT >= 21) {
            b.setVisibility(Notification.VISIBILITY_PUBLIC);
        }
        return b.build();
    }

    public static int flushPendingOfflineSubmissions(Context ctx, String siswaPageUrl) {
        int sentCount = 0;
        try {
            String rawState = VaultCrypto.decryptStringFromFile(ctx, VaultCrypto.STATE_FILE_NAME);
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

                if (postJsonToServer(ctx, origin + path, payload, 5000)) {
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
                VaultCrypto.encryptStringToFile(ctx, VaultCrypto.STATE_FILE_NAME, rootObj.toString());
            }
        } catch (Exception ignored) {}
        return sentCount;
    }

    private static boolean postJsonToServer(Context ctx, String endpointUrl, String jsonBody, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(endpointUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            ClientAttestation.attachAuthHeaders(ctx, conn, "POST", endpointUrl);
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

    public static String discoverLanServerHostPort() {
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(1800);
            byte[] sendData = DISCOVER_MSG.getBytes(StandardCharsets.UTF_8);
            DatagramPacket sendPacket = new DatagramPacket(
                sendData, sendData.length,
                InetAddress.getByName("255.255.255.255"), DISCOVERY_UDP_PORT
            );
            socket.send(sendPacket);
            byte[] recvBuf = new byte[256];
            DatagramPacket recvPacket = new DatagramPacket(recvBuf, recvBuf.length);
            socket.receive(recvPacket);
            String reply = new String(recvPacket.getData(), 0, recvPacket.getLength(), StandardCharsets.UTF_8).trim();
            if (reply.startsWith(DISCOVER_REPLY)) {
                String ip = recvPacket.getAddress().getHostAddress();
                int port = SERVER_HTTP_PORT;
                int colonIdx = reply.indexOf(':');
                if (colonIdx > 0 && colonIdx + 1 < reply.length()) {
                    try {
                        int parsed = Integer.parseInt(reply.substring(colonIdx + 1).trim());
                        if (parsed > 0 && parsed <= 65535) {
                            port = parsed;
                        }
                    } catch (Exception ignored) {}
                }
                return ip + ":" + port;
            }
        } catch (Exception ignored) {
        } finally {
            if (socket != null) socket.close();
        }
        return null;
    }

    private static String fetchRemoteServerUrl(String configUrl) {
        String sep = configUrl.contains("?") ? "&" : "?";
        String currentUrl = configUrl + sep + "t=" + System.currentTimeMillis();
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setInstanceFollowRedirects(false);
                conn.setUseCaches(false);
                conn.setRequestProperty("Cache-Control", "no-cache");
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.trim().isEmpty()) return null;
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
                }
                return null;
            } catch (Exception ignored) {
                return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    private static String downloadHtmlFromUrl(Context ctx, String urlStr, int timeoutMs) {
        String currentUrl = urlStr;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(currentUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setConnectTimeout(timeoutMs);
                conn.setReadTimeout(timeoutMs + 3500);
                conn.setRequestMethod("GET");
                conn.setInstanceFollowRedirects(false);
                conn.setUseCaches(false);
                conn.setRequestProperty("Cache-Control", "no-cache");
                ClientAttestation.attachAuthHeaders(ctx, conn, "GET", currentUrl);
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    if (loc == null || loc.trim().isEmpty()) return null;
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
                }
                return null;
            } catch (Exception ignored) {
                return null;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return null;
    }

    public static String normalizeUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";

        String low = s.toLowerCase(Locale.ROOT);
        boolean hasHttp = low.startsWith("http://");
        boolean hasHttps = low.startsWith("https://");

        if (!hasHttp && !hasHttps) {
            if (low.contains("trycloudflare.com") || low.contains(".ts.net")) {
                s = "https://" + s;
            } else {
                int slashIdx = s.indexOf('/');
                String hostPart = (slashIdx >= 0) ? s.substring(0, slashIdx) : s;
                String pathPart = (slashIdx >= 0) ? s.substring(slashIdx) : "";
                if (!hostPart.contains(":")) {
                    hostPart = hostPart + ":" + SERVER_HTTP_PORT;
                }
                s = "http://" + hostPart + pathPart;
            }
        } else if (hasHttp) {
            String rest = s.substring(7);
            int slashIdx = rest.indexOf('/');
            String hostPart = (slashIdx >= 0) ? rest.substring(0, slashIdx) : rest;
            String pathPart = (slashIdx >= 0) ? rest.substring(slashIdx) : "";
            if (!hostPart.contains(":") && hostPart.matches("^[0-9.]+$")) {
                s = "http://" + hostPart + ":" + SERVER_HTTP_PORT + pathPart;
            }
        }

        String lowerFinal = s.toLowerCase(Locale.ROOT);
        if (!lowerFinal.endsWith("/siswa") && !lowerFinal.endsWith("/siswa/")) {
            s = s.endsWith("/") ? (s + "siswa") : (s + "/siswa");
        }
        return s;
    }

    public static String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] dig = md.digest(text.getBytes(StandardCharsets.UTF_8));
            return VaultCrypto.bytesToHex(dig);
        } catch (Exception e) {
            return String.valueOf(text.hashCode());
        }
    }
}
