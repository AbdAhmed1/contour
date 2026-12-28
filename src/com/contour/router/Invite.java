package com.contour.router;

import android.content.Context;
import android.util.Base64;

import org.json.JSONObject;

import java.nio.charset.Charset;
import java.security.SecureRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Guest invite token.
 *
 * The QR the owner shows carries one URI: waslatbayti://invite/1.<payload>.<signature>
 * The payload holds the Wi-Fi join credentials (SSID + password) and the invite's limits
 * (expiry, quota, speed cap, device count), so a guest who has the app joins the network and
 * sees what is left without any server. Local only: no cloud, no account.
 *
 * The signature is an HMAC with a secret that lives in this install. The owner's app can verify
 * its own tokens; a guest's app cannot (it does not hold the secret), so it checks the shape and
 * the expiry and says plainly that it could not verify the signature.
 */
public class Invite {

    public static final String SCHEME = "waslatbayti";
    public static final String PREFIX = SCHEME + "://invite/1.";

    public String id = "", guest = "", ssid = "", psk = "";
    public long expiresAt = 0;     /* epoch seconds */
    public long quotaBytes = 0;    /* 0 = no quota */
    public int speedMbps = 0;      /* 0 = no cap */
    public int devices = 1;
    public long createdAt = 0;
    public String token = "";
    public boolean signed = false;  /* signature matched this install's secret */
    public boolean revoked = false;
    public String error = "";

    private static final Charset UTF8 = Charset.forName("UTF-8");

    private static String secret(Context c) {
        String s = c.getSharedPreferences("contour", Context.MODE_PRIVATE).getString("invite_secret", "");
        if (s == null || s.isEmpty()) {
            byte[] b = new byte[32];
            new SecureRandom().nextBytes(b);
            s = Base64.encodeToString(b, Base64.NO_WRAP);
            c.getSharedPreferences("contour", Context.MODE_PRIVATE).edit().putString("invite_secret", s).apply();
        }
        return s;
    }

    private static String sign(Context c, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret(c).getBytes(UTF8), "HmacSHA256"));
            byte[] out = mac.doFinal(payload.getBytes(UTF8));
            return Base64.encodeToString(out, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (Exception e) {
            return "";
        }
    }

    public static String b64(String s) {
        return Base64.encodeToString(s.getBytes(UTF8), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    public static String unb64(String s) {
        try {
            return new String(Base64.decode(s, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING), UTF8);
        } catch (Exception e) {
            return "";
        }
    }

    /** Builds the signed token for a new invite. */
    public static Invite create(Context c, String guest, String ssid, String psk,
                                long minutes, long quotaBytes, int speedMbps, int devices) {
        Invite in = new Invite();
        in.id = "INV-" + Long.toString(System.currentTimeMillis() % 100000000L, 36).toUpperCase();
        in.guest = guest;
        in.ssid = ssid;
        in.psk = psk;
        in.createdAt = System.currentTimeMillis() / 1000L;
        in.expiresAt = in.createdAt + Math.max(1, minutes) * 60L;
        in.quotaBytes = quotaBytes;
        in.speedMbps = speedMbps;
        in.devices = Math.max(1, devices);
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("i", in.id);
            o.put("n", in.guest);
            o.put("s", in.ssid);
            o.put("p", in.psk);
            o.put("e", in.expiresAt);
            o.put("q", in.quotaBytes);
            o.put("sp", in.speedMbps);
            o.put("d", in.devices);
            o.put("c", in.createdAt);
            String payload = b64(o.toString());
            in.token = PREFIX + payload + "." + sign(c, payload);
            in.signed = true;
        } catch (Exception e) {
            in.error = "مش قادر أعمل الإذن";
        }
        return in;
    }

    /** Reads a scanned token. Never throws: a bad token comes back with error set. */
    public static Invite parse(Context c, String uri) {
        Invite in = new Invite();
        if (uri == null) { in.error = "مفيش إذن"; return in; }
        String s = uri.trim();
        if (!s.startsWith(PREFIX)) { in.error = "ده مش إذن من وصلة بيتي"; return in; }
        String rest = s.substring(PREFIX.length());
        int dot = rest.lastIndexOf('.');
        if (dot <= 0) { in.error = "الإذن ناقص"; return in; }
        String payload = rest.substring(0, dot);
        String sig = rest.substring(dot + 1);
        in.token = s;
        in.signed = sign(c, payload).equals(sig);
        try {
            JSONObject o = new JSONObject(unb64(payload));
            in.id = o.optString("i");
            in.guest = o.optString("n");
            in.ssid = o.optString("s");
            in.psk = o.optString("p");
            in.expiresAt = o.optLong("e");
            in.quotaBytes = o.optLong("q");
            in.speedMbps = o.optInt("sp");
            in.devices = Math.max(1, o.optInt("d", 1));
            in.createdAt = o.optLong("c");
        } catch (Exception e) {
            in.error = "الإذن مش مقروء";
        }
        return in;
    }

    public boolean expired() {
        return expiresAt > 0 && System.currentTimeMillis() / 1000L > expiresAt;
    }

    public long secondsLeft() {
        long left = expiresAt - System.currentTimeMillis() / 1000L;
        return Math.max(0, left);
    }

    public String idOr(String fallback) { return id == null || id.isEmpty() ? fallback : id; }
}
