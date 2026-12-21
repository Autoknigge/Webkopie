package de.autoknigge.webkopie;

import android.content.Context;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

/** Liest den Text aus PDF-Dateien (für die Suchbegriffe). Gescannte PDFs ohne Text liefern leeren Text. */
final class TextExtract {
    static void init(Context c) {
        try { PDFBoxResourceLoader.init(c.getApplicationContext()); } catch (Throwable ignored) { }
    }

    static String pdf(byte[] data) {
        PDDocument doc = null;
        try {
            doc = PDDocument.load(data);
            PDFTextStripper st = new PDFTextStripper();
            st.setEndPage(400);
            return st.getText(doc);
        } catch (Throwable t) {
            return null;
        } finally {
            try { if (doc != null) doc.close(); } catch (Throwable ignored) { }
        }
    }
}
