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
 * expiry, quota, speed cap, device count, the guest's name) plus a truncated HMAC, written in
 * Crockford base32 so it survives being read, copied, pasted and shouted across a room.
 *
 * Grouped four characters per group with dashes, like a gift card. Decoding ignores case, dashes,
 * spaces and newlines, and treats O as 0 and I/L as 1, so a paste from WhatsApp always parses.
 */
public class InviteCode {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"; /* Crockford: no I, L, O, U */
    /* v2 adds a flags byte for «بلا حد». A v1 build refuses a v2 code outright (it checks the
       version), which is the honest failure: it cannot show unlimited as expired or as zero. */
    private static final byte VERSION = 2;
    private static final int MAC_BYTES = 8;

    /* ------------------------------------------------------------------ encode */

    public static String encode(Context c, Invite in) {
        try {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            body.write(VERSION);
            body.write((in.noExpiry ? 1 : 0) | (in.noQuota ? 2 : 0) | (in.noSpeed ? 4 : 0)
                    | (in.isMember() ? 8 : 0));
            body.write(idBytes(in.id));
            writeInt(body, in.expiresAt);
            writeInt(body, Math.max(0, in.quotaBytes / 1048576L)); /* MB keeps 500 GB in 4 bytes */
            body.write(Math.max(0, Math.min(255, in.speedMbps)));
            body.write(Math.max(1, Math.min(255, in.devices)));
            writeStr(body, in.guest, 16);
            writeStr(body, in.ssid, 32);
            writeStr(body, in.psk, 63);
            byte[] payload = body.toByteArray();
            byte[] mac = mac(c, payload);
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            all.write(payload);
            all.write(mac, 0, MAC_BYTES);
            return group(base32(all.toByteArray()));
        } catch (Throwable t) {
            return "";
        }
    }

    private static byte[] idBytes(String id) {
        byte[] out = new byte[4];
        String s = id == null ? "" : id;
        int h = s.hashCode();
        out[0] = (byte) (h >>> 24);
        out[1] = (byte) (h >>> 16);
        out[2] = (byte) (h >>> 8);
        out[3] = (byte) h;
        return out;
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

    private static byte[] mac(Context c, byte[] payload) throws Exception {
        String secret = c.getSharedPreferences("contour", Context.MODE_PRIVATE).getString("invite_secret", "");
        if (secret == null) secret = "";
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(secret.getBytes(UTF8), "HmacSHA256"));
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

    /** Reads a code back. Returns null when it is not one, or is damaged. */
    public static Invite decode(Context c, String text) {
        String raw = normalize(text);
        if (raw.isEmpty()) return null;
        byte[] all = fromBase32(raw);
        if (all == null || all.length < 24) return null;
        try {
            byte[] payload = new byte[all.length - MAC_BYTES];
            byte[] mac = new byte[MAC_BYTES];
            System.arraycopy(all, 0, payload, 0, payload.length);
            System.arraycopy(all, payload.length, mac, 0, MAC_BYTES);
            if (payload[0] != VERSION) return null;

            Invite in = new Invite();
            int p = 1;
            int flags = payload[p++] & 0xFF;
            in.noExpiry = (flags & 1) != 0;
            in.noQuota = (flags & 2) != 0;
            in.noSpeed = (flags & 4) != 0;
            in.role = (flags & 8) != 0 ? "member" : "guest";
            int idh = ((payload[p] & 0xFF) << 24) | ((payload[p + 1] & 0xFF) << 16)
                    | ((payload[p + 2] & 0xFF) << 8) | (payload[p + 3] & 0xFF);
            p += 4;
            in.id = "INV-" + Integer.toHexString(idh).toUpperCase();
            in.expiresAt = readInt(payload, p); p += 4;
            in.quotaBytes = readInt(payload, p) * 1048576L; p += 4;
            in.speedMbps = payload[p++] & 0xFF;
            in.devices = Math.max(1, payload[p++] & 0xFF);
            String name = readStr(payload, p); p += 1 + (payload[p] & 0xFF);
            String ssid = readStr(payload, p); p += 1 + (payload[p] & 0xFF);
            String psk = readStr(payload, p);
            in.guest = name;
            in.ssid = ssid;
            in.psk = psk;

            byte[] want = mac(c, payload);
            boolean same = true;
            for (int i = 0; i < MAC_BYTES; i++) if (want[i] != mac[i]) same = false;
            in.signed = same;
            in.token = "";
            return in;
        } catch (Throwable t) {
            return null;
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
