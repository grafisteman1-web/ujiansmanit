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
        public boolean keyboardIsSystemApp = false;
        public boolean keyboardWarningOnly = false;
        public int enabledImeCount = 1;
        public String keyboardReason = "";
        public String activeImePackage = "";
        public String activeImeLabel = "";

        public boolean isSafe() {
            return !rootOrHookDetected && !keyboardBlocked;
        }

        public String toCompactHeaderTag() {
            if (!rootOrHookDetected && !keyboardBlocked) {
                if (keyboardWarningOnly) return "3p_only";
                return "clean";
            }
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

    // Tier 1: Daftar paket Keyboard AI / Copilot / Penulis AI Murni (selalu diblokir keras!)
    // Catatan v2.1.1: Keyboard bawaan pabrikan (Facemoji Xiaomi, TouchPal/Kika sistem) TIDAK lagi masuk daftar ini.
    private static final Set<String> AI_KEYBOARD_PACKAGES = new HashSet<>(Arrays.asList(
        "com.touchtype.swiftkey",
        "com.microsoft.swiftkey",
        "com.touchtype.swiftkey.beta",
        "com.grammarly.android.keyboard",
        "com.paragraphai.keyboard",
        "com.clevertype.keyboard",
        "com.typeai.keyboard",
        "com.wordtune.keyboard",
        "com.writeai.keyboard",
        "com.askai.keyboard",
        "com.chatgpt.keyboard",
        "com.ai.keyboard.gpt",
        "ru.yandex.androidkeyboard"
    ));

    // Kata kunci Keyboard AI murni pada nama paket / label IME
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

    // Tier 2: Whitelist Keyboard Bawaan Pabrikan / OEM Resmi di Indonesia (termasuk Redmi Note 10 Facemoji OEM)
    private static final Set<String> TRUSTED_SYSTEM_KEYBOARDS = new HashSet<>(Arrays.asList(
        "com.google.android.inputmethod.latin",
        "com.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.sec.android.inputmethod",
        "com.huawei.ohos.inputmethod",
        "com.huawei.inputmethod",
        "com.celia.inputmethod",
        "com.miui.inputmethod",
        "com.facemoji.lite.xiaomi",
        "com.oppo.ime",
        "com.coloros.ime",
        "com.vivo.ime",
        "com.asus.ime",
        "com.lge.ime",
        "com.sonyericsson.textinput.uxp",
        "com.htc.sense.ime",
        "com.transsion.inputmethod",
        "com.infinix.inputmethod",
        "com.tecno.inputmethod",
        "com.itel.inputmethod"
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

        // 2. Cek Keyboard Aktif secara real-time dengan Smart Policy 3-Tingkat (v2.1.1)
        inspectActiveKeyboard(ctx, allowThirdPartyNonAiKeyboard, r);
        return r;
    }

    public static boolean hasMultipleEnabledImes(Context ctx) {
        try {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                List<InputMethodInfo> list = imm.getEnabledInputMethodList();
                return list != null && list.size() >= 2;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public static String getQuickHeaderTag(Context ctx) {
        try {
            Report r = inspect(ctx, false, false);
            return r.toCompactHeaderTag();
        } catch (Exception ignored) {
            return "unknown";
        }
    }

    private static boolean isExplicitAiKeyboard(String lowPkg, String lowLabel) {
        if (AI_KEYBOARD_PACKAGES.contains(lowPkg)) return true;
        String combined = lowPkg + " " + lowLabel;
        for (String kw : AI_KEYBOARD_KEYWORDS) {
            if (combined.contains(kw)) return true;
        }
        return false;
    }

    private static boolean isSystemFlags(int flags) {
        return ((flags & ApplicationInfo.FLAG_SYSTEM) != 0)
            || ((flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0);
    }

    private static boolean hasAlternativeSafeKeyboardInstalled(Context ctx, String currentLowPkg) {
        try {
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm == null) return false;
            PackageManager pm = ctx.getPackageManager();
            List<InputMethodInfo> allImes = imm.getInputMethodList();
            if (allImes == null || allImes.isEmpty()) {
                allImes = imm.getEnabledInputMethodList();
            }
            if (allImes == null) return false;
            for (InputMethodInfo info : allImes) {
                if (info == null || info.getPackageName() == null) continue;
                String pkg = info.getPackageName().toLowerCase(Locale.ROOT);
                if (pkg.equals(currentLowPkg)) continue;
                String lbl = "";
                try {
                    CharSequence cs = info.loadLabel(pm);
                    if (cs != null) lbl = cs.toString().toLowerCase(Locale.ROOT);
                } catch (Exception ignored) {}
                if (isExplicitAiKeyboard(pkg, lbl)) continue;

                boolean sys = TRUSTED_SYSTEM_KEYBOARDS.contains(pkg);
                if (!sys && info.getServiceInfo() != null && info.getServiceInfo().applicationInfo != null) {
                    sys = isSystemFlags(info.getServiceInfo().applicationInfo.flags);
                }
                if (sys) return true;
            }
        } catch (Exception ignored) {}
        return false;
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
            InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
            List<InputMethodInfo> enabledList = null;
            if (imm != null) {
                try {
                    enabledList = imm.getEnabledInputMethodList();
                    if (enabledList != null) {
                        out.enabledImeCount = enabledList.size();
                    }
                } catch (Exception ignored) {}
            }

            String defaultIme = Settings.Secure.getString(
                ctx.getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD
            );
            if (defaultIme == null || defaultIme.trim().isEmpty()) {
                out.activeImePackage = "";
                out.activeImeLabel = "Bawaan HP";
                out.keyboardIsSystemApp = true;
                return;
            }

            String imePkg = defaultIme.trim();
            int slash = imePkg.indexOf('/');
            if (slash > 0) {
                imePkg = imePkg.substring(0, slash);
            }
            String lowPkg = imePkg.toLowerCase(Locale.ROOT);
            out.activeImePackage = imePkg;

            // Cari label keyboard yang ramah dibaca & cek flag aplikasi sistem bawaan ROM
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
                        isSystemApp = isSystemFlags(ai.flags);
                    }
                } catch (Exception ignored) {}
            }

            // Fallback lookup melalui InputMethodManager jika PackageManager dibatasi
            if (enabledList != null) {
                for (InputMethodInfo info : enabledList) {
                    if (info != null && imePkg.equalsIgnoreCase(info.getPackageName())) {
                        if (label.equals(imePkg) && pm != null) {
                            CharSequence lbl = info.loadLabel(pm);
                            if (lbl != null && lbl.length() > 0) {
                                label = lbl.toString();
                            }
                        }
                        if (!isSystemApp && info.getServiceInfo() != null && info.getServiceInfo().applicationInfo != null) {
                            isSystemApp = isSystemFlags(info.getServiceInfo().applicationInfo.flags);
                        }
                        break;
                    }
                }
            }

            out.activeImeLabel = label;
            out.keyboardIsSystemApp = isSystemApp || TRUSTED_SYSTEM_KEYBOARDS.contains(lowPkg);
            String lowLabel = label.toLowerCase(Locale.ROOT);

            // TIER 1: Cek Blacklist Keyboard AI / Copilot / Penulis AI Murni (selalu diblokir keras!)
            if (isExplicitAiKeyboard(lowPkg, lowLabel)) {
                out.keyboardBlocked = true;
                out.keyboardIsExplicitAi = true;
                out.keyboardReason = "Keyboard AI / Copilot terdeteksi (" + label + "). Wajib ganti ke Gboard / Keyboard bawaan HP.";
                return;
            }

            // TIER 2: Lolos otomatis jika Keyboard Bawaan Pabrik (isSystemApp) atau Whitelist OEM (termasuk Facemoji Xiaomi)
            if (out.keyboardIsSystemApp) {
                out.keyboardBlocked = false;
                return;
            }

            // TIER 3: Keyboard pihak ketiga non-AI yang diinstal manual oleh siswa
            if (allowThirdPartyNonAi) {
                out.keyboardBlocked = false;
                out.keyboardWarningOnly = true;
                return;
            }

            // Smart Policy: Blokir jika HP punya keyboard bawaan lain; jika ini satu-satunya keyboard di HP, loloskan dengan catatan
            if (hasAlternativeSafeKeyboardInstalled(ctx, lowPkg)) {
                out.keyboardBlocked = true;
                out.keyboardIsExplicitAi = false;
                out.keyboardReason = "Keyboard pihak ketiga terdeteksi (" + label + "). Ganti ke Gboard / Keyboard bawaan HP untuk melanjutkan.";
            } else {
                out.keyboardBlocked = false;
                out.keyboardWarningOnly = true;
            }
        } catch (Exception ignored) {}
    }
}
