package de.autoknigge.webkopie;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lädt eine Website herunter und schreibt die Links so um, dass sie offline funktioniert. */
final class Crawler {
    interface Listener { void progress(int files, int pages, long bytes, String current); }

    private static final String UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
    private static final long TEXT_LIMIT = 30L << 20;
    final java.util.List<String[]> found = new java.util.ArrayList<>(); // Ergebnis der Seitensuche: {Adresse, Titel}
    private static final Pattern ATTR = Pattern.compile(
            "(?i)(\\b(?:href|src|data-src|poster|data)\\s*=\\s*)(\"([^\"]*)\"|'([^']*)')");
    private static final Pattern SRCSET = Pattern.compile("(?i)(\\bsrcset\\s*=\\s*)(\"([^\"]*)\"|'([^']*)')");
    private static final Pattern CSSURL = Pattern.compile("(?i)url\\(\\s*(\"([^\"]*)\"|'([^']*)'|([^)\\s]*))\\s*\\)");
    private static final Pattern CSSIMPORT = Pattern.compile("(?i)@import\\s+(\"([^\"]*)\"|'([^']*)')");
    private static final Pattern METACHARSET = Pattern.compile("(?i)charset\\s*=\\s*[\"']?([\\w\\-]+)");
    private static final Pattern BASE = Pattern.compile("(?i)<base\\s[^>]*href\\s*=\\s*[\"']([^\"']*)[\"']");

    private static final Set<String> IMG = set("jpg", "jpeg", "png", "gif", "webp", "svg", "ico", "bmp", "avif");
    private static final Set<String> STY = set("css", "js", "mjs", "woff", "woff2", "ttf", "otf", "eot", "json", "map", "xml", "webmanifest");
    private static final Set<String> VID = set("mp4", "webm", "mov", "m4v", "mkv");
    private static final Set<String> AUD = set("mp3", "ogg", "wav", "m4a", "flac", "aac");
    private static final Set<String> MED = set("mp4", "webm", "mov", "m4v", "mkv", "mp3", "ogg", "wav", "m4a", "flac", "aac");
    private static final Set<String> PDF = set("pdf");
    private static final Set<String> OFFICE = set("doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "csv", "txt", "rtf");
    private static final Set<String> ARCH = set("zip", "rar", "7z", "apk", "exe", "dmg", "gz", "tar");
    private static final Set<String> ZIPPED = set("docx", "xlsx", "pptx", "odt", "ods", "odp");
    private static final Set<String> DOC = set("pdf", "zip", "rar", "7z", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "apk", "exe", "dmg", "gz", "tar", "csv", "txt", "rtf");
    private static final Set<String> PAGE = set("html", "htm", "php", "asp", "aspx", "jsp", "shtml", "xhtml");

    private static Set<String> set(String... a) {
        Set<String> s = new HashSet<>();
        for (String x : a) s.add(x);
        return s;
    }

    private final File root;
    private final Options opt;
    private final Listener listener;
    private volatile boolean cancel;
    private final Map<String, String> saved = new HashMap<>(); // absolute URL ohne Anker -> lokaler Pfad
    private final Map<String, String> textKinds = new HashMap<>(); // lokaler Pfad -> "html" | "css"
    private final Map<String, Charset> charsets = new HashMap<>();
    private final Map<String, String> baseUrls = new HashMap<>(); // lokaler Pfad -> Basis-URL für Umschreiben
    private final List<String> disallow = new ArrayList<>();
    private String startHost;
    private int files, pages, scanned, skippedPageLimit, tooBig, queueLeftBySize;
    private final Set<String> beyondDepth = new HashSet<>();
    private boolean sizeStop, memStop;
    private long bytes;
    String startLocal;
    String error;

    Crawler(File root, Options opt, Listener l) {
        this.root = root;
        this.opt = opt;
        this.listener = l;
    }

    void cancel() { cancel = true; }
    private volatile boolean paused;
    void pause() { paused = true; }
    void resume() { paused = false; }
    boolean isPaused() { return paused; }

    /** Was wegen der Grenzen nicht geladen wurde (null, wenn nichts fehlt). */
    String limitReport() {
        if (opt.scanOnly) return null;
        StringBuilder sb = new StringBuilder();
        if (skippedPageLimit > 0) sb.append("• Seitenlimit (").append(opt.maxPages).append(") erreicht: mindestens ").append(skippedPageLimit).append(" weitere Seiten wurden nicht geladen.\n");
        if (memStop) sb.append("• Der freie Speicher wurde knapp: Der Abruf wurde gestoppt, damit dein Handy nicht voll läuft.\n");
        if (sizeStop) sb.append("• Größenlimit (").append(Store.size(opt.maxBytes)).append(") erreicht: Der Abruf wurde gestoppt, noch ").append(queueLeftBySize).append(" Dateien und Seiten warteten.\n");
        if (tooBig > 0) sb.append("• ").append(tooBig).append(" Datei(en) waren größer als ").append(Store.size(opt.maxFile)).append(" und wurden übersprungen.\n");
        if (!beyondDepth.isEmpty()) sb.append("• ").append(beyondDepth.size()).append(" Seiten liegen tiefer als ").append(opt.depth).append(" Ebenen und wurden nicht geladen.\n");
        return sb.length() == 0 ? null : sb.toString().trim();
    }
    int files() { return files; }
    int pages() { return pages; }
    long bytes() { return bytes; }
    boolean cancelled() { return cancel; }

    static String normalizeInput(String in) {
        String s = in.trim();
        if (s.isEmpty()) return "";
        if (!s.matches("(?i)^https?://.*")) s = "https://" + s;
        return s;
    }

    private static String host(String url) {
        try {
            String h = new URI(url).getHost();
            if (h == null) return "";
            h = h.toLowerCase(Locale.ROOT);
            return h.startsWith("www.") ? h.substring(4) : h;
        } catch (Exception e) {
            return "";
        }
    }

    private static final class Item {
        final String url; final int depth; final boolean page;
        Item(String u, int d, boolean p) { url = u; depth = d; page = p; }
    }

    void run(String startUrl) {
        try {
            // Cookies merken (viele Seiten leiten erst nach dem Setzen eines Cookies weiter)
            java.net.CookieHandler.setDefault(new java.net.CookieManager(null, java.net.CookiePolicy.ACCEPT_ALL));
            URI u = new URI(startUrl);
            if (u.getHost() == null) { error = "Ungültige Adresse"; return; }
            startHost = host(startUrl);
            if (opt.robots) loadRobots(startUrl);
            ArrayDeque<Item> queue = new ArrayDeque<>();
            Set<String> seen = new HashSet<>();
            String first = clean(startUrl);
            queue.add(new Item(first, 0, true));
            seen.add(first);
            while (!queue.isEmpty() && !cancel) {
                while (paused && !cancel) { // Pause: warten, bis es weitergeht
                    try { Thread.sleep(250); } catch (InterruptedException e) { cancel = true; }
                }
                if (cancel) break;
                Item it = queue.poll();
                if (it.page && (pages >= opt.maxPages || scanned >= opt.maxPages * 4)) { skippedPageLimit++; continue; }
                if (!opt.scanOnly && root.getUsableSpace() < (200L << 20)) { memStop = true; break; }
                if (bytes >= opt.maxBytes) { sizeStop = true; queueLeftBySize = queue.size() + 1; break; }
                fetchOne(it, queue, seen);
                try { Thread.sleep(80); } catch (InterruptedException e) { cancel = true; }
            }
            if (startLocal != null) rewriteAll();
            if (startLocal == null && error == null && !cancel) error = "Die Startseite konnte nicht geladen werden.";
        } catch (Exception e) {
            error = "Fehler: " + e.getMessage();
        }
    }

    private void loadRobots(String startUrl) {
        try {
            URI u = new URI(startUrl);
            String r = u.getScheme() + "://" + u.getRawAuthority() + "/robots.txt";
            Fetched f = fetch(r, 200_000);
            if (f == null || f.code != 200) return;
            boolean mine = false;
            BufferedReader br = new BufferedReader(new InputStreamReader(new java.io.ByteArrayInputStream(f.data), StandardCharsets.UTF_8));
            String line;
            while ((line = br.readLine()) != null) {
                int c = line.indexOf('#');
                if (c >= 0) line = line.substring(0, c);
                line = line.trim();
                String low = line.toLowerCase(Locale.ROOT);
                if (low.startsWith("user-agent:")) mine = low.substring(11).trim().equals("*");
                else if (mine && low.startsWith("disallow:")) {
                    String p = line.substring(9).trim();
                    if (!p.isEmpty() && !p.contains("*") && !p.contains("$")) disallow.add(p);
                }
            }
        } catch (Exception ignored) { }
    }

    private boolean allowedByRobots(String url) {
        if (!opt.robots || disallow.isEmpty()) return true;
        try {
            String p = new URI(url).getRawPath();
            if (p == null || p.isEmpty()) p = "/";
            for (String d : disallow) if (p.startsWith(d)) return false;
        } catch (Exception ignored) { }
        return true;
    }

    private static final class Fetched {
        int code; String type = ""; byte[] data; String finalUrl;
    }

    private Fetched fetch(String url, long limit) {
        String cur = url;
        try {
            for (int hop = 0; hop < 6; hop++) {
                HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(25000);
                c.setRequestProperty("User-Agent", UA);
                c.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8");
                c.setRequestProperty("Accept-Language", "de-DE,de;q=0.9,en;q=0.7");
                c.setRequestProperty("Upgrade-Insecure-Requests", "1");
                int code = c.getResponseCode();
                if (code >= 300 && code < 400) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null) return null;
                    cur = new URI(cur).resolve(loc.trim().replace(" ", "%20")).toString();
                    continue;
                }
                Fetched f = new Fetched();
                f.code = code;
                f.finalUrl = cur;
                String ct = c.getContentType();
                f.type = ct == null ? "" : ct.toLowerCase(Locale.ROOT);
                if (code != 200) { c.disconnect(); return f; }
                long len = c.getContentLengthLong();
                if (len > limit) { c.disconnect(); f.code = 413; return f; }
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    long total = 0;
                    while ((n = in.read(buf)) > 0) {
                        total += n;
                        if (total > limit) { f.code = 413; c.disconnect(); return f; }
                        bo.write(buf, 0, n);
                        if (cancel) { c.disconnect(); return null; }
                    }
                    f.data = bo.toByteArray();
                }
                c.disconnect();
                return f;
            }
        } catch (Exception ignored) { }
        return null;
    }

    private void fetchOne(Item it, ArrayDeque<Item> queue, Set<String> seen) {
        String url = it.url;
        if (saved.containsKey(url)) return;
        if (!allowedByRobots(url)) {
            if (it.depth == 0 && it.page && startLocal == null) error = "Die robots.txt der Seite verbietet das Abrufen. Schalte „robots.txt beachten“ aus, wenn du die Seite sichern darfst.";
            return;
        }
        String ext = ext(url);
        if (opt.scanOnly && !it.page) return;
        Fetched f = fetch(url, opt.maxFile);
        if (f != null && f.code == 413) tooBig++;
        if (f == null || f.code != 200 || f.data == null) {
            if (it.depth == 0 && it.page && startLocal == null) {
                if (f == null) error = "Keine Verbindung zur Seite oder Zeitüberschreitung.";
                else if (f.code == 403 || f.code == 401 || f.code == 429) error = "Die Seite verweigert den Zugriff (Fehler " + f.code + "). Sie blockiert vermutlich Programme, die keine Browser sind.";
                else error = "Der Server antwortet mit Fehler " + f.code + ".";
            }
            return;
        }
        String finalUrl = clean(f.finalUrl);
        if (saved.containsKey(finalUrl)) { saved.put(url, saved.get(finalUrl)); return; }
        boolean html = f.type.contains("html") || (f.type.isEmpty() && (ext.isEmpty() || PAGE.contains(ext)));
        boolean css = f.type.contains("text/css") || ext.equals("css");
        if (html && !it.page) return; // Seiten nur über echte Links, nicht über link-/src-Verweise
        if (html) scanned++;
        if (html && (opt.scanOnly || (!opt.groups.isEmpty() && it.depth > 0))) {
            String pre = new String(f.data, detectCharset(f, true));
            boolean ok = it.depth == 0 || matches(finalUrl, pre);
            if (opt.scanOnly) {
                if (ok) {
                    pages++;
                    found.add(new String[]{url, title(pre, finalUrl)});
                    if (listener != null) listener.progress(files, pages, bytes, finalUrl);
                }
                if (startLocal == null) startLocal = "scan";
                collect(pre, baseFor(pre, finalUrl), true, it, queue, seen, true);
                return;
            }
            if (!ok) { // nicht gespeichert, aber Links weiter verfolgen
                collect(pre, baseFor(pre, finalUrl), true, it, queue, seen, true);
                return;
            }
        }
        // Dateien: Inhalt prüfen, wenn Suchbegriffe gesetzt sind
        if (!html && !css && !opt.groups.isEmpty() && (PDF.contains(ext) || OFFICE.contains(ext))) {
            String content = extractText(ext, f.data);
            if (!matches(finalUrl, content == null ? "" : content)) return;
        }
        String local = localPath(finalUrl, html);
        File out = new File(root, local);
        File parent = out.getParentFile();
        if (parent != null) parent.mkdirs();
        try (FileOutputStream fo = new FileOutputStream(out)) {
            fo.write(f.data);
        } catch (Exception e) { return; }
        saved.put(url, local);
        saved.put(finalUrl, local);
        files++;
        bytes += f.data.length;
        if (html) {
            pages++;
            if (startLocal == null) startLocal = local;
        }
        if (listener != null) listener.progress(files, pages, bytes, finalUrl);
        if (html || css) {
            Charset cs = detectCharset(f, html);
            textKinds.put(local, html ? "html" : "css");
            charsets.put(local, cs);
            String text = new String(f.data, cs);
            String base = finalUrl;
            if (html) {
                Matcher bm = BASE.matcher(text);
                if (bm.find()) {
                    try { base = new URI(finalUrl).resolve(bm.group(1).trim()).toString(); } catch (Exception ignored) { }
                }
            }
            baseUrls.put(local, base);
            collect(text, base, html, it, queue, seen, false);
        }
    }


    private static String title(String html, String url) {
        Matcher m = Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(html);
        String t = m.find() ? plain(m.group(1)).replaceAll("\\s+", " ").trim() : "";
        return t.isEmpty() ? url : t;
    }

    /** Text aus PDF, Office-Dateien (ZIP-basiert) und Textdateien; null, wenn nicht lesbar. */
    private String extractText(String ext, byte[] data) {
        if (data.length > TEXT_LIMIT) return null;
        try {
            if (PDF.contains(ext)) return opt.extractor == null ? null : opt.extractor.pdf(data);
            if (ZIPPED.contains(ext)) {
                StringBuilder sb = new StringBuilder();
                try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(data))) {
                    java.util.zip.ZipEntry e;
                    while ((e = z.getNextEntry()) != null) {
                        String n = e.getName();
                        if (!n.endsWith(".xml") || n.contains("theme") || n.contains("styles") || n.contains("rels")) continue;
                        ByteArrayOutputStream bo = new ByteArrayOutputStream();
                        byte[] buf = new byte[8192];
                        int r;
                        while ((r = z.read(buf)) > 0 && bo.size() < 8_000_000) bo.write(buf, 0, r);
                        sb.append(plain(new String(bo.toByteArray(), StandardCharsets.UTF_8))).append(' ');
                    }
                }
                return sb.toString();
            }
            if (ext.equals("txt") || ext.equals("csv") || ext.equals("rtf")) return new String(data, StandardCharsets.UTF_8);
        } catch (Throwable ignored) { }
        return null;
    }

    private static String baseFor(String text, String url) {
        Matcher bm = BASE.matcher(text);
        if (bm.find()) {
            try { return new URI(url).resolve(bm.group(1).trim()).toString(); } catch (Exception ignored) { }
        }
        return url;
    }

    private static String plain(String html) {
        String t = html.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ").replaceAll("(?s)<[^>]+>", " ");
        return t.replace("&auml;", "ä").replace("&ouml;", "ö").replace("&uuml;", "ü").replace("&Auml;", "Ä")
                .replace("&Ouml;", "Ö").replace("&Uuml;", "Ü").replace("&szlig;", "ß").replace("&amp;", "&")
                .replace("&nbsp;", " ").replace("&quot;", "\"");
    }

    /** Prüft die Suchbegriffe gegen Adresse (auch dekodiert) und Text: ODER über die Gruppen, UND innerhalb einer Gruppe. */
    private boolean matches(String url, String html) {
        if (opt.groups.isEmpty()) return true;
        String dec;
        try { dec = java.net.URLDecoder.decode(url.replace("+", "%2B"), "UTF-8"); } catch (Exception e) { dec = url; }
        String hay = (dec + " " + (html.isEmpty() ? "" : plain(html))).toLowerCase(Locale.ROOT);
        for (List<String> g : opt.groups) {
            boolean all = true;
            for (String t : g) if (!hay.contains(t)) { all = false; break; }
            if (all) return true;
        }
        return false;
    }

    private Charset detectCharset(Fetched f, boolean html) {
        try {
            Matcher m = METACHARSET.matcher(f.type);
            if (m.find()) return Charset.forName(m.group(1));
            if (html) {
                String head = new String(f.data, 0, Math.min(f.data.length, 3000), StandardCharsets.ISO_8859_1);
                m = METACHARSET.matcher(head);
                if (m.find()) return Charset.forName(m.group(1));
            }
        } catch (Exception ignored) { }
        return StandardCharsets.UTF_8;
    }

    /** Findet alle Verweise einer Datei und stellt sie in die Warteschlange. */
    private void collect(String text, String base, boolean html, Item it, ArrayDeque<Item> queue, Set<String> seen, boolean anchorsOnly) {
        if (html) {
            Matcher m = ATTR.matcher(text);
            while (m.find()) {
                String name = m.group(1).toLowerCase(Locale.ROOT);
                String val = m.group(3) != null ? m.group(3) : m.group(4);
                boolean link = name.startsWith("href") || name.startsWith("src");
                boolean linkTag = link && isAnchor(text, m.start());
                enqueue(val, base, it, queue, seen, linkTag, anchorsOnly);
            }
            if (anchorsOnly) return;
            m = SRCSET.matcher(text);
            while (m.find()) {
                String val = m.group(3) != null ? m.group(3) : m.group(4);
                for (String part : val.split(",")) {
                    String p = part.trim();
                    int sp = p.indexOf(' ');
                    enqueue(sp > 0 ? p.substring(0, sp) : p, base, it, queue, seen, false, false);
                }
            }
        }
        Matcher m = CSSURL.matcher(text);
        while (m.find()) enqueue(firstNonNull(m.group(2), m.group(3), m.group(4)), base, it, queue, seen, false, false);
        m = CSSIMPORT.matcher(text);
        while (m.find()) enqueue(firstNonNull(m.group(2), m.group(3)), base, it, queue, seen, false, false);
    }

    private static String firstNonNull(String... a) {
        for (String s : a) if (s != null) return s;
        return null;
    }

    /** True, wenn das Attribut an einem a-, area-, iframe- oder frame-Tag sitzt (also eine Seite meint). */
    private static boolean isAnchor(String text, int attrStart) {
        int lt = text.lastIndexOf('<', attrStart);
        if (lt < 0) return false;
        int end = Math.min(text.length(), lt + 8);
        String tag = text.substring(lt + 1, end).toLowerCase(Locale.ROOT);
        return tag.startsWith("a ") || tag.startsWith("a\n") || tag.startsWith("a\t") || tag.startsWith("area") || tag.startsWith("iframe") || tag.startsWith("frame");
    }

    private void enqueue(String raw, String base, Item it, ArrayDeque<Item> queue, Set<String> seen, boolean pageLink, boolean anchorsOnly) {
        String abs = resolve(base, raw);
        if (abs == null) return;
        String url = clean(abs);
        if (seen.contains(url)) return;
        String ext = ext(url);
        boolean same = host(url).equals(startHost);
        boolean fileKind = DOC.contains(ext) || MED.contains(ext);
        if (anchorsOnly && !pageLink && !fileKind) return;
        if (opt.scanOnly && !asPageCandidate(pageLink, ext)) return;
        // Medien und Archive lassen sich nicht durchsuchen: nur der Name zählt
        if ((MED.contains(ext) || ARCH.contains(ext)) && !opt.groups.isEmpty() && !matches(url, "")) return;
        boolean asPage = pageLink && !IMG.contains(ext) && !STY.contains(ext) && !MED.contains(ext) && !DOC.contains(ext);
        if (asPage) {
            if (!same) return;
            if (it.depth + 1 > opt.depth) { beyondDepth.add(url); return; }
            if (opt.allowedPages != null && !opt.allowedPages.contains(url)) return;
            seen.add(url);
            queue.add(new Item(url, it.depth + 1, true));
            return;
        }
        // Dateien: Art prüfen
        if (IMG.contains(ext)) { if (!opt.images) return; }
        else if (VID.contains(ext)) { if (!opt.video) return; }
        else if (AUD.contains(ext)) { if (!opt.audio) return; }
        else if (PDF.contains(ext)) { if (!opt.pdf || !same) return; }
        else if (OFFICE.contains(ext)) { if (!opt.office || !same) return; }
        else if (ARCH.contains(ext)) { if (!opt.archives || !same) return; }
        else if (STY.contains(ext)) { if (!opt.styles) return; }
        else if (pageLink) { return; }
        else if (!opt.images && !opt.styles) { return; }
        if (!same && !opt.external) return;
        seen.add(url);
        queue.add(new Item(url, it.depth, false));
    }

    private static boolean asPageCandidate(boolean pageLink, String ext) {
        return pageLink && !IMG.contains(ext) && !STY.contains(ext) && !MED.contains(ext) && !DOC.contains(ext);
    }

    private static String resolve(String base, String raw) {
        if (raw == null) return null;
        String r = raw.trim().replace("&amp;", "&");
        if (r.isEmpty() || r.startsWith("#")) return null;
        String low = r.toLowerCase(Locale.ROOT);
        if (low.startsWith("javascript:") || low.startsWith("mailto:") || low.startsWith("tel:") || low.startsWith("data:")
                || low.startsWith("blob:") || low.startsWith("about:") || low.startsWith("sms:") || low.startsWith("whatsapp:")) return null;
        try {
            String enc = r.replace(" ", "%20").replace("|", "%7C").replace("[", "%5B").replace("]", "%5D");
            String res = new URI(base).resolve(enc).toString();
            if (!res.startsWith("http://") && !res.startsWith("https://")) return null;
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    /** URL ohne Anker. */
    private static String clean(String url) {
        int h = url.indexOf('#');
        return h >= 0 ? url.substring(0, h) : url;
    }

    private static String ext(String url) {
        try {
            String p = new URI(url).getPath();
            if (p == null) return "";
            int s = p.lastIndexOf('/');
            String name = p.substring(s + 1);
            int d = name.lastIndexOf('.');
            if (d < 0 || d == name.length() - 1) return "";
            String e = name.substring(d + 1).toLowerCase(Locale.ROOT);
            return e.length() > 6 ? "" : e;
        } catch (Exception e) {
            return "";
        }
    }

    /** Lokaler Dateipfad (relativ zum Wurzelordner) für eine URL. */
    private String localPath(String url, boolean html) {
        try {
            URI u = new URI(url);
            String path = u.getPath();
            if (path == null || path.isEmpty()) path = "/";
            String query = u.getRawQuery();
            String h = host(url);
            boolean same = h.equals(startHost);
            String name;
            if (path.endsWith("/")) name = path + "index.html";
            else {
                name = path;
                if (html && PAGE.contains(ext(url)) && !(ext(url).equals("html") || ext(url).equals("htm"))) name = name + ".html";
                else if (html && ext(url).isEmpty()) name = name + ".html";
            }
            if (query != null && !query.isEmpty()) {
                int d = name.lastIndexOf('.');
                String tag = "_q" + Integer.toHexString(query.hashCode());
                name = d > name.lastIndexOf('/') ? name.substring(0, d) + tag + name.substring(d) : name + tag;
            }
            StringBuilder sb = new StringBuilder();
            if (!same) sb.append("_ext/").append(h);
            for (String seg : name.split("/")) {
                if (seg.isEmpty() || seg.equals(".") || seg.equals("..")) continue;
                if (sb.length() > 0) sb.append('/');
                sb.append(safe(seg));
            }
            String res = sb.toString();
            return res.isEmpty() ? "index.html" : res;
        } catch (Exception e) {
            return "datei_" + Integer.toHexString(url.hashCode());
        }
    }

    private static String safe(String seg) {
        String s;
        try { s = java.net.URLDecoder.decode(seg.replace("+", "%2B"), "UTF-8"); } catch (Exception e) { s = seg; }
        s = s.replaceAll("[\\\\:*?\"<>|\\p{Cntrl}]", "_");
        if (s.length() > 120) {
            int d = s.lastIndexOf('.');
            String e = d > 0 && s.length() - d <= 8 ? s.substring(d) : "";
            s = s.substring(0, 100) + "_" + Integer.toHexString(s.hashCode()) + e;
        }
        return s.isEmpty() ? "_" : s;
    }

    /** Umschreiben aller Verweise auf lokale, relative Pfade. */
    private void rewriteAll() {
        for (Map.Entry<String, String> e : textKinds.entrySet()) {
            String local = e.getKey();
            File f = new File(root, local);
            try {
                Charset cs = charsets.get(local);
                byte[] raw = java.nio.file.Files.readAllBytes(f.toPath());
                String text = new String(raw, cs);
                String base = baseUrls.get(local);
                boolean html = e.getValue().equals("html");
                if (html) {
                    text = replace(text, ATTR, 3, 4, 1, base, local, true);
                    text = replace(text, SRCSET, 3, 4, 1, base, local, false);
                    text = text.replaceAll("(?i)<base\\s[^>]*>", "");
                    text = text.replaceAll("(?i)\\sintegrity\\s*=\\s*(\"[^\"]*\"|'[^']*')", "");
                }
                text = replaceCss(text, base, local);
                java.nio.file.Files.write(f.toPath(), text.getBytes(cs));
            } catch (Exception ignored) { }
        }
    }

    private String relative(String fromLocal, String toLocal) {
        String[] a = fromLocal.split("/");
        String[] b = toLocal.split("/");
        int i = 0;
        while (i < a.length - 1 && i < b.length - 1 && a[i].equals(b[i])) i++;
        StringBuilder sb = new StringBuilder();
        for (int k = i; k < a.length - 1; k++) sb.append("../");
        for (int k = i; k < b.length; k++) {
            if (k > i) sb.append('/');
            sb.append(encodeSeg(b[k]));
        }
        return sb.toString();
    }

    private static String encodeSeg(String s) {
        try {
            return java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20");
        } catch (Exception e) { return s; }
    }

    /** Liefert den umgeschriebenen Wert oder null, wenn er bleibt. */
    private String mapRef(String val, String base, String fromLocal) {
        String abs = resolve(base, val);
        if (abs == null) return null;
        String frag = "";
        int h = abs.indexOf('#');
        if (h >= 0) frag = abs.substring(h);
        String target = saved.get(clean(abs));
        if (target == null) return null;
        return relative(fromLocal, target) + frag;
    }

    private String replace(String text, Pattern p, int g1, int g2, int gPrefix, String base, String fromLocal, boolean single) {
        Matcher m = p.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            boolean dq = m.group(g1) != null;
            String val = dq ? m.group(g1) : m.group(g2);
            String repl;
            if (single) {
                String n = mapRef(val, base, fromLocal);
                repl = n == null ? val : n;
            } else {
                StringBuilder o = new StringBuilder();
                for (String part : val.split(",")) {
                    String t = part.trim();
                    if (t.isEmpty()) continue;
                    int sp = t.indexOf(' ');
                    String u = sp > 0 ? t.substring(0, sp) : t;
                    String rest = sp > 0 ? t.substring(sp) : "";
                    String n = mapRef(u, base, fromLocal);
                    if (o.length() > 0) o.append(", ");
                    o.append(n == null ? u : n).append(rest);
                }
                repl = o.toString();
            }
            String q = dq ? "\"" : "'";
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(gPrefix) + q + repl + q));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private String replaceCss(String text, String base, String fromLocal) {
        Matcher m = CSSURL.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String val = firstNonNull(m.group(2), m.group(3), m.group(4));
            String n = val == null ? null : mapRef(val, base, fromLocal);
            String out = n == null ? m.group(0) : "url(\"" + n + "\")";
            m.appendReplacement(sb, Matcher.quoteReplacement(out));
        }
        m.appendTail(sb);
        String t = sb.toString();
        m = CSSIMPORT.matcher(t);
        sb = new StringBuffer();
        while (m.find()) {
            String val = firstNonNull(m.group(2), m.group(3));
            String n = val == null ? null : mapRef(val, base, fromLocal);
            String out = n == null ? m.group(0) : "@import \"" + n + "\"";
            m.appendReplacement(sb, Matcher.quoteReplacement(out));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
