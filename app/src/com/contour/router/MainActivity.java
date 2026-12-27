package com.contour.router;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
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

    private FrameLayout root, content, overlay;
    private LinearLayout nav;
    private int tab = 0;
    private boolean connected = false, busy = false;

    private String modelName = "VN020-F3";
    private String ssid = "", psk = "", hiddenSsid = "0";
    private String beaconType = "11i", wpaAuth = "PSKAuthentication", wpaEnc = "AESEncryption";
    private String wlanStack = "0,0,0,0,0,0";
    private boolean wlanLoaded = false;

    private long rxBytes = -1, txBytes = -1;
    private long prevRx = -1, prevTx = -1, prevTs = 0;
    private double downMbps = 0, upMbps = 0;
    private final List<Float> history = new ArrayList<Float>();
    private long uptimeSec = -1;

    private final List<Host> hosts = new ArrayList<Host>();
    private final List<Host> blocked = new ArrayList<Host>();
    private final Map<String, int[]> limits = new HashMap<String, int[]>();
    private String filter = "";
    private SharedPreferences prefs;
    private TextView matrixView;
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
        prefs = getSharedPreferences("contour", MODE_PRIVATE);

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
        nav.setBackgroundColor(0xFF0C0F16);
        nav.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        nav.setPadding(dpx(4), dpx(6), dpx(4), dpx(6));
        nav.setVisibility(View.GONE);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(MATCH_PARENT, dpx(68));
        np.gravity = Gravity.BOTTOM;
        root.addView(nav, np);

        rebuildNav();
        try {
            showConnect();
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

    private int dpx(float v) { return dp(this, v); }

    /* ------------------------------------------------------------------ layout helpers */

    private LinearLayout hrow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    private void add(LinearLayout p, View v, int w, int h) { add(p, v, w, h, 0); }

    private void add(LinearLayout p, View v, int w, int h, int topMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.topMargin = topMargin;
        p.addView(v, lp);
    }

    private LinearLayout body(boolean scroll) {
        content.removeAllViews();
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        body.setGravity(Gravity.TOP);
        body.setPadding(dpx(18), dpx(26), dpx(18), dpx(20));
        if (scroll) {
            ScrollView sv = new ScrollView(this);
            sv.setFillViewport(false);
            sv.addView(body, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            content.addView(sv, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        } else {
            content.addView(body, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }
        return body;
    }

    private LinearLayout header(String t, String count) {
        LinearLayout r = hrow();
        TextView title = text(this, t, 24, TXT, true);
        add(r, title, WRAP_CONTENT, WRAP_CONTENT);
        if (count != null) {
            TextView b = text(this, count, 12, MUTED, false);
            b.setGravity(Gravity.CENTER);
            b.setBackground(roundStroke(0xFF12161F, STROKE, 9, 1, this));
            b.setMinWidth(dpx(26));
            b.setPadding(dpx(7), dpx(4), dpx(7), dpx(4));
            add(r, b, WRAP_CONTENT, WRAP_CONTENT, 0);
            ((LinearLayout.LayoutParams) b.getLayoutParams()).setMargins(dpx(10), 0, 0, 0);
        }
        Space sp = new Space(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1);
        slp.weight = 1;
        r.addView(sp, slp);
        return r;
    }

    private LinearLayout sectionRow(String label, int count) {
        LinearLayout r = hrow();
        r.setPadding(0, dpx(18), dpx(2), dpx(8));
        add(r, text(this, label, 13, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        TextView b = text(this, String.valueOf(count), 12, MUTED, false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(roundStroke(0xFF12161F, STROKE, 9, 1, this));
        b.setMinWidth(dpx(26));
        b.setPadding(dpx(7), dpx(4), dpx(7), dpx(4));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        blp.setMargins(dpx(10), 0, 0, 0);
        r.addView(b, blp);
        Space sp = new Space(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1);
        slp.weight = 1;
        r.addView(sp, slp);
        return r;
    }

    private LinearLayout cardBox() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 18, this));
        c.setPadding(dpx(16), dpx(4), dpx(16), dpx(4));
        return c;
    }

    private EditText field(String value, boolean password) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextSize(15);
        e.setTextColor(TXT);
        e.setHintTextColor(MUTED);
        e.setBackground(round(FIELD, 14, this));
        e.setPadding(dpx(14), dpx(13), dpx(14), dpx(13));
        e.setSingleLine(true);
        e.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
        e.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private TextView bigButton(String s) {
        TextView b = text(this, s, 16, 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFF8B7CF8, 0xFF6A5AE0});
        g.setCornerRadius(dpx(16));
        b.setBackground(g);
        b.setPadding(0, dpx(16), 0, dpx(16));
        return b;
    }

    private LinearLayout circleButton(int icon, int color) {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER);
        b.setBackground(circle(0xFF1A1F2B, this));
        b.addView(new Icon(this, icon, color, 17), new LinearLayout.LayoutParams(dpx(17), dpx(17)));
        return b;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    /* ------------------------------------------------------------------ nav */

    private void rebuildNav() {
        nav.removeAllViews();
        String[] labels = {"الأجهزة", "الحظر", "الشبكة", "الاستهلاك", "الإعدادات"};
        int[] icons = {Icon.PHONE, Icon.BAN, Icon.GLOBE, Icon.CHART, Icon.SUN};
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
        tab = idx;
        rebuildNav();
        switch (idx) {
            case 0: showDevices(); break;
            case 1: showBlock(); break;
            case 2: showNetwork(); break;
            case 3: showUsage(); break;
            default: showSettings(); break;
        }
    }

    private void setNavVisible(boolean v) {
        nav.setVisibility(v ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT);
        p.bottomMargin = v ? dpx(68) : 0;
        content.setLayoutParams(p);
    }

    /* ------------------------------------------------------------------ connect */

    private void showConnect() {
        connected = false;
        setNavVisible(false);
        LinearLayout col = body(true);
        col.setPadding(dpx(20), dpx(30), dpx(20), dpx(24));

        add(col, header("الاتصال", null), MATCH_PARENT, WRAP_CONTENT);

        final TextView diag = text(this, "", 10, 0xFF3A4152, false);
        diag.setGravity(Gravity.RIGHT);
        add(col, diag, MATCH_PARENT, WRAP_CONTENT, dpx(4));

        matrixView = text(this, "TLS 1.0 + AES128-CBC-SHA", 11, 0xFF9AA4BA, false);
        matrixView.setTypeface(android.graphics.Typeface.MONOSPACE);
        matrixView.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        matrixView.setGravity(Gravity.LEFT);
        matrixView.setTextIsSelectable(true);
        matrixView.setPadding(dpx(10), dpx(8), dpx(10), dpx(8));
        matrixView.setBackground(round(0xFF10131B, 10, this));
        add(col, matrixView, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        TextView shareBtn = text(this, "مشاركة النتيجة", 12, ACCENT, true);
        shareBtn.setGravity(Gravity.CENTER);
        shareBtn.setBackground(round(CARD, 12, this));
        shareBtn.setPadding(0, dpx(10), 0, dpx(10));
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareResult(); }
        });
        add(col, shareBtn, MATCH_PARENT, WRAP_CONTENT, dpx(6));

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setPadding(0, dpx(44), 0, dpx(30));

        FrameLayout circle = new FrameLayout(this);
        GradientDrawable outer = new GradientDrawable();
        outer.setShape(GradientDrawable.OVAL);
        outer.setColor(0xFF10131B);
        outer.setStroke(dpx(1), 0xFF2A2545);
        circle.setBackground(outer);
        Icon ri = new Icon(this, Icon.ROUTER, ACCENT, 54);
        FrameLayout.LayoutParams rip = new FrameLayout.LayoutParams(dpx(54), dpx(54));
        rip.gravity = Gravity.CENTER;
        circle.addView(ri, rip);
        add(hero, circle, dpx(148), dpx(148));

        TextView mn = text(this, "TP-Link " + modelName, 13, MUTED, false);
        mn.setPadding(0, dpx(16), 0, 0);
        add(hero, mn, WRAP_CONTENT, WRAP_CONTENT);
        add(col, hero, MATCH_PARENT, WRAP_CONTENT, dpx(14));

        LinearLayout card = cardBox();
        final EditText nameField = field(prefs.getString("user", "admin"), false);
        final EditText ipField = field(prefs.getString("ip", "192.168.1.1"), false);
        final EditText pwdField = field(prefs.getString("pwd", ""), true);
        fieldRow(card, "اسم المستخدم", nameField, false);
        fieldRow(card, "IP الراوتر", ipField, false);
        fieldRow(card, "الباسورد", pwdField, true);
        add(col, card, MATCH_PARENT, WRAP_CONTENT, dpx(6));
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
        add(col, probeBig, MATCH_PARENT, dpx(54), dpx(14));


        final TextView status = text(this, "", 13, GREEN, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dpx(16), 0, dpx(6));
        status.setVisibility(View.GONE);
        add(col, status, MATCH_PARENT, WRAP_CONTENT);

        final TextView btn = bigButton("اتصال");
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String ip = ipField.getText().toString().trim();
                final String pwd = pwdField.getText().toString();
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
                            prefs.edit().putString("ip", ip).putString("pwd", pwd)
                                    .putString("user", user).apply();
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
                                    showDiag(ip, "تم الدخول — تحت بيانات التشخيص");
                                } else {
                                    final String msg = err == null || err.isEmpty() ? "مش قادر أدخل" : err;
                                    status.setText(msg);
                                    status.setTextColor(RED);
                                    status.setVisibility(View.VISIBLE);
                                    showDiag(ip, msg);
                                }
                            }
                        });
                    }
                }).start();
            }
        });
        add(col, btn, MATCH_PARENT, dpx(54), dpx(8));

        LinearLayout fileRow = hrow();
        TextView dlBtn = text(this, "تنزيل ملفات الراوتر", 12.5f, ACCENT, true);
        dlBtn.setGravity(Gravity.CENTER);
        dlBtn.setBackground(round(CARD, 12, this));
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

        TextView shBtn = text(this, "مشاركة الملفات", 12.5f, MUTED, true);
        shBtn.setGravity(Gravity.CENTER);
        shBtn.setBackground(round(CARD, 12, this));
        shBtn.setPadding(0, dpx(12), 0, dpx(12));
        shBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareFiles(); }
        });
        LinearLayout.LayoutParams fl2 = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        fl2.weight = 2;
        fl2.setMargins(dpx(8), 0, 0, 0);
        fileRow.addView(shBtn, fl2);

        add(col, fileRow, MATCH_PARENT, WRAP_CONTENT, dpx(10));

        TextView openProbe = text(this, "الفحص بيقرا بيانات الراوتر من غير أي باسورد", 11.5f, 0xFF6E7891, false);
        openProbe.setGravity(Gravity.CENTER);
        openProbe.setPadding(0, dpx(12), 0, 0);
        add(col, openProbe, MATCH_PARENT, WRAP_CONTENT);

        TextView diagBtn = text(this, "تشخيص الاتصال", 12.5f, MUTED, false);
        diagBtn.setGravity(Gravity.CENTER);
        diagBtn.setPadding(0, dpx(16), 0, dpx(6));
        diagBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showDiag(ipField.getText().toString().trim(), null);
            }
        });
        add(col, diagBtn, MATCH_PARENT, WRAP_CONTENT);

        diag.post(new Runnable() {
            @Override public void run() {
                diag.setText("v2  " + root.getWidth() + "x" + root.getHeight()
                        + "  d" + getResources().getDisplayMetrics().density
                        + "  n" + col.getChildCount()
                        + "  h" + col.getHeight()
                        + "  c" + card.getHeight());
            }
        });
    }

    private void fieldRow(LinearLayout card, String label, final EditText f, boolean eye) {
        LinearLayout r = hrow();
        r.setPadding(0, dpx(10), 0, dpx(10));
        add(r, text(this, label, 13, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        flp.weight = 1;
        flp.setMargins(dpx(14), 0, 0, 0);
        r.addView(f, flp);
        if (eye) {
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
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dpx(34), dpx(34));
            elp.setMargins(dpx(10), 0, 0, 0);
            r.addView(eyeBtn, elp);
        }
        add(card, r, MATCH_PARENT, WRAP_CONTENT);
    }

    /* ------------------------------------------------------------------ diag */

    private void showDiag(final String ip, String errMsg) {
        LinearLayout page = body(false);
        add(page, header("تشخيص", null), MATCH_PARENT, WRAP_CONTENT);

        TextView note = text(this, "ابعت صورة الشاشة دي. الرسالة: " + (errMsg == null ? "—" : errMsg),
                12, MUTED, false);
        note.setPadding(0, dpx(8), 0, dpx(10));
        add(page, note, MATCH_PARENT, WRAP_CONTENT);

        final TextView tv = text(this, "بجرب…", 10, TXT, false);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        tv.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        tv.setGravity(Gravity.LEFT);
        tv.setPadding(dpx(12), dpx(12), dpx(12), dpx(12));
        tv.setBackground(round(CARD, 14, this));

        ScrollView sv = new ScrollView(this);
        sv.addView(tv, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(MATCH_PARENT, 0);
        slp.weight = 1;
        page.addView(sv, slp);

        final String[] full = {""};

        LinearLayout btns = hrow();
        TextView copy = text(this, "نسخ", 14, TXT, true);
        copy.setGravity(Gravity.CENTER);
        copy.setBackground(round(CARD, 14, this));
        copy.setPadding(0, dpx(14), 0, dpx(14));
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

        TextView back = text(this, "رجوع", 14, MUTED, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(round(CARD, 14, this));
        back.setPadding(0, dpx(14), 0, dpx(14));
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
                if (loginTrace != null && !loginTrace.isEmpty()) {
                    sb.append("=== login trace\n").append(loginTrace).append("\n");
                }
                String dataTrace = router.dataTrace();
                if (dataTrace != null && !dataTrace.isEmpty()) {
                    sb.append("=== data trace\n").append(dataTrace).append("\n");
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

    private void startMatrixProbe() {
        new Thread(new Runnable() {
            @Override public void run() {
                try { RouterClient.bindToWifi(MainActivity.this); } catch (Throwable ignored) { }
                String ip = gatewayAddress();
                if (ip == null || ip.isEmpty()) ip = "192.168.1.1";
                final String r = HelloProbe.compact(ip, 443);
                try {
                    java.io.File dir = getExternalFilesDir(null);
                    if (dir == null) dir = getFilesDir();
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(new java.io.File(dir, "matrix.txt"));
                    fo.write(r.getBytes("UTF-8"));
                    fo.close();
                } catch (Throwable ignored) { }
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (matrixView != null) matrixView.setText(r);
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
        tv.setBackground(round(CARD, 12, this));
        add(page, tv, MATCH_PARENT, WRAP_CONTENT, dpx(10));

        TextView share = bigButton("مشاركة الملفات (zip)");
        share.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { shareFiles(); }
        });
        add(page, share, MATCH_PARENT, dpx(52), dpx(14));

        TextView back = text(this, "رجوع", 14, MUTED, true);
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
            return "شبكة الموبايل: " + wm.getConnectionInfo().getSSID()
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
        hosts.clear();
        hosts.addAll(list);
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
        blocked.clear();
        blocked.addAll(list);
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
        limits.clear();
        for (Map<String, String> r : rules) {
            String ip = ipFromNum(val(r, "startIP"));
            int up = Math.round(parseInt(val(r, "upMaxBW")) / 1000f);
            int down = Math.round(parseInt(val(r, "downMaxBW")) / 1000f);
            int en = "1".equals(val(r, "enable")) ? 1 : 0;
            limits.put(ip, new int[]{up, down, en});
        }
    }

    private void loadUsage() {
        long rx = -1, tx = -1;
        try {
            Map<String, String> s = router.get("WAN_PPP_CONN_STATS", "0,0,0,0,0,0", "bytesSent", "bytesReceived");
            tx = parseLong(val(s, "bytesSent"));
            rx = parseLong(val(s, "bytesReceived"));
        } catch (Throwable ignored) { }
        if (rx <= 0 && tx <= 0) {
            try {
                List<Map<String, String>> st = router.list("IF_STS_ENTRY", "name", "bytesRx", "bytesTx");
                long a = 0, b = 0;
                for (Map<String, String> r : st) {
                    a += Math.max(0, parseLong(val(r, "bytesRx")));
                    b += Math.max(0, parseLong(val(r, "bytesTx")));
                }
                rx = a; tx = b;
            } catch (Throwable ignored) { }
        }
        long now = System.currentTimeMillis();
        if (prevRx >= 0 && rx >= prevRx && now > prevTs) {
            double secs = (now - prevTs) / 1000.0;
            downMbps = (rx - prevRx) * 8.0 / secs / 1000000.0;
            upMbps = (tx - prevTx) * 8.0 / secs / 1000000.0;
            history.add(0, (float) downMbps);
            while (history.size() > 18) history.remove(history.size() - 1);
        }
        prevRx = rx; prevTx = tx; prevTs = now;
        rxBytes = rx; txBytes = tx;
        try {
            Map<String, String> info = router.get("IGD_DEV_INFO", "0,0,0,0,0,0", "UpTime", "ModelName");
            uptimeSec = parseLong(val(info, "UpTime"));
            String m = val(info, "ModelName");
            if (!m.isEmpty() && !m.equals("0")) modelName = m;
        } catch (Throwable ignored) { }
    }

    /* ------------------------------------------------------------------ devices */

    private void showDevices() {
        final LinearLayout col = body(true);
        add(col, header("الأجهزة", String.valueOf(activeCount())), MATCH_PARENT, WRAP_CONTENT);

        LinearLayout search = hrow();
        search.setBackground(round(FIELD, 14, this));
        search.setPadding(dpx(14), 0, dpx(14), 0);
        final EditText sf = new EditText(this);
        sf.setHint("بحث");
        sf.setText(filter);
        sf.setTextSize(14);
        sf.setTextColor(TXT);
        sf.setHintTextColor(MUTED);
        sf.setBackground(null);
        sf.setSingleLine(true);
        sf.setGravity(Gravity.CENTER_VERTICAL);
        sf.addTextChangedListener(new TextWatcher() {
            public void afterTextChanged(Editable s) { filter = s.toString(); fillDevices(col); }
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
        });
        LinearLayout.LayoutParams sfp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        sfp.weight = 1;
        search.addView(sf, sfp);
        search.addView(new Icon(this, Icon.SEARCH, MUTED, 18), new LinearLayout.LayoutParams(dpx(18), dpx(18)));
        add(col, search, MATCH_PARENT, dpx(46), dpx(14));

        fillDevices(col);

        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (!connected || tab != 0) return;
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            loadHosts();
                            loadLimits();
                            ui.post(new Runnable() {
                                @Override public void run() { if (connected && tab == 0) fillDevices(col); }
                            });
                        } catch (Throwable ignored) { }
                    }
                }).start();
                ui.postDelayed(this, 8000);
            }
        }, 8000);
    }

    private void fillDevices(LinearLayout col) {
        while (col.getChildCount() > 2) col.removeViewAt(col.getChildCount() - 1);
        List<Host> wifi = new ArrayList<Host>();
        List<Host> wire = new ArrayList<Host>();
        for (Host h : hosts) {
            if (!h.active) continue;
            if (!filter.isEmpty() && !(h.name.toLowerCase().contains(filter.toLowerCase())
                    || h.ip.contains(filter) || h.mac.toLowerCase().contains(filter.toLowerCase()))) continue;
            if (h.type == 0) wire.add(h); else wifi.add(h);
        }
        add(col, sectionRow("واي فاي", wifi.size()), MATCH_PARENT, WRAP_CONTENT);
        for (Host h : wifi) add(col, deviceRow(h), MATCH_PARENT, WRAP_CONTENT, dpx(10));
        add(col, sectionRow("سلك", wire.size()), MATCH_PARENT, WRAP_CONTENT);
        for (Host h : wire) add(col, deviceRow(h), MATCH_PARENT, WRAP_CONTENT, dpx(10));
        if (wifi.isEmpty() && wire.isEmpty()) {
            TextView t = text(this, "مفيش أجهزة متصلة", 13, MUTED, false);
            t.setGravity(Gravity.CENTER);
            add(col, t, MATCH_PARENT, WRAP_CONTENT, dpx(40));
        }
    }

    private LinearLayout deviceRow(final Host h) {
        LinearLayout card = hrow();
        card.setBackground(round(CARD, 16, this));
        card.setPadding(dpx(12), dpx(12), dpx(14), dpx(12));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.setGravity(Gravity.RIGHT);
        TextView name = text(this, h.name, 15, TXT, true);
        name.setGravity(Gravity.RIGHT);
        TextView sub = text(this, h.ip + "  •  " + h.mac.replace(":", "-"), 11.5f, MUTED, false);
        sub.setPadding(0, dpx(4), 0, 0);
        txt.addView(name, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        txt.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        tlp.weight = 1;
        card.addView(txt, tlp);

        LinearLayout sp = circleButton(Icon.SPEED, MUTED);
        sp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openSpeedSheet(h); }
        });
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(dpx(38), dpx(38));
        p1.setMargins(0, 0, dpx(8), 0);
        card.addView(sp, p1);

        LinearLayout bn = circleButton(Icon.BAN, MUTED);
        bn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { blockHost(h); }
        });
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(dpx(38), dpx(38));
        p2.setMargins(0, 0, dpx(8), 0);
        card.addView(bn, p2);

        FrameLayout ico = new FrameLayout(this);
        ico.setBackground(circle(0xFF1A1F2B, this));
        FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(dpx(18), dpx(18));
        ip.gravity = Gravity.CENTER;
        ico.addView(new Icon(this, h.type == 0 ? Icon.PLUG : Icon.WIFI, 0xFF9AA3B5, 18), ip);
        card.addView(ico, new LinearLayout.LayoutParams(dpx(40), dpx(40)));
        return card;
    }

    /* ------------------------------------------------------------------ block */

    private void blockHost(final Host h) {
        toast("بحظر " + h.name);
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                String entry = (h.name + "#" + h.mac.replace(":", "") + "_bl");
                if (entry.length() > 31) entry = entry.substring(0, 31);
                try {
                    router.add("INTERNAL_HOST", null, "type=1", "entryName=" + entry, "mac=" + h.mac);
                    router.add("RULE", null, "isParentCtrl=0", "ruleName=" + entry,
                            "internalHostRef=" + entry, "externalHostRef=", "scheduleRef=",
                            "action=1", "enable=1");
                    loadBlocked();
                    loadHosts();
                } catch (Throwable e) { err = e.getMessage(); }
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
        LinearLayout col = body(true);
        add(col, header("الحظر", String.valueOf(blocked.size())), MATCH_PARENT, WRAP_CONTENT);

        LinearLayout addBtn = hrow();
        addBtn.setBackground(round(CARD, 16, this));
        addBtn.setGravity(Gravity.CENTER);
        addBtn.setPadding(0, dpx(16), 0, dpx(16));
        add(addBtn, text(this, "إضافة من الأجهزة", 15, TXT, false), WRAP_CONTENT, WRAP_CONTENT);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dpx(18), dpx(18));
        plp.setMargins(dpx(10), 0, 0, 0);
        addBtn.addView(new Icon(this, Icon.PLUS, ACCENT, 18), plp);
        addBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goTab(0); }
        });
        add(col, addBtn, MATCH_PARENT, WRAP_CONTENT, dpx(14));

        add(col, sectionRow("المحظورين", blocked.size()), MATCH_PARENT, WRAP_CONTENT);

        for (final Host h : blocked) {
            LinearLayout card = hrow();
            card.setBackground(round(CARD, 16, this));
            card.setPadding(dpx(10), dpx(12), dpx(14), dpx(12));

            LinearLayout txt = new LinearLayout(this);
            txt.setOrientation(LinearLayout.VERTICAL);
            TextView name = text(this, h.name, 15, TXT, true);
            name.setGravity(Gravity.RIGHT);
            TextView sub = text(this, (h.ip.isEmpty() ? "" : h.ip + "  •  ") + h.mac.replace(":", "-"),
                    11.5f, MUTED, false);
            sub.setPadding(0, dpx(4), 0, 0);
            txt.addView(name, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            txt.addView(sub, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
            tlp.weight = 1;
            card.addView(txt, tlp);

            LinearLayout bn = circleButton(Icon.BAN, MUTED);
            LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(dpx(38), dpx(38));
            p1.setMargins(0, 0, dpx(10), 0);
            card.addView(bn, p1);

            TextView un = text(this, "إلغاء الحظر", 12.5f, RED, false);
            un.setGravity(Gravity.CENTER);
            un.setBackground(roundStroke(0x00FFFFFF, 0xFF5A2A32, 10, 1, this));
            un.setPadding(dpx(12), dpx(9), dpx(12), dpx(9));
            un.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { unblock(h); }
            });
            card.addView(un, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            add(col, card, MATCH_PARENT, WRAP_CONTENT, dpx(10));
        }
        if (blocked.isEmpty()) {
            TextView t = text(this, "مفيش أجهزة محظورة", 13, MUTED, false);
            t.setGravity(Gravity.CENTER);
            add(col, t, MATCH_PARENT, WRAP_CONTENT, dpx(40));
        }
    }

    private void unblock(final Host h) {
        new Thread(new Runnable() {
            @Override public void run() {
                String err = null;
                try {
                    if (!h.ruleStack.isEmpty()) router.del("RULE", h.ruleStack);
                    if (!h.hostStack.isEmpty()) router.del("INTERNAL_HOST", h.hostStack);
                    loadBlocked();
                } catch (Throwable e) { err = e.getMessage(); }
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
        LinearLayout col = body(true);
        add(col, header("الشبكة", null), MATCH_PARENT, WRAP_CONTENT);

        add(col, label("اسم الشبكة"), MATCH_PARENT, WRAP_CONTENT, dpx(18));
        final EditText ssidF = field(ssid, false);
        add(col, ssidF, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        add(col, label("باسورد الشبكة"), MATCH_PARENT, WRAP_CONTENT, dpx(16));
        final EditText pskF = field(psk, true);
        add(col, pskF, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        final boolean[] hidden = {("1".equals(hiddenSsid))};
        LinearLayout rowT = hrow();
        rowT.setBackground(round(CARD, 16, this));
        rowT.setPadding(dpx(14), dpx(14), dpx(14), dpx(14));
        add(rowT, text(this, "إخفاء الشبكة", 15, TXT, false), WRAP_CONTENT, WRAP_CONTENT);
        Space sp = new Space(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(0, 1);
        slp.weight = 1;
        rowT.addView(sp, slp);
        final Toggle tg = new Toggle(this, hidden[0]);
        tg.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hidden[0] = !hidden[0]; tg.setChecked(hidden[0]); }
        });
        rowT.addView(tg, new LinearLayout.LayoutParams(dpx(46), dpx(26)));
        add(col, rowT, MATCH_PARENT, WRAP_CONTENT, dpx(18));

        final TextView save = bigButton("حفظ");
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String s = ssidF.getText().toString().trim();
                final String p = pskF.getText().toString();
                if (s.isEmpty()) { toast("اسم الشبكة فاضي"); return; }
                if (p.length() < 8) { toast("الباسورد لازم 8 حروف على الأقل"); return; }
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
                        } catch (Throwable e) { err = e.getMessage(); }
                        final String fe = err;
                        ui.post(new Runnable() {
                            @Override public void run() {
                                save.setText("حفظ");
                                toast(fe == null ? "اتحفظ. لو الشبكة اتغيرت هتوصل تاني" : "فشل: " + fe);
                            }
                        });
                    }
                }).start();
            }
        });
        add(col, save, MATCH_PARENT, dpx(54), dpx(26));
    }

    private TextView label(String s) {
        TextView t = text(this, s, 12.5f, MUTED, false);
        t.setGravity(Gravity.RIGHT);
        return t;
    }

    /* ------------------------------------------------------------------ usage */

    private void showUsage() {
        final LinearLayout col = body(true);
        renderUsage(col);
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                if (!connected || tab != 3) return;
                new Thread(new Runnable() {
                    @Override public void run() {
                        loadUsage();
                        ui.post(new Runnable() {
                            @Override public void run() {
                                if (connected && tab == 3) { col.removeAllViews(); renderUsage(col); }
                            }
                        });
                    }
                }).start();
                ui.postDelayed(this, 4000);
            }
        }, 4000);
    }

    private void renderUsage(LinearLayout col) {
        add(col, header("الاستهلاك", null), MATCH_PARENT, WRAP_CONTENT);

        LinearLayout cards = hrow();
        cards.addView(statCard("تحميل", bytes(rxBytes)), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f);
        p.setMargins(dpx(10), 0, 0, 0);
        cards.addView(statCard("رفع", bytes(txBytes)), p);
        add(col, cards, MATCH_PARENT, WRAP_CONTENT, dpx(16));

        LinearLayout sp = new LinearLayout(this);
        sp.setOrientation(LinearLayout.VERTICAL);
        sp.setBackground(round(CARD, 18, this));
        sp.setPadding(dpx(16), dpx(16), dpx(16), dpx(14));
        LinearLayout h = hrow();
        add(h, text(this, "السرعة الحالية", 13, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        Space s1 = new Space(this);
        LinearLayout.LayoutParams s1p = new LinearLayout.LayoutParams(0, 1);
        s1p.weight = 1;
        h.addView(s1, s1p);
        add(sp, h, MATCH_PARENT, WRAP_CONTENT);

        LinearLayout vals = hrow();
        LinearLayout up = new LinearLayout(this);
        up.setOrientation(LinearLayout.VERTICAL);
        up.addView(text(this, String.format(Locale.US, "%.1f", upMbps), 20, TXT, true),
                new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        up.addView(text(this, "Mbps  رفع", 11, MUTED, false),
                new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        LinearLayout dn = new LinearLayout(this);
        dn.setOrientation(LinearLayout.VERTICAL);
        dn.setGravity(Gravity.RIGHT);
        TextView dnv = text(this, String.format(Locale.US, "%.1f", downMbps), 20, TXT, true);
        dnv.setGravity(Gravity.RIGHT);
        TextView dnl = text(this, "Mbps  تحميل", 11, MUTED, false);
        dnl.setGravity(Gravity.RIGHT);
        dn.addView(dnv, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        dn.addView(dnl, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        vals.addView(up, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
        vals.addView(dn, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f));
        add(sp, vals, MATCH_PARENT, WRAP_CONTENT, dpx(8));
        add(sp, new Bars(this, history), MATCH_PARENT, dpx(64), dpx(10));
        add(col, sp, MATCH_PARENT, WRAP_CONTENT, dpx(14));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setBackground(round(CARD, 18, this));
        info.setPadding(dpx(16), 0, dpx(16), 0);
        add(info, kvRow("الجلسة", uptime(uptimeSec)), MATCH_PARENT, WRAP_CONTENT);
        add(info, divider(), MATCH_PARENT, 1);
        add(info, kvRow("أجهزة متصلة", String.valueOf(activeCount())), MATCH_PARENT, WRAP_CONTENT);
        add(col, info, MATCH_PARENT, WRAP_CONTENT, dpx(14));
    }

    private LinearLayout statCard(String label, String value) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 18, this));
        c.setPadding(dpx(16), dpx(14), dpx(16), dpx(14));
        LinearLayout top = hrow();
        add(top, text(this, label, 12.5f, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        Space s = new Space(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 1);
        sp.weight = 1;
        top.addView(s, sp);
        top.addView(new Icon(this, Icon.CHART, ACCENT, 14), new LinearLayout.LayoutParams(dpx(14), dpx(14)));
        add(c, top, MATCH_PARENT, WRAP_CONTENT);
        TextView v = text(this, value, 26, TXT, true);
        v.setGravity(Gravity.RIGHT);
        add(c, v, MATCH_PARENT, WRAP_CONTENT, dpx(10));
        TextView u = text(this, "GB", 11, MUTED, false);
        u.setGravity(Gravity.RIGHT);
        add(c, u, MATCH_PARENT, WRAP_CONTENT);
        return c;
    }

    private LinearLayout kvRow(String label, String value) {
        LinearLayout r = hrow();
        r.setPadding(0, dpx(16), 0, dpx(16));
        add(r, text(this, label, 13, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        Space s = new Space(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 1);
        sp.weight = 1;
        r.addView(s, sp);
        add(r, text(this, value, 14, TXT, true), WRAP_CONTENT, WRAP_CONTENT);
        return r;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(0xFF1A1F2B);
        return v;
    }

    private int activeCount() {
        int n = 0;
        for (Host h : hosts) if (h.active) n++;
        return n;
    }

    /* ------------------------------------------------------------------ settings */

    private void showSettings() {
        LinearLayout col = body(true);
        add(col, header("الإعدادات", null), MATCH_PARENT, WRAP_CONTENT);

        LinearLayout card = cardBox();
        add(card, infoRow("عنوان الراوتر", router.host, 0), MATCH_PARENT, WRAP_CONTENT);
        add(card, divider(), MATCH_PARENT, 1);
        add(card, infoRow("الموديل", modelName, 0), MATCH_PARENT, WRAP_CONTENT);
        add(card, divider(), MATCH_PARENT, 1);
        add(card, infoRow("الحالة", "متصل", GREEN), MATCH_PARENT, WRAP_CONTENT);
        add(col, card, MATCH_PARENT, WRAP_CONTENT, dpx(16));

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

        add(col, label("الباسورد المحفوظ"), MATCH_PARENT, WRAP_CONTENT, dpx(18));

        LinearLayout pw = hrow();
        pw.setBackground(round(FIELD, 14, this));
        pw.setPadding(dpx(14), dpx(6), dpx(14), dpx(6));
        EditText pf = field(prefs.getString("pwd", ""), true);
        pf.setBackground(null);
        pf.setFocusable(false);
        pf.setPadding(0, dpx(10), 0, dpx(10));
        LinearLayout.LayoutParams pflp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        pflp.weight = 1;
        pw.addView(pf, pflp);
        pw.addView(new Icon(this, Icon.LOCK, MUTED, 16), new LinearLayout.LayoutParams(dpx(16), dpx(16)));
        add(col, pw, MATCH_PARENT, WRAP_CONTENT, dpx(8));

        LinearLayout out = hrow();
        out.setBackground(round(CARD, 16, this));
        out.setGravity(Gravity.CENTER);
        out.setPadding(0, dpx(18), 0, dpx(18));
        out.addView(new Icon(this, Icon.LOGOUT, RED, 18), new LinearLayout.LayoutParams(dpx(18), dpx(18)));
        TextView ot = text(this, "خروج من الراوتر", 15, RED, false);
        ot.setPadding(dpx(10), 0, 0, 0);
        out.addView(ot, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        out.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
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
        add(col, out, MATCH_PARENT, WRAP_CONTENT, dpx(18));
    }

    private LinearLayout infoRow(String label, String value, int valueColor) {
        LinearLayout r = hrow();
        r.setPadding(0, dpx(16), 0, dpx(16));
        add(r, text(this, label, 13, MUTED, false), WRAP_CONTENT, WRAP_CONTENT);
        Space s = new Space(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, 1);
        sp.weight = 1;
        r.addView(s, sp);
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

    private void openSpeedSheet(final Host h) {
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
        sheet.setBackground(round(0xFF171B26, 24, this));
        sheet.setPadding(dpx(18), dpx(10), dpx(18), dpx(18));
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        sp.gravity = Gravity.BOTTOM;
        overlay.addView(sheet, sp);

        View grip = new View(this);
        grip.setBackground(round(0xFF2A3040, 4, this));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dpx(40), dpx(4));
        gp.gravity = Gravity.CENTER_HORIZONTAL;
        sheet.addView(grip, gp);

        LinearLayout top = hrow();
        top.setPadding(0, dpx(14), 0, 0);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView t1 = text(this, "تحديد السرعة", 17, TXT, true);
        t1.setGravity(Gravity.RIGHT);
        TextView t2 = text(this, h.name + "  •  " + h.ip, 12, MUTED, false);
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
        rowT.setBackground(round(FIELD, 14, this));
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
        add(sheet, rowT, MATCH_PARENT, WRAP_CONTENT, dpx(14));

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
                        } catch (Throwable e) { err = e.getMessage(); }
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

    private LinearLayout stepper(String label, final int[] value) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        TextView l = label(label);
        add(wrap, l, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout box = hrow();
        box.setBackground(round(FIELD, 14, this));
        box.setPadding(dpx(10), dpx(8), dpx(10), dpx(8));
        final TextView v = text(this, value[0] + " Mbps", 15, TXT, true);
        v.setGravity(Gravity.CENTER);
        LinearLayout minus = circleButton(Icon.MINUS, MUTED);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) { value[0] = Math.max(1, value[0] - 1); v.setText(value[0] + " Mbps"); }
        });
        LinearLayout plus = circleButton(Icon.PLUS, MUTED);
        plus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) { value[0] = Math.min(1000, value[0] + 1); v.setText(value[0] + " Mbps"); }
        });
        box.addView(minus, new LinearLayout.LayoutParams(dpx(34), dpx(34)));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        vlp.weight = 1;
        box.addView(v, vlp);
        box.addView(plus, new LinearLayout.LayoutParams(dpx(34), dpx(34)));
        add(wrap, box, MATCH_PARENT, dpx(52), dpx(8));
        return wrap;
    }

    private void applyLimit(Host h, int upKbps, int downKbps) throws Exception {
        Map<String, String> tc = router.get("TC", "0,0,0,0,0,0", "enable", "upTotalBW", "downTotalBW", "linkType");
        String en = val(tc, "enable");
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
        }
        long ipNum = ipToNum(h.ip);
        String existing = null;
        List<Map<String, String>> rules = router.list("TC_RULE", "startIP", "endIP");
        for (Map<String, String> r : rules) {
            if (val(r, "startIP").equals(String.valueOf(ipNum))) existing = val(r, "__stack");
        }
        if (upKbps <= 0 && downKbps <= 0) {
            if (existing != null) router.del("TC_RULE", existing);
            return;
        }
        String[] attrs = {
                "startIP=" + ipNum, "endIP=" + ipNum, "startPort=0", "endPort=0",
                "protocol=0", "precedence=0",
                "upMinBW=0", "upMaxBW=" + (upKbps * 1000),
                "downMinBW=0", "downMaxBW=" + (downKbps * 1000),
                "enable=1", "flag=1"
        };
        if (existing != null) router.set("TC_RULE", existing, attrs);
        else router.add("TC_RULE", null, attrs);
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
        double gb = b / 1073741824.0;
        if (gb >= 1) return String.format(Locale.US, "%.1f", gb);
        double mb = b / 1048576.0;
        return String.format(Locale.US, mb >= 10 ? "%.0f" : "%.1f", mb);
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
            float cx = checked ? w - h / 2 : h / 2;
            cv.drawCircle(cx, h / 2, r, p);
        }
    }

    static class Bars extends View {
        private final List<Float> data;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Bars(Context c, List<Float> d) {
            super(c);
            data = new ArrayList<Float>(d);
            while (data.size() < 18) data.add(0f);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            int n = Math.min(18, data.size());
            float max = 1f;
            for (int i = 0; i < n; i++) max = Math.max(max, data.get(i));
            float gap = dp(getContext(), 4);
            float bw = (w - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                float bh = Math.max(dp(getContext(), 4), (data.get(i) / max) * h);
                float x = i * (bw + gap);
                int alpha = 255 - i * 11;
                if (alpha < 60) alpha = 60;
                p.setColor((alpha << 24) | 0x007C6CF6);
                cv.drawRoundRect(new RectF(x, h - bh, x + bw, h), bw / 3, bw / 3, p);
            }
        }
    }
}
