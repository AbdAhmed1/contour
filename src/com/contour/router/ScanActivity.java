package com.contour.router;

import android.app.Activity;
import android.content.Intent;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.common.HybridBinarizer;

import java.util.EnumMap;
import java.util.Map;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static com.contour.router.Ui.*;

/**
 * Reads a guest invite QR with the camera and hands the text back to MainActivity.
 *
 * The decoder is ZXing core (pure Java, vendored in libs/). Every failure says what is wrong on
 * the screen itself, so a guest without camera access is told what to grant instead of watching
 * a black rectangle.
 */
public class ScanActivity extends Activity implements SurfaceHolder.Callback, Camera.PreviewCallback {

    private SurfaceView surface;
    private TextView status;
    private Camera camera;
    private HandlerThread worker;
    private Handler bg;
    private volatile boolean busy = false;
    private volatile boolean done = false;
    private final MultiFormatReader reader = new MultiFormatReader();
    private boolean torchOn = false;
    private int zoom = 100;                 /* Camera.Parameters zoom, 100 = none */
    private GestureDetector taps;
    private ScaleGestureDetector pinch;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        setContentView(root);

        taps = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapUp(MotionEvent e) {
                focusHere();
                return true;
            }
        });
        pinch = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                Camera cam = camera;
                if (cam == null) return false;
                try {
                    Camera.Parameters p = cam.getParameters();
                    if (!p.isZoomSupported()) return false;
                    int max = p.getMaxZoom();
                    zoom = (int) Math.max(100, Math.min(100 + max, zoom * d.getScaleFactor()));
                    p.setZoom(Math.max(0, Math.min(max, zoom - 100)));
                    cam.setParameters(p);
                } catch (Throwable ignored) { }
                return true;
            }
        });

        surface = new SurfaceView(this);
        root.addView(surface, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        surface.getHolder().addCallback(this);

        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        overlay.setPadding(dp(this, 20), dp(this, 28), dp(this, 20), dp(this, 24));
        root.addView(overlay, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = text(this, "امسح كود الضيف", 18, TXT, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP_CONTENT);
        tlp.weight = 1;
        top.addView(title, tlp);
        TextView close = text(this, "إلغاء", 13, MUTED, true);
        close.setPadding(dp(this, 12), dp(this, 8), dp(this, 12), dp(this, 8));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(close, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        overlay.addView(top, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        View spacer = new View(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(MATCH_PARENT, 0);
        sp.weight = 1;
        overlay.addView(spacer, sp);

        /* the aiming frame: four corners, drawn as views so it needs no drawable */
        FrameLayout frame = new FrameLayout(this);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(dp(this, 240), dp(this, 240));
        flp.gravity = Gravity.CENTER_HORIZONTAL;
        frame.setBackground(roundStroke(0x00000000, 0xFF0E7A46, 18, 2, this));
        overlay.addView(frame, flp);

        status = text(this, "وجّه الكاميرا ناحية الكود", 13, TXT, false);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, dp(this, 16), 0, 0);
        overlay.addView(status, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);
        buttons.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);

        final TextView torch = text(this, "الكشاف", 13, MUTED, true);
        torch.setGravity(Gravity.CENTER);
        torch.setBackground(roundStroke(0x00FFFFFF, STROKE, 12, 1, this));
        torch.setPadding(dp(this, 16), dp(this, 12), dp(this, 16), dp(this, 12));
        torch.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Camera cam = camera;
                if (cam == null) return;
                try {
                    Camera.Parameters p = cam.getParameters();
                    if (p.getFlashMode() == null) { status.setText("الموبايل ده مفيهوش كشاف"); return; }
                    torchOn = !torchOn;
                    p.setFlashMode(torchOn ? Camera.Parameters.FLASH_MODE_TORCH
                            : Camera.Parameters.FLASH_MODE_OFF);
                    cam.setParameters(p);
                    torch.setTextColor(torchOn ? ACCENT : MUTED);
                    torch.setBackground(roundStroke(torchOn ? 0xFFEDF4EF : 0x00FFFFFF,
                            torchOn ? ACCENT : STROKE, 12, 1, ScanActivity.this));
                } catch (Throwable t) {
                    status.setText("الكشاف مش شغال على الكاميرا دي");
                }
            }
        });
        buttons.addView(torch, new LinearLayout.LayoutParams(WRAP_CONTENT, dp(this, 44)));

        TextView typeInstead = text(this, "اكتب الكود", 13, ACCENT, true);
        typeInstead.setGravity(Gravity.CENTER);
        typeInstead.setBackground(roundStroke(0x00FFFFFF, 0xFFCFE3D6, 12, 1, this));
        typeInstead.setPadding(dp(this, 16), dp(this, 12), dp(this, 16), dp(this, 12));
        typeInstead.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent out = new Intent();
                out.putExtra("type_instead", true);
                setResult(RESULT_OK, out);
                finish();
            }
        });
        LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(this, 44));
        tlp2.setMargins(dp(this, 10), 0, 0, 0);
        buttons.addView(typeInstead, tlp2);
        overlay.addView(buttons, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        TextView zoomHint = text(this, "قرّب بإصبعين، ودوس على الشاشة عشان تركّز", 11, MUTED, false);
        zoomHint.setGravity(Gravity.CENTER);
        zoomHint.setPadding(0, dp(this, 10), 0, dp(this, 10));
        overlay.addView(zoomHint, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        View spacer2 = new View(this);
        LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(MATCH_PARENT, 0);
        sp2.weight = 1;
        overlay.addView(spacer2, sp2);

        root.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                pinch.onTouchEvent(e);
                taps.onTouchEvent(e);
                return true;
            }
        });

        TextView hint = text(this, "الكود بيوصّلك بالواي فاي ويعرّفك فاضل لك قد إيه.", 11, MUTED, false);
        hint.setGravity(Gravity.CENTER);
        overlay.addView(hint, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }

    @Override protected void onResume() {
        super.onResume();
        worker = new HandlerThread("qr");
        worker.start();
        bg = new Handler(worker.getLooper());
        Map<DecodeHintType, Object> hints = new EnumMap<DecodeHintType, Object>(DecodeHintType.class);
        hints.put(DecodeHintType.POSSIBLE_FORMATS,
                java.util.Collections.singletonList(com.google.zxing.BarcodeFormat.QR_CODE));
        hints.put(DecodeHintType.TRY_HARDER, Boolean.TRUE);
        reader.setHints(hints);
    }

    @Override protected void onPause() {
        super.onPause();
        releaseCamera();
        if (worker != null) {
            worker.quitSafely();
            worker = null;
            bg = null;
        }
    }

    private void releaseCamera() {
        Camera c = camera;
        camera = null;
        if (c != null) {
            try { c.setPreviewCallback(null); } catch (Throwable ignored) { }
            try { c.stopPreview(); } catch (Throwable ignored) { }
            try { c.release(); } catch (Throwable ignored) { }
        }
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {
        openCamera(holder);
    }

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (camera == null) openCamera(holder);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        releaseCamera();
    }

    private void openCamera(SurfaceHolder holder) {
        if (camera != null) return;
        try {
            camera = Camera.open();
        } catch (Throwable t) {
            status.setText("مش قادر أفتح الكاميرا. اتأكد إن التطبيق له إذن الكاميرا، وإن مفيش تطبيق تاني شغال بيها.");
            return;
        }
        try {
            camera.setPreviewDisplay(holder);
            Camera.Parameters p = camera.getParameters();
            p.setPreviewSize(1280, 720);
            p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            camera.setParameters(p);
            camera.setPreviewCallback(this);
            camera.startPreview();
        } catch (Throwable t) {
            status.setText("الكاميرا اتفتحت بس العرض مش شغال: " + t.getClass().getSimpleName());
            releaseCamera();
        }
    }

    @Override public void onPreviewFrame(final byte[] data, Camera cam) {
        if (busy || done || data == null || bg == null) return;
        busy = true;
        final Camera.Parameters p = cam.getParameters();
        final Camera.Size size = p.getPreviewSize();
        bg.post(new Runnable() {
            @Override public void run() {
                try {
                    PlanarYUVLuminanceSource src = new PlanarYUVLuminanceSource(
                            data, size.width, size.height, 0, 0, size.width, size.height, false);
                    BinaryBitmap bmp = new BinaryBitmap(new HybridBinarizer(src));
                    com.google.zxing.Result r = reader.decodeWithState(bmp);
                    if (r != null && r.getText() != null && !r.getText().isEmpty()) {
                        done = true;
                        final String txt = r.getText();
                        runOnUiThread(new Runnable() {
                            @Override public void run() { deliver(txt); }
                        });
                        return;
                    }
                } catch (Throwable ignored) {
                    /* not a code in this frame: keep looking */
                } finally {
                    busy = false;
                }
            }
        });
    }

    /** Focuses on the middle of the frame once, then hands control back to continuous focus. */
    private void focusHere() {
        final Camera cam = camera;
        if (cam == null) return;
        try {
            Camera.Parameters p = cam.getParameters();
            if (!Camera.Parameters.FOCUS_MODE_AUTO.equals(p.getFocusMode())
                    && !Camera.Parameters.FOCUS_MODE_MACRO.equals(p.getFocusMode())) {
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
                cam.setParameters(p);
            }
            cam.autoFocus(new Camera.AutoFocusCallback() {
                @Override public void onAutoFocus(boolean ok, Camera c) {
                    try {
                        Camera.Parameters q = c.getParameters();
                        q.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                        c.setParameters(q);
                    } catch (Throwable ignored) { }
                }
            });
        } catch (Throwable ignored) { }
    }

    private void deliver(String text) {
        Intent out = new Intent();
        out.putExtra("code", text);
        setResult(RESULT_OK, out);
        finish();
    }
}
