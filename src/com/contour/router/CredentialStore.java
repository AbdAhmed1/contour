package com.contour.router;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Encrypts the saved router password with a hardware-backed Android Keystore key. */
public final class CredentialStore {
    private static final String KEY_ALIAS = "com.contour.router.password";
    private static final String PREF_NAME = "contour";
    private static final String OLD_PASSWORD_KEY = "pwd";
    private static final String PASSWORD_KEY = "pwd.enc";

    private CredentialStore() { }

    public static String load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String legacy = prefs.getString(OLD_PASSWORD_KEY, "");
        if (!legacy.isEmpty()) {
            if (save(context, legacy)) {
                prefs.edit().remove(OLD_PASSWORD_KEY).apply();
            }
            return legacy;
        }

        String stored = prefs.getString(PASSWORD_KEY, "");
        if (stored.isEmpty()) return "";
        try {
            String[] parts = stored.split(":", 2);
            if (parts.length != 2) return "";
            byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] encrypted = Base64.decode(parts[1], Base64.NO_WRAP);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(encrypted), "UTF-8");
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** Prefix on a sealed value, so a value written by an older build can be told apart. */
    private static final String SEAL = "v1:";

    /**
     * Encrypts an arbitrary small secret (an invite's SSID or Wi-Fi password) with the same
     * Android Keystore key the router password uses. Returns "" when the Keystore is unavailable.
     */
    public static String seal(Context context, String plain) {
        if (plain == null || plain.isEmpty()) return "";
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] encrypted = cipher.doFinal(plain.getBytes("UTF-8"));
            return SEAL + Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP) + ":"
                    + Base64.encodeToString(encrypted, Base64.NO_WRAP);
        } catch (Throwable t) {
            return "";
        }
    }

    /** Reverses {@link #seal}. A value from before sealing is returned as it is, so it can migrate. */
    public static String open(Context context, String sealed) {
        if (sealed == null || sealed.isEmpty()) return "";
        if (!sealed.startsWith(SEAL)) return sealed;
        try {
            String[] parts = sealed.substring(SEAL.length()).split(":", 2);
            if (parts.length != 2) return "";
            byte[] iv = Base64.decode(parts[0], Base64.NO_WRAP);
            byte[] encrypted = Base64.decode(parts[1], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(encrypted), "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    /** True when a password is saved, without decrypting it into memory. */
    public static boolean has(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return !prefs.getString(PASSWORD_KEY, "").isEmpty()
                || !prefs.getString(OLD_PASSWORD_KEY, "").isEmpty();
    }

    public static boolean save(Context context, String password) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        if (password == null || password.isEmpty()) {
            prefs.edit().remove(PASSWORD_KEY).remove(OLD_PASSWORD_KEY).apply();
            return true;
        }
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] encrypted = cipher.doFinal(password.getBytes("UTF-8"));
            String value = Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)
                    + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP);
            prefs.edit().putString(PASSWORD_KEY, value).remove(OLD_PASSWORD_KEY).apply();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (!store.containsAlias(KEY_ALIAS)) {
            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build());
            return generator.generateKey();
        }
        return (SecretKey) store.getKey(KEY_ALIAS, null);
    }
}
