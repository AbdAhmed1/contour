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
    /** the number field of each dimension, so a chip can rewrite it without rebuilding the screen */
    private final java.util.Map<Integer, android.widget.EditText> fieldViews =
            new java.util.HashMap<Integer, android.widget.EditText>();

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
        /* the label owns the space the value does not need, so the two can never meet, whatever
           the font measures the text at */
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        llp.weight = 1;
        /* both sides: the gap has to exist in either direction */
        llp.setMargins(dpx(10), 0, dpx(10), 0);
        r.addView(text(c, label, 13, MUTED, false), llp);
        Space sp = new Space(c);
        r.addView(sp, new LinearLayout.LayoutParams(dpx(2), 1));
        TextView v = text(c, value, 15, valueColor, true);
        v.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        r.addView(v, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        return r;
    }

    /** Numbers and units keep their reading order inside a right-to-left line. */
    private static String ltr(String s) { return "\u2066" + s + "\u2069"; }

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

    /** «مش متقاس» when there is no honest number: a device the phone never measured has not used nothing. */
    static String remainText(long bytes) {
        return bytes < 0 ? "مش متقاس" : quotaText(bytes);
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
        /* weighted, not wrap_content: a long line wraps instead of running into the chip */
        LinearLayout.LayoutParams srcp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        srcp.weight = 1;
        srcp.setMargins(dpx(10), 0, dpx(10), 0);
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

        UsageStore.Quota hq = a.usage.peek(UsageStore.SELF);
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
            long selfLeft = a.usage.remaining(UsageStore.SELF);
            /* green means «you still have room»: an unmeasured number is grey, not green */
            usageCard.addView(kv("فاضل", remainText(selfLeft), selfLeft < 0 ? MUTED : GREEN),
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
        /* a gap on both sides of the label: whichever way the row resolves, the chip cannot
           land on the last letter */
        alTp.setMargins(dpx(10), 0, dpx(10), 0);
        alRow.addView(alT, alTp);
        int unread = a.usage.unreadAlerts();
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        chipLp.setMargins(dpx(10), 0, dpx(10), 0);
        alRow.addView(chip(unread > 0 ? String.valueOf(unread) : "مفيش",
                unread > 0 ? 0xFFF0B429 : MUTED), chipLp);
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
        UsageStore.Quota q = a.usage.peek(key);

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
        long devLeft = q.bytes > 0 ? a.usage.remaining(key) : -1;
        qCard.addView(kv("فاضل", q.bytes > 0 ? remainText(devLeft) : "مفيش",
                        q.bytes > 0 && devLeft >= 0 ? GREEN : MUTED),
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

        final UsageStore.Quota q = a.usage.peek(key);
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

        fieldViews.put(which, in);
        in.addTextChangedListener(new android.text.TextWatcher() {
            public void afterTextChanged(android.text.Editable e) {
                double v = parseNum(e.toString());
                boolean bad = Double.isNaN(v) || v < min || v > max;
                /* minutes, Mbps and device count are whole things; a GB quota takes one decimal.
                   Anything finer is refused and said out loud instead of being rounded away. */
                boolean coarse = false;
                if (!bad && which != 1 && v != Math.rint(v)) coarse = true;
                if (!bad && which == 1 && v * 10 != Math.rint(v * 10)) coarse = true;
                err.setText(coarse ? "مفيش كسور هنا — رقم صحيح" : "من " + range);
                boolean show = bad || coarse;
                err.setVisibility(show ? View.VISIBLE : View.GONE);
                badField.put(which, show);
                if (!show) store(which, v);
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

    /** The invite whose code is on screen, or null. */
    private Invite find(String id) {
        if (id == null || id.isEmpty()) return null;
        for (Invite in : new ArrayList<Invite>(a.usage.invites)) if (id.equals(in.id)) return in;
        return null;
    }

    private static String statusOf(Invite in) {
        if (in.stale) return "من نسخة قديمة";
        if (in.revoked) return "اتلغى";
        if (in.expired()) return "خلص وقته";
        return "شغال";
    }

    private static int statusColor(Invite in) {
        if (in.stale) return MUTED;
        if (in.revoked) return MUTED;
        if (in.expired()) return RED;
        return GREEN;
    }

    /** «عضو البيت · دائم» or «ضيف · فاضل 3 ساعات · 1 جيجا · 10 Mbps». Never «فاضل خلص». */
    private static String limitsLine(Invite in) {
        if (in.stale) return "الإذن ده من نسخة قديمة — مش قادر يتقرأ تاني";
        if (in.isMember()) return "عضو البيت · دائم · بلا كوتة";
        StringBuilder sb = new StringBuilder("ضيف");
        if (in.expired()) sb.append(" · الوقت خلص");
        else sb.append(" · ").append(in.noExpiry ? "بلا حد للوقت" : "فاضل " + leftText(in.secondsLeft()));
        sb.append(" · ").append(in.noQuota ? "بلا كوتة" : ltr(quotaText(in.quotaBytes)));
        if (!in.noSpeed) sb.append(" · ").append(ltr(in.speedMbps + " Mbps"));
        return sb.toString();
    }

    private int activeCount() {
        int n = 0;
        for (Invite in : a.usage.invites) if (in.active()) n++;
        return n;
    }

    /**
     * The invites screen: every invite he has made, what each one is doing now, and one way in to
     * making another. Nothing is revoked from here without a confirmation, and an invite for one
     * guest never touches an invite for another.
     */
    void guest() {
        int keepY = a.pageScroll == null ? 0 : a.pageScroll.getScrollY();
        LinearLayout col = a.body(true);
        add(col, a.header("الأذونات", activeCount() == 0 ? "مفيش إذن شغال" : activeCount() + " شغالين"),
                MATCH_PARENT, WRAP_CONTENT);

        Invite viewing = find(a.viewInviteId);
        if (viewing != null) {
            qrScreen(col, viewing);
        } else if (a.guestForm || a.usage.invites.isEmpty()) {
            form(col);
        } else {
            list(col);
        }
        if (keepY > 0 && a.pageScroll != null) {
            final int y = keepY;
            a.pageScroll.post(new Runnable() { @Override public void run() { a.pageScroll.scrollTo(0, y); } });
        }
    }

    /* ------------------------------------------------------------------ the list */

    private void list(LinearLayout col) {
        TextView intro = muted("كل إذن هنا مستقل: إلغاء واحد مش بيمس إذن تاني. الكود بيفتح التطبيق عند الضيف، "
                + "والتطبيق بيوصله بالواي فاي ويعرّفه فاضل له قد إيه.", 13);
        intro.setPadding(0, dpx(6), 0, 0);
        add(col, intro, MATCH_PARENT, WRAP_CONTENT);

        List<Invite> all = new ArrayList<Invite>(a.usage.invites);
        Collections.sort(all, new Comparator<Invite>() {
            @Override public int compare(Invite x, Invite y) {
                boolean ax = x.active(), ay = y.active();
                if (ax != ay) return ax ? -1 : 1;
                return Long.compare(y.createdAt, x.createdAt);
            }
        });

        add(col, a.sectionRow("الإذونات", String.valueOf(all.size())), MATCH_PARENT, WRAP_CONTENT);
        for (final Invite in : all) add(col, inviteRow(in), MATCH_PARENT, WRAP_CONTENT, dpx(10));

        TextView add = a.bigButton("إذن جديد");
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.guestForm = true;
                a.viewInviteId = "";
                a.showGuest();
            }
        });
        add(col, add, MATCH_PARENT, dpx(48), dpx(20));

        TextView note = muted("اللي معندوش التطبيق مش هيشوف حاجة: الكود بيفتح التطبيق. لو مش عايزه، ادي الباسورد وخلاص.", 11);
        note.setPadding(0, dpx(12), 0, 0);
        add(col, note, MATCH_PARENT, WRAP_CONTENT);

        if (a.usage.unsealed) {
            TextView warn = text(c, "ملف الأذونات على الموبايل ده مش مقفول: مفتاح التشفير مش متاح، فالأذونات محفوظة زي ما هي. "
                    + "هتفضل شغالة، بس متشيلش التطبيق.", 11, RED, false);
            warn.setPadding(0, dpx(10), 0, 0);
            add(col, warn, MATCH_PARENT, WRAP_CONTENT);
        }
    }

    /** One invite: who, what state it is in, and only the actions that make sense for that state. */
    private LinearLayout inviteRow(final Invite in) {
        LinearLayout box = card();
        LinearLayout head = a.hrow();

        LinearLayout txt = new LinearLayout(c);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(c, in.guest == null || in.guest.isEmpty() ? "ضيف" : in.guest, 15, TXT, true);
        /* a long name wraps to two lines instead of vanishing behind an ellipsis */
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        txt.addView(name, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView sub = muted(limitsLine(in), 11);
        sub.setPadding(0, dpx(4), 0, 0);
        txt.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        tlp.weight = 1;
        head.addView(txt, tlp);

        TextView state = chip(statusOf(in), statusColor(in));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        slp.setMargins(dpx(8), 0, 0, 0);
        head.addView(state, slp);
        box.addView(head, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout acts = a.hrow();
        acts.setPadding(0, dpx(12), 0, 0);
        int count = 0;

        if (!in.stale) {
            TextView code = text(c, in.isMember() ? "الكود" : "كود الضيف", 13, ACCENT, true);
            code.setGravity(Gravity.CENTER);
            code.setBackground(roundStroke(0x00FFFFFF, 0xFF2A2545, 12, 1, c));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dpx(44));
            clp.weight = 1;
            code.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.viewInviteId = in.id;
                    a.guestForm = false;
                    a.showGuest();
                }
            });
            acts.addView(code, clp);
            count++;
        }

        if (in.active()) {
            TextView cancel = text(c, "إلغاء", 13, RED, true);
            cancel.setGravity(Gravity.CENTER);
            cancel.setBackground(roundStroke(0x00FFFFFF, 0xFF5A2A32, 12, 1, c));
            LinearLayout.LayoutParams xlp = new LinearLayout.LayoutParams(0, dpx(44));
            xlp.weight = 1;
            if (count > 0) xlp.setMargins(dpx(8), 0, 0, 0);
            cancel.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirmRevoke(in); }
            });
            acts.addView(cancel, xlp);
            count++;
        } else {
            TextView remove = text(c, "شيله من القائمة", 13, MUTED, true);
            remove.setGravity(Gravity.CENTER);
            remove.setBackground(roundStroke(0x00FFFFFF, STROKE, 12, 1, c));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, dpx(44));
            rlp.weight = 1;
            if (count > 0) rlp.setMargins(dpx(8), 0, 0, 0);
            remove.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.usage.invites.remove(in);
                    a.usage.save(c);
                    a.showGuest();
                }
            });
            acts.addView(remove, rlp);
            count++;
        }
        box.addView(acts, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        /* an ended invite is not a dead end: it still says how to cut the device off */
        if (in.expired() && !in.revoked && !in.stale) {
            TextView cut = text(c, "الوقت خلص — اقفل جهازه من الراوتر", 13, ACCENT, true);
            cut.setGravity(Gravity.CENTER);
            cut.setMinHeight(dpx(48));
            cut.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { a.revokeSheet(in); }
            });
            box.addView(cut, new LinearLayout.LayoutParams(MATCH_PARENT, dpx(48)));
        }

        /* tapping the card shows the whole name and everything stored about the invite */
        box.setClickable(true);
        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { details(in); }
        });
        return box;
    }

    /** The full record for one invite: nothing about it is hidden behind a truncated line. */
    private void details(final Invite in) {
        LinearLayout sheet = new LinearLayout(c);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFF171B26, 24, c));
        sheet.setPadding(dpx(18), dpx(16), dpx(18), dpx(18));

        TextView who = text(c, in.guest == null || in.guest.isEmpty() ? "ضيف" : in.guest, 18, TXT, true);
        who.setTextIsSelectable(true);
        add(sheet, who, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout card1 = card();
        card1.addView(kv("الحالة", statusOf(in), statusColor(in)), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        card1.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        card1.addView(kv("النوع", in.isMember() ? "عضو البيت" : "ضيف", TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        card1.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        card1.addView(kv("الوقت", in.noExpiry ? "بلا حد" : (in.expired() ? "خلص" : "فاضل " + leftText(in.secondsLeft())), TXT),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        card1.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        card1.addView(kv("الكوتة", in.noQuota ? "بلا حد" : quotaText(in.quotaBytes), TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        card1.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        card1.addView(kv("أقصى سرعة", in.noSpeed ? "بلا حد" : in.speedMbps + " Mbps", TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        card1.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        card1.addView(kv("الأجهزة", String.valueOf(in.devices), TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        if (in.code != null && !in.code.isEmpty()) {
            card1.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
            card1.addView(kv("الكود السريع", in.code, TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        add(sheet, card1, MATCH_PARENT, WRAP_CONTENT, dpx(14));

        TextView close = a.bigButton("تمام");
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.overlay().setVisibility(View.GONE); }
        });
        add(sheet, close, MATCH_PARENT, dpx(48), dpx(16));

        a.overlay().removeAllViews();
        a.overlay().setVisibility(View.VISIBLE);
        View dim = new View(c);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.overlay().setVisibility(View.GONE); }
        });
        a.overlay().addView(dim, new android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        ScrollView sc = new ScrollView(c);
        sc.addView(sheet, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        a.placeSheet(sc, 0, 40);
    }

    /** Nothing is revoked without this: the guest keeps the Wi-Fi password after the invite ends. */
    private void confirmRevoke(final Invite in) {
        LinearLayout sheet = new LinearLayout(c);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFF171B26, 24, c));
        sheet.setPadding(dpx(18), dpx(18), dpx(18), dpx(18));

        add(sheet, text(c, "تلغي إذن " + in.guest + "؟", 18, TXT, true), MATCH_PARENT, WRAP_CONTENT);
        TextView sub = muted("باسورد الواي فاي هيفضل معاه بعد الإلغاء، عشان كده بعد الإلغاء بنسألك تحظر جهازه من الراوتر. "
                + "الإذونات التانية مش هتتأثر.", 13);
        sub.setPadding(0, dpx(8), 0, 0);
        add(sheet, sub, MATCH_PARENT, WRAP_CONTENT);

        TextView yes = text(c, "أيوه، الغيه", 15, RED, true);
        yes.setGravity(Gravity.CENTER);
        yes.setBackground(roundStroke(0x00FFFFFF, 0xFF5A2A32, 14, 1, c));
        yes.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.overlay().setVisibility(View.GONE);
                a.revokeInvite(in);
            }
        });
        add(sheet, yes, MATCH_PARENT, dpx(48), dpx(18));

        TextView no = text(c, "لأ، سيبه", 13, MUTED, true);
        no.setGravity(Gravity.CENTER);
        no.setPadding(0, dpx(14), 0, 0);
        no.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.overlay().setVisibility(View.GONE); }
        });
        add(sheet, no, MATCH_PARENT, dpx(44));

        a.overlay().removeAllViews();
        a.overlay().setVisibility(View.VISIBLE);
        View dim = new View(c);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.overlay().setVisibility(View.GONE); }
        });
        a.overlay().addView(dim, new android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        a.placeSheetWrap(sheet, 12, 120);
    }

    /* ------------------------------------------------------------------ one invite's code */

    private void qrScreen(LinearLayout col, final Invite in) {
        TextView back = text(c, "‹ كل الأذونات", 13, ACCENT, true);
        back.setPadding(0, dpx(4), 0, dpx(8));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.viewInviteId = "";
                a.showGuest();
            }
        });
        add(col, back, WRAP_CONTENT, WRAP_CONTENT);

        if (in.stale) {
            LinearLayout box = card();
            box.addView(text(c, "الإذن ده من نسخة قديمة من التطبيق", 15, TXT, true),
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView m = muted("الكود اللي اتخزن معاه مش بيتقرأ في النسخة دي، فمش ممكن يتعرض ولا يتلغى من هنا. "
                    + "اعمل إذن جديد للضيف ده، وشيل القديم من القائمة.", 13);
            m.setPadding(0, dpx(8), 0, 0);
            box.addView(m, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            add(col, box, MATCH_PARENT, WRAP_CONTENT, dpx(12));
            return;
        }
        qrCard(col, in);
        if (!in.noExpiry) {
            /* the card's countdown has to move, and the actions have to stop when the time is up */
            col.postDelayed(new Runnable() {
                @Override public void run() {
                    if (!in.id.equals(a.viewInviteId)) return;
                    a.showGuest();
                }
            }, 30000);
        }
    }

    /* ------------------------------------------------------------------ the new-invite form */

    private void form(LinearLayout col) {
        if (!a.usage.invites.isEmpty()) {
            TextView back = text(c, "‹ كل الأذونات", 13, ACCENT, true);
            back.setPadding(0, dpx(4), 0, dpx(8));
            back.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    a.guestForm = false;
                    a.showGuest();
                }
            });
            add(col, back, WRAP_CONTENT, WRAP_CONTENT);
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
                    if (key.equals(a.inviteRole)) return;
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
        /* the name survives every chip and every switch of role: it is written back as it is typed */
        nameF.addTextChangedListener(new android.text.TextWatcher() {
            public void afterTextChanged(android.text.Editable e) { a.guestName = e.toString(); }
            public void beforeTextChanged(CharSequence s2, int x, int y, int z) { }
            public void onTextChanged(CharSequence s2, int x, int y, int z) { }
        });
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
                a.guestForm = false;
                a.viewInviteId = in.id;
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

    /* ------------------------------------------------------------------ the dimension chips */

    /**
     * A strip of choices for one dimension. «بلا حد» leads it; tapping a number also says «there is a
     * limit here». A tap rewrites the field and the chips in place, so a half-typed name stays, the
     * keyboard stays up and the page does not jump back to the top.
     */
    private LinearLayout chips(String[] labels, long[] values, long[] state, final int which) {
        final boolean unlimitedChoice = which == 0 || which == 1 || which == 2;
        LinearLayout strip = a.hrow();
        final List<TextView> views = new ArrayList<TextView>();
        final TextView noLimit;
        if (unlimitedChoice) {
            noLimit = text(c, "بلا حد", 13, MUTED, true);
            noLimit.setGravity(Gravity.CENTER);
            noLimit.setBackground(roundStroke(0x00FFFFFF, STROKE, 10, 1, c));
            noLimit.setPadding(dpx(8), 0, dpx(8), 0);
            noLimit.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    /* this one changes the shape of the row (field or note), so it re-renders */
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
            ch.setPadding(dpx(3), 0, dpx(3), 0);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dpx(40));
            p.weight = 1;
            p.setMargins(dpx(4), 0, 0, 0);
            ch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) {
                    /* picking a number is also picking "there is a limit here" */
                    if (which == 0) { a.guestNoExpiry = false; a.guestMinutes = v; }
                    else if (which == 1) { a.guestNoQuota = false; a.guestQuota = v; }
                    else if (which == 2) { a.guestNoSpeed = false; a.guestSpeed = v; }
                    else a.guestDevices = (int) v;
                    android.widget.EditText f = fieldViews.get(which);
                    if (f != null) {
                        f.setText(which == 1 ? numText(v) : String.valueOf(v));
                        f.setSelection(f.getText().length());
                    }
                    refreshChips();
                }
            });
            views.add(ch);
            strip.addView(ch, p);
        }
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

    /* ------------------------------------------------------------------ the owner's QR card */

    private void qrCard(LinearLayout col, final Invite in) {
        LinearLayout cardBox = card();
        cardBox.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView who = text(c, in.guest == null || in.guest.isEmpty() ? "ضيف" : in.guest, 18, TXT, true);
        who.setGravity(Gravity.CENTER);
        who.setMaxLines(3);
        cardBox.addView(who, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView sub = muted(in.isMember() ? "امسح الكود بكاميرا العضو" : "امسح الكود بكاميرا الضيف", 11);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dpx(4), 0, dpx(12));
        cardBox.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        /* pixel-exact: the bitmap is sized to whole modules and shown at its own size, so the
           modules never get resampled into grey edges that stop a camera reading them */
        if (!in.token.startsWith(Invite.PREFIX)) in.token = Invite.PREFIX + in.longCode(a);
        Bitmap qb = qrBitmap(in.token, dpx(260));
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
            codeBox.setMaxLines(4);
            codeBox.setEllipsize(android.text.TextUtils.TruncateAt.END);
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
        }

        if (in.code != null && !in.code.isEmpty()) {
            TextView quick = muted("كود سريع على الموبايل ده بس: " + in.code, 11);
            quick.setGravity(Gravity.CENTER);
            quick.setPadding(0, dpx(10), 0, 0);
            cardBox.addView(quick, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }

        /* the state, said plainly: «بلا حد» and «دائم» are not a countdown and not a zero */
        LinearLayout ttl = a.hrow();
        ttl.setGravity(Gravity.CENTER);
        ttl.setPadding(0, dpx(12), 0, 0);
        String timeText;
        int timeColor;
        if (in.isMember()) { timeText = "دائم"; timeColor = GREEN; }
        else if (in.noExpiry) { timeText = "بلا حد للوقت"; timeColor = GREEN; }
        else if (in.expired()) { timeText = "خلص الوقت"; timeColor = RED; }
        else { timeText = "فاضل " + leftText(in.secondsLeft()); timeColor = GREEN; }
        ttl.addView(chip(timeText, timeColor), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        chp.setMargins(dpx(8), 0, 0, 0);
        ttl.addView(chip(in.noQuota ? "بلا كوتة" : ltr(quotaText(in.quotaBytes)), ACCENT), chp);
        cardBox.addView(ttl, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, cardBox, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        LinearLayout info = card();
        info.addView(kv("الواي فاي", in.ssid, TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        /* hidden by default: this screen is the one he shows people and screenshots, and the row
           used to print the Wi-Fi password in the clear */
        final TextView passVal = text(c, "••••••••", 15, MUTED, true);
        passVal.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout passRow = a.hrow();
        passRow.setPadding(0, dpx(8), 0, dpx(8));
        passRow.addView(text(c, "الباسورد", 13, MUTED, false), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        Space passSp = new Space(c);
        LinearLayout.LayoutParams passLp = new LinearLayout.LayoutParams(0, 1);
        passLp.weight = 1;
        passRow.addView(passSp, passLp);
        passRow.addView(passVal, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        passRow.setClickable(true);
        passRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean hidden = passVal.getText().toString().startsWith("•");
                passVal.setText(hidden ? in.psk : "••••••••");
                passVal.setTextColor(hidden ? TXT : MUTED);
            }
        });
        info.addView(passRow, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("أقصى سرعة", in.noSpeed ? "بلا حد" : in.speedMbps + " Mbps", MUTED),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("الأجهزة", String.valueOf(in.devices), MUTED), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("التوقيع", in.signed ? "الكود متعدلش بعد ما اتكتب" : "مش متحقق", in.signed ? GREEN : RED),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, info, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        TextView revoke = text(c, "إلغاء الإذن", 15, RED, true);
        revoke.setGravity(Gravity.CENTER);
        revoke.setBackground(roundStroke(0x00FFFFFF, 0xFF5A2A32, 14, 1, c));
        revoke.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmRevoke(in); }
        });
        add(col, revoke, MATCH_PARENT, dpx(48), dpx(16));

        TextView note = muted("الباسورد هيفضل مع الضيف بعد الإذن، عشان كده الإلغاء بيسألك تحظر جهازه من الراوتر.", 11);
        note.setPadding(0, dpx(10), 0, 0);
        add(col, note, MATCH_PARENT, WRAP_CONTENT);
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

    /**
     * What a guest sees. Two things this screen has to be honest about: what the code proves (it
     * carries a tag over the network's own password, so an edit by anyone who does not know that
     * password shows up) and what it cannot prove (who wrote it: without a server there is no
     * authority to compare against). So it names the network before the password is used, and it
     * stops offering the network the moment the invite's time is up, even while the screen is open.
     */
    void inviteView(final Invite in) {
        LinearLayout col = a.body(true);
        add(col, a.header(in.isMember() ? "عضو البيت" : "إذن ضيف", null), MATCH_PARENT, WRAP_CONTENT);

        LinearLayout cardBox = card();
        cardBox.addView(text(c, "أهلًا " + in.guest, 18, TXT, true), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView sub = muted((in.isMember() ? "عضو في " : "الإذن من ") + (in.ssid.isEmpty() ? "البيت" : in.ssid), 13);
        sub.setPadding(0, dpx(6), 0, 0);
        cardBox.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, cardBox, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        /* what the tag proves, and what it does not */
        LinearLayout trust = card();
        trust.addView(text(c, in.signed ? "الكود متعدلش بعد ما اتكتب" : "الكود مش متحقق — متستعملوش",
                15, in.signed ? GREEN : RED, true), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView t1 = text(c, in.signed
                ? "جوه الكود توقيع محسوب على باسورد الشبكة اللي جواه. ده معناه إن محدش غيّر فيه حاجة من غير ما يعرف الباسورد. "
                  + "مش معناه إن الباسورد نفسه اتأكد على الراوتر — التطبيق مش بيسأل الراوتر عن الباسورد."
                : "التوقيع مش مطابق، يعني الكود اتغيّر بعد ما اتكتب. متستعملش الباسورد اللي جواه.", 13, TXT, false);
        t1.setPadding(0, dpx(6), 0, 0);
        trust.addView(t1, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView t2 = muted("اللي مش بنقدر نتأكد منه: مين اللي كتبه. مفيش سيرفر يشهد بكده، فأي حد بيعرف باسورد الشبكة يقدر يعمل كود. "
                + "عشان كده التطبيق بيقولك اسم الشبكة اللي هتوصلها قبل ما يستعمل الباسورد.", 11);
        t2.setPadding(0, dpx(8), 0, 0);
        trust.addView(t2, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(col, trust, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        LinearLayout info = card();
        if (in.noExpiry) {
            info.addView(kv("المدة", in.isMember() ? "دائم" : "بلا حد — لحد ما يتلغى", GREEN),
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        } else {
            info.addView(kv("فاضل من الوقت", in.expired() ? "خلص" : leftText(in.secondsLeft()),
                    in.expired() ? RED : GREEN),
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("الكوتة", in.noQuota ? "بلا حد" : quotaText(in.quotaBytes), TXT),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("أقصى سرعة", in.noSpeed ? "بلا حد" : in.speedMbps + " Mbps", TXT),
                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(a.divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(kv("الشبكة", in.ssid, TXT), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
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
            LinearLayout done = card();
            done.addView(text(c, "الإذن خلص", 15, RED, true), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView m = muted("الوقت خلص، فالتطبيق مش هيعرض الوصول للشبكة. لو محتاج تدخل تاني، اطلب إذن جديد من صاحب البيت.", 13);
            m.setPadding(0, dpx(6), 0, 0);
            done.addView(m, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            add(col, done, MATCH_PARENT, WRAP_CONTENT, dpx(16));
            return;
        }

        if (!in.signed) {
            TextView bad = text(c, "مش هعرض الباسورد لكود مش متحقق", 15, RED, true);
            bad.setGravity(Gravity.CENTER);
            add(col, bad, MATCH_PARENT, WRAP_CONTENT, dpx(20));
            return;
        }

        TextView join = a.bigButton("اتصل بالشبكة · " + in.ssid);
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

        /* while this screen is open the countdown keeps moving, and at zero the access goes away */
        if (!in.noExpiry) {
            col.postDelayed(new Runnable() {
                @Override public void run() {
                    if (a.isFinishing()) return;
                    a.showInvite(in);
                }
            }, 15000);
        }
    }
}
