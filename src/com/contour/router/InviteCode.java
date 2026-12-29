package com.contour.router;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * The invite as one self-contained code: everything a guest's phone needs (Wi-Fi name and password,
 * expiry, quota, speed cap, device count, the guest's name and role) plus a tag that proves the code
 * was not altered. Crockford base32, four characters per group, so it survives being read, copied,
 * pasted and shouted across a room.
 *
 * v3 changed two things from v2, both from the security review:
 *
 * 1. The tag is an HMAC keyed from the network secret the code itself carries (SSID + Wi-Fi
 *    password), not from a secret that lives on the owner's phone. A guest's phone holds no
 *    install secret, so under v2 it could only print «مش متحقق»; now it recomputes the same HMAC
 *    and refuses a code whose tag does not match. What that proves is stated on the guest screen:
 *    the code was made by someone who knew this network's password and it has not been edited
 *    since. It cannot prove who that was: without a server or a key exchanged out of band there is
 *    no authority to compare against, and a code that names a different network is signed with
 *    that other network's password. The guest screen therefore names the network before the
 *    password is used.
 * 2. The invite id is 8 random bytes (64 bits) instead of a 32-bit hash of the old id string, so
 *    two invites cannot quietly share an id.
 *
 * The tag is checked before any field is handed back: a code that fails it comes back as an error
 * with no usable fields, never as a half-filled invite.
 */
public class InviteCode {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"; /* Crockford: no I, L, O, U */
    /* v2 codes carried an install-secret tag a guest could not check; a v3 build refuses them
       outright rather than showing a code whose tag means nothing. */
    private static final byte VERSION = 3;
    private static final int MAC_BYTES = 8;
    private static final String KEY_LABEL = "waslatbayti-invite-v3";

    /* ------------------------------------------------------------------ encode */

    public static String encode(Context c, Invite in) {
        try {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            body.write(VERSION);
            body.write(flags(in));
            writeId(body, in.id);
            writeInt(body, in.expiresAt);
            writeInt(body, Math.max(0, in.quotaBytes / 1048576L)); /* MB keeps 500 GB in 4 bytes */
            body.write(Math.max(0, Math.min(255, in.speedMbps)));
            body.write(Math.max(1, Math.min(255, in.devices)));
            writeStr(body, in.guest, 16);
            writeStr(body, in.ssid, 32);
            writeStr(body, in.psk, 63);
            byte[] payload = body.toByteArray();
            byte[] mac = mac(in.ssid, in.psk, payload);
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            all.write(payload);
            all.write(mac, 0, MAC_BYTES);
            return group(base32(all.toByteArray()));
        } catch (Throwable t) {
            return "";
        }
    }

    private static int flags(Invite in) {
        return (in.noExpiry ? 1 : 0) | (in.noQuota ? 2 : 0) | (in.noSpeed ? 4 : 0)
                | (in.isMember() ? 8 : 0);
    }

    /** 8 random bytes: a 64-bit id, so two invites cannot share one by accident. */
    public static String newId() {
        byte[] b = new byte[8];
        new SecureRandom().nextBytes(b);
        return "INV-" + hex(b);
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) {
            sb.append(Character.forDigit((x >> 4) & 0xF, 16));
            sb.append(Character.forDigit(x & 0xF, 16));
        }
        return sb.toString().toUpperCase();
    }

    private static void writeId(ByteArrayOutputStream o, String id) {
        byte[] out = new byte[8];
        String s = id == null ? "" : id;
        if (s.startsWith("INV-")) s = s.substring(4);
        if (s.length() == 16) {
            boolean ok = true;
            for (int i = 0; i < 16; i++) {
                int v = Character.digit(s.charAt(i), 16);
                if (v < 0) { ok = false; break; }
                if (i % 2 == 0) out[i / 2] = (byte) (v << 4);
                else out[i / 2] |= (byte) v;
            }
            if (ok) { o.write(out, 0, 8); return; }
        }
        /* an id from an older build: keep it stable, just not as a 32-bit hash */
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(UTF8));
            o.write(d, 0, 8);
        } catch (Throwable t) {
            o.write(out, 0, 8);
        }
    }

    private static void writeInt(ByteArrayOutputStream o, long v) {
        o.write((int) (v >>> 24) & 0xFF);
        o.write((int) (v >>> 16) & 0xFF);
        o.write((int) (v >>> 8) & 0xFF);
        o.write((int) v & 0xFF);
    }

    private static void writeStr(ByteArrayOutputStream o, String s, int max) {
        byte[] b = (s == null ? "" : s).getBytes(UTF8);
        int n = Math.min(max, b.length);
        o.write(n);
        o.write(b, 0, n);
    }

    /** The HMAC key is the network secret the code carries: the guest can derive it, an outsider cannot. */
    private static byte[] key(String ssid, String psk) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update(KEY_LABEL.getBytes(UTF8));
        md.update((byte) 0);
        md.update((ssid == null ? "" : ssid).getBytes(UTF8));
        md.update((byte) 0);
        md.update((psk == null ? "" : psk).getBytes(UTF8));
        return md.digest();
    }

    private static byte[] mac(String ssid, String psk, byte[] payload) throws Exception {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key(ssid, psk), "HmacSHA256"));
        return m.doFinal(payload);
    }

    private static String base32(byte[] data) {
        StringBuilder sb = new StringBuilder();
        int buffer = 0, bits = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bits += 8;
            while (bits >= 5) {
                sb.append(ALPHABET.charAt((buffer >>> (bits - 5)) & 31));
                bits -= 5;
            }
        }
        if (bits > 0) sb.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
        return sb.toString();
    }

    /** Four characters per group with dashes: WXYZ-2345-... */
    public static String group(String raw) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            if (i > 0 && i % 4 == 0) sb.append('-');
            sb.append(raw.charAt(i));
        }
        return sb.toString();
    }

    /* ------------------------------------------------------------------ decode */

    /** What came out of a code: either an invite, or the reason it was refused. */
    public static class Read {
        public Invite invite;
        public String error = "";
    }

    /** True when the text looks like one of these codes rather than a link. */
    public static boolean looksLikeCode(String s) {
        String n = normalize(s);
        return n.length() >= 40 && n.length() <= 400;
    }

    /** Drops dashes, spaces and newlines, uppercases, and folds the lookalike letters. */
    public static String normalize(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = Character.toUpperCase(s.charAt(i));
            if (ch == '-' || ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t') continue;
            if (ch == 'O') ch = '0';
            if (ch == 'I' || ch == 'L') ch = '1';
            if (ch == 'U') ch = 'V';
            if (ALPHABET.indexOf(ch) < 0) return "";   /* anything else means this is not a code */
            sb.append(ch);
        }
        return sb.toString();
    }

    /**
     * Finds the code inside whatever the guest actually pasted: a WhatsApp message around it, the
     * deep link, or the code on its own. Returns the longest run that could be a code, or the text
     * unchanged when nothing better is found.
     */
    public static String extract(String text) {
        if (text == null) return "";
        String t = text.trim();
        String link = Invite.SCHEME + "://invite/";
        int p = t.indexOf(link);
        if (p >= 0) {
            int e = p;
            while (e < t.length() && codeChar(t.charAt(e))) e++;
            return t.substring(p, e);
        }
        int bestStart = -1, bestLen = 0, start = -1;
        for (int i = 0; i <= t.length(); i++) {
            boolean ok = i < t.length() && codeChar(t.charAt(i));
            if (ok && start < 0) start = i;
            if (!ok && start >= 0) {
                if (i - start > bestLen) { bestLen = i - start; bestStart = start; }
                start = -1;
            }
        }
        if (bestStart >= 0 && bestLen >= 40) return t.substring(bestStart, bestStart + bestLen);
        return t;
    }

    /* ASCII only on purpose: an Arabic word next to the code must break the run, not join it. */
    private static boolean codeChar(char ch) {
        return (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')
                || ch == '-' || ch == ' ' || ch == '\n' || ch == '\r' || ch == '\t';
    }

    /**
     * Reads a code. The tag is checked before anything is returned: a code that fails it comes back
     * with an error and no invite, so no field of an unverified code is ever used.
     */
    public static Read read(Context c, String text) {
        Read out = new Read();
        if (text == null || text.trim().isEmpty()) {
            out.error = "مفيش كود";
            return out;
        }
        String tagError = "";
        for (String candidate : candidates(text)) {
            String raw = normalize(candidate);
            if (raw.isEmpty() || raw.length() < 40) continue;
            Read one = decodeOne(c, raw);
            if (one.invite != null) return one;
            if (tagError.isEmpty() && !one.error.isEmpty()) tagError = one.error;
        }
        out.error = tagError.isEmpty() ? "الكود مش مقروء — اتأكد إنك نسخته كله، من غير ما تنقص حرف" : tagError;
        return out;
    }

    private static String[] candidates(String text) {
        String t = text.trim();
        String run = extract(t);
        java.util.List<String> out = new java.util.ArrayList<String>();
        out.add(t);
        if (!run.equals(t)) out.add(run);
        for (String token : t.split("[^A-Za-z0-9\\-]+")) {
            if (token.length() >= 40 && !out.contains(token)) out.add(token);
        }
        return out.toArray(new String[0]);
    }

    /** Kept for callers that only want the invite. */
    public static Invite decode(Context c, String text) {
        return read(c, text).invite;
    }

    private static Read decodeOne(Context c, String raw) {
        Read out = new Read();
        byte[] all = fromBase32(raw);
        if (all == null || all.length < 30) {
            out.error = "الكود ناقص";
            return out;
        }
        byte[] payload = new byte[all.length - MAC_BYTES];
        byte[] mac = new byte[MAC_BYTES];
        System.arraycopy(all, 0, payload, 0, payload.length);
        System.arraycopy(all, payload.length, mac, 0, MAC_BYTES);
        if (payload[0] != VERSION) {
            out.error = payload[0] == 2
                    ? "الكود ده من نسخة قديمة من التطبيق — اعمل إذن جديد من الموبايل اللي عمل الإذن"
                    : "نسخة الكود مش معروفة";
            return out;
        }
        try {
            Invite in = new Invite();
            int p = 1;
            int flags = payload[p++] & 0xFF;
            in.noExpiry = (flags & 1) != 0;
            in.noQuota = (flags & 2) != 0;
            in.noSpeed = (flags & 4) != 0;
            in.role = (flags & 8) != 0 ? "member" : "guest";
            byte[] id = new byte[8];
            System.arraycopy(payload, p, id, 0, 8);
            p += 8;
            in.id = "INV-" + hex(id);
            in.expiresAt = readInt(payload, p); p += 4;
            in.quotaBytes = readInt(payload, p) * 1048576L; p += 4;
            in.speedMbps = payload[p++] & 0xFF;
            in.devices = Math.max(1, payload[p++] & 0xFF);
            String name = readStr(payload, p); p += 1 + (payload[p] & 0xFF);
            String ssid = readStr(payload, p); p += 1 + (payload[p] & 0xFF);
            String psk = readStr(payload, p);

            /* the tag is checked before a single field is handed to the caller */
            byte[] want = java.util.Arrays.copyOf(mac(ssid, psk, payload), MAC_BYTES);
            boolean same = MessageDigest.isEqual(want, mac);
            if (!same) {
                out.error = "التوقيع مش مطابق — الكود اتغير بعد ما اتكتب، أو مش كامل";
                return out;
            }

            in.guest = name;
            in.ssid = ssid;
            in.psk = psk;
            in.signed = true;
            in.token = Invite.PREFIX + group(raw);
            String bad = in.validate();
            if (!bad.isEmpty()) {
                out.error = bad;
                return out;
            }
            out.invite = in;
            return out;
        } catch (Throwable t) {
            out.error = "الإذن مش مقروء";
            return out;
        }
    }

    private static long readInt(byte[] b, int p) {
        return ((long) (b[p] & 0xFF) << 24) | ((b[p + 1] & 0xFF) << 16)
                | ((b[p + 2] & 0xFF) << 8) | (b[p + 3] & 0xFF);
    }

    private static String readStr(byte[] b, int p) {
        int n = b[p] & 0xFF;
        return new String(b, p + 1, Math.min(n, b.length - p - 1), UTF8);
    }

    private static byte[] fromBase32(String s) {
        int bits = 0, buffer = 0;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < s.length(); i++) {
            int v = ALPHABET.indexOf(s.charAt(i));
            if (v < 0) return null;
            buffer = (buffer << 5) | v;
            bits += 5;
            if (bits >= 8) {
                out.write((buffer >>> (bits - 8)) & 0xFF);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }
}
