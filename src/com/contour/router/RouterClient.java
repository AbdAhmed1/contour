package com.contour.router;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Client for the TP-Link "Agile" web UI used by the WE VN020-F3 (TD-W9960 family).
 *
 * Login on the WE VN020-F3 (classic path, verified on the device):
 *         POST /cgi/getParm  -> var ee, var nn (1024-bit), var seq
 *         POST /cgi/login?UserName=<RSA(username)>&Passwd=<RSA(base64(password))>
 *                         &Action=1&LoginStatus=0      -> $.ret = 0 or 71233
 *         GET / -> var token="..."  (sent back as the TokenID header)
 *         POST /cgi?<act> with a "[<OID>#<stack>#<parent>]0,<n>" body
 * The GDPR variant (/cgi/getGDPRParm + /cgi_gdpr with an AES envelope) answers 500
 * on this unit and is kept only as an optional first try.
 *
 * Data:   POST /cgi?<act>   body: [OID#stack#parentStack]index,count\r\nattr=value\r\n...
 *         acts: 1 get, 2 set, 3 add, 4 del, 5 list, 7 op, 8 cgi
 */
public class RouterClient {

    public static final int ACT_GET = 1, ACT_SET = 2, ACT_ADD = 3, ACT_DEL = 4,
            ACT_LIST = 5, ACT_OP = 7, ACT_CGI = 8;

    public String host = "192.168.1.1";
    private String password = "";
    private String token = "0";
    private long seq = 0;
    private BigInteger modulus;
    private BigInteger exponent;
    private boolean loggedIn = false;
    /** True when the router dropped the session mid-task (the token stopped working). */
    private boolean sessionLost = false;
    private boolean https = false;
    private int port = 0;
    private final java.util.LinkedHashMap<String, String> cookies = new java.util.LinkedHashMap<String, String>();
    private int lastStatus = 0;
    private String lastLocation = null;
    private String lastHead = "";
    private String aesKey = "", aesIv = "", loginHash = "";
    private StringBuilder trace = new StringBuilder();

    public String getTrace() { return trace.toString(); }

    private static String cut(String v, int n) {
        if (v == null) return "(null)";
        String t = redact(v).replace("\n", " ").replace("\r", " ").trim();
        return t.length() > n ? t.substring(0, n) + "…" : t;
    }

    /** Tokens, session cookies and RSA signatures never reach a trace the user can share. */
    static String redact(String s) {
        if (s == null) return "";
        String o = s;
        o = o.replaceAll("(?i)(token\\s*=\\s*\")[^\"]*", "$1***");
        o = o.replaceAll("(?i)(token=)[0-9A-Za-z]+", "$1***");
        o = o.replaceAll("(?i)(TokenID:\\s*)\\S+", "$1***");
        o = o.replaceAll("(?i)(Passwd=)[^&\\s\"]+", "$1***");
        o = o.replaceAll("(?i)(sign=)[0-9a-fA-F]{8,}", "$1***");
        o = o.replaceAll("(?i)(\\bh=)[0-9a-fA-F]{8,}", "$1***");
        o = o.replaceAll("JSESSIONID=[^;}\\s]+", "JSESSIONID=***");
        // the Wi-Fi password comes back out of LAN_WLAN replies; it must never reach a shareable text
        o = o.replaceAll("(?i)(X_TP_PreSharedKey\\s*=\\s*)[^\\r\\n]*", "$1***");
        o = o.replaceAll("(?i)(\\bWpaPsk\\s*=\\s*)[^\\r\\n]*", "$1***");
        return o;
    }

    /** A value that must not appear at all: keep only its length, for debugging. */
    private static String mask(String v) {
        if (v == null) return "(null)";
        return "***(" + v.length() + ")";
    }
    private static int[] negotiated = null;
    private static String negotiatedKey = "";

    /**
     * The TLS version/cipher the router answered with, cached per host:port for the session instead of
     * re-negotiating on every request. Re-read when a probe publishes a new winner, and cleared on
     * logout or a host change so a reconnect never reuses a stale result.
     */
    private int[] suite() {
        int p = port <= 0 ? 443 : port;
        String key = host + ":" + p;
        int[] winner = HelloProbe.WINNER;
        if (negotiated == null || !key.equals(negotiatedKey) || negotiated != winner) {
            negotiated = winner;
            negotiatedKey = key;
        }
        return negotiated;
    }

    private void clearTls() {
        negotiated = null;
        negotiatedKey = "";
    }
    private String lastError = "";
    /** Set when the handshake was refused because the router presented a different certificate. */
    private boolean pinChanged = false;

    public boolean isPinChanged() { return pinChanged; }
    public void clearPinChanged() { pinChanged = false; }
    private static final SecureRandom RNG = new SecureRandom();

    public String getLastError() { return lastError; }
    public boolean isLoggedIn() { return loggedIn; }

    /** Set when a request failed because the session was gone, not because the request was wrong. */
    public boolean isSessionLost() { return sessionLost; }

    public void clearSessionLost() { sessionLost = false; }

    /* ---------------------------------------------------------------- network */

    /** Force every socket in this process onto the Wi-Fi network, not mobile data. */
    public static void bindToWifi(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities c = cm.getNetworkCapabilities(n);
                if (c != null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    cm.bindProcessToNetwork(n);
                    return;
                }
            }
            // no active Wi-Fi yet: ask for one
            NetworkRequest req = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            cm.requestNetwork(req, new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network network) {
                    cm.bindProcessToNetwork(network);
                }
            });
        } catch (Throwable ignored) { }
    }

    /* ------------------------------------------------------------------ login */

    public boolean login(String ip, String user, String pwd) {
        https = true;
        port = 443;
        cookies.clear();
        boolean ok = doLogin(ip, user, pwd);
        if (ok) return true;
        if (lastStatus == 0) {
            // nothing reached the router (connection level), so this is not a password attempt
            String first = lastError;
            try { Thread.sleep(900); } catch (InterruptedException ignored) { }
            cookies.clear();
            if (doLogin(ip, user, pwd)) return true;
            lastError = first;
        }
        return false;
    }

    private boolean doLogin(String ip, String user, String pwd) {
        host = ip;
        pinChanged = false;
        if (user == null || user.trim().isEmpty()) user = "admin";
        user = user.trim();
        password = pwd;
        loggedIn = false;
        sessionLost = false;
        lastError = "";
        String stage = "getParm";
        trace = new StringBuilder();
        try {
            CookieHandler.setDefault(new CookieManager(null, CookiePolicy.ACCEPT_ALL));

            // pre-check: what does the router serve, and is it locked out?
            stage = "precheck";
            try {
                String page = getSoft("/", "GET", null, false);
                trace.append("pre /[").append(lastStatus).append("] len=").append(page.length())
                        .append(" loginPage=").append(page.contains("pc-login") || page.contains("login-password"))
                        .append(" wizard=").append(page.contains("openWan")).append("\n");
                trace.append("authTimes=").append(num(page, "authTimes"))
                        .append(" forbidTime=").append(num(page, "forbidTime")).append("\n");
            } catch (Throwable t) {
                trace.append("pre / failed ").append(fullErr(t)).append("\n");
            }
            try {
                String busy = decryptResp(getSoft("/cgi/getBusy", "POST", "", false));
                trace.append("getBusy[").append(lastStatus).append("] ").append(cut(busy, 140)).append("\n");
            } catch (Throwable t) {
                trace.append("getBusy failed ").append(fullErr(t)).append("\n");
            }

            // classic path only: getParm -> RSA(base64(password)) -> /cgi/login
            String parm = decryptResp(getSoft("/cgi/getParm?_=" + System.currentTimeMillis(), "POST", "", false));
            trace.append("getParm[").append(lastStatus).append("] ").append(cut(parm, 300)).append("\n");
            String nn = grab(parm, "nn", "modulus", "publicKeyModulus", "N");
            String ee = grab(parm, "ee", "exponent", "publicKeyExponent", "E");
            String sq = grab(parm, "seq", "sequence");
            if (sq == null) sq = "0";
            if (nn == null || ee == null) {
                lastError = "getParm مردّش المفاتيح: " + cut(parm, 120);
                return false;
            }
            modulus = new BigInteger(nn, 16);
            exponent = new BigInteger(ee, 16);
            try { seq = Long.parseLong(sq); } catch (Exception ignored) { seq = 0; }
            trace.append("nnLen=").append(nn.length()).append(" seq=").append(seq).append("\n");

            String key = rand16();
            String iv = rand16();
            aesKey = key;
            aesIv = iv;
            loginHash = md5Hex(user + pwd);

            stage = "login";
            String u = rsaHex(user);
            trace.append("user sign=").append(mask(u))
                    .append(" | b64variant=").append(mask(rsaHex(b64(user)))).append("\n");
            String p = rsaHex(b64(pwd));
            trace.append("sign=").append(mask(p)).append("\n");
            String body = decryptResp(getSoft("/cgi/login?UserName=" + enc(u) + "&Passwd=" + enc(p)
                    + "&Action=1&LoginStatus=0", "POST", "", false));
            int ret = retOf(body);
            trace.append("login[").append(lastStatus).append("] ret=").append(ret).append("\n");
            if (ret != 0) {
                trace.append("login body(").append(body.length()).append("): ").append(cut(body, 400)).append("\n");
                trace.append("login head: ").append(cut(lastHead, 300)).append("\n");
            }
            if (ret == 71233) {
                lastError = "الباسورد غلط — اكتب باسورد الأدمن بتاع الراوتر";
                return false;
            }
            if (ret != 0) {
                lastError = "الراوتر رفض الدخول: " + retMeaning(ret) + " (" + ret + ")";
                return false;
            }
            stage = "token";
            // pull the session token out of the main page
            String home = get("/");
            boolean wizard = home.contains("openWan");
            token = "0";
            Matcher mt = Pattern.compile("var\\s+token\\s*=\\s*[\"']([^\"']*)[\"']").matcher(home);
            boolean found = mt.find();
            if (!found) {
                mt = Pattern.compile("token\\s*=\\s*[\"']([^\"']*)[\"']").matcher(home);
                found = mt.find();
            }
            if (found) token = mt.group(1);
            trace.append("home[").append(lastStatus).append("] len=").append(home.length())
                    .append(" token=").append(mask(token)).append(" wizard=").append(wizard)
                    .append(" cookies=").append(cookies.isEmpty() ? "{}" : "{" + cookies.size() + "}")
                    .append("\n");
            if (wizard || "0".equals(token)) {
                lastError = "الدخول اترفض: الراوتر لسه بيقدّم " + (wizard ? "معالج الإعداد" : "صفحة بدون توكن")
                        + " (توكن=" + mask(token) + ")";
                return false;
            }
            try {
                post("/cgi/clearBusy", "", true);
                trace.append("clearBusy ok\n");
            } catch (Throwable ignored) { }
            loggedIn = true;
            sessionLost = false;
            return true;
        } catch (Pins.Mismatch pm) {
            pinChanged = true;
            trace.append(stage).append(" ✗ شهادة الراوتر اتغيرت\n");
            lastError = "شهادة الراوتر اتغيرت عن اللي اتسجلت أول مرة. لو مغيرتش الراوتر، حد تاني على الشبكة بيحاول ينتحل. لو انت اللي غيرته: الإعدادات ← ثقة الشهادة ← اثق في الشهادة الجديدة.";
            return false;
        } catch (Exception ex) {
            trace.append(stage).append(" ✗ ").append(fullErr(ex)).append("\n");
            lastError = stage + ": " + shortMsg(ex);
            return false;
        }
    }

    public void logout() {
        try {
            if (loggedIn) {
                String b = "[/cgi/logout#0,0,0,0,0,0#0,0,0,0,0,0]0,0\r\n";
                post("/cgi?8", b, true);
            }
        } catch (Exception ignored) { }
        loggedIn = false;
        clearTls();
    }

    /* --------------------------------------------------------------- commands */

    public Map<String, String> get(String oid, String stack, String... attrs) throws Exception {
        List<Map<String, String>> r = run(ACT_GET, oid, stack, null, attrs);
        return r.isEmpty() ? new LinkedHashMap<String, String>() : r.get(0);
    }

    public List<Map<String, String>> list(String oid, String... attrs) throws Exception {
        return run(ACT_LIST, oid, null, null, attrs);
    }

    public void set(String oid, String stack, String... attrs) throws Exception {
        run(ACT_SET, oid, stack, null, attrs);
    }

    public void add(String oid, String parentStack, String... attrs) throws Exception {
        run(ACT_ADD, oid, null, parentStack, attrs);
    }

    public void del(String oid, String stack) throws Exception {
        run(ACT_DEL, oid, stack, null, new String[0]);
    }

    private List<Map<String, String>> run(int act, String oid, String stack, String pStack, String[] attrs) throws Exception {
        String st = (stack == null || stack.isEmpty()) ? "0,0,0,0,0,0" : stack;
        String ps = (pStack == null || pStack.isEmpty()) ? "0,0,0,0,0,0" : pStack;
        StringBuilder sb = new StringBuilder();
        int count = 0;
        if (attrs != null) {
            for (String a : attrs) {
                sb.append(a).append("\r\n");
                count++;
            }
        }
        String body = "[" + oid + "#" + st + "#" + ps + "]0," + count + "\r\n" + sb;
        String resp;
        try {
            resp = post("/cgi?" + act, body, true);
        } catch (Exception e) {
            if (sessionGone()) {
                loggedIn = false;
                sessionLost = true;
                throw new Exception("الجلسة انتهت — محتاج تدخل تاني");
            }
            throw e;
        }
        trace.append("data /cgi?").append(act).append(" ").append(oid)
                .append("[").append(lastStatus).append("] ").append(cut(resp, 200)).append("\n");
        // a stale token makes this firmware answer with the login page instead of the data
        if (resp.contains("pc-login") || resp.contains("login-password")) {
            loggedIn = false;
            sessionLost = true;
            throw new Exception("الجلسة انتهت — محتاج تدخل تاني");
        }
        return parse(resp);
    }

    /**
     * After a failed data call, ask the router's home page whether it still carries a token.
     * A network-level failure says nothing about the session, so it is reported as alive.
     */
    private boolean sessionGone() {
        try {
            String home = fetch("/");
            return home != null && !home.contains("token");
        } catch (Throwable t) {
            return false;
        }
    }

    /* ------------------------------------------------------------------ ops + extras */

    /** ACT_OP: a firmware operation, not an OID. Reboot is [ACT_REBOOT#...]0,0 on /cgi?7. */
    public void op(String opName) throws Exception {
        run(ACT_OP, opName, null, null, new String[0]);
    }

    public void reboot() throws Exception {
        op("ACT_REBOOT");
    }

    /**
     * Rename a client the way networkMap.htm does it: ACT_SET on LAN_HOST_ENTRY with the row's
     * stack and a {hostName, MACAddress} payload (INCLUDE_HOSTNAME_EDITABLE=1 in this build).
     */
    public void renameHost(String stack, String name, String mac) throws Exception {
        run(ACT_SET, "LAN_HOST_ENTRY", stack, null, new String[]{"hostName=" + name, "MACAddress=" + mac});
    }

    /**
     * The real associated wireless clients. The firmware exposes them read-only:
     * ACT_OP_WLAN_UPDATE_ASSOC refreshes the table, then act=6 lists LAN_WLAN_ASSOC_DEV.
     * This unit has no deauth/kick operation at all (9804 = object not found), so it is read-only.
     */
    public List<Map<String, String>> wifiClients() throws Exception {
        op("ACT_OP_WLAN_UPDATE_ASSOC");
        return list("LAN_WLAN_ASSOC_DEV", "MACAddress", "hostName");
    }

    /** System log: the web UI reads it as a plain text page, not through an OID. */
    public String systemLog() throws Exception {
        return fetch("/cgi/log");
    }

    /** DIAG_TOOL carries the router's own internet self-test state and the stack the op needs. */
    public Map<String, String> diagTool() throws Exception {
        return get("DIAG_TOOL", null, "LastResult");
    }

    /** ACT_OP ACT_DIAG_STARTDIAG runs the router's own connectivity test (what diagnostic.htm starts). */
    public void startDiag(String stack) throws Exception {
        run(ACT_OP, "ACT_DIAG_STARTDIAG", stack, null, new String[0]);
    }

    public String dataTrace() {
        if (!loggedIn) return "مش داخل، مفيش جلسة";
        StringBuilder sb = new StringBuilder();
        sb.append("token=").append(mask(token)).append(" seq=").append(seq)
          .append(" cookies=").append(cookies.isEmpty() ? "{}" : "{" + cookies.size() + "}").append("\n");
        sb.append(dtOne("GL LAN_HOST_ENTRY", 5, "LAN_HOST_ENTRY",
                new String[]{"IPAddress", "MACAddress", "hostName", "Active"}));
        sb.append(dtOne("GL LAN_WLAN", 5, "LAN_WLAN",
                new String[]{"SSID", "X_TP_PreSharedKey", "Enable"}));
        sb.append(dtOne("GET STAT_CFG", 1, "STAT_CFG", new String[0]));
        return sb.toString();
    }

    private String dtOne(String label, int act, String oid, String[] attrs) {
        StringBuilder sb = new StringBuilder("=== ").append(label).append("\n");
        try {
            StringBuilder a = new StringBuilder();
            int count = 0;
            for (String x : attrs) { a.append(x).append("\r\n"); count++; }
            String plain = act + "\r\n[" + oid + "#0,0,0,0,0,0#0,0,0,0,0,0]0," + count + "\r\n" + a;
            String b64 = aesBase64(plain, aesKey, aesIv);
            String sign = rsaHex("h=" + loginHash + "&s=" + (seq + b64.length()));
            String body = "sign=" + sign + "\r\n" + "data=" + b64 + "\r\n";
            sb.append("TokenID=").append(mask(token)).append(" plain: ").append(cut(plain, 110)).append("\n");
            byte[] resp = rawBytes("/cgi?" + act, "POST", plain.substring(plain.indexOf('[')), true);
            String first = new String(resp, "ISO-8859-1");
            if (first.contains("404") || first.contains("500")) {
                sb.append("classic gave ").append(first.split("\r\n")[0]).append("\n");
                resp = rawBytes("/cgi", "POST", plain, true);
            }
            String all = new String(resp, "ISO-8859-1");
            int sep = all.indexOf("\r\n\r\n");
            String head = sep < 0 ? all : all.substring(0, sep);
            String b = sep < 0 ? "" : all.substring(sep + 4);
            String[] hl = head.split("\r\n");
            sb.append(hl.length > 0 ? hl[0] : "(فاضي)").append("\n");
            sb.append("html=").append(b.trim().startsWith("<")).append(" len=").append(b.length()).append("\n");
            sb.append(cut(b, 800)).append("\n");
        } catch (Throwable t) {
            sb.append("فشل ").append(t.getClass().getSimpleName()).append(": ").append(cut(t.getMessage(), 160)).append("\n");
        }
        return sb.toString();
    }

    /** Parses the CGI text reply: "[OID#stack#parent]index,count" headers + attr=value lines. */
    private List<Map<String, String>> parse(String resp) throws Exception {
        List<Map<String, String>> out = new ArrayList<Map<String, String>>();
        Map<String, String> cur = null;
        for (String raw : resp.split("\n")) {
            String line = raw.replace("\r", "").trim();
            if (line.isEmpty()) continue;
            int br = line.indexOf('[');
            if (br >= 0) {
                int close = line.indexOf(']', br);
                if (close < 0) continue;
                String inside = line.substring(br + 1, close).trim();
                String rest = line.substring(close + 1).trim();
                if (inside.startsWith("error")) {
                    String code = rest.split("\\s+")[0];
                    int c = 0;
                    try { c = Integer.parseInt(code); } catch (Exception ignored) { }
                    if (c != 0) throw new Exception("الراوتر رفض الطلب (" + c + ")");
                    cur = null;
                    continue;
                }
                String stack;
                if (inside.contains("#")) {
                    String[] parts = inside.split("#");
                    stack = parts.length > 1 ? parts[1] : parts[0];
                } else {
                    stack = inside;
                }
                cur = new LinkedHashMap<String, String>();
                cur.put("__stack", stack);
                cur.put("__index", rest.split("\\s+")[0]);
                out.add(cur);
                putAttrs(cur, rest);
            } else if (line.contains("=") && cur != null) {
                putAttrs(cur, line);
            }
        }
        return out;
    }

    private static void putAttrs(Map<String, String> m, String text) {
        Matcher mm = Pattern.compile("([A-Za-z_][A-Za-z0-9_]*)=([^=]*?)(?=\\s+[A-Za-z_][A-Za-z0-9_]*=|$)").matcher(text);
        while (mm.find()) {
            String k = mm.group(1);
            String v = mm.group(2).trim();
            m.put(k, v);
            m.put(k.toLowerCase(), v);
        }
    }

    /* ------------------------------------------------------------------- http */

    private String getSoft(String path, String method, String body, boolean withToken) throws Exception {
        byte[] resp = rawBytes(path, method, body, withToken);
        try {
            return parseHttp(resp);
        } catch (Exception e) {
            String all = new String(resp, "ISO-8859-1");
            int sep = all.indexOf("\r\n\r\n");
            return sep < 0 ? all : all.substring(sep + 4);
        }
    }

    /** One unauthenticated data call: does this httpd serve the API before login? */
    public String probeOpen() {
        StringBuilder sb = new StringBuilder();
        try {
            cookies.clear();
            token = "0";
            String classic = "[IGD_DEV_INFO#0,0,0,0,0,0#0,0,0,0,0,0]0,3\r\nmodelName\r\ndescription\r\nX_TP_IsFD\r\n";
            String body = classic;
            sb.append(show("POST /cgi?1", rawBytes("/cgi?1", "POST", classic, true)));
            sb.append("cookies=").append(cookies.isEmpty() ? "{}" : "{" + cookies.size() + "}").append("\n");
            sb.append(show("GET /cgi/info", rawBytes("/cgi/info", "GET", null, true)));
            String parm = decryptResp(getSoft("/cgi/getParm", "POST", "", false));
            sb.append("getParm: ").append(cut(parm, 200)).append("\n");
            String nn = grab(parm, "nn");
            String ee = grab(parm, "ee");
            String sq = grab(parm, "seq");
            if (nn != null && ee != null) {
                modulus = new BigInteger(nn, 16);
                exponent = new BigInteger(ee, 16);
                try { seq = Long.parseLong(sq == null ? "0" : sq); } catch (Exception ignored) { seq = 0; }
                String key = rand16();
                String iv = rand16();
                aesKey = key;
                aesIv = iv;
                loginHash = md5Hex("admin");
                String b64 = aesBase64(body, key, iv);
                String sign = rsaHex("key=" + key + "&iv=" + iv + "&h=" + loginHash + "&s=" + (seq + b64.length()));
                sb.append(show("POST /cgi_gdpr?", rawBytes("/cgi_gdpr?", "POST",
                        "sign=" + sign + "\r\n" + "data=" + b64 + "\r\n", true)));
            }
        } catch (Throwable t) {
            sb.append("failed ").append(fullErr(t)).append("\n");
        }
        return sb.toString();
    }

    private static String show(String label, byte[] resp) {
        String all = new String(resp, java.nio.charset.StandardCharsets.ISO_8859_1);
        int sep = all.indexOf("\r\n\r\n");
        String head = sep < 0 ? all : all.substring(0, sep);
        String body = sep < 0 ? "" : all.substring(sep + 4);
        String[] lines = head.split("\r\n");
        StringBuilder sb = new StringBuilder("=== ").append(label).append("\n");
        sb.append(lines.length > 0 ? lines[0] : "(empty)").append("\n");
        sb.append("len=").append(body.length()).append(" body: ").append(cut(body, 300)).append("\n");
        return sb.toString();
    }

    public void useHost(String ip) {
        if (!ip.equals(host)) clearTls();
        host = ip;
        https = true;
        port = 443;
    }

    public String fetch(String path) throws Exception {
        return get(path);
    }

    private String get(String path) throws Exception {
        if (!https) {
            HttpURLConnection c = open(path, "GET");
            return read(c);
        }
        String body = raw(path, "GET", null, false);
        int hops = 0;
        while (lastLocation != null && hops++ < 4) {
            String loc = lastLocation;
            lastLocation = null;
            if (loc.startsWith("http")) {
                int i = loc.indexOf('/', loc.indexOf("//") + 2);
                loc = i < 0 ? "/" : loc.substring(i);
            }
            if (loc.isEmpty()) break;
            body = raw(loc, "GET", null, false);
        }
        return body;
    }

    private String post(String path, String body, boolean withToken) throws Exception {
        if (https) return raw(path, "POST", body, withToken);
        HttpURLConnection c = open(path, "POST");
        if (withToken) c.setRequestProperty("TokenID", token);
        c.setRequestProperty("Content-Type", "text/plain");
        c.setDoOutput(true);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(bytes.length);
        OutputStream os = c.getOutputStream();
        os.write(bytes);
        os.flush();
        os.close();
        return read(c);
    }

    private HttpURLConnection open(String path, String method) throws Exception {
        URL u = new URL("http://" + host + path);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(6000);
        c.setReadTimeout(9000);
        c.setRequestProperty("Referer", "http://" + host + "/");
        c.setRequestProperty("Accept", "*/*");
        c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) OrvoRouter/1.0");
        c.setInstanceFollowRedirects(true);
        return c;
    }

    private String read(HttpURLConnection c) throws Exception {
        int code = c.getResponseCode();
        InputStream is = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        if (is != null) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
        }
        c.disconnect();
        if (code >= 500) throw new Exception("خطأ من الراوتر " + code);
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    /* ----------------------------------------------------------------- raw TLS (BouncyCastle) */

    private byte[] buildRequest(String path, String method, String body, boolean withToken) throws Exception {
        byte[] bodyBytes = body == null ? new byte[0] : body.getBytes("UTF-8");
        StringBuilder req = new StringBuilder();
        req.append(method).append(" ").append(path).append(" HTTP/1.1\r\n");
        req.append("Host: ").append(host).append("\r\n");
        req.append("Connection: close\r\n");
        req.append("Referer: https://").append(host).append("/\r\n");
        req.append("Accept: */*\r\n");
        req.append("User-Agent: Mozilla/5.0 (Linux; Android 13) Contour/1.2\r\n");
        if (withToken) req.append("TokenID: ").append(token).append("\r\n");
        if (!cookies.isEmpty()) {
            StringBuilder ck = new StringBuilder();
            for (java.util.Map.Entry<String, String> e : cookies.entrySet()) {
                if (ck.length() > 0) ck.append("; ");
                ck.append(e.getKey()).append("=").append(e.getValue());
            }
            req.append("Cookie: ").append(ck).append("\r\n");
        }
        if (body != null) {
            req.append("Content-Type: text/plain\r\n");
            req.append("Content-Length: ").append(bodyBytes.length).append("\r\n");
        }
        req.append("\r\n");
        byte[] head = req.toString().getBytes("UTF-8");
        if (body == null) return head;
        byte[] all = new byte[head.length + bodyBytes.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(bodyBytes, 0, all, head.length, bodyBytes.length);
        return all;
    }

    private String raw(String path, String method, String body, boolean withToken) throws Exception {
        return parseHttp(rawBytes(path, method, body, withToken));
    }

    /** Own TLS 1.0 stack first (no cipher policy, no minimum key size), BouncyCastle as fallback. */
    private byte[] rawBytes(String path, String method, String body, boolean withToken) throws Exception {
        byte[] req = buildRequest(path, method, body, withToken);
        int p = port <= 0 ? 443 : port;
        int[] suite = suite();
        int ver = suite == null ? 0x0301 : suite[0];
        int sc = suite == null ? 0x002F : suite[1];
        String firstErr;
        try {
            return Tls.exchange(host, p, req, ver, sc, 9000);
        } catch (Pins.Mismatch pm) {
            pinChanged = true;
            throw pm;
        } catch (Tls.NotSent ns) {
            // nothing reached the router, so the BouncyCastle attempt cannot duplicate a write
            firstErr = ns.getMessage();
        } catch (Throwable t) {
            // the request may already be in the router's hands: never send it a second time here
            throw new Exception("TLS(" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")");
        }
        try {
            return bcExchange(req);
        } catch (Throwable t) {
            if (String.valueOf(t.getMessage()).contains(Pins.MISMATCH_MARK)) {
                pinChanged = true;
                throw new Pins.Mismatch(host);
            }
            throw new Exception("TLS(" + firstErr + ") BC(" + t.getClass().getSimpleName() + ": " + t.getMessage() + ")");
        }
    }

    private byte[] bcExchange(byte[] req) throws Exception {
        javax.net.ssl.SSLSocket s = null;
        try {
            javax.net.ssl.SSLSocketFactory f = BcTls.factory(host);
            s = (javax.net.ssl.SSLSocket) f.createSocket();
            s.connect(new java.net.InetSocketAddress(host, port <= 0 ? 443 : port), 7000);
            s.setSoTimeout(12000);
            negotiated = suite();
            boolean pinned = false;
            if (negotiated != null) {
                String pr = HelloProbe.jssProtocol(negotiated[0]);
                String c = HelloProbe.jssCipher(negotiated[1]);
                try {
                    s.setEnabledProtocols(new String[]{pr});
                    if (c != null) s.setEnabledCipherSuites(new String[]{c});
                    pinned = true;
                } catch (Throwable ignored) { }
            }
            if (!pinned) {
                try {
                    s.setEnabledProtocols(new String[]{"TLSv1"});
                    s.setEnabledCipherSuites(new String[]{
                            "TLS_RSA_WITH_AES_128_CBC_SHA",
                            "TLS_RSA_WITH_AES_256_CBC_SHA"});
                } catch (Throwable t) {
                    s.setEnabledProtocols(BcTls.oldProtocols(s));
                    try { s.setEnabledCipherSuites(s.getSupportedCipherSuites()); } catch (Throwable ignored) { }
                }
            }
            s.startHandshake();
            java.io.OutputStream os = s.getOutputStream();
            os.write(req);
            os.flush();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.getInputStream().read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            try { if (s != null) s.close(); } catch (Throwable ignored) { }
        }
    }

    private String parseHttp(byte[] data) throws Exception {
        String all = new String(data, "ISO-8859-1");
        int sep = all.indexOf("\r\n\r\n");
        String head = sep < 0 ? all : all.substring(0, sep);
        String body = sep < 0 ? "" : all.substring(sep + 4);
        String[] lines = head.split("\r\n");
        int code = 0;
        if (lines.length > 0) {
            String[] parts = lines[0].split(" ");
            if (parts.length > 1) {
                try { code = Integer.parseInt(parts[1]); } catch (Exception ignored) { }
            }
        }
        lastStatus = code;
        lastHead = head;
        lastLocation = null;
        boolean chunked = false;
        int len = -1;
        for (int i = 1; i < lines.length; i++) {
            String l = lines[i];
            int c = l.indexOf(':');
            if (c <= 0) continue;
            String k = l.substring(0, c).trim().toLowerCase();
            String v = l.substring(c + 1).trim();
            if (k.equals("set-cookie")) {
                int semi = v.indexOf(';');
                String kv = semi > 0 ? v.substring(0, semi) : v;
                int eq = kv.indexOf('=');
                if (eq > 0) {
                    String name = kv.substring(0, eq).trim();
                    String val = kv.substring(eq + 1).trim();
                    if (val.isEmpty() || val.equalsIgnoreCase("deleted") || val.equalsIgnoreCase("null")) {
                        cookies.remove(name);
                    } else {
                        cookies.put(name, val);
                    }
                }
            } else if (k.equals("transfer-encoding") && v.toLowerCase().contains("chunked")) {
                chunked = true;
            } else if (k.equals("content-length")) {
                try { len = Integer.parseInt(v.trim()); } catch (Exception ignored) { }
            } else if (k.equals("location")) {
                lastLocation = v;
            }
        }
        if (chunked) body = dechunk(body);
        else if (len >= 0 && body.length() > len) body = body.substring(0, len);
        if (code >= 500) throw new Exception("خطأ من الراوتر " + code);
        return body;
    }

    private static String dechunk(String s) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            int eol = s.indexOf("\r\n", i);
            if (eol < 0) break;
            String sizeHex = s.substring(i, eol).trim();
            int size;
            try { size = Integer.parseInt(sizeHex, 16); } catch (Exception e) { break; }
            if (size == 0) break;
            int start = eol + 2;
            int end = Math.min(start + size, s.length());
            out.append(s, start, end);
            i = end + 2;
        }
        return out.toString();
    }

    /* ----------------------------------------------------------------- crypto */

    private static String rand16() {
        StringBuilder sb = new StringBuilder();
        String digits = "0123456789";
        for (int i = 0; i < 16; i++) sb.append(digits.charAt(RNG.nextInt(10)));
        return sb.toString();
    }

    private static String md5Hex(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** gdpr responses come back AES-encrypted base64; fall back to the raw text when it is not. */
    private String decryptResp(String body) {
        if (body == null) return "";
        String t = body.trim();
        if (t.isEmpty() || t.startsWith("[") || t.startsWith("var ") || t.contains("$.ret")) return body;
        try {
            byte[] raw = android.util.Base64.decode(t, android.util.Base64.NO_WRAP);
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(aesKey.getBytes(StandardCharsets.UTF_8), "AES"),
                    new IvParameterSpec(aesIv.getBytes(StandardCharsets.UTF_8)));
            String out = new String(c.doFinal(raw), StandardCharsets.UTF_8);
            return out;
        } catch (Throwable t2) {
            return body;
        }
    }

    private static String aesBase64(String plain, String key, String iv) throws Exception {
        Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
        c.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES"),
                new IvParameterSpec(iv.getBytes(StandardCharsets.UTF_8)));
        return android.util.Base64.encodeToString(c.doFinal(plain.getBytes(StandardCharsets.UTF_8)),
                android.util.Base64.NO_WRAP);
    }

    /** PKCS#1 v1.5 (type 2) RSA encryption, hex output, like the router's jsbn code. */
    private String rsaHex(String text) {
        byte[] msg = text.getBytes(StandardCharsets.UTF_8);
        int len = (modulus.bitLength() + 7) / 8;
        byte[] block = new byte[len];
        int padLen = len - msg.length - 3;
        if (padLen < 8) throw new IllegalStateException("نص التوقيع طويل");
        block[0] = 0;
        block[1] = 2;
        for (int i = 0; i < padLen; i++) {
            int b;
            do { b = RNG.nextInt(256); } while (b == 0);
            block[2 + i] = (byte) b;
        }
        block[2 + padLen] = 0;
        System.arraycopy(msg, 0, block, 3 + padLen, msg.length);
        BigInteger m = new BigInteger(1, block);
        String hex = m.modPow(exponent, modulus).toString(16);
        while (hex.length() < len * 2) hex = "0" + hex;
        return hex;
    }

    private static String b64(String s) throws Exception {
        return android.util.Base64.encodeToString(s.getBytes(StandardCharsets.UTF_8), android.util.Base64.NO_WRAP);
    }

    private static int retOf(String body) {
        if (body == null) return -1;
        Matcher m = Pattern.compile("\\$\\.ret\\s*=\\s*(-?\\d+)").matcher(body);
        if (m.find()) {
            try { return Integer.parseInt(m.group(1)); } catch (Exception ignored) { }
        }
        return body.trim().isEmpty() ? 0 : -1;
    }

    public static String retMeaning(int ret) {
        switch (ret) {
            case 0: return "تم";
            case 71233: return "باسورد غلط";
            case 71234: return "الراوتر رفض صيغة الطلب (WEB_ARG)";
            case 71017: return "صيغة بيانات غير صحيحة";
            default: return "كود " + ret;
        }
    }

    private static String num(String text, String key) {
        if (text == null) return "?";
        Matcher m = Pattern.compile(key + "\\s*[=:]\\s*[\"']?(\\d+)").matcher(text);
        return m.find() ? m.group(1) : "-";
    }

    private static String grab(String text, String... keys) {
        for (String k : keys) {
            Matcher m = Pattern.compile("var\\s+" + k + "\\s*=\\s*[\"']?([0-9a-fA-F]+)").matcher(text);
            if (m.find()) return m.group(1);
        }
        for (String k : keys) {
            Matcher m = Pattern.compile("[\"']?" + k + "[\"']?\\s*[:=]\\s*[\"']?([0-9a-fA-F]+)")
                    .matcher(text);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s, "UTF-8");
    }

    static String fullErr(Throwable t) {
        StringBuilder sb = new StringBuilder(t.getClass().getSimpleName());
        if (t.getMessage() != null) sb.append(": ").append(t.getMessage());
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; i < st.length && i < 2; i++) {
            sb.append(" @").append(st[i].getClassName());
            sb.append(".").append(st[i].getMethodName()).append(":").append(st[i].getLineNumber());
        }
        return sb.toString();
    }

    private static String shortMsg(Exception e) {
        String m = e.getMessage();
        if (m == null) m = e.getClass().getSimpleName();
        if (m.contains("Failed to connect") || m.contains("Connection refused") || m.contains("timeout")
                || m.contains("ETIMEDOUT") || m.contains("ECONNREFUSED"))
            return "مش قادر أوصل للراوتر. اتأكد إنك على الواي فاي بتاعه.";
        return m;
    }
}
