package de.autoknigge.webkopie;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Gespeicherte Kopien: Ordner "sites/&lt;id&gt;/" mit meta.txt und dem Unterordner "site/". */
final class Store {
    static final class Site {
        String id, url, start;
        long date, bytes;
        int files, pages;
        File dir;

        File content() { return new File(dir, "site"); }
        String title() {
            try {
                String h = new java.net.URI(url).getHost();
                return h == null ? url : h;
            } catch (Exception e) { return url; }
        }
    }

    static File sitesDir(Context c) {
        File d = new File(c.getFilesDir(), "sites");
        d.mkdirs();
        return d;
    }

    static String metaText(Site s) {
        return "url=" + s.url + "\nstart=" + s.start + "\ndate=" + s.date + "\nbytes=" + s.bytes
                + "\nfiles=" + s.files + "\npages=" + s.pages + "\n";
    }

    static void writeMeta(Site s) throws Exception {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(new File(s.dir, "meta.txt")), StandardCharsets.UTF_8)) {
            w.write(metaText(s));
        }
    }

    /** Zählt Dateien und Größe eines Ordners. */
    static void count(File dir, long[] out) {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) count(k, out);
            else { out[0]++; out[1] += k.length(); }
        }
    }

    static List<Site> list(Context c) {
        List<Site> out = new ArrayList<>();
        File[] dirs = sitesDir(c).listFiles();
        if (dirs == null) return out;
        for (File d : dirs) {
            File m = new File(d, "meta.txt");
            if (!m.isFile()) continue;
            Site s = new Site();
            s.id = d.getName();
            s.dir = d;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(m), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    int i = line.indexOf('=');
                    if (i < 0) continue;
                    String k = line.substring(0, i), v = line.substring(i + 1);
                    switch (k) {
                        case "url": s.url = v; break;
                        case "start": s.start = v; break;
                        case "date": s.date = Long.parseLong(v); break;
                        case "bytes": s.bytes = Long.parseLong(v); break;
                        case "files": s.files = Integer.parseInt(v); break;
                        case "pages": s.pages = Integer.parseInt(v); break;
                        default: break;
                    }
                }
            } catch (Exception e) { continue; }
            if (s.url != null && s.start != null) out.add(s);
        }
        Collections.sort(out, new Comparator<Site>() {
            @Override public int compare(Site a, Site b) { return Long.compare(b.date, a.date); }
        });
        return out;
    }

    static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024L * 1024) return String.format(java.util.Locale.GERMAN, "%.0f KB", b / 1024.0);
        if (b < 1024L * 1024 * 1024) return String.format(java.util.Locale.GERMAN, "%.1f MB", b / 1048576.0);
        return String.format(java.util.Locale.GERMAN, "%.2f GB", b / 1073741824.0);
    }

    /** Schreibt den Inhalt der Kopie als ZIP (Wurzelordner = Seitenname). */
    static void zip(Site s, OutputStream out) throws Exception {
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            z.setLevel(6);
            addDir(z, s.content(), s.title() + "/");
        }
    }

    private static void addDir(ZipOutputStream z, File dir, String prefix) throws Exception {
        File[] kids = dir.listFiles();
        if (kids == null) return;
        byte[] buf = new byte[16384];
        for (File k : kids) {
            if (k.isDirectory()) {
                addDir(z, k, prefix + k.getName() + "/");
            } else {
                z.putNextEntry(new ZipEntry(prefix + k.getName()));
                try (FileInputStream in = new FileInputStream(k)) {
                    int n;
                    while ((n = in.read(buf)) > 0) z.write(buf, 0, n);
                }
                z.closeEntry();
            }
        }
    }
}
