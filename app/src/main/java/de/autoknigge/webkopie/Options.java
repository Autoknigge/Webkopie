package de.autoknigge.webkopie;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Einstellungen eines Abrufs. */
final class Options {
    int depth = 3;            // Ebenen unterhalb der Startseite
    int maxPages = 200;       // höchstens so viele HTML-Seiten
    long maxBytes = 300L << 20;
    long maxFile = 60L << 20; // größte einzelne Datei
    boolean images = true;
    boolean styles = true;    // CSS, Skripte, Schriften
    boolean video = false;
    boolean audio = false;
    boolean pdf = true;
    boolean office = false;   // Word, Excel, PowerPoint, OpenOffice, Text
    boolean archives = false; // ZIP, RAR, Programme
    boolean external = true;  // Dateien von fremden Servern
    boolean robots = true;

    /** Suchbegriffe: ODER über die äußere Liste, UND innerhalb einer Gruppe. Leer = kein Filter. */
    List<List<String>> groups = new ArrayList<>();
    /** Nur diese Seiten laden (null = alle). */
    Set<String> allowedPages;
    /** Nur Seiten suchen und auflisten, nichts speichern. */
    boolean scanOnly;

    interface TextExtractor { String pdf(byte[] data); }
    TextExtractor extractor;

    /**
     * Zerlegt "A und B oder C" in [[a,b],[c]]. Wörter ohne "und"/"oder" dazwischen bilden eine Wortgruppe,
     * "..." ebenfalls. "&" = und, "|" = oder. Ein Komma wirkt je nach Einstellung wie "und" oder "oder".
     */
    static List<List<String>> parse(String in, boolean commaAnd) {
        List<List<String>> out = new ArrayList<>();
        if (in == null) return out;
        List<String> cur = new ArrayList<>();
        StringBuilder phrase = new StringBuilder();
        String s = in.replace("\n", " , ").replace(";", " , ").replace(",", " , ")
                .replace("&", " & ").replace("|", " | ");
        // Anführungszeichen schützen
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"([^\"]*)\"|(\\S+)").matcher(s);
        while (m.find()) {
            String quoted = m.group(1);
            String w = m.group(2);
            String low = w == null ? null : w.toLowerCase(Locale.ROOT);
            boolean and = low != null && (low.equals("und") || low.equals("&") || (low.equals(",") && commaAnd));
            boolean or = low != null && (low.equals("oder") || low.equals("|") || (low.equals(",") && !commaAnd));
            if (quoted != null) {
                if (phrase.length() > 0) phrase.append(' ');
                phrase.append(quoted.trim());
            } else if (and || or) {
                flush(cur, phrase);
                if (or && !cur.isEmpty()) { out.add(cur); cur = new ArrayList<>(); }
            } else {
                if (phrase.length() > 0) phrase.append(' ');
                phrase.append(w);
            }
        }
        flush(cur, phrase);
        if (!cur.isEmpty()) out.add(cur);
        return out;
    }

    private static void flush(List<String> cur, StringBuilder phrase) {
        String t = phrase.toString().trim().toLowerCase(Locale.ROOT);
        if (!t.isEmpty()) cur.add(t);
        phrase.setLength(0);
    }

    /** Lesbare Fassung, zum Beispiel "(a und b) oder c". */
    static String describe(List<List<String>> g) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < g.size(); i++) {
            if (i > 0) sb.append(" ODER ");
            sb.append(String.join(" UND ", g.get(i)));
        }
        return sb.toString();
    }
}
