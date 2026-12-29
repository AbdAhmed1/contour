package com.contour.router;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.MessageDigest;
import java.security.cert.X509Certificate;

/**
 * Trust on first use for the router's certificate.
 *
 * The router serves a self-signed certificate and only speaks TLS 1.0/1.1, so there is no CA chain
 * and no hostname to check. Before this class existed the app accepted any certificate the router
 * presented, which let anyone on the same Wi-Fi answer in the router's place and collect the router
 * password. Now the certificate's public key is remembered the first time a handshake completes,
 * and every later handshake has to present the same key: a different key fails the connection
 * before a single request is written.
 *
 * Replacing the router is the one legitimate reason the key changes, so the app says so plainly and
 * offers to trust the new certificate from Settings and from the connect screen.
 */
public class Pins {

    /** Prefix BouncyCastle's trust manager puts on the message, so the caller can recognise it. */
    public static final String MISMATCH_MARK = "pin-mismatch: ";

    private static final String PREFS = "contour";
    private static final String KEY = "pin_";
    private static final String PENDING = "pin_pending_";

    private static Context app;

    /** The fingerprint the router presented most recently, kept so the screens can show both. */
    private static final java.util.Map<String, String> SEEN = new java.util.HashMap<String, String>();

    public static void init(Context c) {
        if (c != null && app == null) app = c.getApplicationContext();
    }

    /** The certificate presented does not match the one this phone learned. */
    public static class Mismatch extends Exception {
        public final String host;
        public Mismatch(String host) {
            super("شهادة الراوتر اتغيرت عن اللي اتسجلت أول مرة");
            this.host = host;
        }
    }

    public static String fingerprint(byte[] spki) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(spki);
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /** AB:CD:EF:01:02:03:04:05 — the first 8 bytes, enough to compare two screens by eye. */
    public static String shortForm(String fp) {
        if (fp == null) return "";
        if (fp.length() < 16) return fp;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 16; i += 2) {
            if (sb.length() > 0) sb.append(':');
            sb.append(fp.substring(i, i + 2));
        }
        return sb.toString();
    }

    private static SharedPreferences p() {
        return app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * The learned fingerprint for this router, or "" when this phone has never completed a handshake.
     * It is sealed with the same Android Keystore key as the router password, so another app or a
     * file copy cannot quietly rewrite which certificate this phone trusts.
     */
    public static String pinned(String host) {
        if (app == null) return "";
        return CredentialStore.open(app, p().getString(KEY + host, ""));
    }

    private static void put(String key, String value) {
        if (app == null) return;
        String sealed = CredentialStore.seal(app, value);
        /* if the Keystore refuses, a plain value is still better than losing the pin */
        p().edit().putString(key, sealed.isEmpty() ? value : sealed).apply();
    }

    public static boolean has(String host) {
        return !pinned(host).isEmpty();
    }

    /**
     * The key seen on the first handshake is only a candidate until the router proves itself by
     * accepting a login (see {@link #confirm}). Until then another key may replace it, because on the
     * very first connection the app cannot yet tell the router from a captive portal on the same
     * network. Once confirmed, any different key fails the handshake before a request is written.
     * Fails closed: with no app context there is nowhere to remember a key, so nothing is trusted.
     */
    public static void verify(String host, byte[] spki) throws Mismatch {
        if (app == null) throw new Mismatch(host);
        String fp = fingerprint(spki);
        if (fp.isEmpty()) throw new Mismatch(host);
        SEEN.put(host, fp);
        String known = pinned(host);
        if (known.isEmpty()) {
            /* nothing confirmed yet: remember it as the candidate */
            put(PENDING + host, fp);
            return;
        }
        if (!MessageDigest.isEqual(known.getBytes(), fp.getBytes())) throw new Mismatch(host);
    }

    /** The router answered a login: the key this phone just used is the router's, so it is pinned. */
    public static void confirm(String host) {
        if (app == null) return;
        String pending = p().getString(PENDING + host, "");
        String seen = SEEN.get(host);
        String take = (seen != null && !seen.isEmpty()) ? seen : pending;
        if (take == null || take.isEmpty()) return;
        put(KEY + host, take);
        p().edit().remove(PENDING + host).apply();
    }

    /** True while the router's key is only a candidate: no login has succeeded against it yet. */
    public static boolean provisional(String host) {
        return !has(host) && app != null && !p().getString(PENDING + host, "").isEmpty();
    }

    public static void verify(String host, X509Certificate cert) throws Mismatch {
        if (cert == null) throw new Mismatch(host);
        try {
            verify(host, cert.getPublicKey().getEncoded());
        } catch (Mismatch m) {
            throw m;
        } catch (Throwable t) {
            throw new Mismatch(host);
        }
    }

    /** The fingerprint the router presented on the last handshake attempt. */
    public static String current(String host) {
        String s = SEEN.get(host);
        return s == null ? "" : s;
    }

    /** Replaces the learned key with the one the router just presented. Only the user asks for this. */
    public static void trust(String host) {
        String now = current(host);
        if (now == null || now.isEmpty()) return;
        if (app == null) return;
        put(KEY + host, now);
    }

    /** Forgets the learned key, so the next handshake is learned again. Only the user asks for this. */
    public static void forget(String host) {
        if (app == null) return;
        p().edit().remove(KEY + host).remove(PENDING + host).apply();
    }
}
