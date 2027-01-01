package com.exambrow.siswa;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class VaultCrypto {

    public static final String PREFS_NAME = "exambrow_prefs";
    public static final String KEY_VAULT_SYNC_TIME = "vault_last_sync_time";
    private static final String KEY_DYNAMIC_PIN_HASH = "cfg_dynamic_proctor_pin_hash";
    private static final String KEY_PIN_FAIL_COUNT = "pin_fail_count";
    private static final String KEY_PIN_LOCKOUT_UNTIL = "pin_lockout_until_ms";

    // Disimpan di getFilesDir() (/data/user/0/com.exambrow.siswa/files/) -> kebal Clear Cache & musnah saat Uninstall
    public static final String VAULT_FILE_NAME = ".eb_vault.dat";
    public static final String STATE_FILE_NAME = ".eb_state.dat";

    private static final String VAULT_KEY_ALIAS = "exambrow_vault_aes256_key";
    private static final byte MODE_KEYSTORE = 1;
    private static final byte MODE_FALLBACK = 2;

    private VaultCrypto() {}

    public static void saveDynamicProctorPinHash(Context ctx, String hashSpec) {
        if (hashSpec == null || !hashSpec.startsWith("v2:")) return;
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DYNAMIC_PIN_HASH, hashSpec.trim())
            .apply();
    }

    public static long getPinLockoutRemainingSec(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long until = prefs.getLong(KEY_PIN_LOCKOUT_UNTIL, 0L);
        long diff = until - System.currentTimeMillis();
        return diff > 0 ? (diff + 999L) / 1000L : 0L;
    }

    public static boolean verifyProctorPin(Context ctx, String inputPin) {
        if (inputPin == null) return false;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (getPinLockoutRemainingSec(ctx) > 0) {
            return false;
        }

        String storedSpec = prefs.getString(KEY_DYNAMIC_PIN_HASH, "");
        if (storedSpec == null || !storedSpec.startsWith("v2:")) {
            storedSpec = BuildConfig.PROCTOR_PIN_HASH;
        }

        boolean matched = verifyIteratedHash(inputPin.trim(), storedSpec);
        if (matched) {
            prefs.edit()
                .putInt(KEY_PIN_FAIL_COUNT, 0)
                .putLong(KEY_PIN_LOCKOUT_UNTIL, 0L)
                .apply();
            return true;
        }

        int fails = prefs.getInt(KEY_PIN_FAIL_COUNT, 0) + 1;
        SharedPreferences.Editor ed = prefs.edit();
        if (fails >= 5) {
            ed.putInt(KEY_PIN_FAIL_COUNT, 0);
            ed.putLong(KEY_PIN_LOCKOUT_UNTIL, System.currentTimeMillis() + 30_000L);
        } else {
            ed.putInt(KEY_PIN_FAIL_COUNT, fails);
        }
        ed.apply();
        return false;
    }

    private static boolean verifyIteratedHash(String plainPin, String hashSpec) {
        if (plainPin == null || hashSpec == null) return false;
        String[] parts = hashSpec.split(":");
        if (parts.length != 3 || !"v2".equals(parts[0])) return false;
        String salt = parts[1];
        String expectedHex = parts[2].toLowerCase(Locale.ROOT);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] acc = (salt + ":" + plainPin).getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < 10000; i++) {
                acc = md.digest(acc);
            }
            String actualHex = bytesToHex(acc);
            return MessageDigest.isEqual(
                actualHex.getBytes(StandardCharsets.UTF_8),
                expectedHex.getBytes(StandardCharsets.UTF_8)
            );
        } catch (Exception ignored) {
            return false;
        }
    }

    public static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format(Locale.US, "%02x", b & 0xff));
        }
        return sb.toString();
    }

    public static File getFile(Context ctx, String fileName) {
        return new File(ctx.getFilesDir(), fileName);
    }

    public static boolean exists(Context ctx, String fileName) {
        File f = getFile(ctx, fileName);
        return f.exists() && f.length() > 32;
    }

    public static void delete(Context ctx, String fileName) {
        try {
            File f = getFile(ctx, fileName);
            if (f.exists()) f.delete();
            File tmp = getFile(ctx, fileName + ".tmp");
            if (tmp.exists()) tmp.delete();
        } catch (Exception ignored) {}
    }

    private static SecretKey getOrCreateKeyStoreKey() throws Exception {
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

    private static SecretKey getDeviceFallbackKey(Context ctx) throws Exception {
        String androidId = Settings.Secure.getString(ctx.getContentResolver(), Settings.Secure.ANDROID_ID);
        if (androidId == null) androidId = "exambrow_fallback";
        String seed = ctx.getPackageName() + ":" + androidId + ":EB_AES256_VAULT_LOCK";
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] keyBytes = digest.digest(seed.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(keyBytes, "AES");
    }

    public static synchronized boolean encryptBytesToFile(Context ctx, String fileName, byte[] plainBytes) {
        try {
            byte mode;
            byte[] iv;
            byte[] cipherBytes;

            try {
                SecretKey key = getOrCreateKeyStoreKey();
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key);
                iv = cipher.getIV();
                cipherBytes = cipher.doFinal(plainBytes);
                mode = MODE_KEYSTORE;
            } catch (Exception ksErr) {
                SecretKey fallbackKey = getDeviceFallbackKey(ctx);
                iv = new byte[12];
                new SecureRandom().nextBytes(iv);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, fallbackKey, new GCMParameterSpec(128, iv));
                cipherBytes = cipher.doFinal(plainBytes);
                mode = MODE_FALLBACK;
            }

            File tmpFile = getFile(ctx, fileName + ".tmp");
            File finalFile = getFile(ctx, fileName);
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

    public static synchronized byte[] decryptBytesFromFile(Context ctx, String fileName) {
        File f = getFile(ctx, fileName);
        if (!f.exists()) return null;
        try (DataInputStream dis = new DataInputStream(new FileInputStream(f))) {
            byte mode = dis.readByte();
            int ivLen = dis.readInt();
            if (ivLen <= 0 || ivLen > 64) return null;
            byte[] iv = new byte[ivLen];
            dis.readFully(iv);

            int cipherLen = dis.readInt();
            if (cipherLen <= 0 || cipherLen > 25 * 1024 * 1024) return null;
            byte[] cipherBytes = new byte[cipherLen];
            dis.readFully(cipherBytes);

            SecretKey key = (mode == MODE_KEYSTORE)
                ? getOrCreateKeyStoreKey()
                : getDeviceFallbackKey(ctx);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            return cipher.doFinal(cipherBytes);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static boolean encryptStringToFile(Context ctx, String fileName, String text) {
        if (text == null) return false;
        return encryptBytesToFile(ctx, fileName, text.getBytes(StandardCharsets.UTF_8));
    }

    public static String decryptStringFromFile(Context ctx, String fileName) {
        byte[] data = decryptBytesFromFile(ctx, fileName);
        if (data == null) return null;
        return new String(data, StandardCharsets.UTF_8);
    }

    public static byte[] packVaultPayload(String baseUrl, String syncTime, String html) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeUTF(baseUrl != null ? baseUrl : "");
        dos.writeUTF(syncTime != null ? syncTime : "");
        byte[] htmlBytes = html.getBytes(StandardCharsets.UTF_8);
        dos.writeInt(htmlBytes.length);
        dos.write(htmlBytes);
        dos.flush();
        return baos.toByteArray();
    }

    public static String[] unpackVaultPayload(byte[] plainBytes) {
        if (plainBytes == null) return null;
        try {
            DataInputStream dis = new DataInputStream(new ByteArrayInputStream(plainBytes));
            String baseUrl = dis.readUTF();
            String syncTime = dis.readUTF();
            int htmlLen = dis.readInt();
            if (htmlLen <= 0 || htmlLen > 25 * 1024 * 1024) return null;
            byte[] htmlBytes = new byte[htmlLen];
            dis.readFully(htmlBytes);
            String html = new String(htmlBytes, StandardCharsets.UTF_8);
            return new String[]{baseUrl, syncTime, html};
        } catch (Exception ignored) {
            return null;
        }
    }
}
