package com.exambrow.siswa;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Debug;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class EnvironmentSecurity {

    public static final class Report {
        public boolean rootOrHookDetected = false;
        public String rootReason = "";

        public boolean keyboardBlocked = false;
        public boolean keyboardIsExplicitAi = false;
        public String keyboardReason = "";
        public String activeImePackage = "";
        public String activeImeLabel = "";

        public boolean isSafe() {
            return !rootOrHookDetected && !keyboardBlocked;
        }

        public String toCompactHeaderTag() {
            if (isSafe()) return "clean";
            StringBuilder sb = new StringBuilder();
            if (rootOrHookDetected) sb.append("root");
            if (keyboardBlocked) {
                if (sb.length() > 0) sb.append("+");
                sb.append(keyboardIsExplicitAi ? "ai_ime" : "3p_ime");
            }
            return sb.toString();
        }
    }

    // Daftar jalur biner Root / Magisk / KernelSU / APatch
    private static final String[] ROOT_BINARY_PATHS = {
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/su/bin/su",
        "/data/local/su",
        "/data/local/bin/su",
        "/data/local/xbin/su",
        "/system/sd/xbin/su",
        "/system/bin/failsafe/su",
        "/vendor/bin/su",
        "/sbin/.magisk",
        "/data/adb/magisk",
        "/data/adb/ksu",
        "/data/adb/ap",
        "/system/app/Superuser.apk",
        "/system/xbin/daemonsu"
    };

    // Daftar paket manajemen Root / Hook / Patcher yang terkenal
    private static final String[] ROOT_OR_HOOK_PACKAGES = {
        "com.topjohnwu.magisk",
        "io.github.vvb2060.magisk",
        "me.weishu.kernelsu",
        "me.bmax.apatch",
        "eu.chainfire.supersu",
        "org.lsposed.manager",
        "de.robv.android.xposed.installer",
        "com.noshufou.android.su",
        "com.koushikdutta.superuser",
        "com.thirdparty.superuser",
        "com.yellowes.su",
        "com.kingroot.kinguser",
        "com.kingo.root",
        "com.saurik.substrate",
        "com.chelpus.luckypatch",
        "com.dimonvideo.luckypatcher"
    };

    // Daftar paket Keyboard AI / Copilot / Penulis AI (selalu diblokir keras bahkan jika override darurat aktif)
    private static final Set<String> AI_KEYBOARD_PACKAGES = new HashSet<>(Arrays.asList(
        "com.touchtype.swiftkey",
        "com.microsoft.swiftkey",
        "com.touchtype.swiftkey.beta",
        "com.grammarly.android.keyboard",
        "com.paragraphai.keyboard",
        "com.clevertype.keyboard",
        "com.typeai.keyboard",
        "com.wordtune.keyboard",
        "com.facemoji.lite.xiaomi",
        "com.simejikeyboard",
        "com.baidu.input",
        "com.sohu.inputmethod.sogou",
        "ru.yandex.androidkeyboard",
        "com.touchpal.keyboard",
        "com.jb.emoji.gokeyboard",
        "com.emoji.keyboard.touchpal",
        "com.qisiemoji.inputmethod",
        "com.kikatech.keyboard",
        "com.bobble.keyboard",
        "com.syntellia.fleksy.keyboard"
    ));

    // Kata kunci Keyboard AI pada nama paket / label IME
    private static final String[] AI_KEYBOARD_KEYWORDS = {
        "swiftkey",
        "copilot",
        "chatgpt",
        "openai",
        "gpt",
        "gemini",
        "claude",
        "grammarly",
        "paragraphai",
        "clevertype",
        "typeai",
        "wordtune",
        "askai",
        "writeai",
        "aikeyboard",
        "ai.keyboard",
        "ai_keyboard",
        "botkeyboard",
        "smartai"
    };

    // Daftar Keyboard standar pabrikan / sistem resmi (Whitelist aman agar bebas false-positive)
    private static final Set<String> TRUSTED_SYSTEM_KEYBOARDS = new HashSet<>(Arrays.asList(
        "com.google.android.inputmethod.latin",
        "com.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.sec.android.inputmethod",
        "com.huawei.ohos.inputmethod",
        "com.huawei.inputmethod",
        "com.miui.inputmethod",
        "com.oppo.ime",
        "com.coloros.ime",
        "com.vivo.ime",
        "com.asus.ime",
        "com.lge.ime",
        "com.sonyericsson.textinput.uxp",
        "com.htc.sense.ime",
        "com.transsion.inputmethod",
        "com.infinix.inputmethod"
    ));

    // Cache ringan untuk pengecekan Root/Hook (diperbarui tiap 3 detik agar watchdog 500ms tetap sangat ringan)
    private static volatile long lastDeepScanMs = 0L;
    private static volatile boolean cachedRootDetected = false;
    private static volatile String cachedRootReason = "";

    private EnvironmentSecurity() {}

    public static Report inspect(Context ctx, boolean allowThirdPartyNonAiKeyboard, boolean forceDeepScan) {
        Report r = new Report();
        if (ctx == null) return r;

        // 1. Cek Debugger instan setiap siklus
        if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) {
            r.rootOrHookDetected = true;
            r.rootReason = "Debugger aktif terpasang pada aplikasi.";
        } else {
            long now = System.currentTimeMillis();
            if (forceDeepScan || (now - lastDeepScanMs) > 3000L) {
                String foundRoot = runDeepRootAndHookScan(ctx);
                cachedRootDetected = (foundRoot != null && !foundRoot.isEmpty());
                cachedRootReason = cachedRootDetected ? foundRoot : "";
                lastDeepScanMs = now;
            }
            if (cachedRootDetected) {
                r.rootOrHookDetected = true;
                r.rootReason = cachedRootReason;
            }
        }

        // 2. Cek Keyboard Aktif secara real-time (sangat cepat, < 1 ms)
        inspectActiveKeyboard(ctx, allowThirdPartyNonAiKeyboard, r);
        return r;
    }

    public static String getQuickHeaderTag(Context ctx) {
        try {
            Report r = inspect(ctx, false, false);
            return r.toCompactHeaderTag();
        } catch (Exception ignored) {
            return "unknown";
        }
    }

    private static String runDeepRootAndHookScan(Context ctx) {
        // A. Cek file biner su / Magisk / KernelSU / APatch
        for (String path : ROOT_BINARY_PATHS) {
            try {
                if (new File(path).exists()) {
                    return "Perangkat terdeteksi Root / Magisk (" + path + ").";
                }
            } catch (Exception ignored) {}
        }

        // B. Cek paket Root / Magisk / LSPosed / Xposed / Patcher terpasang
        PackageManager pm = ctx.getPackageManager();
        if (pm != null) {
            for (String pkg : ROOT_OR_HOOK_PACKAGES) {
                try {
                    pm.getPackageInfo(pkg, 0);
                    return "Terpasang aplikasi Root/Hook/Patcher (" + pkg + ").";
                } catch (PackageManager.NameNotFoundException ignored) {
                } catch (Exception ignored) {}
            }
        }

        // C. Cek injeksi memori Frida / Xposed / LSPosed / Riru / Zygisk di /proc/self/maps
        String mapsHit = scanProcSelfMaps();
        if (mapsHit != null) {
            return "Terdeteksi injeksi memori / hooking (" + mapsHit + ").";
        }

        // D. Cek Virtual Space / App Cloner dari path direktori privat aplikasi
        try {
            String filesPath = ctx.getFilesDir().getAbsolutePath().toLowerCase(Locale.ROOT);
            if (filesPath.contains("virtual") ||
                filesPath.contains("parallel") ||
                filesPath.contains("dualspace") ||
                filesPath.contains("cloner") ||
                filesPath.contains("lbe.") ||
                filesPath.contains("dkplugin") ||
                filesPath.contains("io.va.exposed") ||
                filesPath.contains("com.excelliance")) {
                return "Aplikasi dijalankan di dalam Virtual Space / App Cloner.";
            }
        } catch (Exception ignored) {}

        // E. Cek test-keys + indikasi partisi /system writable
        try {
            String tags = Build.TAGS;
            if (tags != null && tags.contains("test-keys")) {
                File sysDir = new File("/system");
                if (sysDir.canWrite()) {
                    return "ROM tidak standar (test-keys) dengan akses tulis /system (Root).";
                }
            }
        } catch (Exception ignored) {}

        return null;
    }

    private static String scanProcSelfMaps() {
        BufferedReader br = null;
        try {
            File maps = new File("/proc/self/maps");
            if (!maps.exists() || !maps.canRead()) return null;
            br = new BufferedReader(new FileReader(maps));
            String line;
            while ((line = br.readLine()) != null) {
                String low = line.toLowerCase(Locale.ROOT);
                if (low.contains("frida-agent") || low.contains("frida-gadget") || low.contains("libfrida")) {
                    return "Frida";
                }
                if (low.contains("xposedbridge") || low.contains("libxposed") || low.contains("liblspd")) {
                    return "Xposed/LSPosed";
                }
                if (low.contains("libriru") || low.contains("zygisk") || low.contains("libsubstrate")) {
                    return "Riru/Zygisk/Substrate";
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (br != null) {
                try { br.close(); } catch (Exception ignored) {}
            }
        }
        return null;
    }

    private static void inspectActiveKeyboard(Context ctx, boolean allowThirdPartyNonAi, Report out) {
        try {
            String defaultIme = Settings.Secure.getString(
                ctx.getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD
            );
            if (defaultIme == null || defaultIme.trim().isEmpty()) {
                out.activeImePackage = "";
                out.activeImeLabel = "Bawaan HP";
                return;
            }

            String imePkg = defaultIme.trim();
            int slash = imePkg.indexOf('/');
            if (slash > 0) {
                imePkg = imePkg.substring(0, slash);
            }
            String lowPkg = imePkg.toLowerCase(Locale.ROOT);
            out.activeImePackage = imePkg;

            // Cari label keyboard yang ramah dibaca
            String label = imePkg;
            PackageManager pm = ctx.getPackageManager();
            boolean isSystemApp = false;

            if (pm != null) {
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(imePkg, 0);
                    if (ai != null) {
                        CharSequence lbl = pm.getApplicationLabel(ai);
                        if (lbl != null && lbl.length() > 0) {
                            label = lbl.toString();
                        }
                        isSystemApp = ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0)
                            || ((ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0);
                    }
                } catch (Exception ignored) {}
            }

            // Fallback lookup melalui InputMethodManager jika PackageManager dibatasi
            if (label.equals(imePkg)) {
                try {
                    InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) {
                        List<InputMethodInfo> list = imm.getEnabledInputMethodList();
                        if (list != null) {
                            for (InputMethodInfo info : list) {
                                if (imePkg.equalsIgnoreCase(info.getPackageName())) {
                                    CharSequence lbl = info.loadLabel(pm);
                                    if (lbl != null && lbl.length() > 0) {
                                        label = lbl.toString();
                                    }
                                    if (info.getServiceInfo() != null && info.getServiceInfo().applicationInfo != null) {
                                        int flags = info.getServiceInfo().applicationInfo.flags;
                                        isSystemApp = ((flags & ApplicationInfo.FLAG_SYSTEM) != 0)
                                            || ((flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0);
                                    }
                                    break;
                                }
                            }
                        }
                    }
                } catch (Exception ignored) {}
            }

            out.activeImeLabel = label;
            String lowLabel = label.toLowerCase(Locale.ROOT);
            String combined = lowPkg + " " + lowLabel;

            // 1. Cek Blacklist Keyboard AI / Copilot / Penulis AI (selalu diblokir keras!)
            if (AI_KEYBOARD_PACKAGES.contains(lowPkg)) {
                out.keyboardBlocked = true;
                out.keyboardIsExplicitAi = true;
                out.keyboardReason = "Keyboard AI / Copilot terdeteksi (" + label + "). Wajib ganti ke Gboard / Keyboard bawaan HP.";
                return;
            }
            for (String kw : AI_KEYBOARD_KEYWORDS) {
                if (combined.contains(kw)) {
                    out.keyboardBlocked = true;
                    out.keyboardIsExplicitAi = true;
                    out.keyboardReason = "Keyboard AI terdeteksi (" + label + "). Wajib ganti ke Gboard / Keyboard bawaan HP.";
                    return;
                }
            }

            // 2. Lolos jika termasuk Whitelist Keyboard Pabrikan atau Aplikasi Sistem Bawaan HP
            if (TRUSTED_SYSTEM_KEYBOARDS.contains(lowPkg) || isSystemApp) {
                out.keyboardBlocked = false;
                return;
            }

            // 3. Keyboard pihak ketiga (non-sistem) yang diinstal manual siswa
            if (!allowThirdPartyNonAi) {
                out.keyboardBlocked = true;
                out.keyboardIsExplicitAi = false;
                out.keyboardReason = "Keyboard pihak ketiga terdeteksi (" + label + "). Ganti ke Gboard / Keyboard bawaan HP untuk melanjutkan.";
            }
        } catch (Exception ignored) {}
    }
}
