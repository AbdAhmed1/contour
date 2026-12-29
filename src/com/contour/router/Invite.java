package com.contour.router;

import android.content.Context;

import java.nio.charset.Charset;
import java.security.SecureRandom;

/**
 * Guest invite.
 *
 * One invite is one code (see {@link InviteCode}): the Wi-Fi join credentials, the limits and the
 * guest's name, in a form that survives being pasted into a chat. The QR carries the same code
 * behind a deep link, so the phone's own camera app can open it too.
 *
 * Local only: no cloud, no account, nothing leaves the two phones.
 */
public class Invite {

    public static final String SCHEME = "waslatbayti";
    public static final String PREFIX = SCHEME + "://invite/3.";

    public String id = "", guest = "", ssid = "", psk = "";
    /** Six characters, no lookalikes: typed instead of scanning. It is part of the invite, not a secret. */
    public String code = "";
    public long expiresAt = 0;     /* epoch seconds */
    public long quotaBytes = 0;    /* 0 = no quota */
    public int speedMbps = 0;      /* 0 = no cap */
    public int devices = 1;
    public long createdAt = 0;
    /** «بلا حد»: a distinct state, never a zero that could be read as expired or empty. */
    public boolean noExpiry = false, noQuota = false, noSpeed = false;
    /** "guest" or "member": a member of the household is permanent and is not a guest slot. */
    public String role = "guest";

    public boolean isMember() { return "member".equals(role); }
    public String token = "";
    /** The code's tag matched: it was written with this network's password and has not been edited. */
    public boolean signed = false;
    public boolean revoked = false;
    /** An invite from a build before v3: its stored token cannot be rebuilt or verified any more. */
    public boolean stale = false;
    public String error = "";

    private static final Charset UTF8 = Charset.forName("UTF-8");
    /* no O/0, I/1: the ones people mistype when reading a code aloud or off a screen */
    private static final String CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    public static String newCode() {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) sb.append(CODE_ALPHABET.charAt(r.nextInt(CODE_ALPHABET.length())));
        return sb.toString();
    }

    /** Uppercases and strips spaces/dashes, so a typed code matches whatever way it was written. */
    public static String normalizeCode(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = Character.toUpperCase(s.charAt(i));
            if (ch == ' ' || ch == '-' || ch == '_') continue;
            sb.append(ch);
        }
        return sb.toString();
    }

    public static boolean looksLikeCode(String s) {
        String n = normalizeCode(s);
        if (n.length() != 6) return false;
        for (int i = 0; i < n.length(); i++) if (CODE_ALPHABET.indexOf(n.charAt(i)) < 0) return false;
        return true;
    }

    /** Builds a new invite and its code. */
    public static Invite create(Context c, String guest, String ssid, String psk,
                                long minutes, long quotaBytes, int speedMbps, int devices) {
        return create(c, guest, ssid, psk, minutes, quotaBytes, speedMbps, devices, "guest");
    }

    public static Invite create(Context c, String guest, String ssid, String psk,
                                long minutes, long quotaBytes, int speedMbps, int devices, String role) {
        /* minutes <= 0, quota 0 and speed 0 mean «بلا حد» on that dimension */

        Invite in = new Invite();
        in.id = InviteCode.newId();
        in.code = newCode();
        in.guest = guest == null ? "" : guest;
        in.ssid = ssid == null ? "" : ssid;
        in.psk = psk == null ? "" : psk;
        in.createdAt = System.currentTimeMillis() / 1000L;
        in.role = "member".equals(role) ? "member" : "guest";
        if (in.isMember()) { minutes = 0; quotaBytes = 0; speedMbps = 0; devices = 1; }
        in.noExpiry = minutes <= 0;
        in.noQuota = quotaBytes <= 0;
        in.noSpeed = speedMbps <= 0;
        in.expiresAt = in.noExpiry ? 0 : in.createdAt + minutes * 60L;
        in.quotaBytes = in.noQuota ? 0 : quotaBytes;
        in.speedMbps = in.noSpeed ? 0 : speedMbps;
        in.devices = Math.max(1, devices);
        in.token = PREFIX + in.longCode(c);
        in.signed = !in.token.equals(PREFIX);
        if (in.token.equals(PREFIX)) in.error = "مش قادر أعمل الإذن";
        return in;
    }

    /**
     * Reads whatever the guest has: the deep link from the QR, a code pasted out of a chat, or the
     * code inside a longer message. Never throws: a bad code comes back with error set and no fields.
     */
    public static Invite parse(Context c, String text) {
        InviteCode.Read r = InviteCode.read(c, text);
        if (r.invite != null) return r.invite;
        Invite in = new Invite();
        in.error = r.error;
        return in;
    }

    /** Values that a code must satisfy before the app shows or uses it. Empty when it is fine. */
    public String validate() {
        long now = System.currentTimeMillis() / 1000L;
        if (ssid == null || ssid.isEmpty() || ssid.length() > 32) return "اسم الشبكة في الكود مش سليم";
        if (psk != null && !psk.isEmpty() && (psk.length() < 8 || psk.length() > 63)) {
            return "باسورد الواي فاي في الكود مش سليم";
        }
        if (guest != null && guest.length() > 40) return "اسم الضيف في الكود طويل";
        if (devices < 1 || devices > 64) return "عدد الأجهزة في الكود مش منطقي";
        if (speedMbps < 0 || speedMbps > 1000) return "السرعة في الكود مش منطقية";
        if (quotaBytes < 0 || quotaBytes > 500L * 1073741824L) return "الكوتة في الكود مش منطقية";
        if (!noExpiry) {
            if (expiresAt <= 0) return "وقت نهاية الإذن مش سليم";
            if (expiresAt > now + 3660L * 86400L) return "وقت نهاية الإذن بعيد بشكل مش منطقي";
        }
        return "";
    }

    public boolean expired() {
        return !noExpiry && expiresAt > 0 && System.currentTimeMillis() / 1000L > expiresAt;
    }

    /** Live: not revoked, not expired, and not an invite from an older build. */
    public boolean active() {
        return !revoked && !expired() && !stale;
    }

    public long secondsLeft() {
        if (noExpiry) return -1;
        long left = expiresAt - System.currentTimeMillis() / 1000L;
        return Math.max(0, left);
    }

    /** The whole invite as one copyable code: what a guest pastes into WhatsApp and back. */
    public String longCode(Context c) {
        return InviteCode.encode(c, this);
    }

    public String idOr(String fallback) { return id == null || id.isEmpty() ? fallback : id; }
}
