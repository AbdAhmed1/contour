package com.contour.router;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

public class Ui {

    public static final int BG = 0xFF0A0C12;
    public static final int CARD = 0xFF141821;
    public static final int CARD2 = 0xFF11151E;
    public static final int FIELD = 0xFF171C27;
    public static final int STROKE = 0xFF1E2430;
    public static final int FIELD_STROKE = 0xFF39445C;
    public static final int CARD_STROKE = 0xFF2A3446;
    public static final int ACCENT = 0xFF7C6CF6;
    public static final int ACCENT_DIM = 0xFF2A2545;
    public static final int TXT = 0xFFEDEFF5;
    public static final int MUTED = 0xFF7C8598;
    public static final int GREEN = 0xFF2FD07A;
    public static final int RED = 0xFFF2555A;

    public static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    public static GradientDrawable round(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundStroke(int fill, int stroke, float radiusDp, float strokeDp, Context c) {
        GradientDrawable d = round(fill, radiusDp, c);
        d.setStroke(dp(c, strokeDp), stroke);
        return d;
    }

    public static GradientDrawable circle(int color, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

        public static TextView text(Context c, String s, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setIncludeFontPadding(false);
        return t;
    }

            public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

                /** Small canvas icon set, drawn with strokes so it matches the mockups without drawables. */
    public static class Icon extends View {
        public static final int WIFI = 0, PLUG = 1, SPEED = 2, BAN = 3, ROUTER = 4,
                EYE = 5, EYE_OFF = 6, SUN = 7, CHART = 8, GLOBE = 9, PHONE = 10,
                SEARCH = 11, PLUS = 12, MINUS = 13, CLOSE = 14, LOGOUT = 15, LOCK = 16,
                GAUGE = 17, HOME = 18, QR = 19;

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int type;
        private int color;

        public Icon(Context c, int type, int color, int sizeDp) {
            super(c);
            this.type = type;
            this.color = color;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            setLayoutParams(lp(dp(c, sizeDp), dp(c, sizeDp)));
        }

        public void setColor(int c) { color = c; invalidate(); }
        public void setType(int t) { type = t; invalidate(); }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            float s = Math.min(w, h);
            float cx = w / 2f, cy = h / 2f;
            p.setColor(color);
            p.setStrokeWidth(s * 0.085f);
            p.setStyle(Paint.Style.STROKE);
            switch (type) {
                case WIFI: {
                    cv.drawArc(new RectF(cx - s * 0.40f, cy - s * 0.34f, cx + s * 0.40f, cy + s * 0.46f), 210, 120, false, p);
                    cv.drawArc(new RectF(cx - s * 0.25f, cy - s * 0.10f, cx + s * 0.25f, cy + s * 0.40f), 210, 120, false, p);
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx, cy + s * 0.30f, s * 0.055f, p);
                    break;
                }
                case PLUG: {
                    cv.drawRoundRect(new RectF(cx - s * 0.20f, cy - s * 0.30f, cx + s * 0.20f, cy + s * 0.02f), s * 0.06f, s * 0.06f, p);
                    cv.drawLine(cx - s * 0.09f, cy - s * 0.30f, cx - s * 0.09f, cy - s * 0.42f, p);
                    cv.drawLine(cx + s * 0.09f, cy - s * 0.30f, cx + s * 0.09f, cy - s * 0.42f, p);
                    cv.drawLine(cx, cy + s * 0.02f, cx, cy + s * 0.16f, p);
                    cv.drawArc(new RectF(cx - s * 0.22f, cy + s * 0.00f, cx + s * 0.22f, cy + s * 0.44f), 0, 180, false, p);
                    break;
                }
                case SPEED: {
                    cv.drawLine(cx - s * 0.30f, cy + s * 0.08f, cx - s * 0.12f, cy - s * 0.06f, p);
                    cv.drawLine(cx - s * 0.12f, cy - s * 0.06f, cx + s * 0.06f, cy + s * 0.06f, p);
                    cv.drawLine(cx + s * 0.06f, cy + s * 0.06f, cx + s * 0.30f, cy - s * 0.12f, p);
                    break;
                }
                case BAN: {
                    cv.drawCircle(cx, cy, s * 0.33f, p);
                    float d = (float) (s * 0.33f * 0.7071);
                    cv.drawLine(cx - d, cy - d, cx + d, cy + d, p);
                    break;
                }
                case ROUTER: {
                    cv.drawRoundRect(new RectF(cx - s * 0.36f, cy - s * 0.10f, cx + s * 0.36f, cy + s * 0.26f), s * 0.08f, s * 0.08f, p);
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx - s * 0.20f, cy + s * 0.09f, s * 0.04f, p);
                    cv.drawCircle(cx - s * 0.04f, cy + s * 0.09f, s * 0.04f, p);
                    p.setStyle(Paint.Style.STROKE);
                    cv.drawLine(cx + s * 0.10f, cy - s * 0.10f, cx + s * 0.28f, cy - s * 0.34f, p);
                    cv.drawLine(cx + s * 0.28f, cy - s * 0.10f, cx + s * 0.10f, cy - s * 0.34f, p);
                    break;
                }
                case EYE:
                case EYE_OFF: {
                    Path path = new Path();
                    path.moveTo(cx - s * 0.34f, cy);
                    path.quadTo(cx, cy - s * 0.34f, cx + s * 0.34f, cy);
                    path.quadTo(cx, cy + s * 0.34f, cx - s * 0.34f, cy);
                    cv.drawPath(path, p);
                    cv.drawCircle(cx, cy, s * 0.09f, p);
                    if (type == EYE_OFF) cv.drawLine(cx - s * 0.30f, cy + s * 0.28f, cx + s * 0.30f, cy - s * 0.28f, p);
                    break;
                }
                case SUN: {
                    cv.drawCircle(cx, cy, s * 0.17f, p);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI * i / 4;
                        cv.drawLine(cx + (float) Math.cos(a) * s * 0.26f, cy + (float) Math.sin(a) * s * 0.26f,
                                cx + (float) Math.cos(a) * s * 0.36f, cy + (float) Math.sin(a) * s * 0.36f, p);
                    }
                    break;
                }
                case CHART: {
                    float bw = s * 0.11f;
                    cv.drawRoundRect(new RectF(cx - s * 0.30f, cy + s * 0.02f, cx - s * 0.30f + bw, cy + s * 0.30f), 2, 2, p);
                    cv.drawRoundRect(new RectF(cx - s * 0.10f, cy - s * 0.14f, cx - s * 0.10f + bw, cy + s * 0.30f), 2, 2, p);
                    cv.drawRoundRect(new RectF(cx + s * 0.10f, cy - s * 0.28f, cx + s * 0.10f + bw, cy + s * 0.30f), 2, 2, p);
                    break;
                }
                case GLOBE: {
                    cv.drawCircle(cx, cy, s * 0.32f, p);
                    cv.drawOval(new RectF(cx - s * 0.13f, cy - s * 0.32f, cx + s * 0.13f, cy + s * 0.32f), p);
                    cv.drawLine(cx - s * 0.32f, cy, cx + s * 0.32f, cy, p);
                    break;
                }
                case PHONE: {
                    cv.drawRoundRect(new RectF(cx - s * 0.18f, cy - s * 0.32f, cx + s * 0.18f, cy + s * 0.32f), s * 0.06f, s * 0.06f, p);
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx, cy + s * 0.21f, s * 0.035f, p);
                    break;
                }
                case SEARCH: {
                    cv.drawCircle(cx - s * 0.05f, cy - s * 0.05f, s * 0.22f, p);
                    cv.drawLine(cx + s * 0.12f, cy + s * 0.12f, cx + s * 0.30f, cy + s * 0.30f, p);
                    break;
                }
                case PLUS: {
                    cv.drawLine(cx - s * 0.24f, cy, cx + s * 0.24f, cy, p);
                    cv.drawLine(cx, cy - s * 0.24f, cx, cy + s * 0.24f, p);
                    break;
                }
                case MINUS: {
                    cv.drawLine(cx - s * 0.24f, cy, cx + s * 0.24f, cy, p);
                    break;
                }
                case CLOSE: {
                    cv.drawLine(cx - s * 0.20f, cy - s * 0.20f, cx + s * 0.20f, cy + s * 0.20f, p);
                    cv.drawLine(cx + s * 0.20f, cy - s * 0.20f, cx - s * 0.20f, cy + s * 0.20f, p);
                    break;
                }
                case LOGOUT: {
                    cv.drawRoundRect(new RectF(cx - s * 0.30f, cy - s * 0.28f, cx + s * 0.10f, cy + s * 0.28f), s * 0.05f, s * 0.05f, p);
                    cv.drawLine(cx - s * 0.02f, cy, cx + s * 0.30f, cy, p);
                    cv.drawLine(cx + s * 0.18f, cy - s * 0.12f, cx + s * 0.30f, cy, p);
                    cv.drawLine(cx + s * 0.18f, cy + s * 0.12f, cx + s * 0.30f, cy, p);
                    break;
                }
                case LOCK: {
                    cv.drawRoundRect(new RectF(cx - s * 0.24f, cy - s * 0.04f, cx + s * 0.24f, cy + s * 0.30f), s * 0.05f, s * 0.05f, p);
                    cv.drawArc(new RectF(cx - s * 0.16f, cy - s * 0.30f, cx + s * 0.16f, cy + s * 0.06f), 180, 180, false, p);
                    break;
                }
                case QR: {
                    /* three finder squares and a module: reads as a code, not a search */
                    float u = s * 0.20f, o = s * 0.30f, r = s * 0.05f;
                    cv.drawRoundRect(new RectF(cx - o, cy - o, cx - o + u, cy - o + u), r, r, p);
                    cv.drawRoundRect(new RectF(cx + o - u, cy - o, cx + o, cy - o + u), r, r, p);
                    cv.drawRoundRect(new RectF(cx - o, cy + o - u, cx - o + u, cy + o), r, r, p);
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx + s * 0.14f, cy + s * 0.14f, s * 0.045f, p);
                    cv.drawCircle(cx + s * 0.02f, cy - s * 0.02f, s * 0.045f, p);
                    p.setStyle(Paint.Style.STROKE);
                    break;
                }
                case HOME: {
                    Path roof = new Path();
                    roof.moveTo(cx - s * 0.34f, cy - s * 0.02f);
                    roof.lineTo(cx, cy - s * 0.32f);
                    roof.lineTo(cx + s * 0.34f, cy - s * 0.02f);
                    cv.drawPath(roof, p);
                    cv.drawRoundRect(new RectF(cx - s * 0.24f, cy - s * 0.02f, cx + s * 0.24f, cy + s * 0.30f),
                            s * 0.04f, s * 0.04f, p);
                    break;
                }
                case GAUGE: {
                    cv.drawArc(new RectF(cx - s * 0.32f, cy - s * 0.26f, cx + s * 0.32f, cy + s * 0.38f),
                            160, 220, false, p);
                    cv.drawLine(cx, cy + s * 0.06f, cx + s * 0.17f, cy - s * 0.15f, p);
                    p.setStyle(Paint.Style.FILL);
                    cv.drawCircle(cx, cy + s * 0.06f, s * 0.05f, p);
                    p.setStyle(Paint.Style.STROKE);
                    break;
                }
            }
        }
    }
}
