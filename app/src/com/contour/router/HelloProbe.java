package com.contour.router;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Sends hand-built ClientHellos (one protocol, one cipher, no extensions) to learn what the router accepts. */
public class HelloProbe {

    static final int[] VERSIONS = {0x0301, 0x0300, 0x0302};
    static final int[] CIPHERS = {0x002F, 0x0035, 0x000A, 0x0004, 0x0005};

    public static String vName(int v) {
        switch (v) {
            case 0x0300: return "SSLv3";
            case 0x0301: return "TLS1.0";
            case 0x0302: return "TLS1.1";
            case 0x0303: return "TLS1.2";
            default: return "0x" + Integer.toHexString(v);
        }
    }

    public static String cName(int c) {
        switch (c) {
            case 0x002F: return "AES128-SHA";
            case 0x0035: return "AES256-SHA";
            case 0x000A: return "3DES-EDE-CBC-SHA";
            case 0x0004: return "RC4-128-MD5";
            case 0x0005: return "RC4-128-SHA";
            default: return "0x" + Integer.toHexString(c);
        }
    }

    public static String jssCipher(int c) {
        switch (c) {
            case 0x002F: return "TLS_RSA_WITH_AES_128_CBC_SHA";
            case 0x0035: return "TLS_RSA_WITH_AES_256_CBC_SHA";
            case 0x000A: return "SSL_RSA_WITH_3DES_EDE_CBC_SHA";
            case 0x0004: return "SSL_RSA_WITH_RC4_128_MD5";
            case 0x0005: return "SSL_RSA_WITH_RC4_128_SHA";
            default: return null;
        }
    }


    public static volatile int[] WINNER = new int[]{0x0301, 0x002F};
    public static volatile String LAST = "";

    public static String vs(int v) {
        return v == 0x0300 ? "S3" : v == 0x0301 ? "T1" : v == 0x0302 ? "T11" : "?";
    }

    public static String cs(int c) {
        switch (c) {
            case 0x002F: return "A128";
            case 0x0035: return "A256";
            case 0x000A: return "3DES";
            case 0x0004: return "RC4M";
            case 0x0005: return "RC4S";
            default: return "?";
        }
    }

    static String shortOf(String r) {
        if (r.startsWith("OK")) return "ok";
        if (r.startsWith("alert ")) return "a" + r.substring(6);
        if (r.startsWith("مفيش")) return "to";
        return "x";
    }

    /** 17 very short lines: protocol + cipher + ok / alert code. */
    public static String compact(String host, int port) {
        StringBuilder sb = new StringBuilder();
        sb.append(host).append(":").append(port).append("\n");
        WINNER = null;
        for (int v : VERSIONS) {
            for (int c : CIPHERS) {
                String r = one(host, port, v, c, false);
                if (r.startsWith("OK") && WINNER == null) WINNER = new int[]{v, c};
                sb.append(vs(v)).append(" ").append(cs(c)).append(" ").append(shortOf(r)).append("\n");
            }
        }
        String r = one(host, port, 0x0301, 0x002F, true);
        sb.append("T1 A128+sni ").append(shortOf(r)).append("\n");
        sb.append(WINNER == null ? "=> none" : "=> " + vs(WINNER[0]) + " " + cs(WINNER[1])).append("\n");
        LAST = sb.toString();
        return LAST;
    }

    public static String jssProtocol(int v) {
        return v == 0x0300 ? "SSLv3" : v == 0x0301 ? "TLSv1" : v == 0x0302 ? "TLSv1.1" : "TLSv1.2";
    }

    /** Reuse the winner found at app start; run the matrix only if we have none. */
    public static int[] negotiate(String host, int port) {
        if (WINNER != null) return WINNER;
        compact(host, port);
        return WINNER;
    }

    public static String matrix(String host, int port) {
        StringBuilder sb = new StringBuilder();
        for (int v : VERSIONS) {
            for (int c : CIPHERS) {
                sb.append(vName(v)).append(" + ").append(cName(c)).append(" → ")
                  .append(one(host, port, v, c, false)).append("\n");
            }
        }
        sb.append("TLS1.0 + AES128 + SNI → ").append(one(host, port, 0x0301, 0x002F, true)).append("\n");
        return sb.toString();
    }

    public static String one(String host, int port, int version, int cipher, boolean sni) {
        Socket s = null;
        try {
            s = new Socket();
            s.connect(new InetSocketAddress(host, port), 1800);
            s.setSoTimeout(2500);
            byte[] hello = build(version, cipher, sni, host);
            OutputStream os = s.getOutputStream();
            os.write(hello);
            os.flush();
            InputStream in = s.getInputStream();
            byte[] hdr = readN(in, 5);
            if (hdr == null) return "مفيش رد";
            int type = hdr[0] & 0xFF;
            int len = ((hdr[3] & 0xFF) << 8) | (hdr[4] & 0xFF);
            byte[] body = readN(in, len);
            if (body == null) return "رد ناقص";
            if (type == 22 && body.length > 41 && (body[0] & 0xFF) == 2) {
                int sv = ((body[4] & 0xFF) << 8) | (body[5] & 0xFF);
                int sidLen = body[38] & 0xFF;
                int ci = 39 + sidLen;
                if (body.length > ci + 1) {
                    int sc = ((body[ci] & 0xFF) << 8) | (body[ci + 1] & 0xFF);
                    return "OK " + vName(sv) + " / " + cName(sc);
                }
                return "OK " + vName(sv);
            }
            if (type == 21 && body.length >= 2) return "alert " + (body[1] & 0xFF);
            return "رد نوع " + type;
        } catch (Throwable t) {
            String m = t.getClass().getSimpleName();
            if (t.getMessage() != null && t.getMessage().length() < 40) m += " " + t.getMessage();
            return "فشل " + m;
        } finally {
            try { if (s != null) s.close(); } catch (Throwable ignored) { }
        }
    }

    private static byte[] readN(InputStream in, int n) throws Exception {
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            int r = in.read(b, got, n - got);
            if (r <= 0) return got == 0 ? null : b;
            got += r;
        }
        return b;
    }

    private static byte[] build(int version, int cipher, boolean sni, String host) throws Exception {
        byte[] random = new byte[32];
        new java.security.SecureRandom().nextBytes(random);

        java.io.ByteArrayOutputStream hs = new java.io.ByteArrayOutputStream();
        hs.write((version >> 8) & 0xFF);
        hs.write(version & 0xFF);
        hs.write(random);
        hs.write(0);
        hs.write(0); hs.write(2);
        hs.write((cipher >> 8) & 0xFF);
        hs.write(cipher & 0xFF);
        hs.write(1); hs.write(0);

        if (version >= 0x0301) {
            java.io.ByteArrayOutputStream ext = new java.io.ByteArrayOutputStream();
            if (sni) {
                byte[] h = host.getBytes("UTF-8");
                java.io.ByteArrayOutputStream name = new java.io.ByteArrayOutputStream();
                name.write(0);
                name.write((h.length >> 8) & 0xFF);
                name.write(h.length & 0xFF);
                name.write(h);
                byte[] nl = name.toByteArray();
                ext.write(0); ext.write(0);
                ext.write(((nl.length + 2) >> 8) & 0xFF);
                ext.write((nl.length + 2) & 0xFF);
                ext.write((nl.length >> 8) & 0xFF);
                ext.write(nl.length & 0xFF);
                ext.write(nl);
            }
            byte[] e = ext.toByteArray();
            hs.write((e.length >> 8) & 0xFF);
            hs.write(e.length & 0xFF);
            hs.write(e);
        }

        byte[] body = hs.toByteArray();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        out.write(0x16);
        out.write((version >> 8) & 0xFF);
        out.write(version & 0xFF);
        int recLen = body.length + 4;
        out.write((recLen >> 8) & 0xFF);
        out.write(recLen & 0xFF);
        out.write(1);
        out.write((body.length >> 16) & 0xFF);
        out.write((body.length >> 8) & 0xFF);
        out.write(body.length & 0xFF);
        out.write(body);
        return out.toByteArray();
    }
}
