package com.contour.router;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Everything the app knows about usage and limits, stored on the phone only.
 *
 * Nothing here is invented: a device shows a number only when the phone measured it. The router
 * this app talks to reports no per-device byte counters (BUILD.md: INCLUDE_STS_INTF=0), so other
 * devices are stored with no usage and shown as «مش متقاس» instead of a made-up figure.
 */
public class UsageStore {

    public static final String SELF = "self";

    public String period = "";                 /* yyyy-MM */
    public long total = 0;                     /* bytes measured this period */
    public long measuredAt = 0;                /* ms */
    public String measuredSource = "";
    public final Map<String, Long> deviceUsage = new LinkedHashMap<String, Long>();
    public final Map<String, Quota> quotas = new LinkedHashMap<String, Quota>();
    public final List<Alert> alerts = new ArrayList<Alert>();
    public final List<Invite> invites = new ArrayList<Invite>();

    public static class Quota {
        public long bytes = 0;                 /* 0 = no quota set */
        public boolean alert50 = true, alert80 = true;
        public String at100 = "notify";        /* notify | throttle | cut */
        public int speedMbps = 0;              /* the cap applied when at100 = throttle */
        public String label = "";
    }

    public static class Alert {
        public String id = "", key = "", name = "", kind = "", text = "";
        public long ts = 0;
        public boolean read = false;
    }

    public static String currentPeriod() {
        return new SimpleDateFormat("yyyy-MM", Locale.US).format(Calendar.getInstance().getTime());
    }

    public static String periodName() {
        SimpleDateFormat f = new SimpleDateFormat("MMMM", new Locale("ar"));
        return f.format(Calendar.getInstance().getTime());
    }

    public static UsageStore load(Context c) {
        UsageStore s = new UsageStore();
        try {
            File f = new File(c.getFilesDir(), "usage.json");
            if (f.exists()) {
                byte[] buf = new byte[(int) f.length()];
                FileInputStream in = new FileInputStream(f);
                int n = 0;
                /* one read() is allowed to come back short; keep reading until the file is done */
                while (n < buf.length) {
                    int got = in.read(buf, n, buf.length - n);
                    if (got <= 0) break;
                    n += got;
                }
                in.close();
                String txt = new String(buf, 0, Math.max(0, n), "UTF-8");
                s.fromJson(c, new JSONObject(txt));
            }
        } catch (Throwable ignored) { }
        if (s.period == null || s.period.isEmpty()) s.period = currentPeriod();
        s.rollIfNeeded();
        /* an invite file written before v68 holds the SSID, the Wi-Fi password and the whole code
           in plain text: seal what is there and write it back, so the invites already on the phone
           keep working and the file stops carrying the password in the clear */
        if (s.migrate(c)) s.save(c);
        return s;
    }

    /** Writes through a temporary file and renames it: a half-written file can never replace a good one. */
    public void save(Context c) {
        File dir = c.getFilesDir();
        File tmp = new File(dir, "usage.json.tmp");
        File real = new File(dir, "usage.json");
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(toJson(c).toString().getBytes("UTF-8"));
            out.flush();
            out.getFD().sync();
            out.close();
            if (!tmp.renameTo(real)) {
                /* rename can fail on some volumes: fall back to a copy, still from a complete file */
                byte[] all = new byte[(int) tmp.length()];
                FileInputStream in = new FileInputStream(tmp);
                int n = in.read(all);
                in.close();
                FileOutputStream out2 = new FileOutputStream(real);
                out2.write(all, 0, Math.max(0, n));
                out2.close();
                tmp.delete();
            }
        } catch (Throwable t) {
            tmp.delete();
        }
    }

    /** A new month starts with a clean count; invites stay as they are. */
    public void rollIfNeeded() {
        String now = currentPeriod();
        if (!now.equals(period)) {
            period = now;
            total = 0;
            deviceUsage.clear();
            alerts.clear();
            measuredAt = 0;
        }
    }

    /** For writes: the quota for this key, created if it does not exist yet. */
    public Quota quota(String key) {
        Quota q = quotas.get(key);
        if (q == null) { q = new Quota(); quotas.put(key, q); }
        return q;
    }

    /** For reads: never creates an entry, so opening a screen cannot change what is stored. */
    public Quota peek(String key) {
        Quota q = quotas.get(key);
        return q == null ? EMPTY_QUOTA : q;
    }

    private static final Quota EMPTY_QUOTA = new Quota();

    public long usage(String key) {
        Long v = deviceUsage.get(key);
        return v == null ? -1 : v;
    }

    /**
     * What is left of this key's quota, or -1 when there is nothing honest to show: no quota set,
     * or no measurement for this device. A device the phone never measured is NOT a device that has
     * used nothing — the router reports no per-device counters at all.
     */
    public long remaining(String key) {
        Quota q = peek(key);
        long used = usage(key);
        if (q.bytes <= 0) return -1;
        if (used < 0) return -1;
        return Math.max(0, q.bytes - used);
    }

    public int percent(String key) {
        Quota q = peek(key);
        long u = usage(key);
        if (q.bytes <= 0 || u < 0) return -1;
        /* floor, and never 100 while bytes remain: rounding said «خلصت» at 99.5% */
        int p = (int) Math.floor(u * 100.0 / q.bytes);
        if (p >= 100 && u < q.bytes) p = 99;
        return Math.max(0, Math.min(100, p));
    }

    public void addAlert(String key, String name, String kind, String text) {
        for (Alert a : alerts) {
            if (a.key.equals(key) && a.kind.equals(kind) && System.currentTimeMillis() - a.ts < 6L * 3600 * 1000) return;
        }
        Alert a = new Alert();
        a.id = "AL-" + (alerts.size() + 1) + "-" + (System.currentTimeMillis() % 100000L);
        a.key = key;
        a.name = name;
        a.kind = kind;
        a.text = text;
        a.ts = System.currentTimeMillis();
        alerts.add(0, a);
        while (alerts.size() > 50) alerts.remove(alerts.size() - 1);
    }

    public int unreadAlerts() {
        int n = 0;
        for (Alert a : alerts) if (!a.read) n++;
        return n;
    }

    /* ------------------------------------------------------------------ json */

    private JSONObject toJson(Context c) {
        JSONObject o = new JSONObject();
        try {
            o.put("period", period);
            o.put("total", total);
            o.put("measuredAt", measuredAt);
            o.put("measuredSource", measuredSource);
            JSONObject d = new JSONObject();
            for (Map.Entry<String, Long> e : deviceUsage.entrySet()) d.put(e.getKey(), e.getValue());
            o.put("devices", d);
            JSONObject q = new JSONObject();
            for (Map.Entry<String, Quota> e : quotas.entrySet()) {
                JSONObject j = new JSONObject();
                Quota v = e.getValue();
                j.put("b", v.bytes); j.put("a50", v.alert50); j.put("a80", v.alert80);
                j.put("at100", v.at100); j.put("sp", v.speedMbps); j.put("l", v.label);
                q.put(e.getKey(), j);
            }
            o.put("quotas", q);
            JSONArray al = new JSONArray();
            for (Alert a : alerts) {
                JSONObject j = new JSONObject();
                j.put("id", a.id); j.put("k", a.key); j.put("n", a.name);
                j.put("kind", a.kind); j.put("t", a.text); j.put("ts", a.ts); j.put("r", a.read);
                al.put(j);
            }
            o.put("alerts", al);
            JSONArray iv = new JSONArray();
            for (Invite i : invites) {
                JSONObject j = new JSONObject();
                j.put("id", i.id); j.put("n", i.guest); j.put("e", i.expiresAt); j.put("k", i.code);
                j.put("q", i.quotaBytes); j.put("sp", i.speedMbps); j.put("d", i.devices);
                j.put("c", i.createdAt); j.put("rv", i.revoked);
                j.put("ne", i.noExpiry); j.put("nq", i.noQuota); j.put("ns", i.noSpeed);
                j.put("role", i.role);
                /* the network name and its password are sealed, and the token is not stored at all:
                   it is the same password in base32, and it is rebuilt from the fields when shown */
                j.put("ssid", sealedOrPlain(c, i.ssid));
                j.put("psk", sealedOrPlain(c, i.psk));
                iv.put(j);
            }
            o.put("invites", iv);
        } catch (Throwable ignored) { }
        return o;
    }

    /** Sealed with the Keystore key; a plain value is kept as it is if the key is unavailable. */
    private static String sealedOrPlain(Context c, String plain) {
        if (plain == null || plain.isEmpty()) return "";
        String sealed = CredentialStore.seal(c, plain);
        /* never trade a working invite for an empty secret: if the Keystore refuses, the value
           stays as it is and the screen says the file could not be sealed */
        return sealed.isEmpty() ? plain : sealed;
    }

    /** True when this store still holds something written before v68. */
    public boolean needsMigration = false;

    /** True when this phone's Keystore refused to seal the invite secrets. */
    public boolean unsealed = false;

    /**
     * Seals what an older build wrote in the clear. Returns true when the file should be rewritten.
     * If the Keystore is unavailable the invites keep working from memory for this session; nothing
     * is dropped, and `unsealed` says why the file could not be fixed.
     */
    public boolean migrate(Context c) {
        if (!needsMigration) return false;
        for (Invite in : invites) {
            /* one sealing attempt per secret, only on the load that migrates: sealing on every
               load would keep the Keystore busy for nothing */
            if (in.ssid != null && !in.ssid.isEmpty() && CredentialStore.seal(c, in.ssid).isEmpty()) unsealed = true;
            if (in.psk != null && !in.psk.isEmpty() && CredentialStore.seal(c, in.psk).isEmpty()) unsealed = true;
        }
        needsMigration = false;
        return true;
    }

    private void fromJson(Context c, JSONObject o) {
        try {
            period = o.optString("period", currentPeriod());
            total = o.optLong("total");
            measuredAt = o.optLong("measuredAt");
            measuredSource = o.optString("measuredSource");
            JSONObject d = o.optJSONObject("devices");
            if (d != null) {
                for (Iterator<String> it = d.keys(); it.hasNext(); ) {
                    String k = it.next();
                    deviceUsage.put(k, d.optLong(k));
                }
            }
            JSONObject q = o.optJSONObject("quotas");
            if (q != null) {
                for (Iterator<String> it = q.keys(); it.hasNext(); ) {
                    String k = it.next();
                    JSONObject j = q.optJSONObject(k);
                    Quota v = new Quota();
                    v.bytes = j.optLong("b"); v.alert50 = j.optBoolean("a50", true);
                    v.alert80 = j.optBoolean("a80", true); v.at100 = j.optString("at100", "notify");
                    v.speedMbps = j.optInt("sp"); v.label = j.optString("l");
                    quotas.put(k, v);
                }
            }
            JSONArray al = o.optJSONArray("alerts");
            if (al != null) {
                for (int i = 0; i < al.length(); i++) {
                    JSONObject j = al.getJSONObject(i);
                    Alert a = new Alert();
                    a.id = j.optString("id"); a.key = j.optString("k"); a.name = j.optString("n");
                    a.kind = j.optString("kind"); a.text = j.optString("t");
                    a.ts = j.optLong("ts"); a.read = j.optBoolean("r");
                    alerts.add(a);
                }
            }
            JSONArray iv = o.optJSONArray("invites");
            if (iv != null) {
                for (int i = 0; i < iv.length(); i++) {
                    /* one damaged invite must not hide the ones after it: each is read on its own */
                    try {
                        JSONObject j = iv.getJSONObject(i);
                        Invite in = new Invite();
                        in.id = j.optString("id"); in.guest = j.optString("n"); in.code = j.optString("k");
                        /* a file from before v68 stored these in the clear, and stored the token */
                        String rawSsid = j.optString("ssid", "");
                        String rawPsk = j.optString("psk", "");
                        if (j.has("tok") || (!rawPsk.isEmpty() && !rawPsk.startsWith("v1:"))
                                || (!rawSsid.isEmpty() && !rawSsid.startsWith("v1:"))) {
                            needsMigration = true;
                        }
                        in.expiresAt = j.optLong("e"); in.quotaBytes = j.optLong("q");
                        in.speedMbps = j.optInt("sp"); in.devices = j.optInt("d", 1);
                        in.createdAt = j.optLong("c"); in.revoked = j.optBoolean("rv");
                        in.noExpiry = j.optBoolean("ne"); in.noQuota = j.optBoolean("nq");
                        in.noSpeed = j.optBoolean("ns");
                        in.role = j.optString("role", "guest");
                        if (in.noExpiry) in.expiresAt = 0;
                        in.ssid = CredentialStore.open(c, rawSsid);
                        in.psk = CredentialStore.open(c, rawPsk);
                        /* an invite from before v3 has no network credentials: it cannot be shown,
                           verified or re-signed, and the screens say so instead of drawing a QR that
                           leads nowhere. The token is rebuilt from the fields when it is shown. */
                        in.stale = in.ssid.isEmpty() || in.psk.isEmpty();
                        in.signed = !in.stale;
                        in.token = in.stale ? "" : Invite.PREFIX + in.longCode(c);
                        invites.add(in);
                    } catch (Throwable one) {
                        /* skip this invite, keep the rest */
                    }
                }
            }
        } catch (Throwable ignored) { }
    }
}
