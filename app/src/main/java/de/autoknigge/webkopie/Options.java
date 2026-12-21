package de.autoknigge.webkopie;

/** Einstellungen eines Abrufs. */
final class Options {
    int depth = 3;            // Ebenen unterhalb der Startseite
    int maxPages = 200;       // höchstens so viele HTML-Seiten
    long maxBytes = 300L << 20;
    boolean images = true;
    boolean styles = true;    // CSS, Skripte, Schriften
    boolean media = false;    // Video und Audio
    boolean docs = true;      // PDF, ZIP, Office
    boolean external = true;  // Bilder, Stile usw. von fremden Servern
    boolean robots = true;
    java.util.List<String> terms = new java.util.ArrayList<>(); // Suchbegriffe (klein geschrieben), leer = kein Filter
    boolean allTerms = true;  // true = alle Begriffe (UND), false = mindestens einer (ODER)
}
