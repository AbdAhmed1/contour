package com.contour.router;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static com.contour.router.Ui.*;

/**
 * The v57 screens: owner dashboard, device detail with its quota, the quota sheet, guest access
 * with a real QR, and the alerts list. Kept out of MainActivity so that file stays readable; it
 * uses MainActivity's layout helpers, which are package-private for exactly this.
 */
class Screens {

    private final MainActivity a;
    private final Context c;
    private final List<Runnable> chipRefresh = new ArrayList<Runnable>();
    /** which typed fields currently hold a number outside their range */
    private final java.util.Map<Integer, Boolean> badField = new java.util.HashMap<Integer, Boolean>();

    Screens(MainActivity a) {
        this.a = a;
        this.c = a;
    }

    /* ------------------------------------------------------------------ small parts */

    private int dpx(float v) { return a.dpx(v); }

    private void add(LinearLayout p, View v, int w, int h) { a.add(p, v, w, h, 0); }

    private void add(LinearLayout p, View v, int w, int h, int topMargin) { a.add(p, v, w, h, topMargin); }

    /** A 6dp track with a filled part; pct < 0 means «no measurement», drawn as an empty track. */
    private LinearLayout bar(int pct, int color, float heightDp) {
        LinearLayout track = new LinearLayout(c);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(round(0xFF232A38, heightDp / 2f, c));
        track.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int p = Math.max(0, Math.min(100, pct));
        if (p > 0) {
            View fill = new View(c);
            fill.setBackground(round(color, heightDp / 2f, c));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, MATCH_PARENT);
            lp.weight = p;
            track.addView(fill, lp);
            LinearLayout.LayoutParams rest = new LinearLayout.LayoutParams(0, MATCH_PARENT);
            rest.weight = 100 - p;
            track.addView(new Space(c), rest);
        }
        return track;
    }

    private LinearLayout card() {
        LinearLayout v = new LinearLayout(c);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackground(roundStroke(CARD, CARD_STROKE, 16, 1, c));
        v.setPadding(dpx(16), dpx(16), dpx(16), dpx(16));
        return v;
    }

    private TextView muted(String s, float size) {
        return text(c, s, size, MUTED, false);
    }

    private TextView chip(String s, int color) {
        TextView t = text(c, s, 11, color, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(roundStroke(0x00FFFFFF, color, 9, 1, c));
        t.setPadding(dpx(10), dpx(4), dpx(10), dpx(4));
        return t;
    }

    private LinearLayout kv(String label, String value, int valueColor) {
        LinearLayout r = a.hrow();
        r.setPadding(0, dpx(8), 0, dpx(8));
        add(r, text(c, label, 13, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        Space sp = new Space(c);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1);
        slp.weight = 1;
        r.addView(sp, slp);
        TextView v = text(c, value, 15, valueColor, true);
        v.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        r.addView(v, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        return r;
    }

    private static String fmt(long b) {
        if (b < 0) return "—";
        if (b >= 1073741824L) {
            String g = String.format(Locale.US, "%.1f", b / 1073741824.0);
            return g.endsWith(".0") ? g.substring(0, g.length() - 2) : g;
        }
        if (b >= 1048576L) return String.format(Locale.US, "%.1f", b / 1048576.0);
        if (b >= 1024L) return String.format(Locale.US, "%.0f", b / 1024.0);
        return String.valueOf(b);
    }

    private static String unitOf(long b) {
        if (b < 0) return "";
        if (b >= 1073741824L) return "GB";
        if (b >= 1048576L) return "MB";
        if (b >= 1024L) return "KB";
        return "B";
    }

    static String quotaText(long bytes) {
        return bytes <= 0 ? "مفيش" : fmt(bytes) + " " + unitOf(bytes);
    }

    static String leftText(long sec) {
        if (sec <= 0) return "خلص";
        long d = sec / 86400, h = (sec % 86400) / 3600, m = (sec % 3600) / 60;
        if (d > 0) return h > 0 ? d + " يوم و" + h + " ساعة" : d + " يوم";
        if (h > 0) return m > 0 ? h + " ساعة و" + m + " دقيقة" : h + " ساعة";
        return m + " دقيقة";
    }

    /* ------------------------------------------------------------------ 1. owner dashboard */

    void ownerDashboard() {
        a.markTab(0);
        a.usage.rollIfNeeded();
        LinearLayout col = a.body(true);

        add(col, a.header("لوحة المالك", null), MATCH_PARENT, WRAP_CONTENT);
        LinearLayout sub = a.hrow();
        sub.setPadding(0, dpx(6), 0, 0);
        add(sub, chip(UsageStore.periodName(), ACCENT), WRAP_CONTENT, WRAP_CONTENT);
        TextView src = muted(a.usage.measuredSource.isEmpty()
                ? "لسه مفيش قياس في الفترة دي" : "مقاس على الموبايل ده", 11);
        LinearLayout.LayoutParams srcp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        srcp.setMargins(0, 0, dpx(8), 0);
        sub.addView(src, srcp);
        add(col, sub, MATCH_PARENT, WRAP_CONTENT, dpx(4));

        /* usage + quota */
        LinearLayout usageCard = card();
        usageCard.addView(muted("الاستهلاك في الفترة", 13), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout big = a.hrow();
        big.setPadding(0, dpx(6), 0, 0);
        TextView val = text(c, fmt(a.usage.total), 24, TXT, true);
        val.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        big.addView(val, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        TextView un = muted(unitOf(a.usage.total), 13);
        LinearLayout.LayoutParams unlp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        unlp.setMargins(dpx(6), 0, 0, 0);
        big.addView(un, unlp);
        usageCard.addView(big, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        UsageStore.Quota hq = a.usage.quota(UsageStore.SELF);
        int pct = a.usage.percent(UsageStore.SELF);
        LinearLayout bwrap = new LinearLayout(c);
        bwrap.setOrientation(LinearLayout.VERTICAL);
        bwrap.addView(bar(pct, pct >= 100 ? RED : pct >= 80 ? 0xFFF0B429 : ACCENT, 6),
                new LinearLayout.LayoutParams(MATCH_PARENT, dpx(6)));
        LinearLayout.LayoutParams bwp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        bwp.setMargins(0, dpx(12), 0, 0);
        usageCard.addView(bwrap, bwp);

        if (hq.bytes > 0) {
            usageCard.addView(kv("الكوتة", quotaText(hq.bytes), TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            usageCard.addView(kv("فاضل", quotaText(a.usage.remaining(UsageStore.SELF)), GREEN),
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            if (pct >= 0) usageCard.addView(kv("اتستهلك", pct + "%", pct >= 100 ? RED : TXT),
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        } else {
            TextView none = muted("مفيش كوتة متحددة للشهر ده", 13);
            none.setPadding(0, dpx(12), 0, 0);
            usageCard.addView(none, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        if (!a.usageAccess) {
            LinearLayout warn = a.hrow();
            warn.setBackground(roundStroke(0x14F0B429, 0x33F0B429, 12, 1, c));
            warn.setPadding(dpx(12), dpx(10), dpx(12), dpx(10));
            TextView wt = text(c, "محتاج إذن «الوصول للاستخدام» عشان أقيس", 11, 0xFFF0B429, false);
            LinearLayout.LayoutParams wtlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
            wtlp.weight = 1;
            warn.addView(wt, wtlp);
            TextView go = text(c, "افتح", 11, 0xFFF0B429, true);
            go.setPadding(dpx(10), 0, 0, 0);
            go.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { a.openUsageAccess(); }
            });
            warn.addView(go, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            wlp.setMargins(0, dpx(12), 0, 0);
            usageCard.addView(warn, wlp);
        }
        add(col, usageCard, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        /* top devices */
        add(col, a.sectionRow("أعلى الأجهزة استهلاكًا", "3"), MATCH_PARENT, WRAP_CONTENT);
        LinearLayout topCard = card();
        List<String[]> rows = topDevices();
        if (rows.isEmpty()) {
            topCard.addView(muted("لسه مفيش جهاز اتقاس في الفترة دي", 13),
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        for (int i = 0; i < rows.size(); i++) {
            final String[] r = rows.get(i);
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dpx(8), 0, dpx(8));
            LinearLayout line = a.hrow();
            TextView nm = text(c, r[0], 15, TXT, true);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
            nlp.weight = 1;
            line.addView(nm, nlp);
            TextView vl = text(c, r[2], 13, MUTED, false);
            vl.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            vlp.setMargins(dpx(10), 0, 0, 0);
            line.addView(vl, vlp);
            row.addView(line, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            int p = r[3].isEmpty() ? -1 : Integer.parseInt(r[3]);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(MATCH_PARENT, dpx(4));
            blp.setMargins(0, dpx(6), 0, 0);
            row.addView(bar(p, ACCENT, 4), blp);
            final String mac = r[1];
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { a.openDeviceByMac(mac); }
            });
            topCard.addView(row, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            if (i < rows.size() - 1) topCard.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        }
        TextView note = muted("الراوتر مش بيقيس استهلاك كل جهاز، فالأرقام دي للموبايل ده بس", 11);
        note.setPadding(0, dpx(10), 0, 0);
        topCard.addView(note, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, topCard, MATCH_PARENT, WRAP_CONTENT, dpx(4));

        /* alerts */
        LinearLayout alCard = card();
        LinearLayout alRow = a.hrow();
        alRow.addView(new Icon(c, Icon.GAUGE, ACCENT, 20), new LinearLayout.LayoutParams(dpx(20), dpx(20)));
        TextView alT = text(c, "التنبيهات", 15, TXT, true);
        LinearLayout.LayoutParams alTp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        alTp.weight = 1;
        alTp.setMargins(dpx(10), 0, 0, 0);
        alRow.addView(alT, alTp);
        int unread = a.usage.unreadAlerts();
        alRow.addView(chip(unread > 0 ? String.valueOf(unread) : "مفيش",
                unread > 0 ? 0xFFF0B429 : MUTED), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        alCard.addView(alRow, new LinearLayout.LayoutParams(MATCH_PARENT, dpx(28)));
        alCard.setClickable(true);
        alCard.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.showAlerts(); }
        });
        add(col, alCard, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        /* one primary action */
        TextView primary = a.bigButton(hq.bytes > 0 ? "تعديل كوتة الشهر" : "تحديد كوتة الشهر");
        primary.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openQuotaSheet(UsageStore.SELF, "كوتة الشهر", null); }
        });
        add(col, primary, MATCH_PARENT, dpx(48), dpx(20));

        LinearLayout guestRow = card();
        LinearLayout gr = a.hrow();
        gr.addView(new Icon(c, Icon.WIFI, ACCENT, 18), new LinearLayout.LayoutParams(dpx(18), dpx(18)));
        TextView gt = text(c, "ضيف جديد بكود QR", 15, TXT, true);
        LinearLayout.LayoutParams gtp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        gtp.weight = 1;
        gtp.setMargins(dpx(10), 0, 0, 0);
        gr.addView(gt, gtp);
        gr.addView(text(c, "‹", 24, MUTED, false), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        guestRow.addView(gr, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        guestRow.setClickable(true);
        guestRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.showGuest(); }
        });
        add(col, guestRow, MATCH_PARENT, WRAP_CONTENT, dpx(12));
    }

    /** The devices this phone measured, biggest first. {name, mac, value, percentOrEmpty}. */
    private List<String[]> topDevices() {
        List<String[]> out = new ArrayList<String[]>();
        List<String> keys = new ArrayList<String>(a.usage.deviceUsage.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String x, String y) {
                return Long.compare(a.usage.usage(y), a.usage.usage(x));
            }
        });
        long max = 0;
        for (String k : keys) max = Math.max(max, a.usage.usage(k));
        for (String k : keys) {
            long u = a.usage.usage(k);
            int p = max > 0 ? (int) Math.round(u * 100.0 / max) : 0;
            String name = UsageStore.SELF.equals(k) ? "الموبايل ده" : a.nameForMac(k);
            out.add(new String[]{name, k, fmt(u) + " " + unitOf(u), String.valueOf(p)});
            if (out.size() == 3) break;
        }
        return out;
    }

    /* ------------------------------------------------------------------ 2. device detail */

    void deviceDetail(final MainActivity.Host h) {
        LinearLayout col = a.body(true);
        add(col, a.header(h.name, null), MATCH_PARENT, WRAP_CONTENT);
        TextView sub = muted(h.ip + " · " + h.mac.replace(":", "-"), 11);
        sub.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        sub.setGravity(Gravity.RIGHT);
        add(col, sub, MATCH_PARENT, WRAP_CONTENT, dpx(4));

        String key = h.mac;
        long used = a.usage.usage(key);
        UsageStore.Quota q = a.usage.quota(key);

        LinearLayout useCard = card();
        useCard.addView(muted("الاستهلاك في الفترة", 13), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout big = a.hrow();
        big.setPadding(0, dpx(6), 0, 0);
        TextView val = text(c, used < 0 ? "مش متقاس" : fmt(used), 24, used < 0 ? MUTED : TXT, true);
        if (used >= 0) val.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        big.addView(val, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        if (used >= 0) {
            TextView un = muted(unitOf(used), 13);
            LinearLayout.LayoutParams unlp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            unlp.setMargins(dpx(6), 0, 0, 0);
            big.addView(un, unlp);
        }
        useCard.addView(big, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        int pct = a.usage.percent(key);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(MATCH_PARENT, dpx(6));
        blp.setMargins(0, dpx(12), 0, 0);
        useCard.addView(bar(pct, pct >= 100 ? RED : ACCENT, 6), blp);
        if (used < 0) {
            TextView why = muted("الراوتر مش بيبعت استهلاك الجهاز ده، فمفيش رقم أألفه", 11);
            why.setPadding(0, dpx(10), 0, 0);
            useCard.addView(why, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        add(col, useCard, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        LinearLayout qCard = card();
        qCard.addView(kv("كوتة الجهاز", quotaText(q.bytes), TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        qCard.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        qCard.addView(kv("فاضل", q.bytes > 0 ? quotaText(a.usage.remaining(key)) : "مفيش", q.bytes > 0 ? GREEN : MUTED),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, qCard, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        int[] lim = a.limits.get(h.ip);
        LinearLayout sCard = card();
        sCard.addView(kv("حد السرعة", (lim != null && lim[2] == 1)
                ? lim[1] + " تحميل · " + lim[0] + " رفع Mbps" : "مفيش", (lim != null && lim[2] == 1) ? TXT : MUTED),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        sCard.setClickable(true);
        sCard.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openSpeedSheet(h); }
        });
        add(col, sCard, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        LinearLayout acts = a.hrow();
        TextView quotaBtn = text(c, "تحديد الكوتة", 13, ACCENT, true);
        quotaBtn.setGravity(Gravity.CENTER);
        quotaBtn.setBackground(roundStroke(0x00FFFFFF, 0xFF2A2545, 12, 1, c));
        quotaBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openQuotaSheet(h.mac, "كوتة " + h.name, h); }
        });
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(0, dpx(48));
        qp.weight = 1;
        acts.addView(quotaBtn, qp);
        TextView blockBtn = text(c, "حظر", 13, RED, true);
        blockBtn.setGravity(Gravity.CENTER);
        blockBtn.setBackground(roundStroke(0x00FFFFFF, 0xFF5A2A32, 12, 1, c));
        blockBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.blockHost(h); }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(0, dpx(48));
        bp.weight = 1;
        bp.setMargins(dpx(10), 0, 0, 0);
        acts.addView(blockBtn, bp);
        add(col, acts, MATCH_PARENT, WRAP_CONTENT, dpx(16));
    }

    /* ------------------------------------------------------------------ 3. quota sheet */

    /** One sheet for the month quota and for a single device's quota: same fields, same rules. */
    void quotaSheet(final String key, String title, final MainActivity.Host host) {
        final FrameLayout overlay = a.overlay();
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        View dim = new View(c);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        final UsageStore.Quota q = a.usage.quota(key);
        final long[] amount = {q.bytes};
        final boolean[] a50 = {q.alert50};
        final boolean[] a80 = {q.alert80};
        final String[] at100 = {q.at100};
        final int[] speed = {q.speedMbps > 0 ? q.speedMbps : 1};

        LinearLayout sheet = new LinearLayout(c);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setPadding(dpx(18), dpx(10), dpx(18), dpx(8));

        /* the sheet fills the space above the nav bar, its body scrolls, and the save button sits
           in a footer that is always on screen */
        LinearLayout shell = new LinearLayout(c);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        shell.setBackground(round(0xFF171B26, 24, c));
        ScrollView sc = new ScrollView(c);
        sc.setVerticalScrollBarEnabled(false);
        sc.addView(sheet, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(MATCH_PARENT, 0);
        svlp.weight = 1;
        shell.addView(sc, svlp);
        LinearLayout footer = new LinearLayout(c);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        footer.setPadding(dpx(18), dpx(8), dpx(18), dpx(18));
        shell.addView(footer, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        a.placeSheet(shell, 0, 40);

        View grip = new View(c);
        grip.setBackground(round(0xFF2A3040, 4, c));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dpx(40), dpx(4));
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        sheet.addView(grip, gp);

        LinearLayout top = a.hrow();
        top.setPadding(0, dpx(14), 0, 0);
        LinearLayout titles = new LinearLayout(c);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = text(c, title, 18, TXT, true);
        t1.setGravity(Gravity.RIGHT);
        TextView t2 = muted(key.equals(UsageStore.SELF) ? "الشهر ده · بيتك" : (host != null ? host.ip : ""), 13);
        t2.setGravity(Gravity.RIGHT);
        t2.setPadding(0, dpx(6), 0, 0);
        titles.addView(t1, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        titles.addView(t2, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        tlp.weight = 1;
        top.addView(titles, tlp);
        LinearLayout close = a.circleButton(Icon.CLOSE, MUTED);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        top.addView(close, new LinearLayout.LayoutParams(dpx(34), dpx(34)));
        add(sheet, top, MATCH_PARENT, WRAP_CONTENT);

        /* period */
        LinearLayout periodRow = a.hrow();
        periodRow.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, c));
        periodRow.setPadding(dpx(14), dpx(14), dpx(14), dpx(14));
        add(periodRow, text(c, "الفترة", 15, TXT, false), WRAP_CONTENT, WRAP_CONTENT);
        Space ps = new Space(c);
        LinearLayout.LayoutParams pslp = new LinearLayout.LayoutParams(0, 1);
        pslp.weight = 1;
        periodRow.addView(ps, pslp);
        periodRow.addView(text(c, "كل شهر · من أول الشهر", 13, MUTED, false), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        add(sheet, periodRow, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        /* amount */
        final Runnable[] presetRefresh = new Runnable[1];
        LinearLayout amountHead = a.hrow();
        TextView amountLabel = muted("الكوتة  ·  جيجا", 13);
        LinearLayout.LayoutParams allp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        allp.weight = 1;
        amountHead.addView(amountLabel, allp);
        LinearLayout minus = a.circleButton(Icon.MINUS, MUTED);
        LinearLayout plus = a.circleButton(Icon.PLUS, MUTED);
        amountHead.addView(minus, new LinearLayout.LayoutParams(dpx(34), dpx(34)));
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(dpx(34), dpx(34));
        aplp.setMargins(dpx(8), 0, 0, 0);
        amountHead.addView(plus, aplp);
        add(sheet, amountHead, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        final android.widget.EditText amountIn = new android.widget.EditText(c);
        amountIn.setText(amount[0] <= 0 ? "0" : numText(amount[0]));
        amountIn.setTextSize(18);
        amountIn.setTextColor(TXT);
        amountIn.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, c));
        amountIn.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        amountIn.setSingleLine(true);
        amountIn.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        amountIn.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        amountIn.setTextDirection(View.TEXT_DIRECTION_LTR);
        amountIn.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        add(sheet, amountIn, MATCH_PARENT, dpx(52), dpx(8));

        minus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                double gb = Math.max(0, Math.round(amount[0] / 1073741824.0) - 1);
                amount[0] = (long) (gb * 1073741824L);
                amountIn.setText(numText(amount[0]));
                if (presetRefresh[0] != null) presetRefresh[0].run();
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                double gb = Math.min(500, Math.round(amount[0] / 1073741824.0) + 1);
                amount[0] = (long) (gb * 1073741824L);
                amountIn.setText(numText(amount[0]));
                if (presetRefresh[0] != null) presetRefresh[0].run();
            }
        });

        final TextView amountErr = text(c, "من 0 لـ500 جيجا", 11, RED, false);
        amountErr.setVisibility(View.GONE);
        amountErr.setPadding(dpx(2), dpx(6), dpx(2), 0);
        add(sheet, amountErr, MATCH_PARENT, WRAP_CONTENT);

        amountIn.addTextChangedListener(new android.text.TextWatcher() {
            public void afterTextChanged(android.text.Editable e) {
                double gb = parseNum(e.toString());
                boolean bad = Double.isNaN(gb) || gb < 0 || gb > 500;
                amountErr.setVisibility(bad ? View.VISIBLE : View.GONE);
                if (!bad) amount[0] = (long) (gb * 1073741824L);
                if (presetRefresh[0] != null) presetRefresh[0].run();
            }
            public void beforeTextChanged(CharSequence s2, int x, int y, int z) { }
            public void onTextChanged(CharSequence s2, int x, int y, int z) { }
        });

        LinearLayout quick = a.hrow();
        final long[] presets = {0, 5368709120L, 10737418240L, 21474836480L, 53687091200L};
        String[] presetLabels = {"مفيش", "5", "10", "20", "50"};
        final List<TextView> presetViews = new ArrayList<TextView>();
        final Runnable refreshPresets = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < presetViews.size(); i++) {
                    boolean on = amount[0] == presets[i];
                    presetViews.get(i).setTextColor(on ? ACCENT : MUTED);
                    presetViews.get(i).setBackground(roundStroke(on ? 0xFF1B1A2E : 0x00FFFFFF,
                            on ? ACCENT : STROKE, 10, 1, c));
                }
            }
        };
        for (int i = 0; i < presets.length; i++) {
            final long pv = presets[i];
            TextView ch = text(c, presetLabels[i], 13, MUTED, true);
            ch.setGravity(Gravity.CENTER);
            ch.setBackground(roundStroke(0x00FFFFFF, STROKE, 10, 1, c));
            presetViews.add(ch);
            LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(0, dpx(36));
            chp.weight = 1;
            if (i > 0) chp.setMargins(dpx(8), 0, 0, 0);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    amount[0] = pv;
                    amountIn.setText(numText(amount[0]));
                    refreshPresets.run();
                }
            });
            quick.addView(ch, chp);
        }
        presetRefresh[0] = refreshPresets;
        refreshPresets.run();
        add(sheet, quick, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        /* alerts at 50 and 80 */
        add(sheet, a.label("تنبيهات"), MATCH_PARENT, WRAP_CONTENT, dpx(16));
        LinearLayout alertsCard = new LinearLayout(c);
        alertsCard.setOrientation(LinearLayout.VERTICAL);
        alertsCard.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, c));
        alertsCard.setPadding(dpx(14), dpx(2), dpx(14), dpx(2));
        alertsCard.addView(toggleRow("تنبيه عند 50%", a50), new LinearLayout.LayoutParams(MATCH_PARENT, dpx(48)));
        alertsCard.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        alertsCard.addView(toggleRow("تنبيه عند 80%", a80), new LinearLayout.LayoutParams(MATCH_PARENT, dpx(48)));
        add(sheet, alertsCard, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        /* what happens at 100% */
        add(sheet, a.label("لما الكوتة تخلص"), MATCH_PARENT, WRAP_CONTENT, dpx(16));
        String[] opts = {"تنبيه فقط", "تقليل السرعة", "قطع النت"};
        String[] keys = {"notify", "throttle", "cut"};
        String[] subs = {"مش بعمل حاجة لوحدي", "بحدد السرعة على الراوتر", "بحظر الجهاز من الراوتر"};
        final TextView speedV = text(c, speed[0] + " Mbps", 15, TXT, true);
        final LinearLayout speedBox = a.hrow();
        for (int i = 0; i < opts.length; i++) {
            final String k = keys[i];
            final boolean on = at100[0].equals(k);
            LinearLayout opt = new LinearLayout(c);
            opt.setOrientation(LinearLayout.VERTICAL);
            opt.setBackground(roundStroke(on ? 0xFF1B1A2E : CARD, on ? ACCENT : CARD_STROKE, 14, 1, c));
            opt.setPadding(dpx(14), dpx(8), dpx(14), dpx(8));
            TextView ot = text(c, opts[i], 15, TXT, true);
            TextView os = text(c, subs[i], 11, MUTED, false);
            os.setPadding(0, dpx(2), 0, 0);
            opt.addView(ot, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            opt.addView(os, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            olp.setMargins(0, dpx(6), 0, 0);
            opt.setClickable(true);
            opt.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    at100[0] = k;
                    overlay.setVisibility(View.GONE);
                    quotaSheet(key, title, host);
                }
            });
            sheet.addView(opt, olp);
        }
        final android.widget.EditText speedIn = new android.widget.EditText(c);
        final TextView speedErr = text(c, "السرعة من 1 لـ1000 Mbps", 11, RED, false);
        if (at100[0].equals("throttle")) {
            LinearLayout sHead = a.hrow();
            TextView sLbl = muted("سرعة التقليل  ·  Mbps", 13);
            LinearLayout.LayoutParams sllp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
            sllp.weight = 1;
            sHead.addView(sLbl, sllp);
            LinearLayout sm = a.circleButton(Icon.MINUS, MUTED);
            LinearLayout splus = a.circleButton(Icon.PLUS, MUTED);
            sHead.addView(sm, new LinearLayout.LayoutParams(dpx(34), dpx(34)));
            LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(dpx(34), dpx(34));
            splp.setMargins(dpx(8), 0, 0, 0);
            sHead.addView(splus, splp);
            add(sheet, sHead, MATCH_PARENT, WRAP_CONTENT, dpx(8));

            speedIn.setText(String.valueOf(speed[0]));
            speedIn.setTextSize(18);
            speedIn.setTextColor(TXT);
            speedIn.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, c));
            speedIn.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
            speedIn.setSingleLine(true);
            speedIn.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
            speedIn.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            speedIn.setTextDirection(View.TEXT_DIRECTION_LTR);
            speedIn.setInputType(android.text.InputType.TYPE_CLASS_NUMBER
                    | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            add(sheet, speedIn, MATCH_PARENT, dpx(52), dpx(8));

            sm.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    speed[0] = Math.max(1, speed[0] - 1);
                    speedIn.setText(String.valueOf(speed[0]));
                }
            });
            splus.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    speed[0] = Math.min(1000, speed[0] + 1);
                    speedIn.setText(String.valueOf(speed[0]));
                }
            });

            speedErr.setVisibility(View.GONE);
            speedErr.setPadding(dpx(2), dpx(4), dpx(2), 0);
            add(sheet, speedErr, MATCH_PARENT, WRAP_CONTENT);

            speedIn.addTextChangedListener(new android.text.TextWatcher() {
                public void afterTextChanged(android.text.Editable e) {
                    double d = parseNum(e.toString());
                    boolean bad = Double.isNaN(d) || d < 1 || d > 1000;
                    speedErr.setText(Double.isNaN(d) ? "ده مش رقم — اكتب رقم من 1 لـ1000 Mbps"
                            : "السرعة من 1 لـ1000 Mbps");
                    speedErr.setVisibility(bad ? View.VISIBLE : View.GONE);
                    if (!bad) speed[0] = (int) Math.round(d);
                }
                public void beforeTextChanged(CharSequence s2, int x, int y, int z) { }
                public void onTextChanged(CharSequence s2, int x, int y, int z) { }
            });
        }

        if (host != null && a.usage.usage(host.mac) < 0) {
            TextView warn = muted("الجهاز ده مش بيتقاس من الموبايل، فالكوتة هتتسجل وتظهر، ومش هتتنفذ لوحدها.", 11);
            warn.setPadding(0, dpx(12), 0, 0);
            add(sheet, warn, MATCH_PARENT, WRAP_CONTENT);
        }

        TextView save = a.bigButton("حفظ");
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                double typed = parseNum(amountIn.getText().toString());
                if (Double.isNaN(typed) || typed < 0 || typed > 500) {
                    amountErr.setVisibility(View.VISIBLE);
                    a.toast("الكوتة لازم تكون من 0 لـ500 جيجا");
                    return;
                }
                amount[0] = (long) (typed * 1073741824L);
                if ("throttle".equals(at100[0])) {
                    double sp = parseNum(speedIn.getText().toString());
                    if (Double.isNaN(sp) || sp < 1 || sp > 1000) {
                        speedErr.setVisibility(View.VISIBLE);
                        a.toast("سرعة التقليل لازم تكون من 1 لـ1000 Mbps");
                        return;
                    }
                    speed[0] = (int) Math.round(sp);
                }
                UsageStore.Quota nq = a.usage.quota(key);
                nq.bytes = amount[0];
                nq.alert50 = a50[0];
                nq.alert80 = a80[0];
                nq.at100 = at100[0];
                nq.speedMbps = at100[0].equals("throttle") ? speed[0] : 0;
                nq.label = title;
                if (nq.periodStart == 0) nq.periodStart = System.currentTimeMillis();
                a.usage.save(c);
                overlay.setVisibility(View.GONE);
                a.toast(amount[0] > 0 ? "الكوتة اتحفظت" : "الكوتة اتشالت");
                a.afterQuotaChange(host, at100[0], speed[0]);
            }
        });
        add(footer, save, MATCH_PARENT, dpx(52), dpx(8));
    }

    private LinearLayout toggleRow(String label, final boolean[] state) {
        LinearLayout row = a.hrow();
        LinearLayout.LayoutParams lblp = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
        lblp.setMargins(0, 0, dpx(12), 0);
        row.addView(text(c, label, 15, TXT, false), lblp);
        final MainActivity.Toggle tg = new MainActivity.Toggle(c, state[0]);
        tg.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { state[0] = !state[0]; tg.setChecked(state[0]); }
        });
        row.addView(tg, new LinearLayout.LayoutParams(dpx(46), dpx(26)));
        return row;
    }


    /* ------------------------------------------------------------------ typed numbers */

    /**
     * A number you type, with its unit, its allowed range and a clear error. which: 0 minutes,
     * 1 quota in GB, 2 speed in Mbps, 3 device count. The chips on the same screen are shortcuts
     * that write into this same value.
     */
    private LinearLayout numField(String label, String initial, String unit, final int which,
                                  final double min, final double max, final String range) {
        LinearLayout wrap = new LinearLayout(c);
        wrap.setOrientation(LinearLayout.VERTICAL);
        add(wrap, a.label(label + "  ·  " + unit), MATCH_PARENT, WRAP_CONTENT, dpx(16));
        add(wrap, fieldBody(initial, unit, which, min, max, range), MATCH_PARENT, WRAP_CONTENT);
        return wrap;
    }

    /** The input and its range error, without a label line. */
    private LinearLayout fieldBody(String initial, String unit, final int which,
                                   final double min, final double max, final String range) {
        LinearLayout wrap = new LinearLayout(c);
        wrap.setOrientation(LinearLayout.VERTICAL);

        final android.widget.EditText in = new android.widget.EditText(c);
        in.setText(initial);
        in.setTextSize(18);
        in.setTextColor(TXT);
        in.setHintTextColor(MUTED);
        in.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, c));
        in.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        in.setSingleLine(true);
        in.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        in.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        in.setTextDirection(View.TEXT_DIRECTION_LTR);
        in.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        add(wrap, in, MATCH_PARENT, dpx(52), dpx(8));

        final TextView err = text(c, "من " + range, 11, RED, false);
        err.setVisibility(View.GONE);
        err.setPadding(dpx(2), dpx(6), dpx(2), 0);
        add(wrap, err, MATCH_PARENT, WRAP_CONTENT);

        in.addTextChangedListener(new android.text.TextWatcher() {
            public void afterTextChanged(android.text.Editable e) {
                double v = parseNum(e.toString());
                boolean bad = Double.isNaN(v) || v < min || v > max;
                err.setVisibility(bad ? View.VISIBLE : View.GONE);
                badField.put(which, bad);
                if (!bad) store(which, v);
                refreshChips();
            }
            public void beforeTextChanged(CharSequence s2, int x, int y, int z) { }
            public void onTextChanged(CharSequence s2, int x, int y, int z) { }
        });
        return wrap;
    }

    private static double parseNum(String s) {
        try {
            String t = s == null ? "" : s.trim().replace(',', '.').replace('٫', '.');
            if (t.isEmpty() || t.equals(".")) return Double.NaN;
            return Double.parseDouble(t);
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    private void store(int which, double v) {
        if (which == 0) a.guestMinutes = Math.round(v);
        else if (which == 1) a.guestQuota = Math.round(v * 1073741824.0);
        else if (which == 2) a.guestSpeed = Math.round(v);
        else a.guestDevices = (int) Math.round(v);
    }

    /** True when the number typed is inside its range; used before creating anything. */
    private boolean ok(int which, double v, double min, double max) {
        return !Double.isNaN(v) && v >= min && v <= max;
    }

    private static String numText(long bytesGb) {
        double gb = bytesGb / 1073741824.0;
        if (gb == Math.rint(gb)) return String.valueOf((long) gb);
        return String.format(Locale.US, "%.1f", gb);
    }


    /** One dimension: «بلا حد» is a choice like any other, and the field only exists when it is not. */
    private LinearLayout unlimitedRow(int which, String label, boolean unlimited, long value,
                                      String unit, double min, double max, String range) {
        LinearLayout wrap = new LinearLayout(c);
        wrap.setOrientation(LinearLayout.VERTICAL);

        /* label and unit on one line, the same line in both states */
        add(wrap, a.label(label + "  ·  " + unit), MATCH_PARENT, WRAP_CONTENT, dpx(16));

        if (unlimited) {
            /* same box, same height as the field, so nothing jumps when the chip is tapped */
            TextView note = text(c, "بلا حد — مفيش رقم بيتحسب على البُعد ده", 11, MUTED, false);
            note.setGravity(Gravity.CENTER_VERTICAL);
            note.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, c));
            note.setPadding(dpx(16), 0, dpx(16), 0);
            add(wrap, note, MATCH_PARENT, dpx(52), dpx(8));
        } else {
            String initial = which == 1 ? numText(value) : String.valueOf(value);
            add(wrap, fieldBody(initial, unit, which, min, max, range), MATCH_PARENT, WRAP_CONTENT);
        }
        return wrap;
    }

    private boolean unlimitedFlag(int which) {
        if (which == 0) return a.guestNoExpiry;
        if (which == 1) return a.guestNoQuota;
        return a.guestNoSpeed;
    }

    private void setUnlimited(int which, boolean on) {
        if (which == 0) a.guestNoExpiry = on;
        else if (which == 1) a.guestNoQuota = on;
        else a.guestNoSpeed = on;
    }

    /* ------------------------------------------------------------------ 4. guest access + QR */

    /** The real QR: the module grid comes from the token itself, drawn here, no placeholder image. */
    Bitmap qrBitmap(String data, int px) {
        io.nayuki.qrcodegen.QrCode qr = io.nayuki.qrcodegen.QrCode.encodeText(
                data, io.nayuki.qrcodegen.QrCode.Ecc.MEDIUM);
        int n = qr.getSize();
        int quiet = 2;
        int total = n + quiet * 2;
        int scale = Math.max(1, px / total);
        Bitmap bmp = Bitmap.createBitmap(total * scale, total * scale, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        cv.drawColor(0xFFFFFFFF);
        Paint p = new Paint();
        p.setColor(0xFF0A0C12);
        p.setStyle(Paint.Style.FILL);
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (qr.getModule(x, y)) {
                    int px0 = (x + quiet) * scale, py0 = (y + quiet) * scale;
                    cv.drawRect(px0, py0, px0 + scale, py0 + scale, p);
                }
            }
        }
        return bmp;
    }

    private Invite activeInvite() {
        for (int i = a.usage.invites.size() - 1; i >= 0; i--) {
            Invite in = a.usage.invites.get(i);
            if (!in.revoked && !in.expired()) return in;
        }
        return null;
    }

    void guest() {
        LinearLayout col = a.body(true);
        add(col, a.header("ضيف جديد", null), MATCH_PARENT, WRAP_CONTENT);

        Invite live = activeInvite();
        if (live != null) {
            qrCard(col, live);
            return;
        }

        TextView intro = muted("الضيف يمسح الكود بكاميرا الموبايل، يقوم التطبيق يفتح ويوصله بالواي فاي ويعرف فاضل له قد إيه.", 13);
        intro.setPadding(0, dpx(6), 0, 0);
        add(col, intro, MATCH_PARENT, WRAP_CONTENT);

        /* who is this for: a guest (limited, temporary) or a member of the house (permanent) */
        add(col, a.label("مين ده؟"), MATCH_PARENT, WRAP_CONTENT, dpx(20));
        final boolean member = "member".equals(a.inviteRole);
        LinearLayout roles = a.hrow();
        String[] roleLabels = {"ضيف", "عضو البيت"};
        String[] roleKeys = {"guest", "member"};
        for (int i = 0; i < roleLabels.length; i++) {
            final String key = roleKeys[i];
            boolean on = key.equals(a.inviteRole);
            TextView ch = text(c, roleLabels[i], 13, on ? ACCENT : MUTED, true);
            ch.setGravity(Gravity.CENTER);
            ch.setBackground(roundStroke(on ? 0xFF1B1A2E : 0x00FFFFFF, on ? ACCENT : STROKE, 10, 1, c));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dpx(44));
            lp.weight = 1;
            if (i > 0) lp.setMargins(dpx(8), 0, 0, 0);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.inviteRole = key;
                    a.showGuest();
                }
            });
            roles.addView(ch, lp);
        }
        add(col, roles, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        add(col, a.label(member ? "اسم العضو" : "اسم الضيف"), MATCH_PARENT, WRAP_CONTENT, dpx(20));
        final android.widget.EditText nameF = a.field(a.guestName, false);
        nameF.setHint("مثال: محمد");
        add(col, nameF, MATCH_PARENT, dpx(52), dpx(8));

        if (member) {
            LinearLayout sum = card();
            sum.addView(kv("المدة", "دائم — لحد ما تشيله", TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            sum.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
            sum.addView(kv("الكوتة", "بلا حد", TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            sum.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
            sum.addView(kv("أقصى سرعة", "بلا حد", TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            sum.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
            sum.addView(kv("الأجهزة", "1", MUTED), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            add(col, sum, MATCH_PARENT, WRAP_CONTENT, dpx(16));
            TextView memberNote = muted("عضو البيت مش ضيف: مش بياخد مكان حد، ومش بيقدر يحظر جهاز ولا يغيّر باسورد الواي فاي ولا بيانات الراوتر.", 11);
            memberNote.setPadding(0, dpx(10), 0, 0);
            add(col, memberNote, MATCH_PARENT, WRAP_CONTENT);
        } else {
            add(col, unlimitedRow(0, "المدة", a.guestNoExpiry, a.guestMinutes, "دقيقة", 5, 10080, "5 دقايق لـ7 أيام"),
                    MATCH_PARENT, WRAP_CONTENT);
            add(col, chips(new String[]{"30 دقيقة", "ساعة", "3 ساعات", "يوم"},
                    new long[]{30, 60, 180, 1440}, new long[]{a.guestMinutes}, 0),
                    MATCH_PARENT, WRAP_CONTENT, dpx(8));

            add(col, unlimitedRow(1, "الكوتة", a.guestNoQuota, a.guestQuota, "جيجا", 0, 500, "0 لـ500 جيجا"),
                    MATCH_PARENT, WRAP_CONTENT);
            add(col, chips(new String[]{"نص جيجا", "1 جيجا", "5 جيجا"},
                    new long[]{536870912L, 1073741824L, 5368709120L}, new long[]{a.guestQuota}, 1),
                    MATCH_PARENT, WRAP_CONTENT, dpx(8));

            add(col, unlimitedRow(2, "أقصى سرعة", a.guestNoSpeed, a.guestSpeed, "Mbps", 0, 100, "0 لـ100 ميجا"),
                    MATCH_PARENT, WRAP_CONTENT);
            add(col, chips(new String[]{"1", "5", "10"},
                    new long[]{1, 5, 10}, new long[]{a.guestSpeed}, 2),
                    MATCH_PARENT, WRAP_CONTENT, dpx(8));

            add(col, numField("عدد الأجهزة", String.valueOf(a.guestDevices), "جهاز", 3, 1, 10, "جهاز لـ10 أجهزة"),
                    MATCH_PARENT, WRAP_CONTENT);
            add(col, chips(new String[]{"1", "2", "3", "5"},
                    new long[]{1, 2, 3, 5}, new long[]{a.guestDevices}, 3),
                    MATCH_PARENT, WRAP_CONTENT, dpx(8));
        }
        TextView make = a.bigButton("اعمل الإذن واعرض الكود");
        make.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                for (Boolean bad : badField.values()) {
                    if (Boolean.TRUE.equals(bad)) {
                        a.toast("في رقم بره المدى فوق — صلحه الأول");
                        return;
                    }
                }
                String name = nameF.getText().toString().trim();
                if (name.isEmpty()) name = "ضيف";
                a.guestName = name;
                if (a.ssid == null || a.ssid.isEmpty()) {
                    a.toast("محتاج أقرا اسم الواي فاي الأول — افتح الشبكة");
                    return;
                }
                Invite in = Invite.create(c, name, a.ssid, a.psk,
                        a.guestNoExpiry ? 0 : a.guestMinutes,
                        a.guestNoQuota ? 0 : a.guestQuota,
                        a.guestNoSpeed ? 0 : (int) a.guestSpeed,
                        "member".equals(a.inviteRole) ? 1 : a.guestDevices,
                        a.inviteRole);
                if (!in.error.isEmpty()) { a.toast(in.error); return; }
                a.usage.invites.add(in);
                a.usage.save(c);
                a.showGuest();
            }
        });
        add(col, make, MATCH_PARENT, dpx(48), dpx(20));

        TextView note = muted("اللي معندوش التطبيق مش هيشوف حاجة: الكود بيفتح التطبيق. لو مش عايزه، ادي الباسورد وخلاص.", 11);
        note.setPadding(0, dpx(12), 0, 0);
        add(col, note, MATCH_PARENT, WRAP_CONTENT);

        /* the chips have to show the values the screen opened with, not only the ones typed */
        refreshChips();
    }

    private LinearLayout chips(String[] labels, long[] values, long[] state, final int which) {
        final boolean unlimitedChoice = which == 0 || which == 1 || which == 2;
        LinearLayout strip = a.hrow();
        final List<TextView> views = new ArrayList<TextView>();
        final TextView noLimit;
        if (unlimitedChoice) {
            /* «بلا حد» is the first choice in the same row, not a control on the label */
            noLimit = text(c, "بلا حد", 13, MUTED, true);
            noLimit.setGravity(Gravity.CENTER);
            noLimit.setBackground(roundStroke(0x00FFFFFF, STROKE, 10, 1, c));
            noLimit.setPadding(dpx(10), 0, dpx(10), 0);
            noLimit.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    setUnlimited(which, !unlimitedFlag(which));
                    a.showGuest();
                }
            });
            strip.addView(noLimit, new LinearLayout.LayoutParams(WRAP_CONTENT, dpx(40)));
        } else {
            noLimit = null;
        }
        for (int i = 0; i < labels.length; i++) {
            final long v = values[i];
            TextView ch = text(c, labels[i], 13, MUTED, true);
            ch.setGravity(Gravity.CENTER);
            ch.setBackground(roundStroke(0x00FFFFFF, STROKE, 10, 1, c));
            /* «بلا حد» hugs its own width; the numbers share what is left, so every row of
               choices is flush on both sides and none of the labels can be clipped */
            ch.setPadding(dpx(6), 0, dpx(6), 0);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dpx(40));
            p.weight = 1;
            p.setMargins(dpx(6), 0, 0, 0);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    /* picking a number is also picking "there is a limit here" */
                    if (which == 0) { a.guestNoExpiry = false; a.guestMinutes = v; }
                    else if (which == 1) { a.guestNoQuota = false; a.guestQuota = v; }
                    else if (which == 2) { a.guestNoSpeed = false; a.guestSpeed = v; }
                    else a.guestDevices = (int) v;
                    a.showGuest();
                }
            });
            views.add(ch);
            strip.addView(ch, p);
        }
        /* a chip is lit only while the value really equals it, so a typed number never leaves
           an unrelated chip looking selected; while «بلا حد» is on the numbers stay in place
           but read as inert, and one tap switches back */
        chipRefresh.add(new Runnable() {
            @Override public void run() {
                long now = current(which);
                boolean unlimited = unlimitedChoice && unlimitedFlag(which);
                if (noLimit != null) {
                    noLimit.setTextColor(unlimited ? ACCENT : MUTED);
                    noLimit.setBackground(roundStroke(unlimited ? 0xFF1B1A2E : 0x00FFFFFF,
                            unlimited ? ACCENT : STROKE, 10, 1, c));
                }
                for (int i = 0; i < views.size(); i++) {
                    boolean on = !unlimited && now == values[i];
                    views.get(i).setTextColor(on ? ACCENT : (unlimited ? 0xFF56607A : MUTED));
                    views.get(i).setBackground(roundStroke(on ? 0xFF1B1A2E : 0x00FFFFFF,
                            on ? ACCENT : (unlimited ? 0xFF232A38 : STROKE), 10, 1, c));
                }
            }
        });
        return strip;
    }

    private long current(int which) {
        if (which == 0) return a.guestMinutes;
        if (which == 1) return a.guestQuota;
        if (which == 2) return a.guestSpeed;
        return a.guestDevices;
    }

    private void refreshChips() {
        for (Runnable r : chipRefresh) r.run();
    }

    private void qrCard(LinearLayout col, final Invite in) {
        LinearLayout cardBox = card();
        cardBox.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView who = text(c, in.guest, 18, TXT, true);
        who.setGravity(Gravity.CENTER);
        cardBox.addView(who, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView sub = muted("امسح الكود بكاميرا الضيف", 11);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dpx(4), 0, dpx(12));
        cardBox.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        /* pixel-exact: the bitmap is sized to whole modules and shown at its own size, so the
           modules never get resampled into grey edges that stop a camera reading them */
        Bitmap qb = qrBitmap(in.token, dpx(250));
        ImageView qr = new ImageView(c);
        qr.setImageBitmap(qb);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(qb.getWidth(), qb.getHeight());
        qlp.gravity = Gravity.CENTER_HORIZONTAL;
        cardBox.addView(qr, qlp);

        /* one code, and it carries the whole invite: copy it or share it, never read it aloud */
        final String longCode = in.longCode(a);
        if (!longCode.isEmpty()) {
            TextView codeBox = text(c, longCode, 11, TXT, false);
            codeBox.setTypeface(android.graphics.Typeface.MONOSPACE);
            codeBox.setGravity(Gravity.CENTER);
            codeBox.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            codeBox.setTextDirection(View.TEXT_DIRECTION_LTR);
            codeBox.setBackground(roundStroke(FIELD, FIELD_STROKE, 12, 1, c));
            codeBox.setPadding(dpx(12), dpx(10), dpx(12), dpx(10));
            LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            cblp.setMargins(0, dpx(14), 0, 0);
            cardBox.addView(codeBox, cblp);

            TextView codeHint = muted("كود الضيف: انسخه أو ابعتهوله، وهو يلصقه في التطبيق", 11);
            codeHint.setGravity(Gravity.CENTER);
            codeHint.setPadding(0, dpx(8), 0, 0);
            cardBox.addView(codeHint, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            LinearLayout codeActs = a.hrow();
            TextView copyCode = text(c, "انسخ الكود", 13, ACCENT, true);
            copyCode.setGravity(Gravity.CENTER);
            copyCode.setBackground(roundStroke(0x00FFFFFF, 0xFF2A2545, 12, 1, c));
            copyCode.setPadding(0, dpx(12), 0, dpx(12));
            copyCode.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.setClip(longCode);
                    a.toast("كود الضيف اتنسخ");
                }
            });
            LinearLayout.LayoutParams cclp = new LinearLayout.LayoutParams(0, dpx(48));
            cclp.weight = 1;
            codeActs.addView(copyCode, cclp);

            TextView shareCode = text(c, "شارك", 13, TXT, true);
            shareCode.setGravity(Gravity.CENTER);
            shareCode.setBackground(roundStroke(0x00FFFFFF, STROKE, 12, 1, c));
            shareCode.setPadding(0, dpx(12), 0, dpx(12));
            shareCode.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { a.shareCode(longCode, in); }
            });
            LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(0, dpx(48));
            sclp.weight = 1;
            sclp.setMargins(dpx(10), 0, 0, 0);
            codeActs.addView(shareCode, sclp);
            LinearLayout.LayoutParams calp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            calp.setMargins(0, dpx(10), 0, 0);
            cardBox.addView(codeActs, calp);

            if (in.code != null && !in.code.isEmpty()) {
                TextView quick = muted("كود سريع على الموبايل ده بس: " + in.code, 11);
                quick.setGravity(Gravity.CENTER);
                quick.setPadding(0, dpx(10), 0, 0);
                cardBox.addView(quick, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            }
        }

        LinearLayout ttl = a.hrow();
        ttl.setGravity(Gravity.CENTER);
        ttl.setPadding(0, dpx(10), 0, 0);
        ttl.addView(chip("فاضل " + leftText(in.secondsLeft()), GREEN), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        chp.setMargins(dpx(8), 0, 0, 0);
        ttl.addView(chip(in.quotaBytes > 0 ? quotaText(in.quotaBytes) : "بدون كوتة", ACCENT), chp);
        cardBox.addView(ttl, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, cardBox, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        LinearLayout info = card();
        info.addView(kv("الواي فاي", in.ssid, TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("الباسورد", in.psk, TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("أقصى سرعة", in.speedMbps > 0 ? in.speedMbps + " Mbps" : "مفيش", MUTED),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("الأجهزة", String.valueOf(in.devices), MUTED), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("التوقيع", in.signed ? "موقّع من النسخة دي" : "مش متحقق", in.signed ? GREEN : MUTED),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, info, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        TextView revoke = text(c, "إلغاء الإذن", 15, RED, true);
        revoke.setGravity(Gravity.CENTER);
        revoke.setBackground(roundStroke(0x00FFFFFF, 0xFF5A2A32, 14, 1, c));
        revoke.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.revokeInvite(in); }
        });
        add(col, revoke, MATCH_PARENT, dpx(48), dpx(16));

        TextView note = muted("الباسورد هيفضل مع الضيف بعد الإذن، عشان كده الإلغاء بيحظر جهازه من الراوتر.", 11);
        note.setPadding(0, dpx(10), 0, 0);
        add(col, note, MATCH_PARENT, WRAP_CONTENT);

        TextView another = text(c, "إذن لضيف تاني", 13, ACCENT, true);
        another.setGravity(Gravity.CENTER);
        another.setPadding(0, dpx(16), 0, 0);
        another.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                in.revoked = true;
                a.usage.save(c);
                a.showGuest();
            }
        });
        add(col, another, MATCH_PARENT, dpx(44));
    }

    /* ------------------------------------------------------------------ 5. alerts */

    void alerts() {
        LinearLayout col = a.body(true);
        add(col, a.header("التنبيهات", String.valueOf(a.usage.alerts.size())), MATCH_PARENT, WRAP_CONTENT);
        if (a.usage.alerts.isEmpty()) {
            LinearLayout empty = card();
            empty.addView(text(c, "مفيش تنبيهات", 15, TXT, true), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView m = muted("لما استهلاك يوصل 50% أو 80% من أي كوتة، التنبيه يظهر هنا.", 11);
            m.setPadding(0, dpx(6), 0, 0);
            empty.addView(m, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            add(col, empty, MATCH_PARENT, WRAP_CONTENT, dpx(16));
            return;
        }
        for (final UsageStore.Alert al : new ArrayList<UsageStore.Alert>(a.usage.alerts)) {
            LinearLayout cardBox = card();
            LinearLayout line = a.hrow();
            add(line, text(c, al.name, 15, TXT, true), 0, WRAP_CONTENT);
            ((LinearLayout.LayoutParams) line.getChildAt(0).getLayoutParams()).weight = 1;
            TextView when = muted(timeAgo(al.ts), 11);
            line.addView(when, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            cardBox.addView(line, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView txt = text(c, al.text, 13, MUTED, false);
            txt.setPadding(0, dpx(6), 0, 0);
            cardBox.addView(txt, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView act = text(c, "افتح الكوتة", 13, ACCENT, true);
            act.setPadding(0, dpx(10), 0, 0);
            act.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    al.read = true;
                    a.usage.save(c);
                    a.openQuotaSheet(al.key, al.name, null);
                }
            });
            cardBox.addView(act, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            add(col, cardBox, MATCH_PARENT, WRAP_CONTENT, dpx(12));
        }
        for (UsageStore.Alert al : a.usage.alerts) al.read = true;
        a.usage.save(c);
    }

    private String timeAgo(long ts) {
        long s = Math.max(0, (System.currentTimeMillis() - ts) / 1000);
        if (s < 60) return "الآن";
        if (s < 3600) return (s / 60) + " د";
        if (s < 86400) return (s / 3600) + " س";
        return (s / 86400) + " يوم";
    }

    /* ------------------------------------------------------------------ guest side */

    void inviteView(final Invite in) {
        LinearLayout col = a.body(true);
        add(col, a.header(in.isMember() ? "عضو البيت" : "إذن ضيف", null), MATCH_PARENT, WRAP_CONTENT);
        LinearLayout cardBox = card();
        cardBox.addView(text(c, "أهلًا " + in.guest, 18, TXT, true), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView sub = muted((in.isMember() ? "عضو في " : "الإذن من ") + (in.ssid.isEmpty() ? "البيت" : in.ssid), 13);
        sub.setPadding(0, dpx(6), 0, 0);
        cardBox.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, cardBox, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        LinearLayout info = card();
        if (in.noExpiry) {
            info.addView(kv("المدة", in.isMember() ? "دائم" : "بلا حد — لحد ما يتلغى", GREEN),
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        } else {
            info.addView(kv("فاضل من الوقت", leftText(in.secondsLeft()), in.expired() ? RED : GREEN),
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("الكوتة", in.noQuota ? "بلا حد" : quotaText(in.quotaBytes), TXT),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("أقصى سرعة", in.noSpeed ? "بلا حد" : in.speedMbps + " Mbps", TXT),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, info, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        if (in.isMember()) {
            LinearLayout what = card();
            what.addView(text(c, "إيه اللي بيقدر يعمله", 13, MUTED, false), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView can = text(c, "بيشوف استهلاكه هو، وبيوصل بالواي فاي، ومعاه كود الضيف بتاعه.", 13, TXT, false);
            can.setPadding(0, dpx(6), 0, 0);
            what.addView(can, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView cannot = text(c, "ومش بيقدر يحظر جهاز، ولا يغيّر باسورد الواي فاي، ولا يدخل على الراوتر.", 13, MUTED, false);
            cannot.setPadding(0, dpx(6), 0, 0);
            what.addView(cannot, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            add(col, what, MATCH_PARENT, WRAP_CONTENT, dpx(12));
        }

        if (in.expired()) {
            TextView done = text(c, "الإذن خلص", 15, RED, true);
            done.setGravity(Gravity.CENTER);
            add(col, done, MATCH_PARENT, WRAP_CONTENT, dpx(20));
            return;
        }

        TextView join = a.bigButton("اتصل بالواي فاي");
        join.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.joinWifi(in.ssid, in.psk); }
        });
        add(col, join, MATCH_PARENT, dpx(48), dpx(20));

        TextView copy = text(c, "انسخ الباسورد", 13, ACCENT, true);
        copy.setGravity(Gravity.CENTER);
        copy.setPadding(0, dpx(14), 0, 0);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.setClip(in.psk);
                a.toast("الباسورد اتنسخ");
            }
        });
        add(col, copy, MATCH_PARENT, dpx(44));

        TextView note = muted(in.signed
                ? "الإذن موقّع من النسخة اللي عملته."
                : "التوقيع مش متحقق على الموبايل ده، لأن المفتاح عند صاحب البيت.", 11);
        note.setPadding(0, dpx(12), 0, 0);
        add(col, note, MATCH_PARENT, WRAP_CONTENT);
    }
}
