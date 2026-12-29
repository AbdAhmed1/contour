package com.contour.router;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Socket;
import java.net.URL;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/** Raw-response probes: follows redirects hop by hop and prints what the router really answers. */
public class Diag {

    public static class Probe {
        public final String label, result;
        Probe(String l, String r) { label = l; result = r; }
    }

    private static class Resp {
        int code;
        String location, summary;
    }

    public static Probe tlsPort(String host, int port) {
        javax.net.ssl.SSLSocket s = null;
        try {
            TrustManager[] tm = new TrustManager[]{new X509TrustManager() {
                public void checkClientTrusted(X509Certificate[] c, String a) { }
                public void checkServerTrusted(X509Certificate[] c, String a) { }
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tm, new SecureRandom());
            s = (javax.net.ssl.SSLSocket) ctx.getSocketFactory().createSocket();
            s.connect(new java.net.InetSocketAddress(host, port), 6000);
            s.setSoTimeout(8000);
            List<String> sup = Arrays.asList(s.getSupportedProtocols());
            List<String> want = new ArrayList<String>();
            for (String x : new String[]{"SSLv3", "TLSv1", "TLSv1.1", "TLSv1.2"}) if (sup.contains(x)) want.add(x);
            StringBuilder sb = new StringBuilder();
            sb.append("supported: ").append(sup.toString()).append("\n");
            sb.append("enabled:   ").append(want.toString()).append("\n");
            try {
                s.setEnabledProtocols(want.toArray(new String[0]));
                s.setEnabledCipherSuites(s.getSupportedCipherSuites());
            } catch (Throwable t) {
                sb.append("setEnabled: ").append(t).append("\n");
            }
            s.startHandshake();
            sb.append("OK  ").append(s.getSession().getProtocol()).append("  ")
              .append(s.getSession().getCipherSuite()).append("\n");
            java.io.OutputStream os = s.getOutputStream();
            os.write(("GET / HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            os.flush();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = s.getInputStream().read(buf)) > 0 && bos.size() < 20000) bos.write(buf, 0, n);
            String resp = new String(bos.toByteArray(), "UTF-8").replaceAll("\\s+", " ").trim();
            if (resp.length() > 900) resp = resp.substring(0, 900) + "…";
            sb.append("resp: ").append(resp);
            return new Probe("TLS :" + port, sb.toString());
        } catch (Throwable t) {
            String m = t.getClass().getSimpleName() + ": " + t.getMessage();
            if (m.length() > 200) m = m.substring(0, 200);
            return new Probe("TLS :" + port, "فشل: " + m);
        } finally {
            try { if (s != null) s.close(); } catch (Throwable ignored) { }
        }
    }

    public static Probe portScan(String host) {
        int[] ports = {22, 23, 80, 443, 7547, 8080, 8443};
        StringBuilder sb = new StringBuilder();
        sb.append("BC: ").append(BcTls.error().isEmpty() ? "اتحمّل" : BcTls.error()).append("\n");
        for (int p : ports) {
            long t0 = System.currentTimeMillis();
            java.net.Socket sk = null;
            try {
                sk = new java.net.Socket();
                sk.connect(new java.net.InetSocketAddress(host, p), 800);
                sb.append(p).append(": مفتوح  (").append(System.currentTimeMillis() - t0).append("ms)\n");
            } catch (Throwable t) {
                sb.append(p).append(": مقفول\n");
            } finally {
                try { if (sk != null) sk.close(); } catch (Throwable ignored) { }
            }
        }
        return new Probe("المنافذ", sb.toString());
    }

    public static Probe bcTls(String host, int port) {
        javax.net.ssl.SSLSocket s = null;
        try {
            javax.net.ssl.SSLSocketFactory f = BcTls.factory(host);
            s = (javax.net.ssl.SSLSocket) f.createSocket();
            s.connect(new java.net.InetSocketAddress(host, port), 6000);
            s.setSoTimeout(8000);
            StringBuilder sb = new StringBuilder();
            sb.append("class=").append(s.getClass().getName()).append("\n");
            sb.append("sup=").append(Arrays.toString(s.getSupportedProtocols())).append("\n");
            try {
                s.setEnabledProtocols(BcTls.oldProtocols(s));
                s.setEnabledCipherSuites(s.getSupportedCipherSuites());
            } catch (Throwable t) {
                sb.append("setEnabled: ").append(t).append("\n");
            }
            sb.append("on=").append(Arrays.toString(s.getEnabledProtocols())).append("\n");
            s.startHandshake();
            sb.append("OK ").append(s.getSession().getProtocol()).append("  ")
              .append(s.getSession().getCipherSuite()).append("\n");
            java.io.OutputStream os = s.getOutputStream();
            os.write(("GET / HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
            os.flush();
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = s.getInputStream().read(buf)) > 0 && bos.size() < 20000) bos.write(buf, 0, n);
            String resp = new String(bos.toByteArray(), "UTF-8").replaceAll("\\s+", " ").trim();
            if (resp.length() > 900) resp = resp.substring(0, 900) + "…";
            sb.append("resp: ").append(resp);
            return new Probe("BC-TLS :" + port, sb.toString());
        } catch (Throwable t) {
            String m = t.getClass().getName() + ": " + t.getMessage();
            if (m.length() > 260) m = m.substring(0, 260);
            return new Probe("BC-TLS :" + port, "فشل: " + m);
        } finally {
            try { if (s != null) s.close(); } catch (Throwable ignored) { }
        }
    }

    public static List<Probe> run(String ip, String gateway) {
        List<Probe> out = new ArrayList<Probe>();
        out.add(new Probe("tls", "TLS 1.0 + AES128-CBC-SHA (مثبت)"));
        out.add(tlsReq(ip, "/", "GET", null));
        out.add(tlsReq(ip, "/cgi/getParm", "POST", ""));
        return out;
    }

    /** Same own TLS stack the client uses: GET/POST over TLS 1.0 + AES128-CBC-SHA. */
    static Probe tlsReq(String host, String path, String method, String body) {
        StringBuilder sb = new StringBuilder();
        try {
            byte[] bodyBytes = body == null ? new byte[0] : body.getBytes("UTF-8");
            StringBuilder req = new StringBuilder();
            req.append(method).append(" ").append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append("\r\n");
            req.append("Connection: close\r\n");
            req.append("Referer: https://").append(host).append("/\r\n");
            req.append("Accept: */*\r\n");
            req.append("User-Agent: Mozilla/5.0 (Linux; Android 13) Contour/1.9\r\n");
            if (body != null) {
                req.append("Content-Type: text/plain\r\n");
                req.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
            }
            req.append("\r\n");
            byte[] head = req.toString().getBytes("UTF-8");
            byte[] all = new byte[head.length + bodyBytes.length];
            System.arraycopy(head, 0, all, 0, head.length);
            System.arraycopy(bodyBytes, 0, all, head.length, bodyBytes.length);
            byte[] resp = Tls.exchange(host, 443, all, 0x0301, 0x002F, 8000);
            String s = new String(resp, "ISO-8859-1");
            int sep = s.indexOf("\r\n\r\n");
            String h = sep < 0 ? s : s.substring(0, sep);
            String b = sep < 0 ? "" : s.substring(sep + 4);
            String[] lines = h.split("\r\n");
            sb.append(lines.length > 0 ? lines[0] : "(فاضي)").append("\n");
            for (int i = 1; i < lines.length; i++) {
                String l = lines[i];
                int c = l.indexOf(':');
                if (c <= 0) continue;
                String k = l.substring(0, c).trim().toLowerCase();
                if (k.equals("location") || k.equals("set-cookie") || k.equals("server")
                        || k.equals("content-type") || k.equals("content-length")) {
                    if (k.equals("set-cookie")) {
                        // the value is a live session cookie: say it was sent, never what it was
                        sb.append(k).append(": (موجود)\n");
                        continue;
                    }
                    String v = l.substring(c + 1).trim();
                    if (v.length() > 120) v = v.substring(0, 120) + "...";
                    sb.append(k).append(": ").append(RouterClient.redact(v)).append("\n");
                }
            }
            String bodyText = b.replaceAll("\\s+", " ").trim();
            if (bodyText.length() > 500) bodyText = bodyText.substring(0, 500) + "...";
            sb.append("body(").append(b.length()).append("): ").append(RouterClient.redact(bodyText));
            return new Probe("TLS " + method + " " + path, sb.toString());
        } catch (Throwable t) {
            return new Probe("TLS " + method + " " + path, "failed: " + RouterClient.fullErr(t));
        }
    }

    private static Probe trace(String label, String url, String method, int bodyLimit) {
        StringBuilder sb = new StringBuilder();
        String cur = url;
        String m = method;
        for (int hop = 0; hop < 3; hop++) {
            Resp r = fetch(cur, m, bodyLimit);
            if (hop > 0) sb.append("\n→ ");
            sb.append(cur).append("\n").append(r.summary);
            if (r.location == null) break;
            try {
                cur = new URL(new URL(cur), r.location).toString();
            } catch (Throwable t) {
                sb.append("\n(Location مش صالح: ").append(r.location).append(")");
                break;
            }
            m = "GET";
        }
        return new Probe(label, sb.toString());
    }

    private static SSLSocketFactory legacyTls() {
        try {
            TrustManager[] tm = new TrustManager[]{new X509TrustManager() {
                public void checkClientTrusted(X509Certificate[] c, String a) { }
                public void checkServerTrusted(X509Certificate[] c, String a) { }
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, tm, new SecureRandom());
            final SSLSocketFactory base = sc.getSocketFactory();
            return new SSLSocketFactory() {
                public String[] getDefaultCipherSuites() { return base.getDefaultCipherSuites(); }
                public String[] getSupportedCipherSuites() { return base.getSupportedCipherSuites(); }
                public Socket createSocket(Socket s, String h, int p, boolean a) throws IOException {
                    SSLSocket so = (SSLSocket) base.createSocket(s, h, p, a);
                    enable(so);
                    return so;
                }
                public Socket createSocket(String h, int p) throws IOException {
                    SSLSocket so = (SSLSocket) base.createSocket(h, p);
                    enable(so);
                    return so;
                }
                public Socket createSocket(String h, int p, java.net.InetAddress la, int lp) throws IOException {
                    SSLSocket so = (SSLSocket) base.createSocket(h, p, la, lp);
                    enable(so);
                    return so;
                }
                public Socket createSocket(java.net.InetAddress h, int p) throws IOException {
                    SSLSocket so = (SSLSocket) base.createSocket(h, p);
                    enable(so);
                    return so;
                }
                public Socket createSocket(java.net.InetAddress a, int p, java.net.InetAddress la, int lp) throws IOException {
                    SSLSocket so = (SSLSocket) base.createSocket(a, p, la, lp);
                    enable(so);
                    return so;
                }
            };
        } catch (Throwable t) {
            return null;
        }
    }

    private static void enable(SSLSocket so) {
        try {
            List<String> sup = Arrays.asList(so.getSupportedProtocols());
            List<String> want = new ArrayList<String>();
            for (String x : new String[]{"TLSv1", "TLSv1.1", "TLSv1.2"}) if (sup.contains(x)) want.add(x);
            if (!want.isEmpty()) so.setEnabledProtocols(want.toArray(new String[0]));
        } catch (Throwable ignored) { }
    }

    private static Resp fetch(String url, String method, int bodyLimit) {
        Resp r = new Resp();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(6000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(false);
            if (c instanceof HttpsURLConnection) {
                SSLSocketFactory f = legacyTls();
                if (f != null) ((HttpsURLConnection) c).setSSLSocketFactory(f);
                ((HttpsURLConnection) c).setHostnameVerifier(new javax.net.ssl.HostnameVerifier() {
                    public boolean verify(String h, javax.net.ssl.SSLSession s) { return true; }
                });
            }
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) Contour/1.2");
            if ("POST".equals(method)) {
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(0);
                c.getOutputStream().close();
            }
            r.code = c.getResponseCode();
            r.location = c.getHeaderField("Location");
            String server = c.getHeaderField("Server");
            String cookie = c.getHeaderField("Set-Cookie");
            InputStream is = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (is != null) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = is.read(buf)) > 0 && bos.size() < 60000) bos.write(buf, 0, n);
                is.close();
            }
            String body = new String(bos.toByteArray(), "UTF-8");
            String head = body.replaceAll("\\s+", " ").trim();
            if (head.length() > bodyLimit) head = head.substring(0, bodyLimit) + "…";

            StringBuilder sb = new StringBuilder();
            sb.append("HTTP ").append(r.code);
            if (r.location != null) sb.append("\nLocation: ").append(r.location);
            if (server != null) sb.append("\nServer: ").append(server);
            if (cookie != null) sb.append("\nSet-Cookie: نعم");
            sb.append("\nbody(").append(body.length()).append("): ").append(RouterClient.redact(head));
            r.summary = sb.toString();
        } catch (Throwable t) {
            String msg = t.getClass().getSimpleName() + ": " + t.getMessage();
            if (msg.length() > 200) msg = msg.substring(0, 200);
            r.code = -1;
            r.location = null;
            r.summary = "فشل: " + msg;
        } finally {
            if (c != null) c.disconnect();
        }
        return r;
    }
}
