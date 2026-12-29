package com.contour.router;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Minimal TLS 1.0 / 1.1 client with RSA key exchange (AES-CBC-SHA, 3DES), no extensions,
 * no cipher policy, no minimum key size. The router's old web UI needs exactly this.
 */
public class Tls {

    private final Socket sock;
    private final InputStream in;
    private final OutputStream out;
    private final int version, suite, keyLen, blockLen;
    private final String algName, jceAlg;

    private byte[] cMac, sMac, cKey, sKey, cIv, sIv;
    private long cSeq, sSeq;
    private byte[] cRandom, sRandom, master;
    private final ByteArrayOutputStream hs = new ByteArrayOutputStream();

    /**
     * Thrown when the failure happened before the request was written to the socket, so the router
     * cannot have acted on it. Anything thrown after connect() means the request may have arrived,
     * and a caller must not retry a write in that case.
     */
    public static class NotSent extends Exception {
        public NotSent(String m) { super(m); }
    }

    public static byte[] exchange(String host, int port, byte[] request,
                                  int version, int suite, int timeout) throws Exception {
        Tls t;
        try {
            t = connect(host, port, version, suite, timeout);
        } catch (Pins.Mismatch pm) {
            /* nothing was written, and the caller has to be able to tell this apart from a
               transport failure so it can offer to trust a replaced router */
            throw pm;
        } catch (Exception e) {
            throw new NotSent(e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        try {
            t.write(request);
            return t.readAll(200000);
        } finally {
            t.close();
        }
    }

    public static Tls connect(String host, int port, int version, int suite, int timeout) throws Exception {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), timeout);
        s.setSoTimeout(timeout);
        Tls t = new Tls(s, version, suite);
        t.handshake(host);
        return t;
    }

    private Tls(Socket s, int version, int suite) throws Exception {
        sock = s;
        in = s.getInputStream();
        out = s.getOutputStream();
        this.version = version;
        this.suite = suite;
        if (suite == 0x002F) { keyLen = 16; blockLen = 16; algName = "AES"; jceAlg = "AES/CBC/NoPadding"; }
        else if (suite == 0x0035) { keyLen = 32; blockLen = 16; algName = "AES"; jceAlg = "AES/CBC/NoPadding"; }
        else if (suite == 0x000A) { keyLen = 24; blockLen = 8; algName = "DESede"; jceAlg = "DESede/CBC/NoPadding"; }
        else throw new Exception("suite غير مدعومة 0x" + Integer.toHexString(suite));
    }

    /* ------------------------------------------------------------------ handshake */

    private void handshake(String host) throws Exception {
        cRandom = new byte[32];
        new SecureRandom().nextBytes(cRandom);

        byte[] hello = clientHello();
        hs.write(hello);
        sendRecord(22, hello, false);

        byte[] certDer = null;
        boolean done = false;
        ByteArrayOutputStream hbuf = new ByteArrayOutputStream();
        while (!done) {
            Record r = readRecord(false);
            if (r.type == 21) throw new Exception("alert " + alertText(r.data));
            if (r.type != 22) continue;
            hbuf.write(r.data);
            byte[] buf = hbuf.toByteArray();
            int off = 0;
            while (off + 4 <= buf.length) {
                int len = ((buf[off + 1] & 0xFF) << 16) | ((buf[off + 2] & 0xFF) << 8) | (buf[off + 3] & 0xFF);
                if (off + 4 + len > buf.length) break;
                int mt = buf[off] & 0xFF;
                byte[] msg = Arrays.copyOfRange(buf, off, off + 4 + len);
                hs.write(msg);
                if (mt == 2) {
                    int sv = ((msg[4] & 0xFF) << 8) | (msg[5] & 0xFF);
                    sRandom = Arrays.copyOfRange(msg, 6, 38);
                    int sidLen = msg[38] & 0xFF;
                    int ci = 39 + sidLen;
                    int sc = ((msg[ci] & 0xFF) << 8) | (msg[ci + 1] & 0xFF);
                    if (sc != suite) throw new Exception("الراوتر اختار شفرة 0x" + Integer.toHexString(sc));
                    if (sv > version) throw new Exception("الراوتر اختار إصدار 0x" + Integer.toHexString(sv));
                } else if (mt == 11) {
                    int total = ((msg[4] & 0xFF) << 16) | ((msg[5] & 0xFF) << 8) | (msg[6] & 0xFF);
                    int cl = ((msg[7] & 0xFF) << 16) | ((msg[8] & 0xFF) << 8) | (msg[9] & 0xFF);
                    if (cl > 0 && cl <= total && msg.length >= 10 + cl) {
                        certDer = Arrays.copyOfRange(msg, 10, 10 + cl);
                    }
                } else if (mt == 12) {
                    throw new Exception("الراوتر طلب ServerKeyExchange (مش RSA)");
                } else if (mt == 14) {
                    done = true;
                }
                off += 4 + len;
            }
            byte[] rest = Arrays.copyOfRange(buf, off, buf.length);
            hbuf.reset();
            hbuf.write(rest);
        }
        if (certDer == null || sRandom == null) throw new Exception("مفيش شهادة من الراوتر");

        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        X509Certificate cert = (X509Certificate) cf.generateCertificate(new ByteArrayInputStream(certDer));
        /* trust on first use: the router's own key is remembered and a different one is refused
           before the client key exchange, so no password can reach an impostor */
        Pins.verify(host, cert);
        java.security.PublicKey pk = cert.getPublicKey();
        if (!(pk instanceof RSAPublicKey)) throw new Exception("مفتاح الراوتر مش RSA");
        RSAPublicKey rsa = (RSAPublicKey) pk;

        byte[] pre = new byte[48];
        pre[0] = (byte) (version >> 8);
        pre[1] = (byte) version;
        byte[] rnd = new byte[46];
        new SecureRandom().nextBytes(rnd);
        System.arraycopy(rnd, 0, pre, 2, 46);

        Cipher rsaC = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsaC.init(Cipher.ENCRYPT_MODE, rsa);
        byte[] enc = rsaC.doFinal(pre);

        ByteArrayOutputStream cke = new ByteArrayOutputStream();
        cke.write(16);
        int bodyLen = 2 + enc.length;
        cke.write((bodyLen >> 16) & 0xFF);
        cke.write((bodyLen >> 8) & 0xFF);
        cke.write(bodyLen & 0xFF);
        cke.write((enc.length >> 8) & 0xFF);
        cke.write(enc.length & 0xFF);
        cke.write(enc);
        byte[] ckeMsg = cke.toByteArray();
        hs.write(ckeMsg);
        sendRecord(22, ckeMsg, false);

        master = prf(pre, "master secret", concat(cRandom, sRandom), 48);

        int need = 2 * (20 + keyLen + blockLen);
        byte[] kb = prf(master, "key expansion", concat(sRandom, cRandom), need);
        int p = 0;
        cMac = Arrays.copyOfRange(kb, p, p += 20);
        sMac = Arrays.copyOfRange(kb, p, p += 20);
        cKey = Arrays.copyOfRange(kb, p, p += keyLen);
        sKey = Arrays.copyOfRange(kb, p, p += keyLen);
        cIv = Arrays.copyOfRange(kb, p, p += blockLen);
        sIv = Arrays.copyOfRange(kb, p, p += blockLen);

        sendRecord(20, new byte[]{1}, false);

        byte[] cVerify = prf(master, "client finished", hash(hs.toByteArray()), 12);
        byte[] fin = new byte[16];
        fin[0] = 20;
        fin[1] = 0; fin[2] = 0; fin[3] = 12;
        System.arraycopy(cVerify, 0, fin, 4, 12);
        hs.write(fin);
        cSeq = 0;
        sendRecord(22, fin, true);

        byte[] expected = prf(master, "server finished", hash(hs.toByteArray()), 12);

        Record ccs = readRecord(false);
        if (ccs.type != 20) throw new Exception("مفيش ChangeCipherSpec من الراوتر");
        sSeq = 0;
        Record sfin = readRecord(true);
        if (sfin.type == 21) throw new Exception("alert بعد الهاندشيك " + alertText(sfin.data));
        if (sfin.type != 22 || sfin.data.length < 16) throw new Exception("مفيش Finished من الراوتر");
        byte[] got = Arrays.copyOfRange(sfin.data, 4, 16);
        if (!MessageDigest.isEqual(expected, got)) throw new Exception("Finished غلط من الراوتر");
    }

    private byte[] clientHello() throws Exception {
        ByteArrayOutputStream hsB = new ByteArrayOutputStream();
        hsB.write(version >> 8);
        hsB.write(version);
        hsB.write(cRandom);
        hsB.write(0);
        int[] suites = {suite, 0x002F, 0x0035, 0x000A};
        hsB.write(0); hsB.write(suites.length * 2);
        for (int s : suites) { hsB.write((s >> 8) & 0xFF); hsB.write(s & 0xFF); }
        hsB.write(1); hsB.write(0);
        byte[] body = hsB.toByteArray();
        ByteArrayOutputStream m = new ByteArrayOutputStream();
        m.write(1);
        m.write((body.length >> 16) & 0xFF);
        m.write((body.length >> 8) & 0xFF);
        m.write(body.length & 0xFF);
        m.write(body);
        return m.toByteArray();
    }

    private static byte[] hash(byte[] msgs) throws Exception {
        byte[] md5 = MessageDigest.getInstance("MD5").digest(msgs);
        byte[] sha = MessageDigest.getInstance("SHA-1").digest(msgs);
        return concat(md5, sha);
    }

    /* ------------------------------------------------------------------ records */

    private static class Record {
        int type;
        byte[] data;
    }

    private void sendRecord(int type, byte[] data, boolean encrypted) throws Exception {
        ByteArrayOutputStream rec = new ByteArrayOutputStream();
        rec.write(type);
        rec.write(version >> 8);
        rec.write(version);
        if (encrypted) {
            byte[] mac = mac(cMac, cSeq, type, data);
            byte[] plain = concat(data, mac);
            int padLen = blockLen - (plain.length % blockLen);
            if (padLen == 0) padLen = blockLen;
            byte[] padded = new byte[plain.length + padLen];
            System.arraycopy(plain, 0, padded, 0, plain.length);
            for (int i = plain.length; i < padded.length; i++) padded[i] = (byte) (padLen - 1);
            byte[] iv = cIv;
            byte[] prefix = new byte[0];
            if (version >= 0x0302) {
                iv = new byte[blockLen];
                new SecureRandom().nextBytes(iv);
                prefix = iv;
            }
            byte[] ct = crypt(true, cKey, iv, padded);
            if (version < 0x0302) cIv = Arrays.copyOfRange(ct, ct.length - blockLen, ct.length);
            cSeq++;
            int total = prefix.length + ct.length;
            rec.write((total >> 8) & 0xFF);
            rec.write(total & 0xFF);
            rec.write(prefix);
            rec.write(ct);
        } else {
            rec.write((data.length >> 8) & 0xFF);
            rec.write(data.length & 0xFF);
            rec.write(data);
        }
        out.write(rec.toByteArray());
        out.flush();
    }

    private Record readRecord(boolean encrypted) throws Exception {
        byte[] hdr = readN(5);
        if (hdr == null) throw new Exception("الراوتر قفل الاتصال");
        Record r = new Record();
        r.type = hdr[0] & 0xFF;
        int len = ((hdr[3] & 0xFF) << 8) | (hdr[4] & 0xFF);
        byte[] raw = len == 0 ? new byte[0] : readN(len);
        if (raw == null) throw new Exception("رد ناقص");
        if (!encrypted) {
            r.data = raw;
            return r;
        }
        byte[] iv = sIv;
        byte[] body = raw;
        if (version >= 0x0302) {
            if (raw.length < 2 * blockLen) throw new Exception("سجل مشفر غلط");
            iv = Arrays.copyOfRange(raw, 0, blockLen);
            body = Arrays.copyOfRange(raw, blockLen, raw.length);
        }
        if (body.length == 0 || body.length % blockLen != 0) throw new Exception("سجل مشفر غلط");
        byte[] plain = crypt(false, sKey, iv, body);
        if (version < 0x0302) sIv = Arrays.copyOfRange(raw, raw.length - blockLen, raw.length);
        sSeq++;
        /* Padding and MAC are checked together, in constant time, and fail with one message: a
           distinguishable "bad padding" error would be an oracle that lets a middleman recover
           plaintext one block at a time. Every padding byte is checked, the MAC is computed over
           the same bytes whichever way the padding came out, and both checks are combined into a
           single verdict before anything is thrown. (A middleman cannot reach this code at all
           once the certificate pin above is in place; this is the second lock.) */
        int padLen = (plain[plain.length - 1] & 0xFF) + 1;
        int padOk = (padLen <= plain.length && padLen <= blockLen) ? 0xFF : 0;
        int dataLen = plain.length - padLen - 20;
        if (dataLen < 0) dataLen = 0;
        for (int i = 0; i < padLen && i < plain.length; i++) {
            int want = padLen - 1;
            padOk &= ((plain[plain.length - 1 - i] & 0xFF) == want) ? 0xFF : 0;
        }
        byte[] data = Arrays.copyOfRange(plain, 0, dataLen);
        byte[] macGot = Arrays.copyOfRange(plain, dataLen, Math.max(dataLen, plain.length - padLen));
        byte[] macExp = mac(sMac, sSeq - 1, r.type, data);
        boolean macOk = macGot.length == macExp.length && MessageDigest.isEqual(macGot, macExp);
        if (padOk == 0 || !macOk) throw new Exception("سجل مشفر مش سليم");
        r.data = data;
        return r;
    }

    public void write(byte[] data) throws Exception {
        sendRecord(23, data, true);
    }

    public byte[] readAll(int max) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            while (bos.size() < max) {
                Record r = readRecord(true);
                if (r.type == 21) break;
                if (r.type == 23) bos.write(r.data);
            }
        } catch (Exception e) {
            if (bos.size() == 0) throw e;
        }
        return bos.toByteArray();
    }

    public void close() {
        try { sock.close(); } catch (Throwable ignored) { }
    }

    /* ------------------------------------------------------------------ crypto */

    private byte[] crypt(boolean enc, byte[] key, byte[] iv, byte[] data) throws Exception {
        Cipher c = Cipher.getInstance(jceAlg);
        c.init(enc ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE,
                new SecretKeySpec(key, algName), new IvParameterSpec(iv));
        return c.doFinal(data);
    }

    private byte[] mac(byte[] key, long seq, int type, byte[] data) throws Exception {
        Mac m = Mac.getInstance("HmacSHA1");
        m.init(new SecretKeySpec(key, "HmacSHA1"));
        byte[] hdr = new byte[13];
        for (int i = 0; i < 8; i++) hdr[i] = (byte) ((seq >>> (8 * (7 - i))) & 0xFF);
        hdr[8] = (byte) type;
        hdr[9] = (byte) (version >> 8);
        hdr[10] = (byte) version;
        hdr[11] = (byte) (data.length >> 8);
        hdr[12] = (byte) data.length;
        m.update(hdr);
        m.update(data);
        return m.doFinal();
    }

    private static byte[] prf(byte[] secret, String label, byte[] seed, int len) throws Exception {
        byte[] ls = concat(label.getBytes("UTF-8"), seed);
        int half = (secret.length + 1) / 2;
        byte[] s1 = Arrays.copyOfRange(secret, 0, half);
        byte[] s2 = Arrays.copyOfRange(secret, secret.length - half, secret.length);
        byte[] a = pHash("HmacMD5", s1, ls, len);
        byte[] b = pHash("HmacSHA1", s2, ls, len);
        byte[] outB = new byte[len];
        for (int i = 0; i < len; i++) outB[i] = (byte) (a[i] ^ b[i]);
        return outB;
    }

    private static byte[] pHash(String macAlg, byte[] secret, byte[] seed, int len) throws Exception {
        Mac m = Mac.getInstance(macAlg);
        m.init(new SecretKeySpec(secret, macAlg));
        byte[] a = seed;
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        while (bos.size() < len) {
            m.reset();
            a = m.doFinal(a);
            m.reset();
            m.update(a);
            m.update(seed);
            bos.write(m.doFinal());
        }
        return Arrays.copyOf(bos.toByteArray(), len);
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] r = new byte[a.length + b.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        return r;
    }

    private byte[] readN(int n) throws Exception {
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            int r = in.read(b, got, n - got);
            if (r <= 0) return got == 0 ? null : Arrays.copyOf(b, got);
            got += r;
        }
        return b;
    }

    private static String alertText(byte[] d) {
        if (d == null || d.length < 2) return "?";
        return String.valueOf(d[1] & 0xFF);
    }
}
