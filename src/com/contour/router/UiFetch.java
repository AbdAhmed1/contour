package com.contour.router;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Pulls the router's own web UI files (html/js/css) over the working stack and zips them. */
public class UiFetch {

    private static final Pattern LINK = Pattern.compile("(?:src|href)\\s*=\\s*[\"']([^\"']+)[\"']");

    private static final String[] FIRST = {
            "/frame/login.htm",
            "/js/tpEncrypt.js",
            "/js/encrypt.js",
            "/js/proxy.js",
            "/js/cryptoJS.min.js",
            "/js/lib.js",
            "/js/oid_str.js",
            "/index.htm",
            "/index.mobile.htm",
            "/main/openWan.htm",
            "/js/jquery.tpInit.js"
    };

    public static String run(RouterClient r, File dir) {
        StringBuilder log = new StringBuilder();
        dir.mkdirs();
        LinkedHashMap<String, String> files = new LinkedHashMap<String, String>();
        List<String> failed = new ArrayList<String>();
        List<String> queue = new ArrayList<String>();

        try {
            String home = r.fetch("/");
            files.put("/index.htm", RouterClient.redact(home));
            queue.addAll(links(home));
        } catch (Throwable t) {
            failed.add("/ : " + RouterClient.fullErr(t));
        }

        for (String p : FIRST) if (!files.containsKey(p) && !queue.contains(p)) queue.add(0, p);

        long total = 0;
        for (int i = 0; i < queue.size() && files.size() < 60 && total < 4000000; i++) {
            String p = queue.get(i);
            if (files.containsKey(p) || p.equals("/")) continue;
            try {
                String c = r.fetch(p);
                // a page can echo the session token back; the zip is shareable, so scrub it
                if (p.endsWith(".htm") || p.endsWith(".html")) c = RouterClient.redact(c);
                files.put(p, c);
                total += c.length();
                if (p.endsWith(".js") || p.endsWith(".htm") || p.endsWith(".html")) {
                    for (String l : links(c)) if (!queue.contains(l) && !files.containsKey(l)) queue.add(l);
                }
            } catch (Throwable t) {
                failed.add(p + " : " + RouterClient.fullErr(t));
            }
        }

        File zip = new File(dir.getParentFile(), "router-ui.zip");
        try {
            ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zip));
            for (java.util.Map.Entry<String, String> e : files.entrySet()) {
                String name = e.getKey().replaceFirst("^/+", "");
                byte[] data = e.getValue().getBytes("UTF-8");
                File out = new File(dir, name);
                File parent = out.getParentFile();
                if (parent != null) parent.mkdirs();
                FileOutputStream fo = new FileOutputStream(out);
                fo.write(data);
                fo.close();
                zos.putNextEntry(new ZipEntry(name));
                zos.write(data);
                zos.closeEntry();
            }
            zos.close();
        } catch (Throwable t) {
            failed.add("zip : " + RouterClient.fullErr(t));
        }

        StringBuilder sb = new StringBuilder();
        sb.append("ملفات: ").append(files.size()).append("  حجم: ").append(total / 1024).append(" كيلو")
          .append("  zip: ").append(zip.length() / 1024).append(" كيلو\n");
        for (java.util.Map.Entry<String, String> e : files.entrySet()) {
            sb.append("· ").append(e.getKey()).append("  ").append(e.getValue().length()).append("\n");
        }
        if (!failed.isEmpty()) {
            sb.append("فشل:\n");
            for (String f : failed) sb.append("× ").append(f).append("\n");
        }
        return sb.toString();
    }

    private static List<String> links(String html) {
        List<String> out = new ArrayList<String>();
        if (html == null) return out;
        Matcher m = LINK.matcher(html);
        while (m.find()) {
            String u = m.group(1).replace("\\/", "/").trim();
            if (u.startsWith("http") || u.startsWith("data:") || u.startsWith("#") || u.startsWith("javascript:")) continue;
            if (u.startsWith("./")) u = u.substring(2);
            if (!u.startsWith("/")) u = "/" + u;
            if (u.contains("..")) continue;
            if (!(u.endsWith(".js") || u.endsWith(".css") || u.endsWith(".htm") || u.endsWith(".html"))) continue;
            if (!out.contains(u)) out.add(u);
        }
        return out;
    }
}
