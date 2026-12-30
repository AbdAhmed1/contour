package com.contour.router;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.app.AppOpsManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static com.contour.router.Ui.*;

public class MainActivity extends Activity {

    private final RouterClient router = new RouterClient();
    private final Handler ui = new Handler(Looper.getMainLooper());

    private FrameLayout root, content;
    FrameLayout overlay;
    private LinearLayout nav;
    private int navInset = 0;
    private int tab = 0;
    private boolean connected = false, busy = false;
    /** Developer mode: technical readouts appear inline in the screens they belong to. Off by default. */
    private boolean devMode = false;

    private String modelName = "VN020-F3";
    String ssid = "", psk = "", hiddenSsid = "0";
    private String beaconType = "11i", wpaAuth = "PSKAuthentication", wpaEnc = "AESEncryption";
    private String wlanStack = "0,0,0,0,0,0";
    private boolean wlanLoaded = false;

    private long rxBytes = -1, txBytes = -1;
    private long prevRx = -1, prevTx = -1, prevTs = 0;
    private boolean statEnabled = false;
    private int statInterval = 10;
    private boolean statRead = false;
    private boolean trafficOk = false;
    private boolean trafficProbed = false;
    private boolean dslOk = false;
    private String dslStatus = "";
    private String dslMod = "";
    private long dslDown = 0, dslUp = 0, dslDownMax = 0, dslUpMax = 0;
    private double downMbps = 0, upMbps = 0;
    private final List<Float> history = new ArrayList<Float>();
    private final List<Float> historyUp = new ArrayList<Float>();
    private long uptimeSec = -1;

    /* Replaced whole, never edited in place: a background thread builds the next version while the
       UI thread reads the current one, so a reader can never see a half-filled list. */
    volatile List<Host> hosts = new ArrayList<Host>();
    private volatile List<Host> blocked = new ArrayList<Host>();
    volatile Map<String, int[]> limits = new HashMap<String, int[]>();
    private final Object dataLock = new Object();
    /* One live poll per screen: re-entering a tab cancels the old one instead of stacking a second. */
    private Runnable devicesLoop, usageLoop;
    private String filter = "";
    /* how many fixed children the devices screen puts above the live list */
    private int devicesBase = 4;
    private SharedPreferences prefs;
    /* v57: usage, quotas and invites live on this phone only. */
    UsageStore usage;
    boolean usageAccess = false;
    String guestName = "ضيف";
    long guestMinutes = 60, guestQuota = 1073741824L, guestSpeed = 0;
    int guestDevices = 1;
    String inviteRole = "guest";
    boolean guestNoExpiry = false, guestNoQuota = false, guestNoSpeed = true;
    /* which of the three invite screens is up: the list, one invite's code, or the new-invite form */
    boolean guestForm = false;
    String viewInviteId = "";
    ScrollView pageScroll;
    private LinearLayout devicesCol;
    private TextView devCountLabel;
    private String devCount = "", devStamp = "";
    private TextView matrixView;
    /** The diagnostic trace is opt-in: the default text he shares carries no session detail. */
    private boolean diagTrace = false;
    private String lastDiag = "";

    static class Host {
        String name = "", ip = "", mac = "", stack = "0,0,0,0,0,0";
        int type = 1;
        boolean active = true;
        String ruleStack = "", hostStack = "";
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        /* a light page needs dark system icons, or the clock and the nav bar vanish into it */
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        prefs = getSharedPreferences("contour", MODE_PRIVATE);
        Pins.init(this);
        devMode = prefs.getBoolean("dev", false);
        usage = UsageStore.load(this);
        usageAccess = hasUsageAccess();

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        setContentView(root);

        content = new FrameLayout(this);
        content.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.addView(content, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        overlay = new FrameLayout(this);
        overlay.setVisibility(View.GONE);
        root.addView(overlay, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER_VERTICAL);
        nav.setBackgroundColor(0xFFFFFFFF);
        nav.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        nav.setPadding(dpx(4), dpx(8), dpx(4), dpx(8));
        nav.setVisibility(View.GONE);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(MATCH_PARENT, dpx(68));
        np.gravity = Gravity.BOTTOM;
        root.addView(nav, np);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int b = in.getSystemWindowInsetBottom();
                if (b != navInset) {
                    navInset = b;
                    nav.setPadding(dpx(4), dpx(6), dpx(4), dpx(6) + navInset);
                    FrameLayout.LayoutParams nlp = (FrameLayout.LayoutParams) nav.getLayoutParams();
                    nlp.height = dpx(68) + navInset;
                    nav.setLayoutParams(nlp);
                    setNavVisible(nav.getVisibility() == View.VISIBLE);
                }
                return in;
            }
        });

        rebuildNav();
        try {
            showConnect();
            ui.post(new Runnable() {
                @Override public void run() { handleInviteIntent(getIntent()); }
            });
        } catch (Throwable t) {
            TextView err = text(this, "خطأ في البناء: " + t, 13, RED, false);
            err.setPadding(dpx(16), dpx(40), dpx(16), dpx(16));
            content.removeAllViews();
            content.addView(err);
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        final RouterClient r = router;
        new Thread(new Runnable() {
            @Override public void run() { try { r.logout(); } catch (Throwable ignored) { } }
        }).start();
    }

    int dpx(float v) { return dp(this, v); }

    /* ------------------------------------------------------------------ layout helpers */

    LinearLayout hrow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    void add(LinearLayout p, View v, int w, int h) { add(p, v, w, h, 0); }

    void add(LinearLayout p, View v, int w, int h, int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.topMargin = topMargin;
        p.addView(v, lp);
    }

    LinearLayout body(boolean scroll) {
        content.removeAllViews();
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        body.setGravity(Gravity.TOP);
        int navH = (nav != null && nav.getVisibility() == View.VISIBLE) ? dpx(68) : 0;
        body.setPadding(dpx(16), dpx(24), dpx(16), dpx(20) + navInset + (scroll ? navH : 0));
        if (scroll) {
            ScrollView sv = new ScrollView(this);
            sv.setFillViewport(false);
            sv.addView(body, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            content.addView(sv, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
            pageScroll = sv;
        } else {
            pageScroll = null;
            content.addView(body, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }
        return body;
    }

    LinearLayout header(String t, String count) {
        LinearLayout r = hrow();
        TextView title = text(this, t, 24, TXT, true);
        add(r, title, WRAP_CONTENT, WRAP_CONTENT);
        if (count != null) {
            TextView b = text(this, count, 13, MUTED, false);
            b.setGravity(Gravity.CENTER);
            b.setBackground(roundStroke(0xFFF0F1F4, STROKE, 9, 1, this));
            b.setMinWidth(dpx(26));
            b.setPadding(dpx(8), dpx(4), dpx(8), dpx(4));
            add(r, b, WRAP_CONTENT, WRAP_CONTENT, 0);
            ((LinearLayout.LayoutParams) b.getLayoutParams()).setMargins(0, 0, dpx(10), 0);
        }
        Space sp = new Space(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1);
        slp.weight = 1;
        r.addView(sp, slp);
        return r;
    }

    LinearLayout sectionRow(String label, String count) {
        LinearLayout r = hrow();
        r.setPadding(0, dpx(16), 0, dpx(8));
        add(r, text(this, label, 13, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        TextView b = text(this, count, 13, MUTED, false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(roundStroke(0xFFF0F1F4, STROKE, 9, 1, this));
        b.setMinWidth(dpx(26));
        b.setPadding(dpx(8), dpx(4), dpx(8), dpx(4));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        blp.setMargins(0, 0, dpx(10), 0);
        r.addView(b, blp);
        Space sp = new Space(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1);
        slp.weight = 1;
        r.addView(sp, slp);
        return r;
    }

    LinearLayout cardBox() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundStroke(CARD, CARD_STROKE, 18, 1, this));
        c.setPadding(dpx(16), dpx(4), dpx(16), dpx(4));
        return c;
    }

    EditText field(String value, boolean password) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextSize(15);
        e.setTextColor(TXT);
        e.setHintTextColor(MUTED);
        e.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, this));
        e.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        e.setSingleLine(true);
        e.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        e.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    TextView bigButton(String s) {
        TextView b = text(this, s, 15, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF0E7A46, 0xFF0B6539});
        g.setCornerRadius(dpx(16));
        b.setBackground(g);
        b.setPadding(0, dpx(16), 0, dpx(16));
        return b;
    }

    LinearLayout circleButton(int icon, int color) {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER);
        b.setBackground(circle(0xFFF3F4F7, this));
        b.addView(new Icon(this, icon, color, 17), new LinearLayout.LayoutParams(dpx(17), dpx(17)));
        return b;
    }

    /** Round-cornered action with a big legible icon and a one-word caption under it. */
            void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    /* ------------------------------------------------------------------ nav */

    private void rebuildNav() {
        nav.removeAllViews();
        String[] labels = {"الرئيسية", "الاستهلاك", "الأجهزة", "الإعدادات"};
        int[] icons = {Icon.HOME, Icon.CHART, Icon.PHONE, Icon.SUN};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            int color = i == tab ? ACCENT : MUTED;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.addView(new Icon(this, icons[i], color, 22), new LinearLayout.LayoutParams(dpx(22), dpx(22)));
            TextView tv = text(this, labels[i], 11, color, false);
            tv.setPadding(0, dpx(4), 0, 0);
            item.addView(tv, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { goTab(idx); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
            lp.weight = 1;
            nav.addView(item, lp);
        }
    }

    private void goTab(int idx) {
        if (!connected) { showConnect(); return; }
        if (devicesLoop != null) ui.removeCallbacks(devicesLoop);
        if (usageLoop != null) ui.removeCallbacks(usageLoop);
        tab = idx;
        rebuildNav();
        switch (idx) {
            case 0: showOwnerDashboard(); break;
            case 1: showUsage(); break;
            case 2: showDevices(); break;
            default: showSettings(); break;
        }
    }

    /** Marks which tab the page belongs to, so the bar can never disagree with the page. */
    void markTab(int idx) {
        tab = idx;
        rebuildNav();
    }

    /**
     * The router dropped the session: stop pretending the screen is fine, say so, and put the login
     * screen back up with the saved password filled in.
     */
    private void sessionExpired() {
        if (!router.isSessionLost()) return;
        router.clearSessionLost();
        connected = false;
        toast("الجلسة انتهت مع الراوتر — دخل تاني");
        showConnect();
    }

    /** Called from a background task that failed: turn a dropped session into the login screen. */
    private void sessionLostFromBg() {
        if (!router.isSessionLost()) return;
        ui.post(new Runnable() { @Override public void run() { sessionExpired(); } });
    }

    /** Error text for a failed task, with the session case handled instead of shown raw. */
    private String failMsg(Throwable e) {
        if (router.isSessionLost()) {
            sessionLostFromBg();
            return "الجلسة انتهت — محتاج تدخل تاني";
        }
        return e.getMessage();
    }

    /** The stack of the first row whose attribute equals want, or null: used to confirm a write landed. */
    private String findStack(String oid, String attr, String want) throws Exception {
        for (Map<String, String> r : router.list(oid, attr)) {
            if (want.equals(val(r, attr))) return val(r, "__stack");
        }
        return null;
    }

    /** True when a row with this stack still exists, asked through an attribute the OID always has. */
    private boolean stackExists(String oid, String attr, String stack) throws Exception {
        for (Map<String, String> r : router.list(oid, attr)) {
            if (stack.equals(val(r, "__stack"))) return true;
        }
        return false;
    }

    void setNavVisible(boolean v) {
        nav.setVisibility(v ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
        p.bottomMargin = v ? dpx(68) + navInset : 0;
        content.setLayoutParams(p);
    }

    /* ------------------------------------------------------------------ connect */

    private void showConnect() {
        connected = false;
        setNavVisible(false);
        LinearLayout col = body(true);
        col.setPadding(dpx(20), dpx(24), dpx(20), dpx(24) + navInset);

        add(col, header("الاتصال", null), MATCH_PARENT, WRAP_CONTENT);

        LinearLayout stRow = hrow();
        stRow.setPadding(0, dpx(10), 0, 0);
        TextView stChip = text(this, "غير متصل", 13, RED, true);
        stChip.setGravity(Gravity.CENTER);
        stChip.setBackground(roundStroke(0x00FFFFFF, 0xFFF0C9CB, 10, 1, this));
        stChip.setPadding(dpx(12), dpx(4), dpx(12), dpx(4));
        stRow.addView(stChip, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        stRow.addView(text(this, "  مفيش جلسة لحد ما تدوس اتصال", 11f, MUTED, false),
                new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        Space stSp = new Space(this);
        LinearLayout.LayoutParams stSplp = new LinearLayout.LayoutParams(0, 1);
        stSplp.weight = 1;
        stRow.addView(stSp, stSplp);
        TextView devBtn = text(this, devMode ? "مطور · مفعل" : "مطور", 11,
                devMode ? ACCENT : MUTED, true);
        devBtn.setGravity(Gravity.CENTER);
        devBtn.setMinHeight(dpx(48));
        devBtn.setMinWidth(dpx(48));
        devBtn.setPadding(dpx(12), dpx(12), dpx(12), dpx(12));
        devBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                devMode = !devMode;
                prefs.edit().putBoolean("dev", devMode).apply();
                showConnect();
            }
        });
        stRow.addView(devBtn, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        add(col, stRow, MATCH_PARENT, WRAP_CONTENT);

        /* a guest with an invite does not need the router login: the code opens their own view */
        LinearLayout scanBtn = hrow();
        scanBtn.setGravity(Gravity.CENTER);
        scanBtn.setBackground(roundStroke(0x00FFFFFF, 0xFFCFE3D6, 16, 1, this));
        scanBtn.addView(new Icon(this, Icon.QR, ACCENT, 18), new LinearLayout.LayoutParams(dpx(18), dpx(18)));
        TextView scanLbl = text(this, "امسح كود دعوة", 15, ACCENT, true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        slp.setMargins(dpx(8), 0, 0, 0);
        scanBtn.addView(scanLbl, slp);
        scanBtn.setClickable(true);
        scanBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { inviteWaysIn(); }
        });
        add(col, scanBtn, MATCH_PARENT, dpx(48), dpx(12));

        TextView scanHint = text(this, "معاك كود من صاحب البيت؟ امسحه وادخل على طول من غير باسورد الراوتر.", 11, MUTED, false);
        scanHint.setGravity(Gravity.CENTER);
        scanHint.setPadding(0, dpx(8), 0, 0);
        add(col, scanHint, MATCH_PARENT, WRAP_CONTENT);

        if (devMode) {
            matrixView = text(this, "TLS 1.0 + AES128-CBC-SHA", 11, 0xFF9AA4BA, false);
            matrixView.setTypeface(android.graphics.Typeface.MONOSPACE);
            matrixView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            matrixView.setGravity(Gravity.LEFT);
            matrixView.setTextIsSelectable(true);
            matrixView.setPadding(dpx(12), dpx(8), dpx(12), dpx(8));
            matrixView.setBackground(round(0xFFEDEFF2, 10, this));
            add(col, matrixView, MATCH_PARENT, WRAP_CONTENT, dpx(8));

            TextView shareBtn = text(this, "مشاركة النتيجة", 13, ACCENT, true);
            shareBtn.setGravity(Gravity.CENTER);
            shareBtn.setBackground(roundStroke(CARD, CARD_STROKE, 12, 1, this));
            shareBtn.setPadding(0, dpx(10), 0, dpx(10));
            shareBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { shareResult(); }
            });
            add(col, shareBtn, MATCH_PARENT, WRAP_CONTENT, dpx(8));
        }

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(0, dpx(28), 0, dpx(18));

        FrameLayout circle = new FrameLayout(this);
        GradientDrawable outer = new GradientDrawable();
        outer.setShape(GradientDrawable.OVAL);
        outer.setColor(0xFFEDEFF2);
        outer.setStroke(dpx(1), 0xFFCFE3D6);
        circle.setBackground(outer);
        Icon ri = new Icon(this, Icon.ROUTER, ACCENT, 48);
        FrameLayout.LayoutParams rip = new FrameLayout.LayoutParams(dpx(48), dpx(48));
        rip.gravity = Gravity.CENTER;
        circle.addView(ri, rip);
        add(hero, circle, dpx(128), dpx(128));

        if (devMode) {
            TextView mn = text(this, "TP-Link " + modelName, 13, MUTED, false);
            mn.setPadding(0, dpx(16), 0, 0);
            add(hero, mn, WRAP_CONTENT, WRAP_CONTENT);
        }
        add(col, hero, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        LinearLayout card = cardBox();
        final EditText nameField = field(prefs.getString("user", "admin"), false);
        final EditText ipField = field(prefs.getString("ip", "192.168.1.1"), false);
        /* The saved password stays in the Keystore and is used when this field is left empty: it is
           never written into a text field, where the eye button could put it on screen. */
        final EditText pwdField = field("", true);
        pwdField.setHint(CredentialStore.has(this) ? "الباسورد المحفوظ" : "باسورد الراوتر");
        fieldRow(card, "اسم المستخدم", nameField, false);
        fieldRow(card, "IP الراوتر", ipField, false);
        fieldRow(card, "الباسورد", pwdField, true);
        add(col, card, MATCH_PARENT, WRAP_CONTENT, dpx(8));
        if (devMode) {
        final TextView probeBig = bigButton("افحص الراوتر من غير باسورد");
        probeBig.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String ip = ipField.getText().toString().trim();
                if (ip.isEmpty()) ip = "192.168.1.1";
                router.useHost(ip);
                toast("بفحص…");
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String r = router.probeOpen();
                        ui.post(new Runnable() {
                            @Override public void run() { showFilesResult(r); }
                        });
                    }
                }).start();
            }
        });
        add(col, probeBig, MATCH_PARENT, dpx(54), dpx(16));
        }


        final TextView status = text(this, "", 13, GREEN, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dpx(16), 0, dpx(6));
        status.setVisibility(View.GONE);
        add(col, status, MATCH_PARENT, WRAP_CONTENT);

        /* reachable even with no session, which is exactly when a changed certificate traps him:
           the sheet explains both fingerprints and the one action that records the new one */
        TextView certRow = text(this, "شهادة الراوتر", 13, ACCENT, true);
        certRow.setGravity(Gravity.CENTER);
        certRow.setPadding(0, dpx(10), 0, dpx(2));
        certRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String ipNow = ipField.getText().toString().trim();
                if (ipNow.isEmpty()) ipNow = "192.168.1.1";
                router.useHost(ipNow);
                showPinSheet();
            }
        });
        final TextView btn = bigButton("اتصال");
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String ip = ipField.getText().toString().trim();
                String typedPwd = pwdField.getText().toString();
                final String pwd = typedPwd.isEmpty() ? CredentialStore.load(MainActivity.this) : typedPwd;
                String rname = nameField.getText().toString().trim();
                if (rname.isEmpty()) rname = "admin";
                final String user = rname;
                if (ip.isEmpty()) { toast("اكتب IP الراوتر"); return; }
                if (pwd.isEmpty()) { toast("اكتب باسورد الراوتر"); return; }
                if (busy) return;
                long last = prefs.getLong("lastTry", 0L);
                long wait = 60000L - (System.currentTimeMillis() - last);
                if (wait > 0) {
                    toast("استنى " + ((wait + 999) / 1000) + " ثانية قبل محاولة تانية");
                    return;
                }
                busy = true;
                prefs.edit().putLong("lastTry", System.currentTimeMillis()).apply();
                btn.setText("بجرب...");
                status.setVisibility(View.GONE);
                new Thread(new Runnable() {
                    @Override public void run() {
                        RouterClient.bindToWifi(MainActivity.this);
                        final boolean ok = router.login(ip, user, pwd);
                        final String err = router.getLastError();
                        if (ok) {
                            prefs.edit().putString("ip", ip).putString("user", user).apply();
                            CredentialStore.save(MainActivity.this, pwd);
                            loadAll();
                        }
                        ui.post(new Runnable() {
                            @Override public void run() {
                                busy = false;
                                btn.setText("اتصال");
                                if (ok) {
                                    connected = true;
                                    setNavVisible(true);
                                    goTab(0);
                                } else if (router.isPinChanged()) {
                                    status.setText("شهادة الراوتر اتغيرت — اقرا الرسالة فوق");
                                    status.setTextColor(RED);
                                    status.setVisibility(View.VISIBLE);
                                    pinTrustSheet(ip);
                                } else {
                                    final String msg = err == null || err.isEmpty() ? "مش قادر أدخل" : err;
                                    status.setText(msg);
                                    status.setTextColor(RED);
                                    status.setVisibility(View.VISIBLE);
                                }
                            }
                        });
                    }
                }).start();
            }
        });
        add(col, btn, MATCH_PARENT, dpx(54), dpx(8));
        /* under the button: reachable in the state a changed certificate leaves him in, without
           pushing the primary action off the first screen */
        add(col, certRow, MATCH_PARENT, dpx(44), dpx(4));


        if (devMode) {
        LinearLayout fileRow = hrow();
        TextView dlBtn = text(this, "تنزيل ملفات الراوتر", 13f, ACCENT, true);
        dlBtn.setGravity(Gravity.CENTER);
        dlBtn.setBackground(roundStroke(CARD, CARD_STROKE, 12, 1, this));
        dlBtn.setPadding(0, dpx(12), 0, dpx(12));
        dlBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String ip = ipField.getText().toString().trim();
                if (ip.isEmpty()) ip = "192.168.1.1";
                router.useHost(ip);
                downloadUi();
            }
        });
        LinearLayout.LayoutParams fl1 = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        fl1.weight = 3;
        fileRow.addView(dlBtn, fl1);

        TextView shBtn = text(this, "مشاركة الملفات", 13f, MUTED, true);
        shBtn.setGravity(Gravity.CENTER);
        shBtn.setBackground(roundStroke(CARD, CARD_STROKE, 12, 1, this));
        shBtn.setPadding(0, dpx(12), 0, dpx(12));
        shBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareFiles(); }
        });
        LinearLayout.LayoutParams fl2 = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        fl2.weight = 2;
        fl2.setMargins(dpx(8), 0, 0, 0);
        fileRow.addView(shBtn, fl2);

        add(col, fileRow, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        TextView openProbe = text(this, "الفحص بيقرا بيانات الراوتر من غير أي باسورد", 11f, 0xFF6E7891, false);
        openProbe.setGravity(Gravity.CENTER);
        openProbe.setPadding(0, dpx(12), 0, 0);
        add(col, openProbe, MATCH_PARENT, WRAP_CONTENT);

        TextView diagBtn = text(this, "تشخيص الاتصال", 13f, MUTED, false);
        diagBtn.setGravity(Gravity.CENTER);
        diagBtn.setPadding(0, dpx(16), 0, dpx(6));
        diagBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showDiag(ipField.getText().toString().trim(), null);
            }
        });
        add(col, diagBtn, MATCH_PARENT, WRAP_CONTENT);
        }
    }

    /** Label above its field, field full width: the three connect fields then start on one line. */
    private void fieldRow(LinearLayout card, String label, final EditText f, boolean eye) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dpx(12), 0, dpx(12));
        TextView lab = text(this, label, 13, MUTED, false);
        lab.setGravity(Gravity.RIGHT);
        add(col, lab, MATCH_PARENT, WRAP_CONTENT);
        if (!eye) {
            add(col, f, MATCH_PARENT, WRAP_CONTENT, dpx(8));
            add(card, col, MATCH_PARENT, WRAP_CONTENT);
            return;
        }
        /* the eye sits inside the field, and its tap target is 48dp while the circle stays 34dp */
        LinearLayout wrap = hrow();
        wrap.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, this));
        wrap.setPadding(dpx(4), 0, dpx(4), 0);
        f.setBackground(null);
        f.setPadding(dpx(12), dpx(12), dpx(12), dpx(12));
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        flp.weight = 1;
        wrap.addView(f, flp);
        final boolean[] shown = {false};
        final LinearLayout eyeBtn = circleButton(Icon.EYE, MUTED);
        eyeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                shown[0] = !shown[0];
                f.setInputType(InputType.TYPE_CLASS_TEXT | (shown[0]
                        ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        : InputType.TYPE_TEXT_VARIATION_PASSWORD));
                ((Icon) eyeBtn.getChildAt(0)).setType(shown[0] ? Icon.EYE_OFF : Icon.EYE);
            }
        });
        LinearLayout hit = new LinearLayout(this);
        hit.setGravity(Gravity.CENTER);
        hit.addView(eyeBtn, new LinearLayout.LayoutParams(dpx(34), dpx(34)));
        hit.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { eyeBtn.performClick(); }
        });
        wrap.addView(hit, new LinearLayout.LayoutParams(dpx(48), dpx(48)));
        add(col, wrap, MATCH_PARENT, WRAP_CONTENT, dpx(8));
        add(card, col, MATCH_PARENT, WRAP_CONTENT);
    }

    /* ------------------------------------------------------------------ diag */

    private void showDiag(final String ip, String errMsg) {
        markTab(3);
        LinearLayout page = body(false);
        add(page, header("تشخيص", null), MATCH_PARENT, WRAP_CONTENT);

        TextView note = text(this, "ابعت صورة الشاشة دي. الرسالة: " + (errMsg == null ? "—" : errMsg),
                13, MUTED, false);
        note.setPadding(0, dpx(8), 0, dpx(8));
        add(page, note, MATCH_PARENT, WRAP_CONTENT);

        /* the trace (login steps, data calls) is only in the text when he asks for it: the default
           text is the short one he can paste anywhere. Same row as every other switch in the app. */
        LinearLayout traceCard = cardBox();
        LinearLayout traceRow = hrow();
        traceRow.setPadding(0, dpx(12), 0, dpx(12));
        LinearLayout traceTxt = new LinearLayout(this);
        traceTxt.setOrientation(LinearLayout.VERTICAL);
        traceTxt.addView(text(this, "التتبع الكامل", 15, TXT, false), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        TextView traceSub = text(this, diagTrace ? "التقرير فيه خطوات الدخول والبيانات"
                        : "التقرير من غير خطوات الدخول والبيانات", 11, MUTED, false);
        traceSub.setPadding(0, dpx(4), 0, 0);
        traceTxt.addView(traceSub, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout.LayoutParams traceTxtLp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        traceTxtLp.weight = 1;
        traceRow.addView(traceTxt, traceTxtLp);
        final Toggle traceTg = new Toggle(this, diagTrace);
        View.OnClickListener traceFlip = new View.OnClickListener() {
            @Override public void onClick(View v) {
                diagTrace = !diagTrace;
                traceTg.setChecked(diagTrace);
                showDiag(ip, null);
            }
        };
        traceTg.setOnClickListener(traceFlip);
        traceRow.setOnClickListener(traceFlip);
        traceRow.setClickable(true);
        LinearLayout traceHit = new LinearLayout(this);
        traceHit.setGravity(Gravity.CENTER);
        traceHit.addView(traceTg, new LinearLayout.LayoutParams(dpx(46), dpx(26)));
        traceHit.setOnClickListener(traceFlip);
        traceRow.addView(traceHit, new LinearLayout.LayoutParams(dpx(48), dpx(48)));
        add(traceCard, traceRow, MATCH_PARENT, WRAP_CONTENT);
        add(page, traceCard, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        final TextView tv = text(this, "بجرب…", 11, TXT, false);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        tv.setGravity(Gravity.LEFT);
        tv.setPadding(dpx(12), dpx(12), dpx(12), dpx(12));
        tv.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, this));

        ScrollView sv = new ScrollView(this);
        sv.addView(tv, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH_PARENT, 0);
        slp.weight = 1;
        page.addView(sv, slp);

        final String[] full = {""};

        LinearLayout btns = hrow();
        TextView copy = text(this, "نسخ", 15, TXT, true);
        copy.setGravity(Gravity.CENTER);
        copy.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, this));
        copy.setPadding(0, dpx(12), 0, dpx(12));
        copy.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("contour", full[0]));
                toast("اتنسخ");
            }
        });
        LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        c1.weight = 1;
        btns.addView(copy, c1);

        TextView back = text(this, "رجوع", 15, MUTED, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, this));
        back.setPadding(0, dpx(12), 0, dpx(12));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (connected) goTab(tab);
                else showConnect();
            }
        });
        LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        c2.weight = 1;
        c2.setMargins(dpx(10), 0, 0, 0);
        btns.addView(back, c2);

        add(page, btns, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        new Thread(new Runnable() {
            @Override public void run() {
                RouterClient.bindToWifi(MainActivity.this);
                if (HelloProbe.LAST.isEmpty()) HelloProbe.compact(ip, 443);
                String loginTrace = router.getTrace();
                List<Diag.Probe> probes = Diag.run(ip, gatewayAddress());
                StringBuilder sb = new StringBuilder();
                sb.append(wifiInfo()).append("\n\n");
                if (diagTrace && loginTrace != null && !loginTrace.isEmpty()) {
                    sb.append("=== login trace\n").append(loginTrace).append("\n");
                }
                if (diagTrace) {
                    String dataTrace = router.dataTrace();
                    if (dataTrace != null && !dataTrace.isEmpty()) {
                        sb.append("=== data trace\n").append(dataTrace).append("\n");
                    }
                } else {
                    sb.append("=== التتبع الكامل مقفول (شغّله من فوق لو محتاجه)\n");
                }
                for (Diag.Probe p : probes) {
                    sb.append("=== ").append(p.label).append("\n").append(p.result).append("\n\n");
                }
                full[0] = sb.toString();
                lastDiag = sb.toString();
                final String text = sb.toString();
                ui.post(new Runnable() {
                    @Override public void run() {
                        tv.setText(text);
                        webViewProbe(tv, text, ip);
                    }
                });
            }
        }).start();
    }

        private void shareResult() {
        StringBuilder sb = new StringBuilder();
        if (!lastDiag.isEmpty()) {
            sb.append(lastDiag).append("\n\n");
        } else {
            sb.append(HelloProbe.LAST).append("\n");
            sb.append(wifiInfo()).append("\n");
        }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(android.content.Intent.EXTRA_SUBJECT, "Contour diag");
        i.putExtra(android.content.Intent.EXTRA_TEXT, sb.toString());
        startActivity(android.content.Intent.createChooser(i, "مشاركة النتيجة"));
    }

    private void downloadUi() {
        toast("بنزّل الملفات…");
        new Thread(new Runnable() {
            @Override public void run() {
                java.io.File dir = new java.io.File(getExternalFilesDir(null), "ui");
                final String res = UiFetch.run(router, dir);
                ui.post(new Runnable() {
                    @Override public void run() {
                        showFilesResult(res);
                    }
                });
            }
        }).start();
    }

    private void showFilesResult(String res) {
        LinearLayout page = body(true);
        add(page, header("ملفات الراوتر", null), MATCH_PARENT, WRAP_CONTENT);

        TextView tv = text(this, res, 11, TXT, false);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        tv.setGravity(Gravity.LEFT);
        tv.setPadding(dpx(12), dpx(12), dpx(12), dpx(12));
        tv.setBackground(roundStroke(CARD, CARD_STROKE, 12, 1, this));
        add(page, tv, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        TextView share = bigButton("مشاركة الملفات (zip)");
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareFiles(); }
        });
        add(page, share, MATCH_PARENT, dpx(52), dpx(16));

        TextView back = text(this, "رجوع", 15, MUTED, true);
        back.setGravity(Gravity.CENTER);
        back.setPadding(0, dpx(16), 0, 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (connected) goTab(tab);
                else showConnect();
            }
        });
        add(page, back, MATCH_PARENT, WRAP_CONTENT, dpx(8));
    }

    private void shareFiles() {
        java.io.File zip = new java.io.File(getExternalFilesDir(null), "router-ui.zip");
        if (!zip.exists()) { toast("نزّل الملفات الأول"); return; }
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
        i.setType("application/zip");
        i.putExtra(android.content.Intent.EXTRA_STREAM, FileShareProvider.uriFor(zip));
        i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(android.content.Intent.createChooser(i, "مشاركة الملفات"));
    }

    private String gatewayAddress() {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            return ip4(wm.getDhcpInfo().gateway);
        } catch (Throwable t) {
            return "";
        }
    }

    private void webViewProbe(final TextView tv, final String base, final String ip) {
        final StringBuilder log = new StringBuilder(base);
        try {
            final android.webkit.WebView wv = new android.webkit.WebView(this);
            wv.getSettings().setJavaScriptEnabled(true);
            wv.getSettings().setDomStorageEnabled(true);
            wv.setVisibility(View.INVISIBLE);
            ((ViewGroup) tv.getParent().getParent()).addView(wv, new LinearLayout.LayoutParams(1, 1));
            wv.setWebViewClient(new android.webkit.WebViewClient() {
                private void note(String s2) {
                    log.append(s2);
                    tv.setText(log.toString());
                }
                @Override public void onReceivedSslError(android.webkit.WebView v,
                        android.webkit.SslErrorHandler h, android.net.http.SslError e) {
                    note("\n[WebView] شهادة مرفوضة، قبلناها: " + e.getPrimaryError());
                    h.proceed();
                }
                @Override public void onPageFinished(android.webkit.WebView v, String url) {
                    note("\n[WebView] تم التحميل: " + url + "\nالعنوان: " + v.getTitle());
                }
                @Override public void onReceivedError(android.webkit.WebView v, int code,
                        String desc, String failingUrl) {
                    note("\n[WebView] خطأ " + code + ": " + desc + " @ " + failingUrl);
                }
            });
            wv.loadUrl("http://" + ip + "/");
            ui.postDelayed(new Runnable() {
                @Override public void run() {
                    if (log.indexOf("تم التحميل") < 0 && log.indexOf("خطأ") < 0) {
                        log.append("\n[WebView] مفيش رد خلال 15 ثانية");
                        tv.setText(log.toString());
                    }
                }
            }, 15000);
        } catch (Throwable t) {
            log.append("\n[WebView] فشل التشغيل: " + t);
            tv.setText(log.toString());
        }
    }

    private String wifiInfo() {
        try {
            android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager)
                    getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            android.net.DhcpInfo d = wm.getDhcpInfo();
            /* the SSID names the household network: the diagnostics screen is meant to be shared */
            String ssidNow = wm.getConnectionInfo().getSSID();
            if (ssidNow != null && ssidNow.length() > 3 && !ssidNow.equals("<unknown ssid>")) {
                ssidNow = ssidNow.substring(0, Math.min(3, ssidNow.length())) + "***";
            }
            return "شبكة الموبايل: " + ssidNow
                    + "\nIP: " + ip4(d.ipAddress)
                    + "\nGateway: " + ip4(d.gateway)
                    + "\nDNS: " + ip4(d.dns1);
        } catch (Throwable t) {
            return "wifi info: " + t;
        }
    }

    private static String ip4(int i) {
        return (i & 0xFF) + "." + ((i >> 8) & 0xFF) + "." + ((i >> 16) & 0xFF) + "." + ((i >> 24) & 0xFF);
    }

    /* ------------------------------------------------------------------ data */

    private void loadAll() {
        try { loadHosts(); } catch (Throwable ignored) { }
        try { loadBlocked(); } catch (Throwable ignored) { }
        try { loadWlan(); } catch (Throwable ignored) { }
        try { loadLimits(); } catch (Throwable ignored) { }
        loadUsage();
    }

    private void loadHosts() throws Exception {
        List<Map<String, String>> raw = router.list("LAN_HOST_ENTRY",
                "hostName", "IPAddress", "MACAddress", "active", "X_TP_ConnType");
        List<Host> list = new ArrayList<Host>();
        for (Map<String, String> r : raw) {
            Host h = new Host();
            h.name = val(r, "hostName");
            if (h.name.isEmpty()) h.name = "جهاز";
            h.ip = val(r, "IPAddress");
            h.mac = val(r, "MACAddress");
            h.stack = val(r, "__stack");
            h.active = "1".equals(val(r, "active"));
            try { h.type = val(r, "X_TP_ConnType").isEmpty() ? 1 : Integer.parseInt(val(r, "X_TP_ConnType")); }
            catch (Exception e) { h.type = 1; }
            if (h.mac.isEmpty()) continue;
            list.add(h);
        }
        /* which clients are really on Wi-Fi: the association table, when the firmware answers */
        try {
            java.util.Set<String> wifiMacs = new java.util.HashSet<String>();
            for (Map<String, String> r : router.wifiClients()) {
                String m = val(r, "MACAddress").replace("-", ":").toUpperCase(Locale.US);
                if (!m.isEmpty()) wifiMacs.add(m);
            }
            if (!wifiMacs.isEmpty()) {
                for (Host h : list) {
                    h.type = wifiMacs.contains(h.mac.replace("-", ":").toUpperCase(Locale.US)) ? 1 : 0;
                }
            }
        } catch (Throwable ignored) { }
        hosts = list;
    }

    private void loadBlocked() throws Exception {
        List<Map<String, String>> rules = router.list("RULE", "ruleName", "internalHostRef", "action", "enable");
        List<Map<String, String>> ih = router.list("INTERNAL_HOST", "entryName", "mac", "type", "enable");
        Map<String, Map<String, String>> byName = new HashMap<String, Map<String, String>>();
        for (Map<String, String> r : ih) byName.put(val(r, "entryName"), r);
        List<Host> list = new ArrayList<Host>();
        for (Map<String, String> rule : rules) {
            if (!"1".equals(val(rule, "action"))) continue;
            String ref = val(rule, "internalHostRef");
            Host h = new Host();
            h.name = ref.isEmpty() ? val(rule, "ruleName") : ref;
            h.ruleStack = val(rule, "__stack");
            Map<String, String> src = byName.get(ref);
            if (src != null) { h.mac = val(src, "mac"); h.hostStack = val(src, "__stack"); }
            for (Host d : hosts) {
                if (d.name.equals(ref) || (!h.mac.isEmpty() && d.mac.equalsIgnoreCase(h.mac))) {
                    h.ip = d.ip;
                    if (h.mac.isEmpty()) h.mac = d.mac;
                    break;
                }
            }
            if (h.name.contains("#")) h.name = h.name.substring(0, h.name.indexOf('#'));
            list.add(h);
        }
        blocked = list;
    }

    private void loadWlan() throws Exception {
        List<Map<String, String>> wl = router.list("LAN_WLAN", "Name", "SSID", "X_TP_PreSharedKey",
                "SSIDAdvertisementEnabled", "BeaconType", "WPAAuthenticationMode", "WPAEncryptionModes",
                "IEEE11iAuthenticationMode", "IEEE11iEncryptionModes", "Enable", "X_TP_Band");
        if (wl.isEmpty()) return;
        Map<String, String> w = wl.get(0);
        for (Map<String, String> c : wl) {
            if (!val(c, "SSID").isEmpty()) { w = c; break; }
        }
        wlanStack = val(w, "__stack");
        ssid = val(w, "SSID");
        psk = val(w, "X_TP_PreSharedKey");
        hiddenSsid = "0".equals(val(w, "SSIDAdvertisementEnabled")) ? "1" : "0";
        if (!val(w, "BeaconType").isEmpty()) beaconType = val(w, "BeaconType");
        if (!val(w, "WPAAuthenticationMode").isEmpty()) wpaAuth = val(w, "WPAAuthenticationMode");
        if (!val(w, "WPAEncryptionModes").isEmpty()) wpaEnc = val(w, "WPAEncryptionModes");
        if (!val(w, "IEEE11iEncryptionModes").isEmpty()) wpaEnc = val(w, "IEEE11iEncryptionModes");
        wlanLoaded = true;
    }

    private void loadLimits() throws Exception {
        List<Map<String, String>> rules = router.list("TC_RULE", "startIP", "endIP", "upMaxBW", "downMaxBW", "enable");
        Map<String, int[]> fresh = new HashMap<String, int[]>();
        for (Map<String, String> r : rules) {
            String ip = ipFromNum(val(r, "startIP"));
            int up = Math.round(parseInt(val(r, "upMaxBW")) / 1000f);
            int down = Math.round(parseInt(val(r, "downMaxBW")) / 1000f);
            int en = "1".equals(val(r, "enable")) ? 1 : 0;
            fresh.put(ip, new int[]{up, down, en});
        }
        limits = fresh;
    }

    private void loadUsage() {
        if (!trafficProbed) {
            try {
                Map<String, String> sc = router.get("STAT_CFG", "0,0,0,0,0,0", "enable", "interval");
                statEnabled = "1".equals(val(sc, "enable"));
                int iv = parseInt(val(sc, "interval"));
                if (iv > 0) statInterval = iv;
                statRead = true;
            } catch (Throwable ignored) { }
            probeCounters();
            trafficProbed = true;
        }
        readDsl();
        long now = System.currentTimeMillis();
        if (prevRx >= 0 && rxBytes >= prevRx && now > prevTs && prevTs > 0) {
            double secs = (now - prevTs) / 1000.0;
            downMbps = (rxBytes - prevRx) * 8.0 / secs / 1000000.0;
            upMbps = (txBytes - prevTx) * 8.0 / secs / 1000000.0;
            synchronized (dataLock) {
                history.add(0, (float) downMbps);
                while (history.size() > 18) history.remove(history.size() - 1);
                historyUp.add(0, (float) upMbps);
                while (historyUp.size() > 18) historyUp.remove(historyUp.size() - 1);
            }
        }
        prevRx = rxBytes; prevTx = txBytes; prevTs = now;
        try {
            Map<String, String> info = router.get("IGD_DEV_INFO", "0,0,0,0,0,0", "upTime", "modelName");
            long up = parseLong(val(info, "upTime"));
            if (up > 0) uptimeSec = up;
            String m = val(info, "modelName");
            if (!m.isEmpty() && !m.equals("0")) modelName = m;
        } catch (Throwable ignored) { }
    }

    /** This firmware is built with INCLUDE_STS_INTF=0: it has no interface traffic counters. */
    private void probeCounters() {
        long rx = -1, tx = -1;
        List<String[]> freshIfaces = new ArrayList<String[]>();
        try {
            List<Map<String, String>> st = router.list("IF_STS_ENTRY");
            long wanRx = 0, wanTx = 0, allRx = 0, allTx = 0;
            boolean wanFound = false;
            for (Map<String, String> r : st) {
                String name = val(r, "name");
                if (name.isEmpty()) continue;
                long a = parseLong(val(r, "bytesRx"));
                long b = parseLong(val(r, "bytesTx"));
                freshIfaces.add(new String[]{name, String.valueOf(a), String.valueOf(b)});
                allRx += Math.max(0, a);
                allTx += Math.max(0, b);
                String ln = name.toLowerCase(Locale.US);
                if (ln.contains("ppp") || ln.contains("nas") || ln.startsWith("wan") || ln.contains("vlan")) {
                    wanFound = true;
                    wanRx += Math.max(0, a);
                    wanTx += Math.max(0, b);
                }
            }
            if (wanFound) { rx = wanRx; tx = wanTx; }
            else if (!freshIfaces.isEmpty()) { rx = allRx; tx = allTx; }
        } catch (Throwable ignored) { }
        if (rx <= 0 && tx <= 0) {
            rx = -1; tx = -1;
            String[] oids = {"WAN_PPP_CONN_STATS", "STAT_ENTRY", "WAN_IP_CONN_STATS"};
            for (String oid : oids) {
                try {
                    List<Map<String, String>> st = router.list(oid);
                    long a = 0, b = 0;
                    for (Map<String, String> r : st) {
                        a += Math.max(0, parseLong(val(r, "bytesReceived")));
                        b += Math.max(0, parseLong(val(r, "bytesSent")));
                    }
                    if (a > 0 || b > 0) { rx = a; tx = b; break; }
                } catch (Throwable ignored) { }
            }
        }
        trafficOk = rx >= 0 || tx >= 0;
        rxBytes = rx;
        txBytes = tx;
        prevRx = -1;
        prevTx = -1;
        prevTs = 0;
    }

    private void readDsl() {
        try {
            List<Map<String, String>> cfg = router.list("WAN_DSL_INTF_CFG", "status", "modulationType",
                    "upstreamCurrRate", "downstreamCurrRate", "upstreamMaxRate", "downstreamMaxRate");
            if (cfg.isEmpty()) { dslOk = false; return; }
            Map<String, String> c = cfg.get(0);
            String st = val(c, "status");
            long dn = parseLong(val(c, "downstreamCurrRate"));
            long up = parseLong(val(c, "upstreamCurrRate"));
            if (!st.isEmpty()) dslStatus = st;
            String md = val(c, "modulationType");
            if (!md.isEmpty()) dslMod = md;
            if (dn > 0) dslDown = dn;
            if (up > 0) dslUp = up;
            long dnm = parseLong(val(c, "downstreamMaxRate"));
            long upm = parseLong(val(c, "upstreamMaxRate"));
            if (dnm > 0) dslDownMax = dnm;
            if (upm > 0) dslUpMax = upm;
            dslOk = dslDown > 0 || dslUp > 0;
        } catch (Throwable ignored) { }
    }

    /* ------------------------------------------------------------------ devices */

    private void showDevices() {
        markTab(2);
        final LinearLayout col = body(true);
        add(col, header("الأجهزة", activeCount() + " أجهزة"), MATCH_PARENT, WRAP_CONTENT);

        /* one search field with a clear button inside it, so an empty result is never a dead end.
           The placeholder is its own TextView: an EditText hint is not drawn by every renderer, and
           the field has to say what it is for even when it is empty. */
        LinearLayout search = hrow();
        search.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, this));
        search.setPadding(dpx(6), 0, dpx(14), 0);
        final EditText sf = new EditText(this);
        sf.setHint("دوّر على جهاز بالاسم أو العنوان");
        sf.setText(filter);
        sf.setTextSize(14);
        sf.setTextColor(TXT);
        sf.setHintTextColor(MUTED);
        sf.setBackground(null);
        sf.setSingleLine(true);
        sf.setGravity(Gravity.CENTER_VERTICAL);
        final TextView clear = text(this, "✕", 15, MUTED, true);
        clear.setGravity(Gravity.CENTER);
        clear.setVisibility(filter.isEmpty() ? View.GONE : View.VISIBLE);
        clear.setMinWidth(dpx(48));
        clear.setMinHeight(dpx(48));
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                filter = "";
                sf.setText("");
                fillDevices(col);
            }
        });
        final TextView placeholder = text(this, "دوّر على جهاز بالاسم أو العنوان", 14, MUTED, false);
        placeholder.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        placeholder.setPadding(dpx(12), 0, 0, 0);
        placeholder.setVisibility(filter.isEmpty() ? View.VISIBLE : View.GONE);
        placeholder.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                placeholder.setVisibility(View.GONE);
                sf.requestFocus();
            }
        });
        sf.addTextChangedListener(new TextWatcher() {
            public void afterTextChanged(Editable s) {
                filter = s.toString();
                clear.setVisibility(filter.isEmpty() ? View.GONE : View.VISIBLE);
                placeholder.setVisibility(filter.isEmpty() ? View.VISIBLE : View.GONE);
                fillDevices(col);
            }
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
        });
        LinearLayout.LayoutParams sfp = new LinearLayout.LayoutParams(0, MATCH_PARENT);
        sfp.weight = 1;
        FrameLayout fieldWrap = new FrameLayout(this);
        fieldWrap.addView(sf, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        fieldWrap.addView(placeholder, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        search.addView(fieldWrap, sfp);
        search.addView(clear, new LinearLayout.LayoutParams(dpx(48), dpx(48)));
        search.addView(new Icon(this, Icon.SEARCH, MUTED, 18), new LinearLayout.LayoutParams(dpx(18), dpx(18)));
        add(col, search, MATCH_PARENT, dpx(46), dpx(12));

        /* what the search is showing, and when the list was last read from the router */
        devCountLabel = text(this, "", 11, MUTED, false);
        devCountLabel.setPadding(0, dpx(6), 0, 0);
        add(col, devCountLabel, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout refreshRow = hrow();
        TextView refresh = text(this, "تحديث القائمة", 13, ACCENT, true);
        refresh.setGravity(Gravity.CENTER);
        refresh.setBackground(roundStroke(0x00FFFFFF, 0xFFCFE3D6, 10, 1, this));
        refresh.setPadding(dpx(14), dpx(6), dpx(14), dpx(6));
        refresh.setMinHeight(dpx(48));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshHostsNow(); }
        });
        refreshRow.addView(refresh, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        add(col, refreshRow, MATCH_PARENT, WRAP_CONTENT, dpx(6));

        TextView hint = text(this, "اضغط على اسم أي جهاز لتغييره", 11, MUTED, false);
        hint.setGravity(Gravity.RIGHT);
        add(col, hint, MATCH_PARENT, WRAP_CONTENT, dpx(4));

        LinearLayout blockedRow = hrow();
        blockedRow.setBackground(roundStroke(CARD, CARD_STROKE, 16, 1, this));
        blockedRow.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        blockedRow.addView(new Icon(this, Icon.BAN, RED, 18), new LinearLayout.LayoutParams(dpx(18), dpx(18)));
        TextView bl = text(this, "الأجهزة المحظورة", 15, TXT, true);
        LinearLayout.LayoutParams bllp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        bllp.weight = 1;
        bllp.setMargins(dpx(10), 0, 0, 0);
        blockedRow.addView(bl, bllp);
        TextView blockedCount = text(this, String.valueOf(blocked.size()), 13, MUTED, false);
        blockedCount.setGravity(Gravity.CENTER);
        blockedCount.setBackground(roundStroke(0xFFF0F1F4, STROKE, 9, 1, this));
        blockedCount.setMinWidth(dpx(26));
        blockedCount.setPadding(dpx(8), dpx(4), dpx(8), dpx(4));
        LinearLayout.LayoutParams bclp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        bclp.setMargins(0, 0, dpx(10), 0);
        blockedRow.addView(blockedCount, bclp);
        blockedRow.addView(text(this, "‹", 24, MUTED, false), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        blockedRow.setClickable(true);
        blockedRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showBlock(); }
        });
        add(col, blockedRow, MATCH_PARENT, dpx(48), dpx(10));

        LinearLayout membersCard = cardBox();
        int members = 0;
        for (final Invite in : new ArrayList<Invite>(usage.invites)) {
            if (!in.isMember() || in.revoked) continue;
            members++;
            LinearLayout row = hrow();
            row.setPadding(0, dpx(12), 0, dpx(12));
            LinearLayout txtm = new LinearLayout(this);
            txtm.setOrientation(LinearLayout.VERTICAL);
            txtm.addView(text(this, in.guest, 15, TXT, true), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView tag = text(this, "عضو البيت · دائم", 11, MUTED, false);
            tag.setPadding(0, dpx(4), 0, 0);
            txtm.addView(tag, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            LinearLayout.LayoutParams tmlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
            tmlp.weight = 1;
            row.addView(txtm, tmlp);
            TextView remove = text(this, "شيله", 13, RED, true);
            remove.setPadding(dpx(10), dpx(8), dpx(10), dpx(8));
            remove.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { revokeInvite(in); }
            });
            row.addView(remove, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            add(membersCard, row, MATCH_PARENT, WRAP_CONTENT);
            if (members > 0) add(membersCard, divider(), MATCH_PARENT, 1);
        }
        if (members > 0) {
            add(col, sectionRow("أعضاء البيت", String.valueOf(members)), MATCH_PARENT, WRAP_CONTENT);
            add(col, membersCard, MATCH_PARENT, WRAP_CONTENT, dpx(4));
        }

        devicesBase = col.getChildCount();
        fillDevices(col);

        if (devicesLoop != null) ui.removeCallbacks(devicesLoop);
        devicesLoop = new Runnable() {
            @Override public void run() {
                if (!connected || tab != 2) { devicesLoop = null; return; }
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            loadHosts();
                            loadLimits();
                            ui.post(new Runnable() {
                                @Override public void run() {
                                    markRefreshed();
                                    if (connected && tab == 2) fillDevices(col);
                                }
                            });
                        } catch (Throwable t) { sessionLostFromBg(); }
                    }
                }).start();
                ui.postDelayed(this, 8000);
            }
        };
        ui.postDelayed(devicesLoop, 8000);
    }

    /** Reads the device list on demand, and says when it was read: the 8s poll is not visible. */
    void refreshHostsNow() {
        if (!connected) { toast("محتاج تدخل على الراوتر الأول"); return; }
        toast("بجدد قائمة الأجهزة");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    loadHosts();
                    loadLimits();
                    ui.post(new Runnable() {
                        @Override public void run() {
                            markRefreshed();
                            if (devicesCol != null && connected && tab == 2) fillDevices(devicesCol);
                        }
                    });
                } catch (Throwable t) { sessionLostFromBg(); }
            }
        }).start();
    }

    private void markRefreshed() {
        devStamp = "آخر تحديث "
                + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(new java.util.Date());
        paintDevices();
    }

    private void paintDevices() {
        if (devCountLabel == null) return;
        devCountLabel.setText(devStamp.isEmpty() ? devCount : devCount + " · " + devStamp);
    }

    private void fillDevices(LinearLayout col) {
        devicesCol = col;
        while (col.getChildCount() > devicesBase) col.removeViewAt(col.getChildCount() - 1);
        List<Host> wifi = new ArrayList<Host>();
        List<Host> wire = new ArrayList<Host>();
        int online = 0;
        for (Host h : hosts) {
            if (!h.active) continue;
            online++;
            if (!filter.isEmpty() && !(h.name.toLowerCase().contains(filter.toLowerCase())
                    || h.ip.contains(filter) || h.mac.toLowerCase().contains(filter.toLowerCase()))) continue;
            if (h.type == 0) wire.add(h); else wifi.add(h);
        }
        devCount = filter.isEmpty()
                ? online + " جهاز متصل دلوقتي"
                : "البحث لاقى " + (wifi.size() + wire.size()) + " من " + online;
        paintDevices();
        if (wifi.isEmpty() && wire.isEmpty()) {
            LinearLayout empty = cardBox();
            TextView t = text(this, filter.isEmpty() ? "مفيش أجهزة متصلة" : "مفيش جهاز فيه «" + filter + "»",
                    15, TXT, true);
            t.setGravity(Gravity.CENTER);
            empty.addView(t, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView sub = text(this, filter.isEmpty()
                    ? "لما جهاز يتصل بالواي فاي أو بالسلك هيظهر هنا."
                    : "جرّب جزء من الاسم، أو العنوان، أو الماك.", 11, MUTED, false);
            sub.setGravity(Gravity.CENTER);
            sub.setPadding(0, dpx(6), 0, 0);
            empty.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            if (!filter.isEmpty()) {
                TextView clearAll = text(this, "امسح البحث", 13, ACCENT, true);
                clearAll.setGravity(Gravity.CENTER);
                clearAll.setMinHeight(dpx(48));
                clearAll.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        filter = "";
                        showDevices();
                    }
                });
                empty.addView(clearAll, new LinearLayout.LayoutParams(MATCH_PARENT, dpx(48)));
            }
            add(col, empty, MATCH_PARENT, WRAP_CONTENT, dpx(16));
            return;
        }
        add(col, sectionRow("واي فاي", String.valueOf(wifi.size())), MATCH_PARENT, WRAP_CONTENT);
        for (Host h : wifi) add(col, deviceRow(h), MATCH_PARENT, WRAP_CONTENT, dpx(12));
        add(col, sectionRow("سلك", String.valueOf(wire.size())), MATCH_PARENT, WRAP_CONTENT);
        for (Host h : wire) add(col, deviceRow(h), MATCH_PARENT, WRAP_CONTENT, dpx(12));
    }

    private LinearLayout deviceRow(final Host h) {
        LinearLayout card = hrow();
        card.setBackground(roundStroke(CARD, CARD_STROKE, 16, 1, this));
        card.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));

        /* tapping the row opens the device sheet; speed and block live inside it, not on the row */
        card.setClickable(true);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDeviceSheet(h); }
        });

        /* device type: a plain glyph, deliberately not button-shaped */
        LinearLayout.LayoutParams gip = new LinearLayout.LayoutParams(dpx(18), dpx(18));
        gip.setMargins(0, 0, dpx(8), 0);
        card.addView(new Icon(this, h.type == 0 ? Icon.PLUG : Icon.WIFI, 0xFF6C7484, 18), gip);

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.setGravity(Gravity.RIGHT);
        TextView name = text(this, h.name, 15, TXT, true);
        name.setGravity(Gravity.RIGHT);
        TextView sub = text(this, h.ip + " • " + h.mac.replace(":", "-"), 11, MUTED, false);
        sub.setPadding(0, dpx(4), 0, 0);
        /* addresses are one left-to-right run; without this RTL splits the MAC around the IP */
        sub.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        sub.setTextDirection(View.TEXT_DIRECTION_LTR);
        txt.addView(name, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        txt.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        tlp.weight = 1;
        card.addView(txt, tlp);
        txt.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDeviceSheet(h); }
        });

        TextView chev = text(this, "‹", 24, MUTED, false);
        chev.setPadding(dpx(8), 0, 0, 0);
        card.addView(chev, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        return card;
    }

    /* ------------------------------------------------------------------ block */

    void blockHost(final Host h) {
        confirm("حظر دائم — " + h.name, "الحظر ده دائم، مش مؤقت: الجهاز هيتقطع عن النت خالص لحد ما تلغيه بنفسك من تاب الحظر. باقي الأجهزة مش هتتأثر.",
                "احظر دائم", new Runnable() {
            @Override public void run() { doBlock(h); }
        });
    }

    private void doBlock(final Host h) {
        toast("بحظر " + h.name);
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                String entry = (h.name + "#" + h.mac.replace(":", "") + "_bl");
                if (entry.length() > 31) entry = entry.substring(0, 31);
                try {
                    /* Two calls: the host entry, then the rule that actually blocks it. Each one is
                       confirmed, and the host entry is taken back out if the rule does not land, so a
                       failure cannot leave a half-applied block behind. */
                    router.add("INTERNAL_HOST", null, "type=1", "entryName=" + entry, "mac=" + h.mac);
                    if (findStack("INTERNAL_HOST", "entryName", entry) == null) {
                        throw new Exception("الراوتر مرحبش بجهاز الحظر");
                    }
                    try {
                        router.add("RULE", null, "isParentCtrl=0", "ruleName=" + entry,
                                "internalHostRef=" + entry, "externalHostRef=", "scheduleRef=",
                                "action=1", "enable=1");
                        if (findStack("RULE", "ruleName", entry) == null) {
                            throw new Exception("القاعدة مترحبتش");
                        }
                    } catch (Throwable ruleFail) {
                        try {
                            String back = findStack("INTERNAL_HOST", "entryName", entry);
                            if (back != null) router.del("INTERNAL_HOST", back);
                        } catch (Throwable ignored) { }
                        throw ruleFail;
                    }
                    loadBlocked();
                    loadHosts();
                } catch (Throwable e) { err = failMsg(e); }
                final String fe = err;
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (fe != null) toast("الحظر فشل: " + fe);
                        else { toast("اتحظر"); goTab(1); }
                    }
                });
            }
        }).start();
    }

    private void showBlock() {
        markTab(2);
        LinearLayout col = body(true);
        add(col, header("الحظر", blocked.size() + " محظورة"), MATCH_PARENT, WRAP_CONTENT);

        LinearLayout addBtn = hrow();
        addBtn.setBackground(roundStroke(CARD, CARD_STROKE, 16, 1, this));
        addBtn.setGravity(Gravity.CENTER);
        addBtn.setPadding(0, dpx(16), 0, dpx(16));
        add(addBtn, text(this, "إضافة من الأجهزة", 15, TXT, false), WRAP_CONTENT, WRAP_CONTENT);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dpx(18), dpx(18));
        plp.setMargins(dpx(10), 0, 0, 0);
        addBtn.addView(new Icon(this, Icon.PLUS, ACCENT, 18), plp);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDevicePicker(); }
        });
        add(col, addBtn, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        add(col, sectionRow("المحظورين", String.valueOf(blocked.size())), MATCH_PARENT, WRAP_CONTENT);

        for (final Host h : blocked) {
            LinearLayout card = hrow();
            card.setBackground(roundStroke(CARD, CARD_STROKE, 16, 1, this));
            card.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));

            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            TextView name = text(this, h.name, 15, TXT, true);
            name.setGravity(Gravity.RIGHT);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView sub = text(this, (h.ip.isEmpty() ? "" : h.ip + " • ") + h.mac.replace(":", "-"),
                    11f, MUTED, false);
            sub.setPadding(0, dpx(4), 0, 0);
            sub.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            sub.setTextDirection(View.TEXT_DIRECTION_LTR);
            txt.addView(name, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            txt.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
            tlp.weight = 1;
            card.addView(txt, tlp);

            TextView un = text(this, "إلغاء الحظر", 13f, RED, false);
            un.setGravity(Gravity.CENTER);
            un.setBackground(roundStroke(0x00FFFFFF, 0xFFF0C9CB, 10, 1, this));
            un.setPadding(dpx(12), dpx(8), dpx(12), dpx(8));
            un.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { unblock(h); }
            });
            card.addView(un, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            add(col, card, MATCH_PARENT, WRAP_CONTENT, dpx(12));
        }
        if (blocked.isEmpty()) {
            TextView t = text(this, "مفيش أجهزة محظورة", 13, MUTED, false);
            t.setGravity(Gravity.CENTER);
            add(col, t, MATCH_PARENT, WRAP_CONTENT, dpx(24));
        }
    }

    /* ------------------------------------------------------------------ device picker (block) */

    /**
     * The picker behind «إضافة من الأجهزة». It never navigates away: closing it comes back to
     * الحظر, and when the router session is gone it says so here instead of leaving the screen.
     */
    private void openDevicePicker() {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);

        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                showBlock();
            }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFFFFFFFF, 24, this));
        sheet.setPadding(dpx(18), dpx(16), dpx(18), dpx(18));

        LinearLayout top = hrow();
        TextView t = text(this, "إضافة من الأجهزة", 18, TXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        tlp.weight = 1;
        top.addView(t, tlp);
        LinearLayout close = circleButton(Icon.CLOSE, MUTED);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                showBlock();
            }
        });
        top.addView(close, new LinearLayout.LayoutParams(dpx(34), dpx(34)));
        add(sheet, top, MATCH_PARENT, WRAP_CONTENT);

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        add(sheet, list, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        if (!connected) {
            TextView why = text(this, "الجلسة مع الراوتر مقفولة، فمش قادر أجيب قائمة الأجهزة. دخل على الراوتر الأول وبعدين ارجع هنا.", 13, RED, false);
            add(list, why, MATCH_PARENT, WRAP_CONTENT);
        } else {
            fillPicker(list);
            if (hosts.isEmpty()) {
                new Thread(new Runnable() {
                    @Override public void run() {
                        try { loadHosts(); loadBlocked(); } catch (Throwable ignored) { }
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (overlay.getVisibility() == View.VISIBLE) {
                                    list.removeAllViews();
                                    fillPicker(list);
                                }
                            }
                        });
                    }
                }).start();
            }
        }

        TextView cancel = text(this, "إلغاء", 13, MUTED, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dpx(14), 0, 0);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                showBlock();
            }
        });
        add(sheet, cancel, MATCH_PARENT, dpx(44), dpx(8));

        ScrollView sc = new ScrollView(this);
        sc.addView(sheet, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        placeSheet(sc, 0, 30);
    }

    private void fillPicker(LinearLayout list) {
        int n = 0;
        for (final Host h : new ArrayList<Host>(hosts)) {
            if (!h.active) continue;
            n++;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            card.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, this));
            card.setPadding(dpx(14), dpx(12), dpx(14), dpx(12));

            LinearLayout head = hrow();
            head.addView(new Icon(this, h.type == 0 ? Icon.PLUG : Icon.WIFI, 0xFF6C7484, 18),
                    new LinearLayout.LayoutParams(dpx(18), dpx(18)));
            TextView name = text(this, h.name, 15, TXT, true);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
            nlp.weight = 1;
            nlp.setMargins(dpx(10), 0, 0, 0);
            head.addView(name, nlp);
            card.addView(head, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            TextView ipm = text(this, h.ip + " · " + h.mac.replace(":", "-"), 11, MUTED, false);
            ipm.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            ipm.setTextDirection(View.TEXT_DIRECTION_LTR);
            ipm.setPadding(0, dpx(4), 0, 0);
            card.addView(ipm, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            LinearLayout act = hrow();
            act.setGravity(Gravity.LEFT);
            TextView blk = text(this, "احظر", 13, RED, true);
            blk.setPadding(0, dpx(8), 0, 0);
            act.addView(blk, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            card.addView(act, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            card.setClickable(true);
            card.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    overlay.setVisibility(View.GONE);
                    blockHost(h);
                }
            });
            add(list, card, MATCH_PARENT, WRAP_CONTENT, dpx(10));
        }
        if (n == 0) {
            TextView empty = text(this, "بجيب الأجهزة من الراوتر…", 13, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dpx(16), 0, dpx(16));
            add(list, empty, MATCH_PARENT, WRAP_CONTENT);
        }
    }

    private void unblock(final Host h) {
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    /* The rule is what blocks; the host entry is only its anchor. Each delete is
                       confirmed, and a leftover anchor is reported as harmless rather than as a
                       failed unblock. */
                    if (!h.ruleStack.isEmpty()) {
                        router.del("RULE", h.ruleStack);
                        if (stackExists("RULE", "ruleName", h.ruleStack)) {
                            throw new Exception("القاعدة لسه موجودة — الحظر لسه شغال");
                        }
                    }
                    if (!h.hostStack.isEmpty()) {
                        router.del("INTERNAL_HOST", h.hostStack);
                        if (stackExists("INTERNAL_HOST", "entryName", h.hostStack)) {
                            throw new Exception("القاعدة اتشالت فالجهاز مش محظور، لكن سجل الجهاز فضل في الراوتر");
                        }
                    }
                    loadBlocked();
                } catch (Throwable e) { err = failMsg(e); }
                final String fe = err;
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (fe != null) toast("فشل: " + fe);
                        else { toast("اتفك الحظر"); showBlock(); }
                    }
                });
            }
        }).start();
    }

    /* ------------------------------------------------------------------ network */

    private void showNetwork() {
        markTab(2);
        LinearLayout col = body(true);
        add(col, header("الشبكة", null), MATCH_PARENT, WRAP_CONTENT);

        add(col, label("اسم الشبكة"), MATCH_PARENT, WRAP_CONTENT, dpx(16));
        final EditText ssidF = field(ssid, false);
        ssidF.setMinHeight(dpx(48));   /* match the password box, whose 48dp eye sets its height */
        add(col, ssidF, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        add(col, label("باسورد الشبكة"), MATCH_PARENT, WRAP_CONTENT, dpx(16));
        final EditText pskF = field(psk, true);
        pskF.setBackground(null);
        pskF.setPadding(dpx(12), dpx(12), dpx(12), dpx(12));

        /* password field with an eye toggle inside the same card */
        LinearLayout pskWrap = new LinearLayout(this);
        pskWrap.setOrientation(LinearLayout.HORIZONTAL);
        pskWrap.setGravity(Gravity.CENTER_VERTICAL);
        pskWrap.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        pskWrap.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, this));
        pskWrap.setPadding(dpx(4), 0, dpx(4), 0);
        LinearLayout.LayoutParams pskLp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        pskLp.weight = 1;
        pskWrap.addView(pskF, pskLp);

        final boolean[] shown = {false};
        final LinearLayout eyeBtn = new LinearLayout(this);
        eyeBtn.setGravity(Gravity.CENTER);
        eyeBtn.setContentDescription("إظهار الباسورد");
        final Icon eye = new Icon(this, Icon.EYE_OFF, MUTED, 20);
        eyeBtn.addView(eye, new LinearLayout.LayoutParams(dpx(20), dpx(20)));
        eyeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                shown[0] = !shown[0];
                pskF.setInputType(shown[0]
                        ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
                        : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD));
                eye.setType(shown[0] ? Icon.EYE : Icon.EYE_OFF);
                eye.setColor(shown[0] ? ACCENT : MUTED);
                pskF.setSelection(pskF.getText().length());
            }
        });
        LinearLayout.LayoutParams eyeLp = new LinearLayout.LayoutParams(dpx(48), dpx(48));
        eyeLp.setMargins(dpx(4), 0, 0, 0);
        pskWrap.addView(eyeBtn, eyeLp);
        add(col, pskWrap, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        final boolean[] hidden = {("1".equals(hiddenSsid))};
        LinearLayout rowT = hrow();
        rowT.setBackground(roundStroke(CARD, CARD_STROKE, 16, 1, this));
        rowT.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        add(rowT, text(this, "إخفاء الشبكة", 15, TXT, false), WRAP_CONTENT, WRAP_CONTENT);
        Space sp = new Space(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1);
        slp.weight = 1;
        rowT.addView(sp, slp);
        final Toggle tg = new Toggle(this, hidden[0]);
        View.OnClickListener flip = new View.OnClickListener() {
            @Override public void onClick(View v) { hidden[0] = !hidden[0]; tg.setChecked(hidden[0]); }
        };
        tg.setOnClickListener(flip);
        rowT.setOnClickListener(flip);
        rowT.setClickable(true);
        /* the switch keeps its 46x26 shape, the tap target around it is 48dp */
        LinearLayout tgHit = new LinearLayout(this);
        tgHit.setGravity(Gravity.CENTER);
        tgHit.addView(tg, new LinearLayout.LayoutParams(dpx(46), dpx(26)));
        tgHit.setOnClickListener(flip);
        rowT.addView(tgHit, new LinearLayout.LayoutParams(dpx(48), dpx(48)));
        add(col, rowT, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        final TextView save = bigButton("حفظ");
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String s = ssidF.getText().toString().trim();
                final String p = pskF.getText().toString();
                if (s.isEmpty()) { toast("اسم الشبكة فاضي"); return; }
                if (p.length() < 8) { toast("الباسورد لازم 8 حروف على الأقل"); return; }
                /* copy first: the phone can lose the network the moment the router applies this */
                final String prevClip = readClip();
                setClip("SSID: " + s + "\nPassword: " + p);
                save.setText("بحفظ...");
                new Thread(new Runnable() {
                    @Override public void run() {
                        String err = null;
                        try {
                            if (!wlanLoaded) loadWlan();
                            router.set("LAN_WLAN", wlanStack,
                                    "SSID=" + s,
                                    "X_TP_PreSharedKey=" + p,
                                    "SSIDAdvertisementEnabled=" + (hidden[0] ? "0" : "1"),
                                    "BeaconType=" + beaconType,
                                    "WPAAuthenticationMode=" + wpaAuth,
                                    "IEEE11iAuthenticationMode=" + wpaAuth,
                                    "WPAEncryptionModes=" + wpaEnc,
                                    "IEEE11iEncryptionModes=" + wpaEnc);
                            loadWlan();
                        } catch (Throwable e) { err = failMsg(e); }
                        final String fe = err;
                        ui.post(new Runnable() {
                            @Override public void run() {
                                save.setText("حفظ");
                                if (fe == null) {
                                    showWifiSaved(s, p);
                                } else {
                                    /* the write failed: don't leave a password on the clipboard as if it worked */
                                    setClip(prevClip);
                                    toast("فشل: " + fe);
                                }
                            }
                        });
                    }
                }).start();
            }
        });
        add(col, save, MATCH_PARENT, dpx(54), dpx(24));
    }

    TextView label(String s) {
        TextView t = text(this, s, 13f, MUTED, false);
        t.setGravity(Gravity.RIGHT);
        return t;
    }

    /* ------------------------------------------------------------------ usage */

    private void showUsage() {
        markTab(1);
        final LinearLayout col = body(true);
        renderUsage(col);
        if (usageLoop != null) ui.removeCallbacks(usageLoop);
        usageLoop = new Runnable() {
            @Override public void run() {
                if (!connected || tab != 1) { usageLoop = null; return; }
                new Thread(new Runnable() {
                    @Override public void run() {
                        loadUsage();
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (connected && tab == 1) { col.removeAllViews(); renderUsage(col); }
                            }
                        });
                    }
                }).start();
                ui.postDelayed(this, 6000);
            }
        };
        ui.postDelayed(usageLoop, 4000);
    }

    private void renderUsage(LinearLayout col) {
        add(col, header("الاستهلاك", null), MATCH_PARENT, WRAP_CONTENT);

        if (trafficOk) {
            LinearLayout cards = hrow();
            cards.addView(statCard("تحميل", bytes(rxBytes), unit(rxBytes)), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
            p.setMargins(dpx(10), 0, 0, 0);
            cards.addView(statCard("رفع", bytes(txBytes), unit(txBytes)), p);
            add(col, cards, MATCH_PARENT, WRAP_CONTENT, dpx(16));

            LinearLayout sp = new LinearLayout(this);
            sp.setOrientation(LinearLayout.VERTICAL);
            sp.setBackground(roundStroke(CARD, CARD_STROKE, 18, 1, this));
            sp.setPadding(dpx(16), dpx(16), dpx(16), dpx(12));
            add(sp, text(this, "السرعة الحالية", 13, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
            LinearLayout vals = hrow();
            /* label first, then "3.2 Mbps" as one LTR run: reads «رفع 3.2 Mbps», not value-then-label */
            LinearLayout upv = hrow();
            TextView ul = text(this, "رفع", 11f, MUTED, false);
            LinearLayout.LayoutParams ullp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            ullp.setMargins(0, 0, dpx(6), 0);
            upv.addView(ul, ullp);
            TextView uv = text(this, String.format(Locale.US, "%.1f", upMbps) + " Mbps", 18, TXT, true);
            uv.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            upv.addView(uv, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            LinearLayout dnv = hrow();
            TextView dlab = text(this, "تحميل", 11f, MUTED, false);
            LinearLayout.LayoutParams dllp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            dllp.setMargins(0, 0, dpx(6), 0);
            dnv.addView(dlab, dllp);
            TextView dv = text(this, String.format(Locale.US, "%.1f", downMbps) + " Mbps", 18, TXT, true);
            dv.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            dnv.addView(dv, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            vals.addView(dnv, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
            vals.addView(upv, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
            add(sp, vals, MATCH_PARENT, WRAP_CONTENT, dpx(8));
            LinearLayout legend = hrow();
            legend.setPadding(0, dpx(10), 0, 0);
            View sw1 = new View(this);
            sw1.setBackground(round(ACCENT, 2, this));
            legend.addView(sw1, new LinearLayout.LayoutParams(dpx(10), dpx(10)));
            legend.addView(text(this, " تحميل", 11, MUTED, false), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            View sw2 = new View(this);
            sw2.setBackground(round(GREEN, 2, this));
            LinearLayout.LayoutParams sw2p = new LinearLayout.LayoutParams(dpx(10), dpx(10));
            sw2p.setMargins(dpx(14), 0, 0, 0);
            legend.addView(sw2, sw2p);
            legend.addView(text(this, " رفع", 11, MUTED, false), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            Space lgsp = new Space(this);
            LinearLayout.LayoutParams lgsp2 = new LinearLayout.LayoutParams(0, 1);
            lgsp2.weight = 1;
            legend.addView(lgsp, lgsp2);
            legend.addView(text(this, "آخر ساعة · Mbps", 11f, MUTED, false),
                    new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            add(sp, legend, MATCH_PARENT, WRAP_CONTENT);
            List<Float> histDown, histUp;
            synchronized (dataLock) {
                histDown = new ArrayList<Float>(history);
                histUp = new ArrayList<Float>(historyUp);
            }
            add(sp, new Bars(this, histDown, histUp), MATCH_PARENT, dpx(112), dpx(8));
            add(col, sp, MATCH_PARENT, WRAP_CONTENT, dpx(16));
        } else {
            LinearLayout nc = new LinearLayout(this);
            nc.setOrientation(LinearLayout.VERTICAL);
            nc.setBackground(roundStroke(CARD, CARD_STROKE, 18, 1, this));
            nc.setPadding(dpx(16), dpx(16), dpx(16), dpx(16));
            TextView t1 = text(this, "الراوتر مش بيوفّر أرقام استهلاك", 15, TXT, true);
            t1.setGravity(Gravity.RIGHT);
            nc.addView(t1, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            TextView t2 = text(this, "فيرموير النسخة دي متبني من غير عدادات ترافيك، فمفيش جيجا بايت أتحمّلت أو اترفعت أقدر أقراها. مش بحط أرقام صفر مكانها.", 13, MUTED, false);
            t2.setGravity(Gravity.RIGHT);
            t2.setPadding(0, dpx(8), 0, 0);
            nc.addView(t2, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            add(col, nc, MATCH_PARENT, WRAP_CONTENT, dpx(16));
        }

        if (devMode && dslOk) {
            LinearLayout d = new LinearLayout(this);
            d.setOrientation(LinearLayout.VERTICAL);
            d.setBackground(roundStroke(CARD, CARD_STROKE, 18, 1, this));
            d.setPadding(dpx(16), 0, dpx(16), 0);
            add(d, kvRow("سرعة الخط", dslDown + " / " + dslUp + " kbps"), MATCH_PARENT, WRAP_CONTENT);
            if (dslDownMax > 0 || dslUpMax > 0) {
                add(d, divider(), MATCH_PARENT, 1);
                add(d, kvRow("أقصى سرعة", dslDownMax + " / " + dslUpMax + " kbps"), MATCH_PARENT, WRAP_CONTENT);
            }
            if (!dslStatus.isEmpty() || !dslMod.isEmpty()) {
                add(d, divider(), MATCH_PARENT, 1);
                add(d, kvRow("حالة الخط", (dslStatus.isEmpty() ? "" : dslStatus) +
                        (dslMod.isEmpty() ? "" : " · " + dslMod)), MATCH_PARENT, WRAP_CONTENT);
            }
            add(col, d, MATCH_PARENT, WRAP_CONTENT, dpx(16));
        }

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(roundStroke(CARD, CARD_STROKE, 18, 1, this));
        info.setPadding(dpx(16), 0, dpx(16), 0);
        add(info, kvRow("الجلسة", uptime(uptimeSec)), MATCH_PARENT, WRAP_CONTENT);
        add(info, divider(), MATCH_PARENT, 1);
        add(info, kvRow("أجهزة متصلة", activeCount() + " أجهزة"), MATCH_PARENT, WRAP_CONTENT);
        add(col, info, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        if (devMode) {
        LinearLayout stat = new LinearLayout(this);
        stat.setOrientation(LinearLayout.VERTICAL);
        stat.setBackground(roundStroke(CARD, CARD_STROKE, 18, 1, this));
        stat.setPadding(dpx(16), 0, dpx(16), dpx(14));
        String sv = statRead ? (statEnabled ? "مفعّلة · كل " + statInterval + " ث" : "متوقفة") : "غير معروف";
        add(stat, kvRow("تسجيل إحصاءات الراوتر", sv), MATCH_PARENT, WRAP_CONTENT);
        add(stat, divider(), MATCH_PARENT, 1);
        LinearLayout sbtn = hrow();
        sbtn.setPadding(0, dpx(14), 0, 0);
        TextView tg = text(this, statEnabled ? "إيقاف التسجيل" : "تشغيل التسجيل", 13,
                statEnabled ? RED : ACCENT, false);
        tg.setGravity(Gravity.CENTER);
        tg.setBackground(roundStroke(0x00FFFFFF, statEnabled ? 0xFFF0C9CB : 0xFFCFE3D6, 10, 1, this));
        tg.setPadding(dpx(12), dpx(8), dpx(12), dpx(8));
        tg.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setStat(!statEnabled); }
        });
        sbtn.addView(tg, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        Space sp2 = new Space(this);
        LinearLayout.LayoutParams s2p = new LinearLayout.LayoutParams(0, 1);
        s2p.weight = 1;
        sbtn.addView(sp2, s2p);
        TextView rs = text(this, "تصفير العدادات", 13f, MUTED, false);
        rs.setGravity(Gravity.CENTER);
        rs.setBackground(roundStroke(0x00FFFFFF, 0xFFF3F4F7, 10, 1, this));
        rs.setPadding(dpx(12), dpx(8), dpx(12), dpx(8));
        rs.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { resetStat(); }
        });
        sbtn.addView(rs, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        add(stat, sbtn, MATCH_PARENT, WRAP_CONTENT);
        add(col, stat, MATCH_PARENT, WRAP_CONTENT, dpx(16));
        }
    }

    private void setStat(final boolean on) {
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    router.set("STAT_CFG", "0,0,0,0,0,0", on ? "Enable=1" : "Enable=0");
                    statEnabled = on;
                } catch (Throwable e) { err = failMsg(e); }
                final String fe = err;
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (fe != null) toast("فشل: " + fe);
                        else toast(on ? "التسجيل اتشغّل" : "التسجيل اتوقف");
                        goTab(3);
                    }
                });
            }
        }).start();
    }

    private void resetStat() {
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    router.set("STAT_CFG", "0,0,0,0,0,0", "action=1");
                    prevRx = -1; prevTx = -1; prevTs = 0;
                    rxBytes = 0; txBytes = 0; upMbps = 0; downMbps = 0;
                    synchronized (dataLock) { history.clear(); historyUp.clear(); }
                } catch (Throwable e) { err = failMsg(e); }
                final String fe = err;
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (fe != null) toast("فشل: " + fe);
                        else toast("العدادات اتصفرت");
                        goTab(3);
                    }
                });
            }
        }).start();
    }

    private LinearLayout statCard(String label, String value, String unitText) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundStroke(CARD, CARD_STROKE, 18, 1, this));
        c.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        LinearLayout top = hrow();
        add(top, text(this, label, 13f, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        Space s = new Space(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 1);
        sp.weight = 1;
        top.addView(s, sp);
        top.addView(new Icon(this, Icon.CHART, ACCENT, 14), new LinearLayout.LayoutParams(dpx(14), dpx(14)));
        add(c, top, MATCH_PARENT, WRAP_CONTENT);
        /* value and unit in one LTR run, so RTL layout cannot put the unit first ("GB 128.4") */
        TextView v = text(this, unitText.isEmpty() ? value : value + " " + unitText, 24, TXT, true);
        v.setGravity(Gravity.RIGHT);
        v.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        add(c, v, MATCH_PARENT, WRAP_CONTENT, dpx(12));
        return c;
    }

    /** A value that starts with a digit is one left-to-right run ("22 ms", "10 Mbps"); RTL would flip the unit. */
    private TextView valueText(TextView t, String value) {
        if (value != null && value.length() > 0 && Character.isDigit(value.charAt(0))) {
            t.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            t.setTextDirection(View.TEXT_DIRECTION_LTR);
        }
        return t;
    }

    private LinearLayout kvRow(String label, String value) {
        LinearLayout r = hrow();
        r.setPadding(0, dpx(16), 0, dpx(16));
        /* the label takes what the value leaves and wraps inside it, with a real gap between them:
           no font metric can put the value on top of the label's last letter */
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        llp.weight = 1;
        llp.setMargins(dpx(10), 0, dpx(10), 0);
        r.addView(text(this, label, 13, MUTED, false), llp);
        Space s = new Space(this);
        r.addView(s, new LinearLayout.LayoutParams(dpx(2), 1));
        add(r, valueText(text(this, value, 15, TXT, true), value), WRAP_CONTENT, WRAP_CONTENT);
        return r;
    }

    View divider() {
        View v = new View(this);
        v.setBackgroundColor(0xFFF3F4F7);
        return v;
    }

    private int activeCount() {
        int n = 0;
        for (Host h : hosts) if (h.active) n++;
        return n;
    }

    /* ------------------------------------------------------------------ settings */

    private void showSettings() {
        markTab(3);
        LinearLayout col = body(true);
        add(col, header("الإعدادات", null), MATCH_PARENT, WRAP_CONTENT);

        LinearLayout card = cardBox();
        if (devMode) {
            add(card, infoRow("عنوان الراوتر", router.host, 0), MATCH_PARENT, WRAP_CONTENT);
            add(card, divider(), MATCH_PARENT, 1);
            add(card, infoRow("الموديل", modelName, 0), MATCH_PARENT, WRAP_CONTENT);
            add(card, divider(), MATCH_PARENT, 1);
        }
        add(card, infoRow("الحالة", connected ? "متصل" : "غير متصل", connected ? GREEN : RED), MATCH_PARENT, WRAP_CONTENT);
        add(col, card, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        LinearLayout toolsCard = cardBox();
        LinearLayout rbRow = actionRow("إعادة تشغيل الراوتر", "دقيقة وتقف النت", "إعادة التشغيل", true,
                new Runnable() {
            @Override public void run() { rebootRouter(); }
        });
        add(toolsCard, rbRow, MATCH_PARENT, WRAP_CONTENT);
        add(toolsCard, divider(), MATCH_PARENT, 1);
        LinearLayout latRow = infoRow("سرعة الاستجابة", "افحص من الموبايل", ACCENT);
        latRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showNetDiag(); }
        });
        add(toolsCard, latRow, MATCH_PARENT, WRAP_CONTENT);
        if (devMode) {
            add(toolsCard, divider(), MATCH_PARENT, 1);
            LinearLayout lgRow = infoRow("سجل النظام", "افتح", ACCENT);
            lgRow.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showLog(); }
            });
            add(toolsCard, lgRow, MATCH_PARENT, WRAP_CONTENT);
        }
        add(toolsCard, divider(), MATCH_PARENT, 1);
        LinearLayout netRow = infoRow("الشبكة والواي فاي", ssid.isEmpty() ? "افتح" : ssid, ACCENT);
        netRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showNetwork(); }
        });
        add(toolsCard, netRow, MATCH_PARENT, WRAP_CONTENT);
        add(toolsCard, divider(), MATCH_PARENT, 1);
        LinearLayout alRow = infoRow("التنبيهات", usage.unreadAlerts() > 0 ? usage.unreadAlerts() + " جديد" : "مفيش",
                usage.unreadAlerts() > 0 ? 0xFFB26B00 : MUTED);
        alRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showAlerts(); }
        });
        add(toolsCard, alRow, MATCH_PARENT, WRAP_CONTENT);
        add(toolsCard, divider(), MATCH_PARENT, 1);
        LinearLayout pinRow = infoRow("ثقة شهادة الراوتر",
                Pins.has(router.host) ? Pins.shortForm(Pins.pinned(router.host)) : "لسه ماتسجلتش",
                Pins.has(router.host) ? GREEN : MUTED);
        pinRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPinSheet(); }
        });
        add(toolsCard, pinRow, MATCH_PARENT, WRAP_CONTENT);
        add(toolsCard, divider(), MATCH_PARENT, 1);
        LinearLayout guestRowS = infoRow("ضيف جديد بكود QR", "افتح", ACCENT);
        guestRowS.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showGuest(); }
        });
        add(toolsCard, guestRowS, MATCH_PARENT, WRAP_CONTENT);
        add(col, toolsCard, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        /* the developer switch itself: one switch, technical items appear inline where they belong */
        LinearLayout devCard = cardBox();
        LinearLayout devRow = hrow();
        devRow.setPadding(0, dpx(12), 0, dpx(12));
        LinearLayout devTxt = new LinearLayout(this);
        devTxt.setOrientation(LinearLayout.VERTICAL);
        devTxt.addView(text(this, "وضع مطور", 15, TXT, false), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        TextView devSub = text(this, devMode ? "المعلومات التقنية ظاهرة" : "المعلومات التقنية مخفية", 11, MUTED, false);
        devSub.setPadding(0, dpx(4), 0, 0);
        devTxt.addView(devSub, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout.LayoutParams devTxtLp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        devTxtLp.weight = 1;
        devRow.addView(devTxt, devTxtLp);
        final Toggle devTg = new Toggle(this, devMode);
        View.OnClickListener devFlip = new View.OnClickListener() {
            @Override public void onClick(View v) {
                devMode = !devMode;
                prefs.edit().putBoolean("dev", devMode).apply();
                devTg.setChecked(devMode);
                showSettings();
            }
        };
        devTg.setOnClickListener(devFlip);
        devRow.setOnClickListener(devFlip);
        devRow.setClickable(true);
        LinearLayout devHit = new LinearLayout(this);
        devHit.setGravity(Gravity.CENTER);
        devHit.addView(devTg, new LinearLayout.LayoutParams(dpx(46), dpx(26)));
        devHit.setOnClickListener(devFlip);
        devRow.addView(devHit, new LinearLayout.LayoutParams(dpx(48), dpx(48)));
        add(devCard, devRow, MATCH_PARENT, WRAP_CONTENT);
        add(col, devCard, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        if (devMode) {
        LinearLayout diagCard = cardBox();
        LinearLayout dRow = infoRow("تشخيص", "افتح", ACCENT);
        dRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showDiag(router.host, null); }
        });
        add(diagCard, dRow, MATCH_PARENT, WRAP_CONTENT);
        add(diagCard, divider(), MATCH_PARENT, 1);
        LinearLayout fRow = infoRow("تنزيل ملفات الراوتر", "html + js + css", ACCENT);
        fRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { downloadUi(); }
        });
        add(diagCard, fRow, MATCH_PARENT, WRAP_CONTENT);
        add(diagCard, divider(), MATCH_PARENT, 1);
        LinearLayout zRow = infoRow("مشاركة الملفات", "zip", ACCENT);
        zRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareFiles(); }
        });
        add(diagCard, zRow, MATCH_PARENT, WRAP_CONTENT);
        add(diagCard, divider(), MATCH_PARENT, 1);
        LinearLayout sRow = infoRow("مشاركة النتيجة", "ابعت النص كامل", ACCENT);
        sRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareResult(); }
        });
        add(diagCard, sRow, MATCH_PARENT, WRAP_CONTENT);
        add(col, diagCard, MATCH_PARENT, WRAP_CONTENT, dpx(12));
        }


        add(col, label("الباسورد المحفوظ"), MATCH_PARENT, WRAP_CONTENT, dpx(16));

        LinearLayout pw = hrow();
        pw.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, this));
        pw.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        TextView pv = text(this, CredentialStore.has(this) ? "محفوظ ومشفر على الموبايل" : "مفيش باسورد محفوظ",
                13, CredentialStore.has(this) ? MUTED : RED, false);
        LinearLayout.LayoutParams pflp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        pflp.weight = 1;
        pw.addView(pv, pflp);
        pw.addView(new Icon(this, Icon.LOCK, MUTED, 16), new LinearLayout.LayoutParams(dpx(16), dpx(16)));
        add(col, pw, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        LinearLayout out = actionRow("خروج من الراوتر", "تقفل الجلسة على الموبايل بس", "خروج", false,
                new Runnable() {
            @Override public void run() {
                new Thread(new Runnable() {
                    @Override public void run() {
                        router.logout();
                        ui.post(new Runnable() {
                            @Override public void run() { connected = false; showConnect(); }
                        });
                    }
                }).start();
            }
        });
        add(col, out, MATCH_PARENT, WRAP_CONTENT, dpx(12));
    }

    /* ------------------------------------------------------------------ confirm */

    private void confirm(String title, String msg, String okText, final Runnable onOk) {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(0xFFFFFFFF, 22, this));
        box.setPadding(dpx(20), dpx(20), dpx(20), dpx(16));
        TextView t = text(this, title, 15, TXT, true);
        t.setGravity(Gravity.RIGHT);
        box.addView(t, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView m = text(this, msg, 13, MUTED, false);
        m.setGravity(Gravity.RIGHT);
        m.setPadding(0, dpx(10), 0, 0);
        box.addView(m, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout row = hrow();
        row.setPadding(0, dpx(18), 0, 0);
        TextView ok = text(this, okText, 15, 0xFFFFFFFF, true);
        ok.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF0E7A46, 0xFF0B6539});
        g.setCornerRadius(dpx(14));
        ok.setBackground(g);
        ok.setPadding(0, dpx(13), 0, dpx(13));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                if (onOk != null) onOk.run();
            }
        });
        LinearLayout.LayoutParams okp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        okp.weight = 1;
        row.addView(ok, okp);

        TextView no = text(this, "إلغاء", 15, MUTED, true);
        no.setGravity(Gravity.CENTER);
        no.setBackground(roundStroke(0x00FFFFFF, 0xFF262C3A, 14, 1, this));
        no.setPadding(0, dpx(13), 0, dpx(13));
        no.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        LinearLayout.LayoutParams nop = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        nop.weight = 1;
        nop.setMargins(dpx(10), 0, 0, 0);
        row.addView(no, nop);
        box.addView(row, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        bp.gravity = Gravity.CENTER;
        bp.setMargins(dpx(24), 0, dpx(24), 0);
        overlay.addView(box, bp);
    }

    /* ------------------------------------------------------------------ reboot */

    private void rebootRouter() {
        confirm("إعادة تشغيل الراوتر", "الراوتر هيقفل دقيقة ويرجع. النت هيفصل عن كل الأجهزة لحد ما يرجع.",
                "إعادة التشغيل", new Runnable() {
            @Override public void run() { doReboot(); }
        });
    }

    private void doReboot() {
        final LinearLayout page = body(false);
        add(page, header("إعادة التشغيل", null), MATCH_PARENT, WRAP_CONTENT);
        final TextView st = text(this, "ببعت أمر إعادة التشغيل…", 15, TXT, false);
        st.setGravity(Gravity.RIGHT);
        add(page, st, MATCH_PARENT, WRAP_CONTENT, dpx(20));
        final TextView sub = text(this, "متفصلش الواي فاي، هحاول أرجع لوحدي أول ما الراوتر يقوم.", 13, MUTED, false);
        sub.setGravity(Gravity.RIGHT);
        add(page, sub, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        final String ip = router.host;
        final String user = prefs.getString("user", "admin");
        final String pwd = CredentialStore.load(this);

        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    router.reboot();
                } catch (Throwable e) { err = failMsg(e); }
                final String fe = err;
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (fe != null) {
                            st.setText("الراوتر رفض الأمر: " + fe);
                            sub.setText("مفيش تغيير حصل. جرّب تاني بعد شوية.");
                            return;
                        }
                        st.setText("الراوتر بيعيد التشغيل…");
                        waitForRouter(st, sub, ip, user, pwd);
                    }
                });
            }
        }).start();
    }

    private void waitForRouter(final TextView st, final TextView sub, final String ip,
                               final String user, final String pwd) {
        final int[] tries = {0};
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (tab < 0) return;
                new Thread(new Runnable() {
                    @Override public void run() {
                        tries[0]++;
                        boolean up = false;
                        try {
                            String page = router.fetch("/");
                            up = page != null && !page.trim().isEmpty();
                        } catch (Throwable ignored) { }
                        final boolean ready = up;
                        final int n = tries[0];
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (ready) {
                                    st.setText("الراوتر قام. بدخل تاني…");
                                    reloginAfterReboot(st, sub, ip, user, pwd);
                                    return;
                                }
                                sub.setText("لسه بستنى… (" + n * 5 + " ثانية)");
                                if (n >= 36) {
                                    st.setText("الراوتر مرجعش في 3 دقايق");
                                    sub.setText("ممكن يكون لسه بيقوم. اقفل التطبيق وافتحه بعد شوية.");
                                    return;
                                }
                                ui.postDelayed(this, 5000);
                            }
                        });
                    }
                }).start();
            }
        }, 8000);
    }

    private void reloginAfterReboot(final TextView st, final TextView sub, final String ip,
                                    final String user, final String pwd) {
        /* only for a router this phone has already logged into (a confirmed pin) and only for a
           reboot this app started: anything else gets the manual connect screen */
        if (!Pins.has(ip)) {
            st.setText("الراوتر قام");
            sub.setText("ادخل بالباسورد من شاشة الاتصال — مش هدخل لوحدي على راوتر لسه ماتسجلش.");
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                RouterClient.bindToWifi(MainActivity.this);
                final boolean ok = router.login(ip, user, pwd);
                final String err = router.getLastError();
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (ok) {
                            connected = true;
                            setNavVisible(true);
                            toast("رجع تاني");
                            loadAll();
                            goTab(0);
                        } else {
                            st.setText("الراوتر قام بس الدخول فشل");
                            sub.setText((err == null || err.isEmpty() ? "مش قادر أدخل" : err)
                                    + " — ادخل من شاشة الاتصال بالباسورد.");
                        }
                    }
                });
            }
        }).start();
    }

    /* ------------------------------------------------------------------ log */

    private void showLog() {
        markTab(4);
        final LinearLayout page = body(false);
        add(page, header("سجل النظام", null), MATCH_PARENT, WRAP_CONTENT);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        final TextView note = text(this, "بجيب السجل…", 13f, MUTED, false);
        note.setGravity(Gravity.RIGHT);
        add(page, note, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        ScrollView sv = new ScrollView(this);
        sv.addView(list, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH_PARENT, 0);
        slp.weight = 1;
        page.addView(sv, slp);

        final String[] raw = {""};
        LinearLayout btns = hrow();
        TextView ref = text(this, "تحديث", 15, TXT, true);
        ref.setGravity(Gravity.CENTER);
        ref.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, this));
        ref.setPadding(0, dpx(12), 0, dpx(12));
        LinearLayout.LayoutParams r1 = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        r1.weight = 1;
        btns.addView(ref, r1);

        TextView dl = text(this, "تنزيل", 15, ACCENT, true);
        dl.setGravity(Gravity.CENTER);
        dl.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, this));
        dl.setPadding(0, dpx(12), 0, dpx(12));
        dl.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { saveLog(raw[0]); }
        });
        LinearLayout.LayoutParams r2 = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        r2.weight = 1;
        r2.setMargins(dpx(10), 0, 0, 0);
        btns.addView(dl, r2);

        TextView back = text(this, "رجوع", 15, MUTED, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, this));
        back.setPadding(0, dpx(12), 0, dpx(12));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (connected) goTab(tab); else showConnect(); }
        });
        LinearLayout.LayoutParams r3 = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        r3.weight = 1;
        r3.setMargins(dpx(10), 0, 0, 0);
        btns.addView(back, r3);
        add(page, btns, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        ref.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { loadLog(list, note, raw); }
        });
        loadLog(list, note, raw);
    }

    private void loadLog(final LinearLayout list, final TextView note, final String[] raw) {
        note.setText("بجيب السجل…");
        new Thread(new Runnable() {
            @Override public void run() {
                String text = null;
                String err = null;
                try {
                    text = router.systemLog();
                } catch (Throwable e) { err = failMsg(e); }
                final String ft = text;
                final String fe = err;
                ui.post(new Runnable() {
                    @Override public void run() {
                        list.removeAllViews();
                        if (fe != null) {
                            note.setText("مقدرتش أقرا السجل: " + fe);
                            return;
                        }
                        raw[0] = ft == null ? "" : ft;
                        List<String> lines = new ArrayList<String>();
                        for (String l : raw[0].split("\\n")) {
                            String t = l.replace("\r", "").trim();
                            if (!t.isEmpty()) lines.add(t);
                        }
                        note.setText(lines.isEmpty() ? "السجل فاضي" : lines.size() + " سطر · الأحدث فوق");
                        int shown = 0;
                        for (int i = lines.size() - 1; i >= 0 && shown < 200; i--, shown++) {
                            String line = lines.get(i);
                            String time = "";
                            String body = line;
                            if (line.length() > 19 && line.charAt(4) == '-' && line.charAt(13) == ':') {
                                time = line.substring(0, 19);
                                body = line.substring(19).trim();
                            }
                            LinearLayout row = new LinearLayout(MainActivity.this);
                            row.setOrientation(LinearLayout.VERTICAL);
                            row.setBackground(round(CARD, 12, MainActivity.this));
                            row.setPadding(dpx(12), dpx(10), dpx(12), dpx(10));
                            if (!time.isEmpty()) {
                                TextView tt = text(MainActivity.this, time, 11f, MUTED, false);
                                tt.setGravity(Gravity.RIGHT);
                                row.addView(tt, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                            }
                            TextView bt = text(MainActivity.this, body, 13f, TXT, false);
                            bt.setGravity(Gravity.RIGHT);
                            bt.setPadding(0, time.isEmpty() ? 0 : dpx(4), 0, 0);
                            row.addView(bt, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                            add(list, row, MATCH_PARENT, WRAP_CONTENT, dpx(8));
                        }
                    }
                });
            }
        }).start();
    }

    private void saveLog(String text) {
        try {
            java.io.File f = new java.io.File(getExternalFilesDir(null), "system-log.txt");
            java.io.FileWriter w = new java.io.FileWriter(f, false);
            w.write(text == null ? "" : text);
            w.close();
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(android.content.Intent.EXTRA_STREAM, FileShareProvider.uriFor(f));
            i.putExtra(android.content.Intent.EXTRA_SUBJECT, "Contour system log");
            i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(android.content.Intent.createChooser(i, "تنزيل السجل"));
        } catch (Throwable e) {
            toast("فشل التنزيل: " + e.getMessage());
        }
    }

    /* ------------------------------------------------------------------ rename */

    private LinearLayout detRow(String label, String value) {
        LinearLayout r = hrow();
        r.setPadding(0, dpx(12), 0, dpx(12));
        add(r, text(this, label, 13f, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        Space s = new Space(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 1);
        sp.weight = 1;
        r.addView(s, sp);
        TextView v = text(this, value, 15f, TXT, true);
        v.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        r.addView(v, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        return r;
    }

    private void openDeviceSheet(final Host h) {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(round(0xFFFFFFFF, 22, this));
        sheet.setPadding(dpx(18), dpx(16), dpx(18), dpx(16));

        LinearLayout top = hrow();
        TextView t = text(this, h.name, 18, TXT, true);
        t.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        tlp.weight = 1;
        top.addView(t, tlp);
        LinearLayout close = circleButton(Icon.CLOSE, MUTED);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        top.addView(close, new LinearLayout.LayoutParams(dpx(32), dpx(32)));
        sheet.addView(top, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(0, dpx(8), 0, 0);
        info.addView(detRow("IP", h.ip), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(detRow("الماك", h.mac.replace(":", "-")), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(detRow("النوع", h.type == 0 ? "سلك" : "واي فاي"), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        info.addView(divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
        info.addView(detRow("الحالة", h.active ? "متصل" : "غير متصل"), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        int[] lim = limits.get(h.ip);
        if (lim != null && lim[2] == 1) {
            info.addView(divider(), new LinearLayout.LayoutParams(MATCH_PARENT, 1));
            info.addView(detRow("حد السرعة", lim[1] + " تحميل · " + lim[0] + " رفع Mbps"),
                    new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        sheet.addView(info, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        TextView nl = label("اسم الجهاز");
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        nlp.setMargins(0, dpx(14), 0, dpx(8));
        sheet.addView(nl, nlp);
        final EditText nameF = field(h.name, false);
        sheet.addView(nameF, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout acts = hrow();
        TextView spd = text(this, "تحديد السرعة", 13, ACCENT, true);
        spd.setGravity(Gravity.CENTER);
        spd.setBackground(roundStroke(0x00FFFFFF, 0xFFCFE3D6, 12, 1, this));
        spd.setPadding(0, dpx(12), 0, dpx(12));
        spd.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); openSpeedSheet(h); }
        });
        LinearLayout.LayoutParams spp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        spp.weight = 1;
        acts.addView(spd, spp);

        TextView blk = text(this, "حظر دائم", 13, RED, true);
        blk.setGravity(Gravity.CENTER);
        blk.setBackground(roundStroke(0x00FFFFFF, 0xFFF0C9CB, 12, 1, this));
        blk.setPadding(0, dpx(12), 0, dpx(12));
        blk.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); blockHost(h); }
        });
        LinearLayout.LayoutParams blkp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        blkp.weight = 1;
        blkp.setMargins(dpx(10), 0, 0, 0);
        acts.addView(blk, blkp);
        LinearLayout.LayoutParams actsLp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        actsLp.setMargins(0, dpx(12), 0, 0);
        sheet.addView(acts, actsLp);


        TextView save = text(this, "حفظ الاسم", 15, 0xFFFFFFFF, true);
        save.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF0E7A46, 0xFF0B6539});
        g.setCornerRadius(dpx(14));
        save.setBackground(g);
        save.setPadding(0, dpx(13), 0, dpx(13));
        LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        sp2.setMargins(0, dpx(12), 0, 0);
        sheet.addView(save, sp2);

        TextView cancel = text(this, "إلغاء", 13, MUTED, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dpx(14), 0, 0);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        sheet.addView(cancel, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String n = nameF.getText().toString().trim();
                if (n.isEmpty()) { toast("الاسم فاضي"); return; }
                overlay.setVisibility(View.GONE);
                new Thread(new Runnable() {
                    @Override public void run() {
                        String err = null;
                        try {
                            router.renameHost(h.stack, n, h.mac);
                            loadHosts();
                        } catch (Throwable e) { err = failMsg(e); }
                        final String fe = err;
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (fe != null) toast("فشل التغيير: " + fe);
                                else toast("الاسم اتغير");
                                if (connected) goTab(0);
                            }
                        });
                    }
                }).start();
            }
        });

        ScrollView sc = new ScrollView(this);
        sc.addView(sheet, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        placeSheet(sc, 16, 0);
    }

    /* ------------------------------------------------------------------ wifi saved card */

    /**
     * Copies an invite code or the Wi-Fi password. Both carry the network's password, so the clip is
     * marked sensitive (Android then hides it from the clipboard preview and withholds it from
     * background readers on 13+) and it is taken back after two minutes instead of being left for
     * any app that reads the clipboard later.
     */
    void setClip(String text) {
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        android.content.ClipData clip = android.content.ClipData.newPlainText("contour", text);
        if (Build.VERSION.SDK_INT >= 33) {
            android.os.PersistableBundle extras = new android.os.PersistableBundle();
            extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
        final String mine = text;
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                try {
                    android.content.ClipboardManager c2 =
                            (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (!c2.hasPrimaryClip() || c2.getPrimaryClip() == null
                            || c2.getPrimaryClip().getItemCount() == 0) return;
                    CharSequence now = c2.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this);
                    if (mine.contentEquals(now)) c2.clearPrimaryClip();
                } catch (Throwable ignored) { }
            }
        }, 120000L);
    }

    private String readClip() {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence c = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                return c == null ? "" : c.toString();
            }
        } catch (Throwable ignored) { }
        return "";
    }

    private void showWifiSaved(String newSsid, String newPsk) {
        LinearLayout page = body(false);
        add(page, header("بيانات الشبكة الجديدة", null), MATCH_PARENT, WRAP_CONTENT);

        LinearLayout warn = new LinearLayout(this);
        warn.setOrientation(LinearLayout.VERTICAL);
        warn.setBackground(roundStroke(0xFFFFFFFF, 0xFF5A4A2A, 16, 1, this));
        warn.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        TextView w1 = text(this, "الموبايل هيفصل عن الواي فاي دلوقتي", 15, 0xFFE8C56A, true);
        w1.setGravity(Gravity.RIGHT);
        warn.addView(w1, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView w2 = text(this, "الاسم والباسورد الجداد اتحفظوا واتنسخوا على الكليبورد. صل الموبايل بالشبكة الجديدة بالباسورد اللي تحت.", 13, MUTED, false);
        w2.setGravity(Gravity.RIGHT);
        w2.setPadding(0, dpx(8), 0, 0);
        warn.addView(w2, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(page, warn, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        add(page, valueCard("اسم الشبكة", newSsid), MATCH_PARENT, WRAP_CONTENT, dpx(12));
        add(page, valueCard("الباسورد", newPsk), MATCH_PARENT, WRAP_CONTENT, dpx(12));

        TextView open = bigButton("افتح إعدادات الواي فاي");
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS));
                } catch (Throwable e) { toast("مقدرتش أفتح الإعدادات"); }
            }
        });
        add(page, open, MATCH_PARENT, dpx(52), dpx(24));

        TextView back = text(this, "رجوع", 15, MUTED, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, this));
        back.setPadding(0, dpx(12), 0, dpx(12));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goTab(2); }
        });
        add(page, back, MATCH_PARENT, WRAP_CONTENT, dpx(12));
    }

    private LinearLayout valueCard(final String label, final String value) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundStroke(CARD, CARD_STROKE, 16, 1, this));
        card.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        TextView l = text(this, label, 11f, MUTED, false);
        l.setGravity(Gravity.RIGHT);
        card.addView(l, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout row = hrow();
        row.setPadding(0, dpx(8), 0, 0);
        TextView v = text(this, value, 15, TXT, true);
        v.setGravity(Gravity.RIGHT);
        v.setTextIsSelectable(true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        vlp.weight = 1;
        row.addView(v, vlp);
        TextView cp = text(this, "نسخ", 13f, ACCENT, false);
        cp.setGravity(Gravity.CENTER);
        cp.setBackground(roundStroke(0x00FFFFFF, 0xFFCFE3D6, 10, 1, this));
        cp.setPadding(dpx(12), dpx(8), dpx(12), dpx(8));
        cp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) {
                setClip(value);
                toast("اتنسخ");
            }
        });
        row.addView(cp, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        card.addView(row, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return card;
    }

    /** A settings row whose action is a real button on its own; the row itself does nothing. */
    private LinearLayout actionRow(String title, String sub, String btnText, final boolean filled, final Runnable onTap) {
        LinearLayout row = hrow();
        row.setBackground(roundStroke(CARD, CARD_STROKE, 16, 1, this));
        row.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.setMinimumWidth(0);
        TextView t = text(this, title, 15, TXT, false);
        t.setGravity(Gravity.RIGHT);
        /* two lines then an ellipsis: a wider font makes this row taller, never overlapped */
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        txt.addView(t, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        if (sub != null && !sub.isEmpty()) {
            TextView sb = text(this, sub, 11f, MUTED, false);
            sb.setGravity(Gravity.RIGHT);
            sb.setMaxLines(2);
            sb.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sb.setPadding(0, dpx(4), 0, 0);
            txt.addView(sb, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        }
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        tlp.weight = 1;
        tlp.setMargins(0, 0, dpx(12), 0);
        row.addView(txt, tlp);

        TextView btn = text(this, btnText, 13, filled ? 0xFFFFFFFF : RED, true);
        btn.setGravity(Gravity.CENTER);
        if (filled) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{0xFFE0505F, 0xFFC43548});
            g.setCornerRadius(dpx(12));
            btn.setBackground(g);
        } else {
            btn.setBackground(roundStroke(0x00FFFFFF, 0xFFF0C9CB, 12, 1, this));
        }
        btn.setPadding(dpx(12), dpx(11), dpx(12), dpx(11));
        btn.setMinWidth(dpx(96));
        btn.setMaxWidth(dpx(116));
        btn.setMaxLines(2);
        btn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        btn.setContentDescription(title);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onTap.run(); }
        });
        row.setClipChildren(true);
        row.addView(btn, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        return row;
    }

    /* ------------------------------------------------------------------ network diagnostics */

    private void showNetDiag() {
        markTab(3);
        final LinearLayout page = body(true);
        add(page, header("تشخيص الشبكة", null), MATCH_PARENT, WRAP_CONTENT);

        /* ---- phone-side ping ---- */
        LinearLayout pingCard = new LinearLayout(this);
        pingCard.setOrientation(LinearLayout.VERTICAL);
        pingCard.setBackground(roundStroke(CARD, CARD_STROKE, 18, 1, this));
        pingCard.setPadding(dpx(16), dpx(16), dpx(16), dpx(12));

        TextView pt = text(this, "سرعة الاستجابة من الموبايل", 15, TXT, true);
        pt.setGravity(Gravity.RIGHT);
        pingCard.addView(pt, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView pn = text(this, devMode
                ? "الفحص ده بيتم من الموبايل نفسه، مش من الراوتر. فحص الراوتر موجود تحت في نفس الشاشة."
                : "الفحص ده بيتم من الموبايل نفسه، مش من الراوتر.", 11, MUTED, false);
        pn.setGravity(Gravity.RIGHT);
        pn.setPadding(0, dpx(6), 0, 0);
        pingCard.addView(pn, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        final EditText hostF = field("8.8.8.8", false);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        hlp.setMargins(0, dpx(12), 0, 0);
        pingCard.addView(hostF, hlp);

        final int[] count = {4};
        LinearLayout cRow = hrow();
        cRow.setPadding(0, dpx(10), 0, 0);
        add(cRow, text(this, "عدد المحاولات", 13f, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        Space cs = new Space(this);
        LinearLayout.LayoutParams cslp = new LinearLayout.LayoutParams(0, 1);
        cslp.weight = 1;
        cRow.addView(cs, cslp);
        final TextView cv = text(this, "4", 15, TXT, true);
        cv.setPadding(dpx(10), 0, dpx(10), 0);
        cRow.addView(cv, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout minus = circleButton(Icon.MINUS, MUTED);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { count[0] = Math.max(1, count[0] - 1); cv.setText(String.valueOf(count[0])); }
        });
        cRow.addView(minus, new LinearLayout.LayoutParams(dpx(32), dpx(32)));
        LinearLayout plus = circleButton(Icon.PLUS, MUTED);
        plus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { count[0] = Math.min(20, count[0] + 1); cv.setText(String.valueOf(count[0])); }
        });
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dpx(32), dpx(32));
        plp.setMargins(dpx(8), 0, 0, 0);
        cRow.addView(plus, plp);
        pingCard.addView(cRow, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        final LinearLayout pingOut = new LinearLayout(this);
        pingOut.setOrientation(LinearLayout.VERTICAL);
        final TextView pingSum = text(this, "", 13, TXT, true);
        pingSum.setGravity(Gravity.RIGHT);

        TextView go = text(this, "ابدأ الفحص", 15, 0xFFFFFFFF, true);
        go.setGravity(Gravity.CENTER);
        GradientDrawable gg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF0E7A46, 0xFF0B6539});
        gg.setCornerRadius(dpx(14));
        go.setBackground(gg);
        go.setPadding(0, dpx(13), 0, dpx(13));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        glp.setMargins(0, dpx(12), 0, 0);
        pingCard.addView(go, glp);
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        sumLp.setMargins(0, dpx(12), 0, 0);
        pingCard.addView(pingSum, sumLp);
        pingCard.addView(pingOut, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        add(page, pingCard, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String h = hostF.getText().toString().trim();
                if (h.isEmpty()) { toast("اكتب عنوان أو IP"); return; }
                runPing(h, count[0], pingOut, pingSum);
            }
        });

        /* ---- router-side self test (developer mode only) ---- */
        if (devMode) {
        LinearLayout routerCard = new LinearLayout(this);
        routerCard.setOrientation(LinearLayout.VERTICAL);
        routerCard.setBackground(roundStroke(CARD, CARD_STROKE, 18, 1, this));
        routerCard.setPadding(dpx(16), dpx(16), dpx(16), dpx(12));
        TextView rt = text(this, "فحص من الراوتر", 15, TXT, true);
        rt.setGravity(Gravity.RIGHT);
        routerCard.addView(rt, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView rn = text(this, "بيفحص خط DSL واتصال الراوتر بالإنترنت من داخل الراوتر نفسه.",
                11f, MUTED, false);
        rn.setGravity(Gravity.RIGHT);
        rn.setPadding(0, dpx(6), 0, 0);
        routerCard.addView(rn, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        listLp.setMargins(0, dpx(12), 0, 0);
        routerCard.addView(list, listLp);

        TextView run = text(this, "ابدأ فحص الراوتر", 15, ACCENT, true);
        run.setGravity(Gravity.CENTER);
        run.setBackground(roundStroke(0x00FFFFFF, 0xFFCFE3D6, 14, 1, this));
        run.setPadding(0, dpx(13), 0, dpx(13));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        rlp.setMargins(0, dpx(12), 0, 0);
        routerCard.addView(run, rlp);
        add(page, routerCard, MATCH_PARENT, WRAP_CONTENT, dpx(16));
        run.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { runNetDiag(list); }
        });
        }
    }

    private void runPing(final String host, final int count, final LinearLayout out, final TextView summary) {
        out.removeAllViews();
        summary.setText("ببعت " + count + " محاولة لـ " + host + "…");
        new Thread(new Runnable() {
            @Override public void run() {
                final List<String[]> replies = new ArrayList<String[]>();
                String err = null;
                int sent = 0, got = 0, loss = -1;
                String mn = "", av = "", mx = "";
                try {
                    Process p = null;
                    String[] cands = {"/system/bin/ping", "/system/xbin/ping", "ping"};
                    for (String c : cands) {
                        try {
                            p = new ProcessBuilder(c, "-c", String.valueOf(count), "-W", "2", host)
                                    .redirectErrorStream(true).start();
                            break;
                        } catch (Throwable ignored) { }
                    }
                    if (p == null) throw new Exception("مفيش أداة ping على الموبايل");
                    java.io.BufferedReader r = new java.io.BufferedReader(
                            new java.io.InputStreamReader(p.getInputStream()));
                    String line;
                    while ((line = r.readLine()) != null) {
                        String t = line.trim();
                        if (t.isEmpty()) continue;
                        if (t.contains("bytes from") || t.contains("icmp_req") || t.contains("icmp_seq")) {
                            String seq = "";
                            Matcher ms = Pattern.compile("(?:icmp_seq|icmp_req)=(\\d+)").matcher(t);
                            if (ms.find()) seq = ms.group(1);
                            String time = "";
                            Matcher mt = Pattern.compile("time[=<]([0-9.]+)\\s*ms").matcher(t);
                            if (mt.find()) time = mt.group(1);
                            String from = "";
                            Matcher mf = Pattern.compile("from\\s+([^\\s:]+)").matcher(t);
                            if (mf.find()) from = mf.group(1);
                            replies.add(new String[]{seq, from, time});
                        }
                        Matcher m1 = Pattern.compile("(\\d+)\\s+packets transmitted,\\s+(\\d+)\\s+received").matcher(t);
                        if (m1.find()) { sent = Integer.parseInt(m1.group(1)); got = Integer.parseInt(m1.group(2)); }
                        Matcher m2 = Pattern.compile("(\\d+)%\\s*packet loss").matcher(t);
                        if (m2.find()) loss = Integer.parseInt(m2.group(1));
                        Matcher m3 = Pattern.compile("=\\s*([0-9.]+)/([0-9.]+)/([0-9.]+)").matcher(t);
                        if (m3.find()) { mn = m3.group(1); av = m3.group(2); mx = m3.group(3); }
                        if (t.startsWith("ping:") || t.contains("unknown host") || t.contains("Name or service")) err = t;
                    }
                    p.waitFor();
                } catch (Throwable e) {
                    err = e.getMessage();
                }
                final String fe = err;
                final int fs = sent, fg = got, fl = loss;
                final String fmn = mn, fav = av, fmx = mx;
                ui.post(new Runnable() {
                    @Override public void run() {
                        out.removeAllViews();
                        if (fe != null && replies.isEmpty() && fs == 0) {
                            summary.setTextColor(RED);
                            if (fe.contains("unknown host") || fe.contains("Name or service") || fe.contains("مفيش أداة")) {
                                summary.setText("مش قادر أبدأ الفحص: " + fe);
                            } else {
                                summary.setText("مش قادر أقيس سرعة الاستجابة: " + fe);
                            }
                            return;
                        }
                        if (fs > 0) {
                            String s = "اتبعت " + fs + " · وصل " + fg;
                            if (fl >= 0) s += " · ضاع " + fl + "%";
                            if (!fav.isEmpty()) s += " · أقل/متوسط/أكبر " + fmn + "/" + fav + "/" + fmx + " مللي ثانية";
                            summary.setTextColor(fg > 0 ? GREEN : RED);
                            summary.setText(s);
                        } else if (replies.isEmpty()) {
                            summary.setTextColor(RED);
                            summary.setText("مفيش رد من " + host + " — العنوان مش بيرد أو محجوب");
                        }
                        if (replies.isEmpty() && fg == 0 && fs > 0) {
                            add(out, diagRowInner("النتيجة", "مفيش أي رد — الهدف مش بيرد أو الشبكة بتمنع ICMP", RED),
                                    MATCH_PARENT, WRAP_CONTENT, dpx(8));
                        }
                        int i = 0;
                        for (String[] rp : replies) {
                            i++;
                            String label = rp[0].isEmpty() ? ("رد " + i) : ("رد " + rp[0]);
                            String val = (rp[2].isEmpty() ? "—" : rp[2] + " ms")
                                    + (rp[1].isEmpty() ? "" : "  ·  " + rp[1]);
                            add(out, diagRowInner(label, val, TXT), MATCH_PARENT, WRAP_CONTENT, dpx(8));
                        }
                    }
                });
            }
        }).start();
    }

    private void runNetDiag(final LinearLayout list) {
        list.removeAllViews();
        final LinearLayout dslRow = diagRowInner("خط DSL", "بيفحص…", MUTED);
        add(list, dslRow, MATCH_PARENT, WRAP_CONTENT, dpx(12));
        final LinearLayout inetRow = diagRowInner("اتصال الراوتر بالإنترنت", "مستني…", MUTED);
        add(list, inetRow, MATCH_PARENT, WRAP_CONTENT, dpx(12));

        new Thread(new Runnable() {
            @Override public void run() {
                /* step 1: DSL line state, straight from the router */
                String dslText;
                int dslColor;
                try {
                    List<Map<String, String>> cfg = router.list("WAN_DSL_INTF_CFG", "status",
                            "downstreamCurrRate", "upstreamCurrRate");
                    if (cfg.isEmpty()) {
                        dslText = "مش لاقي بيانات الخط";
                        dslColor = MUTED;
                    } else {
                        Map<String, String> c = cfg.get(0);
                        String st = val(c, "status");
                        String dn = val(c, "downstreamCurrRate");
                        String up = val(c, "upstreamCurrRate");
                        if (st.isEmpty()) { dslText = "مش لاقي بيانات الخط"; dslColor = MUTED; }
                        else if ("Up".equalsIgnoreCase(st)) {
                            dslText = "الخط شغال · " + dn + " / " + up + " kbps";
                            dslColor = GREEN;
                        } else {
                            dslText = "الخط مش شغال (" + st + ")";
                            dslColor = RED;
                        }
                    }
                } catch (Throwable e) {
                    dslText = "مقدرتش أقرا الخط: " + e.getMessage();
                    dslColor = RED;
                }
                final String dt = dslText;
                final int dc = dslColor;
                ui.post(new Runnable() {
                    @Override public void run() {
                        dslRow.removeAllViews();
                        dslRow.addView(diagRowInner("خط DSL", dt, dc), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                    }
                });

                /* step 2: the router's own internet self-test */
                String inetText;
                int inetColor;
                try {
                    Map<String, String> tool = router.diagTool();
                    String stack = val(tool, "__stack");
                    int last = parseInt(val(tool, "lastResult"));
                    if (last == 3) {
                        ui.post(new Runnable() {
                            @Override public void run() {
                                inetRow.removeAllViews();
                                inetRow.addView(diagRowInner("اتصال الراوتر بالإنترنت", "الفحص شغال على الراوتر…", MUTED),
                                        new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                            }
                        });
                    } else {
                        router.startDiag(stack);
                        int tries = 0;
                        while (tries++ < 40) {
                            Thread.sleep(1500);
                            tool = router.diagTool();
                            last = parseInt(val(tool, "lastResult"));
                            if (last != 3) break;
                        }
                    }
                    if (last == 1) { inetText = "الراوتر واصل للإنترنت"; inetColor = GREEN; }
                    else if (last == 4) { inetText = "الراوتر مش قادر يعمل resolve للـ DNS — ظبط DNS يدوي"; inetColor = RED; }
                    else if (last == 3) { inetText = "الفحص خد وقت أطول من المتوقع"; inetColor = MUTED; }
                    else { inetText = "الفحص فشل — راجع إعدادات الخط مع المزود"; inetColor = RED; }
                } catch (Throwable e) {
                    inetText = "الراوتر رفض الطلب: " + e.getMessage();
                    inetColor = RED;
                }
                final String it = inetText;
                final int ic = inetColor;
                ui.post(new Runnable() {
                    @Override public void run() {
                        inetRow.removeAllViews();
                        inetRow.addView(diagRowInner("اتصال الراوتر بالإنترنت", it, ic),
                                new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
                    }
                });
            }
        }).start();
    }

    private LinearLayout diagRowInner(String title, String value, int color) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(this, title, 13, MUTED, false);
        t.setGravity(Gravity.RIGHT);
        row.addView(t, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        TextView v = valueText(text(this, value, 14, color, true), value);
        v.setGravity(Gravity.RIGHT);
        v.setPadding(0, dpx(5), 0, 0);
        row.addView(v, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        return row;
    }

    private LinearLayout infoRow(String label, String value, int valueColor) {
        LinearLayout r = hrow();
        r.setPadding(0, dpx(16), 0, dpx(16));
        /* the label takes what the value leaves and wraps inside it, with a real gap between them:
           no font metric can put the value on top of the label's last letter */
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        llp.weight = 1;
        llp.setMargins(0, 0, dpx(10), 0);
        r.addView(text(this, label, 13, MUTED, false), llp);
        Space s = new Space(this);
        r.addView(s, new LinearLayout.LayoutParams(dpx(2), 1));
        if (valueColor == GREEN) {
            View dot = new View(this);
            dot.setBackground(circle(GREEN, this));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dpx(8), dpx(8));
            dlp.setMargins(0, 0, dpx(8), 0);
            r.addView(dot, dlp);
        }
        add(r, text(this, value, 14, valueColor == 0 ? TXT : valueColor, true), WRAP_CONTENT, WRAP_CONTENT);
        return r;
    }

    /* ------------------------------------------------------------------ speed sheet */

    void openSpeedSheet(final Host h) {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);

        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFFFFFFFF, 24, this));
        sheet.setPadding(dpx(18), dpx(10), dpx(18), dpx(18));
        /* keep the sheet above the bottom nav bar and let it scroll on short screens */
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.addView(sheet, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        placeSheet(sc, 0, 30);

        View grip = new View(this);
        grip.setBackground(round(0xFFE7E9EE, 4, this));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dpx(40), dpx(4));
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        sheet.addView(grip, gp);

        LinearLayout top = hrow();
        top.setPadding(0, dpx(14), 0, 0);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = text(this, "تحديد السرعة", 18, TXT, true);
        t1.setGravity(Gravity.RIGHT);
        TextView t2 = text(this, h.name + "  •  " + h.ip, 13, MUTED, false);
        t2.setGravity(Gravity.RIGHT);
        t2.setPadding(0, dpx(6), 0, 0);
        titles.addView(t1, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        titles.addView(t2, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        tlp.weight = 1;
        top.addView(titles, tlp);
        LinearLayout close = circleButton(Icon.CLOSE, MUTED);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        top.addView(close, new LinearLayout.LayoutParams(dpx(34), dpx(34)));
        add(sheet, top, MATCH_PARENT, WRAP_CONTENT);

        int[] cur = limits.containsKey(h.ip) ? limits.get(h.ip) : new int[]{0, 0, 0};
        final int[] down = {cur[1] > 0 ? cur[1] : 10};
        final int[] up = {cur[0] > 0 ? cur[0] : 2};
        final boolean[] on = {cur[2] == 1};

        add(sheet, stepper("تحميل", down), MATCH_PARENT, WRAP_CONTENT, dpx(16));
        add(sheet, stepper("رفع", up), MATCH_PARENT, WRAP_CONTENT, dpx(12));

        LinearLayout rowT = hrow();
        rowT.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, this));
        rowT.setPadding(dpx(14), dpx(12), dpx(14), dpx(12));
        add(rowT, text(this, "مفعل", 15, TXT, false), WRAP_CONTENT, WRAP_CONTENT);
        Space spc = new Space(this);
        LinearLayout.LayoutParams spclp = new LinearLayout.LayoutParams(0, 1);
        spclp.weight = 1;
        rowT.addView(spc, spclp);
        final Toggle tg = new Toggle(this, on[0]);
        tg.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { on[0] = !on[0]; tg.setChecked(on[0]); }
        });
        rowT.addView(tg, new LinearLayout.LayoutParams(dpx(46), dpx(26)));
        add(sheet, rowT, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        final TextView save = bigButton("حفظ");
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                save.setText("بحفظ...");
                new Thread(new Runnable() {
                    @Override public void run() {
                        String err = null;
                        try {
                            applyLimit(h, on[0] ? up[0] : 0, on[0] ? down[0] : 0);
                            loadLimits();
                        } catch (Throwable e) { err = failMsg(e); }
                        final String fe = err;
                        ui.post(new Runnable() {
                            @Override public void run() {
                                save.setText("حفظ");
                                overlay.setVisibility(View.GONE);
                                toast(fe == null ? "اتحفظ" : "فشل: " + fe);
                            }
                        });
                    }
                }).start();
            }
        });
        add(sheet, save, MATCH_PARENT, dpx(52), dpx(16));
    }

    /** Speed in Mbps: type it in the field, or nudge it with +/-. Both write the same value. */
    private LinearLayout stepper(String label, final int[] value) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = hrow();
        TextView l = label(label + "  ·  Mbps");
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        llp.weight = 1;
        head.addView(l, llp);
        LinearLayout minus = circleButton(Icon.MINUS, MUTED);
        LinearLayout plus = circleButton(Icon.PLUS, MUTED);
        head.addView(minus, new LinearLayout.LayoutParams(dpx(34), dpx(34)));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dpx(34), dpx(34));
        plp.setMargins(dpx(8), 0, 0, 0);
        head.addView(plus, plp);
        add(wrap, head, MATCH_PARENT, WRAP_CONTENT);

        final EditText in = new EditText(this);
        in.setText(String.valueOf(value[0]));
        in.setTextSize(18);
        in.setTextColor(TXT);
        in.setBackground(roundStroke(FIELD, FIELD_STROKE, 14, 1, this));
        in.setPadding(dpx(16), dpx(12), dpx(16), dpx(12));
        in.setSingleLine(true);
        in.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        in.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        in.setTextDirection(View.TEXT_DIRECTION_LTR);
        in.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        add(wrap, in, MATCH_PARENT, dpx(52), dpx(8));

        minus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) {
                value[0] = Math.max(1, value[0] - 1);
                in.setText(String.valueOf(value[0]));
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) {
                value[0] = Math.min(1000, value[0] + 1);
                in.setText(String.valueOf(value[0]));
            }
        });

        final TextView err = text(this, "اكتب رقم من 1 لـ1000 Mbps", 11, RED, false);
        err.setVisibility(View.GONE);
        err.setPadding(dpx(2), dpx(4), dpx(2), 0);
        add(wrap, err, MATCH_PARENT, WRAP_CONTENT);

        in.addTextChangedListener(new TextWatcher() {
            public void afterTextChanged(Editable e) {
                String t = e.toString().trim().replace(',', '.').replace('٫', '.');
                double d;
                try { d = Double.parseDouble(t); } catch (Exception ex) { d = Double.NaN; }
                boolean bad = Double.isNaN(d) || d < 1 || d > 1000;
                err.setText(Double.isNaN(d) ? "ده مش رقم — اكتب رقم من 1 لـ1000 Mbps"
                        : "السرعة من 1 لـ1000 Mbps");
                err.setVisibility(bad ? View.VISIBLE : View.GONE);
                if (!bad) value[0] = (int) Math.round(d);
            }
            public void beforeTextChanged(CharSequence s2, int a2, int b2, int c2) { }
            public void onTextChanged(CharSequence s2, int a2, int b2, int c2) { }
        });
        return wrap;
    }

    private void applyLimit(Host h, int upKbps, int downKbps) throws Exception {
        /* Enabling the global shaper and writing the per-device rule are two calls. If the rule does
           not land, the shaper is put back the way it was, and every step is confirmed by reading the
           router back instead of trusting the reply. */
        Map<String, String> tc = router.get("TC", "0,0,0,0,0,0", "enable", "upTotalBW", "downTotalBW", "linkType");
        String en = val(tc, "enable");
        boolean enabledHere = false;
        if ("0".equals(en) || en.isEmpty()) {
            int upTotal = parseInt(val(tc, "upTotalBW"));
            int downTotal = parseInt(val(tc, "downTotalBW"));
            if (upTotal <= 0 || downTotal <= 0) {
                try {
                    Map<String, String> dsl = router.get("WAN_DSL_INTF_CFG", "0,0,0,0,0,0",
                            "upstreamCurrRate", "downstreamCurrRate");
                    downTotal = parseInt(val(dsl, "downstreamCurrRate"));
                    upTotal = parseInt(val(dsl, "upstreamCurrRate"));
                } catch (Throwable ignored) { }
            }
            if (upTotal <= 0) upTotal = 20000;
            if (downTotal <= 0) downTotal = 100000;
            router.set("TC", "0,0,0,0,0,0", "enable=3", "upTotalBW=" + upTotal,
                    "downTotalBW=" + downTotal, "linkType=0");
            enabledHere = true;
            String now = val(router.get("TC", "0,0,0,0,0,0", "enable"), "enable");
            if ("0".equals(now) || now.isEmpty()) {
                throw new Exception("تنظيم السرعة ماشتغلش على الراوتر");
            }
        }
        long ipNum = ipToNum(h.ip);
        String existing = null;
        List<Map<String, String>> rules = router.list("TC_RULE", "startIP", "endIP");
        for (Map<String, String> r : rules) {
            if (val(r, "startIP").equals(String.valueOf(ipNum))) existing = val(r, "__stack");
        }
        if (upKbps <= 0 && downKbps <= 0) {
            if (existing != null) {
                router.del("TC_RULE", existing);
                if (stackExists("TC_RULE", "startIP", existing)) {
                    throw new Exception("حد السرعة لسه موجود بعد الحذف");
                }
            }
            return;
        }
        String[] attrs = {
                "startIP=" + ipNum, "endIP=" + ipNum, "startPort=0", "endPort=0",
                "protocol=0", "precedence=0",
                "upMinBW=0", "upMaxBW=" + (upKbps * 1000),
                "downMinBW=0", "downMaxBW=" + (downKbps * 1000),
                "enable=1", "flag=1"
        };
        try {
            if (existing != null) router.set("TC_RULE", existing, attrs);
            else router.add("TC_RULE", null, attrs);
            if (findStack("TC_RULE", "startIP", String.valueOf(ipNum)) == null) {
                throw new Exception("حد السرعة مترحبش");
            }
        } catch (Throwable e) {
            if (enabledHere) {
                try { router.set("TC", "0,0,0,0,0,0", "enable=0"); } catch (Throwable ignored) { }
            }
            throw e;
        }
    }

    /* ------------------------------------------------------------------ the router's certificate */

    /**
     * The router answered with a different certificate from the one this phone learned. Two things
     * cause that: the router was replaced, or somebody on the same Wi-Fi is answering in its place.
     * The app cannot tell which, so it says both and lets him decide, showing both fingerprints.
     */
    void pinTrustSheet(final String ip) {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFFFFFFFF, 24, this));
        sheet.setPadding(dpx(18), dpx(18), dpx(18), dpx(18));

        add(sheet, text(this, "شهادة الراوتر اتغيرت", 18, TXT, true), MATCH_PARENT, WRAP_CONTENT);
        TextView sub = text(this, "شهادة الراوتر اللي بترد عليك دلوقتي غير الشهادة اللي الموبايل حفظها أول مرة دخلت "
                + "على الراوتر ده. ده يحصل لو الراوتر اتغير، أو اتفرمت، أو خد تحديث غيّر شهادته. "
                + "ولو مفيش حاجة من دي حصلت، يبقى ممكن حد تاني على نفس الواي فاي بيحاول ياخد باسورد الراوتر.\n\n"
                + "البصمة القديمة والمشغولة دلوقتي تحت. لو انت اللي غيرت الراوتر أو حدّثته، اقبل الجديدة وكمّل عادي؛ "
                + "ولو مش متأكد، سيبها زي ما هي واقفل — الاتصال مش هيكمل غير لما تقرر.", 13, MUTED, false);
        sub.setPadding(0, dpx(8), 0, 0);
        add(sheet, sub, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout fp = cardBox();
        String was = Pins.shortForm(Pins.pinned(ip));
        String now = Pins.shortForm(Pins.current(ip));
        add(fp, infoRow("البصمة القديمة (المحفوظة)", was.isEmpty() ? "لسه ماتسجلتش" : was, was.isEmpty() ? MUTED : GREEN),
                MATCH_PARENT, WRAP_CONTENT);
        add(fp, divider(), MATCH_PARENT, 1);
        add(fp, infoRow("البصمة الجديدة (اللي بترد دلوقتي)", now.isEmpty() ? "—" : now, RED), MATCH_PARENT, WRAP_CONTENT);
        add(sheet, fp, MATCH_PARENT, WRAP_CONTENT, dpx(14));

        /* the emphasised button never changes trust: it is the one that leaves everything as it is */
        TextView cancel = bigButton("تمام، ارفض الشهادة الجديدة");
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        add(sheet, cancel, MATCH_PARENT, dpx(48), dpx(16));

        TextView acceptHint = text(this, "لو انت اللي غيّرت الراوتر أو حدّثته، دوس هنا: البصمة الجديدة هتتحفظ مكان "
                + "القديمة، والمرة الجاية هتقارن بيها.", 11, MUTED, false);
        acceptHint.setPadding(0, dpx(14), 0, dpx(6));
        add(sheet, acceptHint, MATCH_PARENT, WRAP_CONTENT);

        TextView trust = text(this, "اقبل الشهادة الجديدة وكمّل", 15, RED, true);
        trust.setGravity(Gravity.CENTER);
        trust.setBackground(roundStroke(0x00FFFFFF, 0xFFF0C9CB, 14, 1, this));
        trust.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Pins.trust(ip);
                router.clearPinChanged();
                overlay.setVisibility(View.GONE);
                showConnect();
                toast("الشهادة الجديدة اتسجلت — دوس اتصال");
            }
        });
        add(sheet, trust, MATCH_PARENT, dpx(48), dpx(12));

        ScrollView sc = new ScrollView(this);
        sc.addView(sheet, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        placeSheet(sc, 0, 30);
    }

    /** What this phone knows about the router's certificate, and the one control that changes it. */
    void showPinSheet() {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFFFFFFFF, 24, this));
        sheet.setPadding(dpx(18), dpx(18), dpx(18), dpx(18));

        add(sheet, text(this, "ثقة شهادة الراوتر", 18, TXT, true), MATCH_PARENT, WRAP_CONTENT);
        TextView sub = text(this, "أول مرة التطبيق يدخل على الراوتر بيسجل شهادته، وبعد كده يرفض أي شهادة تانية. "
                + "ده اللي بيمنع حد على نفس الواي فاي إنه ينتحل الراوتر وياخد الباسورد.", 13, MUTED, false);
        sub.setPadding(0, dpx(8), 0, 0);
        add(sheet, sub, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout fp = cardBox();
        add(fp, infoRow("الراوتر", router.host, 0), MATCH_PARENT, WRAP_CONTENT);
        add(fp, divider(), MATCH_PARENT, 1);
        add(fp, infoRow("الشهادة المسجلة",
                Pins.has(router.host) ? Pins.shortForm(Pins.pinned(router.host)) : "لسه ماتسجلتش",
                Pins.has(router.host) ? GREEN : MUTED), MATCH_PARENT, WRAP_CONTENT);
        add(sheet, fp, MATCH_PARENT, WRAP_CONTENT, dpx(14));

        if (Pins.has(router.host)) {
            TextView forget = text(this, "نسيت شهادة الراوتر — سجّلها من جديد", 15, RED, true);
            forget.setGravity(Gravity.CENTER);
            forget.setBackground(roundStroke(0x00FFFFFF, 0xFFF0C9CB, 14, 1, this));
            forget.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Pins.forget(router.host);
                    overlay.setVisibility(View.GONE);
                    showSettings();
                    toast("شهادة الراوتر اتمسحت — أول اتصال هيسجل الشهادة اللي بترد");
                }
            });
            add(sheet, forget, MATCH_PARENT, dpx(48), dpx(16));
        }

        TextView close = text(this, "تمام", 13, MUTED, true);
        close.setGravity(Gravity.CENTER);
        close.setPadding(0, dpx(14), 0, 0);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        add(sheet, close, MATCH_PARENT, dpx(44));

        ScrollView sc = new ScrollView(this);
        sc.addView(sheet, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        placeSheet(sc, 0, 30);
    }

    /* ------------------------------------------------------------------ ways into a guest invite */

    /** «امسح كود دعوة» asks which way: the camera, or a typed code. Never one without the other. */
    void inviteWaysIn() {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFFFFFFFF, 24, this));
        sheet.setPadding(dpx(18), dpx(18), dpx(18), dpx(18));

        add(sheet, text(this, "دخول الضيف", 18, TXT, true), MATCH_PARENT, WRAP_CONTENT);
        TextView sub = text(this, "امسح الكود بكاميرا الموبايل، أو اكتب الكود القصير اللي مع صاحب البيت.", 13, MUTED, false);
        sub.setPadding(0, dpx(6), 0, 0);
        add(sheet, sub, MATCH_PARENT, WRAP_CONTENT);

        TextView scan = bigButton("امسح الكود بالكاميرا");
        scan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                scanInvite();
            }
        });
        add(sheet, scan, MATCH_PARENT, dpx(48), dpx(20));

        TextView type = text(this, "اكتب الكود", 15, ACCENT, true);
        type.setGravity(Gravity.CENTER);
        type.setBackground(roundStroke(0x00FFFFFF, 0xFFCFE3D6, 16, 1, this));
        type.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                typeCodeDialog();
            }
        });
        add(sheet, type, MATCH_PARENT, dpx(48), dpx(12));

        TextView cancel = text(this, "إلغاء", 13, MUTED, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dpx(14), 0, 0);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        add(sheet, cancel, MATCH_PARENT, dpx(44));

        placeSheetWrap(sheet, 12, 120);
    }

    /** Typing the six-character code, or pasting the full invite, both land on the same guest view. */
    void typeCodeDialog() {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFFFFFFFF, 24, this));
        sheet.setPadding(dpx(18), dpx(18), dpx(18), dpx(18));

        add(sheet, text(this, "اكتب الكود", 18, TXT, true), MATCH_PARENT, WRAP_CONTENT);
        TextView sub = text(this, "الصق كود الضيف اللي وصلك (بالحروف والشرطات زي ما هو)، أو الكود الطويل بتاع الإذن، أو الكود السريع لو انت على الموبايل اللي عمل الإذن.", 13, MUTED, false);
        sub.setPadding(0, dpx(6), 0, 0);
        add(sheet, sub, MATCH_PARENT, WRAP_CONTENT);

        final EditText in = field("", false);
        in.setHint("042F-63V7-...");
        in.setTextSize(18);
        in.setGravity(Gravity.CENTER);
        in.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        in.setTextDirection(View.TEXT_DIRECTION_LTR);
        add(sheet, in, MATCH_PARENT, dpx(56), dpx(16));

        final TextView err = text(this, "", 11, RED, false);
        err.setVisibility(View.GONE);
        err.setPadding(dpx(2), dpx(6), dpx(2), 0);
        add(sheet, err, MATCH_PARENT, WRAP_CONTENT);

        TextView go = bigButton("افتح الإذن");
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String typed = in.getText().toString().trim();
                String problem = openTypedInvite(typed);
                if (problem == null) {
                    overlay.setVisibility(View.GONE);
                } else {
                    err.setText(problem);
                    err.setVisibility(View.VISIBLE);
                }
            }
        });
        add(sheet, go, MATCH_PARENT, dpx(48), dpx(16));

        TextView cancel = text(this, "إلغاء", 13, MUTED, true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, dpx(14), 0, 0);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        add(sheet, cancel, MATCH_PARENT, dpx(44));

        placeSheetWrap(sheet, 12, 120);
    }

    /**
     * Resolves what was typed. A full invite (waslatbayti://...) is checked exactly like a scanned
     * one. A six-character code is looked up in this phone's invites, which is what makes it work
     * without a camera; a guest's phone does not hold the invite, so it is told to use the QR or the
     * long code instead of being left guessing.
     */
    String openTypedInvite(String typed) {
        String t = typed == null ? "" : typed.trim();
        if (t.isEmpty()) return "اكتب الكود الأول";
        /* the six-character code only exists on the phone that made the invite */
        if (Invite.looksLikeCode(t)) {
            String want = Invite.normalizeCode(t);
            for (int i = usage.invites.size() - 1; i >= 0; i--) {
                Invite in = usage.invites.get(i);
                if (in.revoked || in.expired()) continue;
                if (want.equals(Invite.normalizeCode(in.code))) {
                    showInvite(in);
                    return null;
                }
            }
            return "الكود ده مش موجود على الموبايل ده. الكود القصير بيتفتح على موبايل صاحب البيت؛ استخدم الـQR أو الكود الطويل.";
        }
        /* everything else: the whole code, or a code sitting inside a longer message.
           The reader finds it, checks the tag before using any field, and says what went wrong. */
        InviteCode.Read read = InviteCode.read(this, t);
        if (read.invite != null) {
            showInvite(read.invite);
            return null;
        }
        return read.error;
    }

    /* ------------------------------------------------------------------ scanning an invite */

    static final int REQ_CAMERA = 51, REQ_SCAN = 52;

    /** Opens the camera scanner, asking for the camera first and saying why if it is refused. */
    void scanInvite() {
        if (checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, REQ_CAMERA);
            return;
        }
        try {
            startActivityForResult(new Intent(this, ScanActivity.class), REQ_SCAN);
        } catch (Throwable t) {
            toast("مش قادر أفتح الكاميرا: " + t.getClass().getSimpleName());
        }
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_CAMERA) return;
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (ok) {
            scanInvite();
        } else {
            toast("محتاج إذن الكاميرا عشان أمسح الكود — من إعدادات الموبايل: التطبيقات ← وصلة بيتي ← الأذونات");
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SCAN || res != RESULT_OK || data == null) return;
        if (data.getBooleanExtra("type_instead", false)) { typeCodeDialog(); return; }
        String code = data.getStringExtra("code");
        Invite in = Invite.parse(this, code);
        if (!in.error.isEmpty()) { toast(in.error); return; }
        showInvite(in);
    }

    /* ------------------------------------------------------------------ v57: usage, quota, guest */

    /**
     * Puts a sheet inside the overlay so it can never leave the screen: it fills the space above
     * the nav bar and the system inset, and scrolls when the content does not fit.
     */
    void placeSheet(View content, int sideDp, int topDp) {
        int navH = (nav != null && nav.getVisibility() == View.VISIBLE) ? dpx(68) : 0;
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
        sp.setMargins(dpx(sideDp), dpx(topDp), dpx(sideDp), navH + navInset + dpx(8));
        overlay.addView(content, sp);
    }

    /** A short sheet: it hugs its content and sits above the nav bar instead of filling the screen. */
    void placeSheetWrap(View content, int sideDp, int topDp) {
        int navH = (nav != null && nav.getVisibility() == View.VISIBLE) ? dpx(68) : 0;
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        sp.gravity = Gravity.BOTTOM;
        sp.setMargins(dpx(sideDp), dpx(topDp), dpx(sideDp), navH + navInset + dpx(8));
        overlay.addView(content, sp);
    }

    FrameLayout overlay() { return overlay; }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleInviteIntent(intent);
    }

    /**
     * A link opens the app on waslatbayti://invite/... . The scheme is public, so any page or app
     * can fire it: a link that arrives from outside never lands on the guest view by itself. It
     * asks first, and names the network the code claims so he can see what he is being pointed at.
     * The scanner inside the app is not affected.
     */
    private void handleInviteIntent(Intent in) {
        if (in == null || in.getData() == null) return;
        String u = in.getData().toString();
        if (u == null || !u.startsWith(Invite.PREFIX)) return;
        Invite inv = Invite.parse(this, u);
        if (!inv.error.isEmpty()) { toast(inv.error); return; }
        confirmExternalInvite(inv);
    }

    void confirmExternalInvite(final Invite inv) {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFFFFFFFF, 24, this));
        sheet.setPadding(dpx(18), dpx(18), dpx(18), dpx(18));

        add(sheet, text(this, "إذن من رابط خارج التطبيق", 18, TXT, true), MATCH_PARENT, WRAP_CONTENT);
        TextView sub = text(this, "الرابط ده مش جاي من ماسح التطبيق، وأي صفحة على النت تقدر تفتح رابط زي ده. "
                + "الكود بيقول إنه بيوصّلك على شبكة اسمها «" + inv.ssid + "» باسم «" + inv.guest + "».", 13, MUTED, false);
        sub.setPadding(0, dpx(8), 0, 0);
        add(sheet, sub, MATCH_PARENT, WRAP_CONTENT);

        TextView open = text(this, "افتحه", 15, ACCENT, true);
        open.setGravity(Gravity.CENTER);
        open.setBackground(roundStroke(0x00FFFFFF, 0xFFCFE3D6, 14, 1, this));
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                showInvite(inv);
            }
        });
        add(sheet, open, MATCH_PARENT, dpx(48), dpx(18));

        /* the emphasised choice is the one that changes nothing */
        TextView close = bigButton("لأ، سيبه");
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); }
        });
        add(sheet, close, MATCH_PARENT, dpx(48), dpx(12));

        ScrollView sc = new ScrollView(this);
        sc.addView(sheet, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        placeSheetWrap(sc, 12, 120);
    }

    void showOwnerDashboard() {
        markTab(0);
        if (connected) measureUsage();
        new Screens(this).ownerDashboard();
    }

    void showDeviceDetail(Host h) { new Screens(this).deviceDetail(h); }
    void showGuest() { new Screens(this).guest(); }
    void showAlerts() { new Screens(this).alerts(); }
    void showInvite(Invite in) { new Screens(this).inviteView(in); }

    void openQuotaSheet(String key, String title, Host h) {
        new Screens(this).quotaSheet(key, title, h);
    }

    void openDeviceByMac(String mac) {
        for (Host h : hosts) {
            if (h.mac != null && h.mac.equalsIgnoreCase(mac)) { showDeviceDetail(h); return; }
        }
        toast("الجهاز مش متصل دلوقتي");
    }

    String nameForMac(String mac) {
        for (Host h : hosts) {
            if (h.mac != null && h.mac.equalsIgnoreCase(mac)) return h.name;
        }
        return mac == null ? "جهاز" : mac;
    }

    /** Hands the code to whatever he uses to talk to the guest. */
    void shareCode(String code, Invite in) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, "كود الضيف بتاع وصلة بيتي:\n" + code
                    + "\n\nافتح التطبيق، اختار «اكتب الكود»، والصق الكود.");
            startActivity(Intent.createChooser(send, "ابعت كود الضيف"));
        } catch (Throwable t) {
            setClip(code);
            toast("مش قادر أفتح المشاركة — الكود اتنسخ");
        }
    }

    /* ------------------------------------------------------------------ measurement */

    boolean hasUsageAccess() {
        try {
            AppOpsManager ops = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    void openUsageAccess() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS));
        } catch (Throwable t) {
            toast("افتح إعدادات الاستخدام يدويًا");
        }
    }

    /**
     * Measures this phone's Wi-Fi traffic for the calendar month through Android's own counters.
     * Nothing else can be measured from here: the router reports no per-device bytes (BUILD.md),
     * so other devices stay unmeasured instead of being given a number.
     */
    void measureUsage() {
        usageAccess = hasUsageAccess();
        if (!usageAccess) return;
        try {
            NetworkStatsManager nsm = (NetworkStatsManager) getSystemService(Context.NETWORK_STATS_SERVICE);
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.set(java.util.Calendar.DAY_OF_MONTH, 1);
            cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
            cal.set(java.util.Calendar.MINUTE, 0);
            cal.set(java.util.Calendar.SECOND, 0);
            cal.set(java.util.Calendar.MILLISECOND, 0);
            long from = cal.getTimeInMillis();
            long now = System.currentTimeMillis();
            NetworkStats.Bucket b = nsm.querySummaryForDevice(ConnectivityManager.TYPE_WIFI, null, from, now);
            long total = b.getRxBytes() + b.getTxBytes();
            usage.rollIfNeeded();
            usage.total = total;
            usage.deviceUsage.put(UsageStore.SELF, total);
            usage.measuredAt = now;
            usage.measuredSource = "phone";
            usage.save(this);
            checkQuotaAlerts();
        } catch (Throwable t) {
            usageAccess = false;
        }
    }

    void checkQuotaAlerts() {
        UsageStore.Quota q = usage.peek(UsageStore.SELF);
        if (q.bytes <= 0) return;
        int pct = usage.percent(UsageStore.SELF);
        if (pct >= 50 && q.alert50) usage.addAlert(UsageStore.SELF, "الموبايل ده", "50", "وصلت 50% من كوتة الشهر");
        if (pct >= 80 && q.alert80) usage.addAlert(UsageStore.SELF, "الموبايل ده", "80", "وصلت 80% من كوتة الشهر");
        if (pct >= 100) {
            String what = "notify".equals(q.at100) ? "تنبيه فقط"
                    : "throttle".equals(q.at100) ? "بقلل السرعة" : "بقطع النت";
            usage.addAlert(UsageStore.SELF, "الموبايل ده", "100", "الكوتة خلصت: " + what);
        }
        usage.save(this);
    }

    /** Applies the choice made for 100% to the router when the owner picked an action. */
    void afterQuotaChange(final Host h, final String at100, final int speed) {
        if (h != null && ("throttle".equals(at100) || "cut".equals(at100))) {
            new Thread(new Runnable() {
                @Override public void run() {
                    String err = null;
                    try {
                        if ("throttle".equals(at100)) applyLimit(h, Math.max(1, speed / 2), Math.max(1, speed));
                    } catch (Throwable e) {
                        err = failMsg(e);
                    }
                    final String fe = err;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            toast(fe == null ? "اتطبق على الراوتر" : "الراوتر رفض: " + fe);
                            showOwnerDashboard();
                        }
                    });
                }
            }).start();
            return;
        }
        showOwnerDashboard();
    }

    /* ------------------------------------------------------------------ revoking a guest */

    void revokeInvite(final Invite in) {
        in.revoked = true;
        usage.save(this);
        toast("الإذن اتلغى");
        revokeSheet(in);
    }

    /**
     * The Wi-Fi password stays on the guest's phone after the invite ends, so revoking has to cut
     * the device at the router: the owner picks the guest's device here and it gets blocked by MAC.
     */
    void revokeSheet(final Invite in) {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        View dim = new View(this);
        dim.setBackgroundColor(0xCC000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { overlay.setVisibility(View.GONE); showGuest(); }
        });
        overlay.addView(dim, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sheet.setBackground(round(0xFFFFFFFF, 24, this));
        sheet.setPadding(dpx(18), dpx(16), dpx(18), dpx(18));

        add(sheet, text(this, "اقفل الضيف من الراوتر", 18, TXT, true), MATCH_PARENT, WRAP_CONTENT);
        TextView sub = text(this, "الإذن اتلغى، بس باسورد الواي فاي لسه مع " + in.guest
                + ". اختار جهازه من اللي متصلين دلوقتي، وهيتحظر من الراوتر.", 13, MUTED, false);
        sub.setPadding(0, dpx(6), 0, 0);
        add(sheet, sub, MATCH_PARENT, WRAP_CONTENT);

        for (final Host h : new ArrayList<Host>(hosts)) {
            if (!h.active) continue;
            LinearLayout row = hrow();
            row.setBackground(roundStroke(CARD, CARD_STROKE, 14, 1, this));
            row.setPadding(dpx(14), dpx(12), dpx(14), dpx(12));
            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.addView(text(this, h.name, 15, TXT, true), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            TextView ipm = text(this, h.ip + " · " + h.mac.replace(":", "-"), 11, MUTED, false);
            ipm.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            txt.addView(ipm, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
            tlp.weight = 1;
            row.addView(txt, tlp);
            row.addView(text(this, "احظر", 13, RED, true), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            row.setClickable(true);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    overlay.setVisibility(View.GONE);
                    blockHost(h);
                }
            });
            add(sheet, row, MATCH_PARENT, WRAP_CONTENT, dpx(10));
        }

        TextView change = text(this, "مش عارف جهازه؟ غيّر باسورد الواي فاي", 13, ACCENT, true);
        change.setGravity(Gravity.CENTER);
        change.setPadding(0, dpx(14), 0, 0);
        change.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                showNetwork();
            }
        });
        add(sheet, change, MATCH_PARENT, dpx(44));

        TextView close = bigButton("تمام");
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                showGuest();
            }
        });
        add(sheet, close, MATCH_PARENT, dpx(48), dpx(16));

        ScrollView sc = new ScrollView(this);
        sc.addView(sheet, new ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        placeSheet(sc, 0, 30);
    }

    /** Joining the guest's Wi-Fi from the token: system dialog on 10+, clipboard on older phones. */
    void joinWifi(final String s, final String p) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                WifiNetworkSpecifier spec = new WifiNetworkSpecifier.Builder()
                        .setSsid(s).setWpa2Passphrase(p).build();
                NetworkRequest req = new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .setNetworkSpecifier(spec).build();
                ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
                cm.requestNetwork(req, new ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(Network n) { toast("اتوصلت بالواي فاي"); }
                    @Override public void onUnavailable() { toast("مقدرتش أوصل لوحدي — انسخ الباسورد"); }
                });
                return;
            } catch (Throwable t) {
                setClip(p);
                toast("الباسورد اتنسخ — جربه من إعدادات الواي فاي");
                return;
            }
        }
        setClip(p);
        toast("الباسورد اتنسخ — الصقه في إعدادات الواي فاي");
    }

    /* ------------------------------------------------------------------ formatting */

    private static String val(Map<String, String> m, String k) {
        String v = m == null ? null : m.get(k);
        return v == null ? "" : v;
    }

    private static int parseInt(String s) {
        try { return (int) Double.parseDouble(s.trim()); } catch (Exception e) { return 0; }
    }

    private static long parseLong(String s) {
        try { return (long) Double.parseDouble(s.trim()); } catch (Exception e) { return 0; }
    }

    private static long ipToNum(String ip) {
        try {
            String[] p = ip.split("\\.");
            long n = 0;
            for (int i = 0; i < 4; i++) n = (n << 8) | (Integer.parseInt(p[i]) & 0xFF);
            return n;
        } catch (Exception e) { return 0; }
    }

    private static String ipFromNum(String s) {
        try {
            long n = Long.parseLong(s.trim());
            return ((n >> 24) & 0xFF) + "." + ((n >> 16) & 0xFF) + "." + ((n >> 8) & 0xFF) + "." + (n & 0xFF);
        } catch (Exception e) { return s; }
    }

    private static String bytes(long b) {
        if (b < 0) return "—";
        if (b >= 1073741824L) return String.format(Locale.US, "%.2f", b / 1073741824.0);
        if (b >= 1048576L) return String.format(Locale.US, "%.1f", b / 1048576.0);
        if (b >= 1024L) return String.format(Locale.US, "%.0f", b / 1024.0);
        return String.valueOf(b);
    }

    private static String unit(long b) {
        if (b < 0) return "";
        if (b >= 1073741824L) return "GB";
        if (b >= 1048576L) return "MB";
        if (b >= 1024L) return "KB";
        return "B";
    }

    private static String uptime(long sec) {
        if (sec <= 0) return "—";
        long d = sec / 86400, h = (sec % 86400) / 3600, m = (sec % 3600) / 60;
        if (d > 0) return d + " يوم " + String.format(Locale.US, "%02d:%02d", h, m);
        return String.format(Locale.US, "%02d:%02d", h, m);
    }

    /* ------------------------------------------------------------------ custom views */

    static class Toggle extends View {
        private boolean checked;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Toggle(Context c, boolean on) { super(c); checked = on; }

        void setChecked(boolean b) { checked = b; invalidate(); }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            p.setColor(checked ? ACCENT : 0xFF3A4152);
            cv.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, p);
            p.setColor(0xFFFFFFFF);
            float r = h / 2 - dp(getContext(), 3);
            /* The screen is right-to-left, so «on» sits on the left: a switch that kept the
               left-to-right knob position read as on while it was off. Every switch in the app is
               this one view, so the mirror lives here and nowhere else. */
            boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            float cx = checked == rtl ? h / 2 : w - h / 2;
            cv.drawCircle(cx, h / 2, r, p);
        }
    }

    static class Bars extends View {
        private final List<Float> down, up;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);

        Bars(Context c, List<Float> d, List<Float> u) {
            super(c);
            down = new ArrayList<Float>(d);
            up = new ArrayList<Float>(u);
            while (down.size() < 18) down.add(0f);
            while (up.size() < 18) up.add(0f);
            tp.setColor(0xFF7C8598);
            tp.setTextSize(dp(c, 11f));
            tp.setAntiAlias(true);
            grid.setColor(0xFFE7E9EE);
            grid.setStrokeWidth(Math.max(1f, dp(c, 1)));
        }

        /** Rounds the top of the scale up to a readable number, so bar length means something. */
        private static float niceMax(float v) {
            if (v <= 1f) return 1f;
            float[] steps = {1f, 2f, 5f, 10f, 20f, 25f, 50f, 100f, 200f, 500f, 1000f};
            for (float st : steps) if (v <= st) return st;
            return (float) Math.ceil(v / 1000f) * 1000f;
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            int n = 18;
            float axisL = dp(getContext(), 34);
            float plotL = axisL, plotR = w - dp(getContext(), 6);
            float plotT = dp(getContext(), 10), plotB = h - dp(getContext(), 15);
            float peak = 0f;
            for (int i = 0; i < n; i++) {
                peak = Math.max(peak, down.get(i));
                peak = Math.max(peak, up.get(i));
            }
            float scale = niceMax(peak);

            /* one format for every mark on the axis: 100 / 50 / 0, never 100 / 50.0 / 0.0 */
            String axisFormat = scale >= 10f ? "%.0f" : "%.1f";
            for (int k = 0; k <= 2; k++) {
                float val = scale * k / 2f;
                float y = plotB - (plotB - plotT) * k / 2f;
                cv.drawLine(plotL, y, plotR, y, grid);
                cv.drawText(String.format(Locale.US, axisFormat, val),
                        dp(getContext(), 2), y + dp(getContext(), 3.5f), tp);
            }

            float slot = (plotR - plotL) / n;
            float bw = Math.max(dp(getContext(), 2), slot * 0.30f);
            float inner = bw * 2 + dp(getContext(), 1);
            for (int i = 0; i < n; i++) {
                float x = plotR - (i + 1) * slot + (slot - inner) / 2f;
                float dh = (down.get(i) / scale) * (plotB - plotT);
                float uh = (up.get(i) / scale) * (plotB - plotT);
                int alpha = 235 - i * 10;
                if (alpha < 70) alpha = 70;
                p.setColor((alpha << 24) | 0x007C6CF6);
                cv.drawRoundRect(new RectF(x, plotB - dh, x + bw, plotB), bw / 3f, bw / 3f, p);
                p.setColor((alpha << 24) | 0x002FD07A);
                cv.drawRoundRect(new RectF(x + bw + dp(getContext(), 1), plotB - uh,
                        x + inner, plotB), bw / 3f, bw / 3f, p);
            }

            grid.setColor(0xFF3A4256);
            cv.drawLine(plotL, plotB, plotR, plotB, grid);
            grid.setColor(0xFFE7E9EE);

            tp.setTextAlign(Paint.Align.LEFT);
            cv.drawText("-60 د", plotL, h - dp(getContext(), 3), tp);
            tp.setTextAlign(Paint.Align.CENTER);
            cv.drawText("-30 د", (plotL + plotR) / 2f, h - dp(getContext(), 3), tp);
            tp.setTextAlign(Paint.Align.RIGHT);
            cv.drawText("الآن", plotR, h - dp(getContext(), 3), tp);
            tp.setTextAlign(Paint.Align.LEFT);
        }
    }
}

