package com.contour.router;

import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** TLS through BouncyCastle's JSSE provider, which still speaks SSLv3 / TLS 1.0 with old ciphers. */
public class BcTls {

    private static boolean ready = false;
    private static String initError = "";

    public static synchronized void init() {
        if (ready) return;
        ready = true;
        try {
            Class<?> provCls = Class.forName("org.bouncycastle.jce.provider.BouncyCastleProvider");
            Object bc = provCls.getConstructor().newInstance();
            try { Security.removeProvider("BC"); } catch (Throwable ignored) { }
            Security.insertProviderAt((java.security.Provider) bc, 1);

            Class<?> jsseCls = Class.forName("org.bouncycastle.jsse.provider.BouncyCastleJsseProvider");
            java.security.Provider jsse;
            try {
                jsse = (java.security.Provider) jsseCls.getConstructor().newInstance();
            } catch (Throwable t) {
                jsse = (java.security.Provider) jsseCls
                        .getConstructor(java.security.Provider.class).newInstance(bc);
            }
            try { Security.removeProvider("BCJSSE"); } catch (Throwable ignored) { }
            Security.insertProviderAt(jsse, 2);
        } catch (Throwable t) {
            initError = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    public static String error() { init(); return initError; }

    /**
     * The router's web UI serves a self-signed certificate and only speaks TLS 1.0/1.1, so there is
     * no CA chain to validate against and no hostname that can be checked. What is checked is the
     * key this phone learned on the first handshake (see {@link Pins}): a different key fails here,
     * before anything is written. This is limited to the router connection; it is not used for
     * anything on the internet.
     */
    public static X509TrustManager pinned(final String host) {
        return new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] c, String a) { }

            public void checkServerTrusted(X509Certificate[] c, String a)
                    throws java.security.cert.CertificateException {
                if (c == null || c.length == 0) {
                    throw new java.security.cert.CertificateException("مفيش شهادة من الراوتر");
                }
                try {
                    Pins.verify(host, c[0]);
                } catch (Pins.Mismatch m) {
                    throw new java.security.cert.CertificateException(Pins.MISMATCH_MARK + m.getMessage());
                }
            }

            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
    }

    public static SSLSocketFactory factory(String host) throws Exception {
        init();
        SSLContext ctx = SSLContext.getInstance("TLS", "BCJSSE");
        ctx.init(null, new TrustManager[]{pinned(host)}, new SecureRandom());
        return ctx.getSocketFactory();
    }

    public static String[] oldProtocols(SSLSocket s) {
        List<String> sup = Arrays.asList(s.getSupportedProtocols());
        List<String> want = new ArrayList<String>();
        for (String p : new String[]{"SSLv3", "TLSv1", "TLSv1.1", "TLSv1.2"}) {
            if (sup.contains(p)) want.add(p);
        }
        if (want.isEmpty()) want.addAll(sup);
        return want.toArray(new String[0]);
    }
}
