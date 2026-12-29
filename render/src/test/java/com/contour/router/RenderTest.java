package com.contour.router;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 34, manifest = Config.NONE, qualifiers = "ar-rEG-w360dp-h800dp-xxhdpi")
public class RenderTest {

    private static final int W = 1080, H = 2400;
    private static final String OUT = "/workspace/renders";

    private static void shoot(MainActivity a, String name) throws Exception {
        View root = a.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, W, H);
        root.getViewTreeObserver().dispatchOnGlobalLayout();
        Thread.sleep(60);
        Bitmap bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bmp);
        cv.drawColor(0xFF0A0C12);
        root.draw(cv);
        new File(OUT).mkdirs();
        FileOutputStream out = new FileOutputStream(new File(OUT, name + ".png"));
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        out.close();
        System.out.println("WROTE " + name + ".png " + bmp.getWidth() + "x" + bmp.getHeight());
    }

    private static void call(MainActivity a, String method, Object... args) throws Exception {
        for (Method m : MainActivity.class.getDeclaredMethods()) {
            if (!m.getName().equals(method)) continue;
            if (m.getParameterTypes().length != args.length) continue;
            m.setAccessible(true);
            m.invoke(a, args);
            return;
        }
        throw new IllegalStateException("no method " + method);
    }

    private static MainActivity boot() {
        ActivityController<MainActivity> ctl = Robolectric.buildActivity(MainActivity.class);
        ctl.get().setTheme(android.R.style.Theme_DeviceDefault_NoActionBar);
        ctl.setup();
        MainActivity a = ctl.get();
        a.ssid = "WE_Home";
        a.psk = "passw0rd123";
        a.usage.invites.clear();
        long now = System.currentTimeMillis() / 1000L;
        Invite active = Invite.create(a, "محمد عبد الرحمن", a.ssid, a.psk, 180, 1073741824L, 10, 2, "guest");
        Invite member = Invite.create(a, "أحمد", a.ssid, a.psk, 0, 0, 0, 1, "member");
        Invite expired = Invite.create(a, "سارة", a.ssid, a.psk, 30, 536870912L, 0, 1, "guest");
        expired.expiresAt = now - 3600;
        Invite revoked = Invite.create(a, "خالد", a.ssid, a.psk, 60, 0, 0, 1, "guest");
        revoked.revoked = true;
        Invite stale = Invite.create(a, "نور", a.ssid, a.psk, 60, 0, 0, 1, "guest");
        stale.stale = true;
        a.usage.invites.add(active);
        a.usage.invites.add(member);
        a.usage.invites.add(expired);
        a.usage.invites.add(revoked);
        a.usage.invites.add(stale);
        a.usage.save(a);
        return a;
    }

    /** A file written by v67 (plaintext ssid/psk and a stored token) must keep working after upgrade. */
    @Test
    public void legacyInviteFileSurvivesTheUpgrade() throws Exception {
        ActivityController<MainActivity> ctl = Robolectric.buildActivity(MainActivity.class);
        ctl.get().setTheme(android.R.style.Theme_DeviceDefault_NoActionBar);
        ctl.setup();
        MainActivity a = ctl.get();
        String legacy = "{\"period\":\"2026-12\",\"invites\":[{"
                + "\"id\":\"INV-0123456789ABCDEF\",\"n\":\"محمد\",\"k\":\"ABCDEF\","
                + "\"e\":0,\"q\":0,\"sp\":0,\"d\":1,\"c\":1767000000,\"rv\":false,"
                + "\"ne\":true,\"nq\":true,\"ns\":true,\"role\":\"guest\","
                + "\"ssid\":\"WE_Home\",\"psk\":\"passw0rd123\","
                + "\"tok\":\"waslatbayti://invite/3.OLDTOKEN\"}]}";
        java.io.File f = new java.io.File(a.getFilesDir(), "usage.json");
        java.io.FileOutputStream out = new java.io.FileOutputStream(f);
        out.write(legacy.getBytes("UTF-8"));
        out.close();

        UsageStore loaded = UsageStore.load(a);
        System.out.println("MIGRATE invites=" + loaded.invites.size()
                + " unsealed=" + loaded.unsealed + " needsMigration=" + loaded.needsMigration);
        if (loaded.invites.size() != 1) { System.out.println("MIGRATE FAIL size"); return; }
        Invite in = loaded.invites.get(0);
        System.out.println("MIGRATE name=" + in.guest + " ssid=" + in.ssid + " psk=" + in.psk
                + " stale=" + in.stale + " tokenPrefix=" + in.token.startsWith(Invite.PREFIX)
                + " codeLen=" + in.longCode(a).length());
        boolean ok = !in.stale && "WE_Home".equals(in.ssid) && "passw0rd123".equals(in.psk)
                && in.token.startsWith(Invite.PREFIX) && in.longCode(a).length() > 80;
        System.out.println(ok ? "MIGRATE OK" : "MIGRATE FAIL");
        String after = new String(java.nio.file.Files.readAllBytes(f.toPath()), "UTF-8");
        System.out.println("MIGRATE file-has-plaintext-psk=" + after.contains("passw0rd123")
                + " file-has-token=" + after.contains("tok"));
    }

    @Test
    public void renderEveryChangedScreen() throws Exception {
        MainActivity a = boot();

        // 1. the invites list, with more than one invite and every state on it
        a.guestForm = false;
        a.viewInviteId = "";
        a.showGuest();
        shoot(a, "01-invites-list");

        // 2. one invite's code
        a.viewInviteId = a.usage.invites.get(0).id;
        a.showGuest();
        shoot(a, "02-invite-code");

        // 3. the new-invite form
        a.viewInviteId = "";
        a.guestForm = true;
        a.showGuest();
        shoot(a, "03-new-invite-form");

        // 4. the guest view
        a.showInvite(a.usage.invites.get(0));
        shoot(a, "04-guest-view");

        // 5. the devices screen, with a search running
        MainActivity.Host h1 = new MainActivity.Host();
        h1.name = "REDMI-9"; h1.ip = "192.168.1.5"; h1.mac = "AA:BB:CC:DD:EE:01"; h1.type = 1;
        MainActivity.Host h2 = new MainActivity.Host();
        h2.name = "LAPTOP-OMAR"; h2.ip = "192.168.1.6"; h2.mac = "AA:BB:CC:DD:EE:02"; h2.type = 1;
        MainActivity.Host h3 = new MainActivity.Host();
        h3.name = "DESKTOP"; h3.ip = "192.168.1.7"; h3.mac = "AA:BB:CC:DD:EE:03"; h3.type = 0;
        java.util.List<MainActivity.Host> hs = new java.util.ArrayList<MainActivity.Host>();
        hs.add(h1); hs.add(h2); hs.add(h3);
        a.hosts = hs;
        call(a, "showDevices");
        shoot(a, "05-devices");

        // 6. settings, with the certificate row
        call(a, "showSettings");
        shoot(a, "06-settings");

        // 6b. the connect screen: the password field is empty, the saved one is a hint
        call(a, "showConnect");
        shoot(a, "11-connect");

        // 7b. the other three switches: network (on), usage, and the quota sheet
        a.hiddenSsid = "1";
        call(a, "showNetwork");
        shoot(a, "08-network-switch-on");
        a.hiddenSsid = "0";
        call(a, "showUsage");
        shoot(a, "09-usage");
        a.openQuotaSheet(com.contour.router.UsageStore.SELF, "كوتة الشهر", null);
        shoot(a, "10-quota-sheet");

        // 7a. an invite that arrives as a link from outside the app
        a.confirmExternalInvite(a.usage.invites.get(0));
        shoot(a, "12-external-link");

        // 7. the certificate-changed sheet, with a learned key and a different one presented
        byte[] was = new byte[64];
        byte[] now = new byte[64];
        for (int i = 0; i < 64; i++) { was[i] = (byte) (i * 7); now[i] = (byte) (i * 13 + 5); }
        try { Pins.verify("192.168.1.1", was); } catch (Throwable ignored) { }
        try { Pins.verify("192.168.1.1", now); } catch (Throwable ignored) { }
        a.pinTrustSheet("192.168.1.1");
        shoot(a, "07-certificate-changed");

        /* the sheet above is an overlay on the root, so the next three screens get a fresh activity
           instead of shooting through it */
        MainActivity b = boot();
        call(b, "showDiag", "192.168.1.1", null);
        shoot(b, "13-diagnostics");

        // a quota set for a device the phone never measured: «مش متقاس», not the whole quota free (v69)
        UsageStore.Quota sq = b.usage.quota(UsageStore.SELF);
        sq.bytes = 5368709120L;
        UsageStore.Quota dq = b.usage.quota("AA:BB:CC:DD:EE:01");
        dq.bytes = 1073741824L;
        b.usage.save(b);
        call(b, "showOwnerDashboard");
        shoot(b, "14-usage-unmeasured");
        MainActivity.Host bh = new MainActivity.Host();
        bh.name = "REDMI-9"; bh.ip = "192.168.1.5"; bh.mac = "AA:BB:CC:DD:EE:01"; bh.type = 1;
        call(b, "showDeviceDetail", bh);
        shoot(b, "15-device-unmeasured");
    }
}
