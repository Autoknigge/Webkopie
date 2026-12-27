package de.autoknigge.webkopie;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.Build;
import android.os.Bundle;
import android.database.Cursor;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.window.OnBackInvokedDispatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int FOREST = 0xFF0C2A1C, GOLD = 0xFFE8C766, CREAM = 0xFF0E3022, INK = 0xFF2A2418;
    private static final int REQ_SAVE_ZIP = 3001, REQ_FOLDER = 3002;
    private static final int[][] TILE = {{0xFFF7E8BD, 0xFFEFD790}, {0xFFDCEBD6, 0xFFBCD8B4}, {0xFFEADCCB, 0xFFD9C1A4}, {0xFFF6D6C9, 0xFFECB7A3}};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private final Options opt = new Options();
    private LinearLayout tabBar, content;
    private final View[] pages = new View[3];
    private LinearLayout listBox;
    private EditText urlField;
    private Button startBtn, cancelBtn, pauseBtn;
    private LinearLayout runTile;
    private TextView runText;
    private FrameLayout nativeBox;
    private ProgressBar runBar;
    private Crawler crawler;
    private long lastUi;
    private String pendingZipId;
    private static final String META = "webkopie-meta.txt";
    private TextView folderText;
    private EditText termsField;
    private boolean startAfterPick;

    /** Build-Nummer (versionCode), steigt mit jedem GitHub-Build. */
    private String buildNumber() {
        try {
            return String.valueOf(getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode());
        } catch (Exception e) { return ""; }
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextExtract.init(this);
        prefs = getSharedPreferences("webkopie", MODE_PRIVATE);
        loadOptions();

        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setFitsSystemWindows(true);
        frame.setBackgroundColor(FOREST);

        tabBar = new LinearLayout(this);
        tabBar.setOrientation(LinearLayout.HORIZONTAL);
        frame.addView(tabBar, new LinearLayout.LayoutParams(-1, -2));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(CREAM);
        FrameLayout holder = new FrameLayout(this);
        holder.setBackgroundColor(CREAM);
        pages[0] = scroll(buildSichern());
        pages[1] = scroll(buildKopien());
        pages[2] = scroll(buildInfo());
        for (View p : pages) holder.addView(p, new FrameLayout.LayoutParams(-1, -1));
        frame.addView(holder, new LinearLayout.LayoutParams(-1, 0, 1));

        setContentView(frame);
        Ads.attach(this, frame);
        ui.postDelayed(() -> Ads.prefetch(this), 3000);
        cleanupLeftovers();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ui.postDelayed(() -> requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 77), 4000);
        }
        showTab(0);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::confirmExit);
        }
    }

    // ---------- Bausteine ----------

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        return t;
    }

    private View scroll(View inner) {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CREAM);
        sv.setFillViewport(true);
        sv.addView(inner);
        return sv;
    }

    private GradientDrawable gradient(int[] c, int radiusDp, int stroke) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, c);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(dp(2), stroke);
        return g;
    }

    // ---- 3D-Kacheln wie im PDF-Profi: gelb, amber, rot, braun, oliv, grün, ocker ----
    private static final int[][] TILE3D = {
            {0xFFFFD75F, 0xFFE59B00, 0xFF704E02}, {0xFFFFBD62, 0xFFE17601, 0xFF6D3C05},
            {0xFFF1836F, 0xFFAE3019, 0xFF551A0F}, {0xFFAA7D5D, 0xFF723E1B, 0xFF381F0F},
            {0xFF98A853, 0xFF5D710F, 0xFF2E3709}, {0xFF4A7761, 0xFF204632, 0xFF0E2316},
            {0xFFFFB753, 0xFFD88120, 0xFF914B0B}};
    private static final int CREAMTEXT = 0xFFEFE6C8;
    private int tileNr = 0;

    private int ink3d(int idx) {
        return idx % TILE3D.length < 2 ? 0xFF2A1A06 : 0xFFFFE9A0;
    }

    private float[] radii(int r) {
        return new float[]{dp(r), dp(r), dp(r), dp(r), dp(r), dp(r), dp(r), dp(r)};
    }

    private GradientDrawable shape(GradientDrawable.Orientation o, int[] colors, float[] radii) {
        GradientDrawable d = new GradientDrawable(o, colors);
        d.setCornerRadii(radii);
        return d;
    }

    /** Glänzende 3D-Fläche: Schatten, Goldrahmen, gewölbte Fläche, Glanzlicht. Innenabstand unten/rechts größer wählen. */
    private android.graphics.drawable.LayerDrawable face3d(int[] c, boolean gloss) {
        GradientDrawable shadow = shape(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x99000000, 0x99000000}, radii(18));
        GradientDrawable rim = shape(GradientDrawable.Orientation.TL_BR, new int[]{0xFFFFF3BD, 0xFFD9A93A, 0xFF4A2E10}, radii(18));
        GradientDrawable face = shape(GradientDrawable.Orientation.TOP_BOTTOM, c, radii(15));
        GradientDrawable sheen = shape(GradientDrawable.Orientation.TL_BR, new int[]{0x33FFFFFF, 0x00FFFFFF, 0x33000000}, radii(15));
        GradientDrawable shine = shape(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x80FFFFFF, 0x05FFFFFF},
                new float[]{dp(12), dp(12), dp(12), dp(12), dp(26), dp(26), dp(26), dp(26)});
        android.graphics.drawable.LayerDrawable l = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[]{shadow, rim, face, sheen, shine});
        l.setLayerInset(0, dp(3), dp(7), 0, 0);
        l.setLayerInset(1, 0, 0, dp(3), dp(6));
        l.setLayerInset(2, dp(3), dp(3), dp(6), dp(9));
        l.setLayerInset(3, dp(3), dp(3), dp(6), dp(9));
        l.setLayerInset(4, dp(9), dp(6), dp(12), 0);
        l.setLayerHeight(4, dp(gloss ? 34 : 18));
        return l;
    }

    private LinearLayout tile(String emojiTitle, int colorIdx) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setBackground(face3d(new int[]{0xFF1F5640, 0xFF143C2C, 0xFF0A2018}, false));
        t.setPadding(dp(17), dp(13), dp(20), dp(19));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(11);
        t.setLayoutParams(lp);
        if (emojiTitle != null) {
            TextView h = text(emojiTitle, 16, GOLD, true);
            h.setPadding(0, 0, 0, dp(6));
            t.addView(h);
        }
        return t;
    }

    private LinearLayout page() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(14), dp(8), dp(14), dp(14));
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.header);
        logo.setAdjustViewBounds(true);
        logo.setContentDescription("Webkopie");
        FrameLayout lf = new FrameLayout(this);
        lf.addView(logo, new FrameLayout.LayoutParams(-1, -2));
        TextView ver = text(buildNumber(), 13, 0xFFFFECAA, true);
        ver.setShadowLayer(4, 1, 1, 0xFF000000);
        FrameLayout.LayoutParams vp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.START);
        vp.leftMargin = dp(8);
        vp.bottomMargin = dp(4);
        lf.addView(ver, vp);
        LinearLayout.LayoutParams lg = new LinearLayout.LayoutParams(-1, -2);
        lg.bottomMargin = dp(10);
        p.addView(lf, lg);
        return p;
    }

    // Farbige 3D-Kacheln wie in E-Rechnung und PDF Profi Werkstatt (XML-Zeichnungen mit Goldrahmen, Glanz und Schatten)
    private static final int[] BTN_TILES = {R.drawable.bg_tile_amber, R.drawable.bg_tile_brown, R.drawable.bg_tile_olive,
            R.drawable.bg_tile_gruen, R.drawable.bg_tile_ocker};
    private static final boolean[] BTN_DARK = {true, false, false, false, true};
    private int btnNr = 0;

    private Button goldButton(String label, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(null, Typeface.BOLD);
        b.setTextColor(0xFF2A1B08);
        b.setBackgroundResource(R.drawable.bg_tile_yellow);
        b.setStateListAnimator(null);
        b.setPadding(dp(16), dp(14), dp(18), dp(22));
        b.setMinHeight(dp(64));
        b.setMinimumHeight(dp(64));
        b.setOnClickListener(l);
        return b;
    }

    private Button smallButton(String label, int color, View.OnClickListener l) {
        Button b = goldButton(label, l);
        b.setTextSize(14);
        if (color == GOLD) {
            int k = btnNr++ % BTN_TILES.length;
            b.setBackgroundResource(BTN_TILES[k]);
            b.setTextColor(BTN_DARK[k] ? 0xFF2A1B08 : 0xFFF8E7A4);
        } else { // rötliche Knöpfe (Abbrechen, Löschen) bleiben rot
            b.setBackgroundResource(R.drawable.bg_tile_red);
            b.setTextColor(0xFFF8E7A4);
        }
        b.setPadding(dp(12), dp(12), dp(14), dp(20));
        b.setMinHeight(dp(58));
        b.setMinimumHeight(dp(58));
        return b;
    }

    private TextView body(String s) {
        TextView t = text(s, 14, CREAMTEXT, false);
        t.setLineSpacing(0, 1.1f);
        return t;
    }

    private void addRow(LinearLayout parent, View... views) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (View v : views) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.rightMargin = dp(6);
            row.addView(v, lp);
        }
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        rl.topMargin = dp(6);
        parent.addView(row, rl);
    }

    // ---------- Reiter ----------

    private void showTab(int idx) {
        String[] names = {"Sichern", "Meine Kopien", "Info"};
        tabBar.removeAllViews();
        for (int i = 0; i < 3; i++) {
            final int n = i;
            TextView t = text(names[i], 14, i == idx ? 0xFF2A1A06 : 0xFFCFE3D6, i == idx);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(6), dp(8), dp(9), dp(14));
            if (i == idx) t.setBackground(face3d(TILE3D[0], true));
            t.setOnClickListener(v -> showTab(n));
            tabBar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            pages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
        }
        if (idx == 1) refreshList();
    }

    // ---------- Sichern ----------

    private View buildSichern() {
        LinearLayout p = page();

        LinearLayout a = tile("🔗 Website-Adresse", 0);
        urlField = new EditText(this);
        urlField.setHint("z. B. autoknigge.de");
        urlField.setSingleLine(true);
        urlField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlField.setText(prefs.getString("lastUrl", ""));
        urlField.setTextColor(INK);
        urlField.setBackground(gradient(new int[]{0xFFFFFDF6, 0xFFFFFDF6}, 11, 0xFFC9B57A));
        urlField.setPadding(dp(12), dp(10), dp(12), dp(10));
        a.addView(urlField);
        p.addView(a);

        LinearLayout f = tile("📂 Speicherort", 2);
        folderText = body("");
        f.addView(folderText);
        addRow(f, smallButton("Ordner wählen", GOLD, v -> pickFolder(false)));
        p.addView(f);
        updateFolderText();

        LinearLayout s = tile("⚙️ Einstellungen", 1);
        s.addView(choice("Tiefe (Ebenen)", new String[]{"1", "2", "3", "5", "10"}, new int[]{1, 2, 3, 5, 10}, opt.depth, v -> { opt.depth = v; saveOptions(); }));
        s.addView(choice("Höchstens Seiten", new String[]{"200", "1.000", "5.000", "20.000", "∞"}, new int[]{200, 1000, 5000, 20000, 1000000}, opt.maxPages, v -> { opt.maxPages = v; saveOptions(); }));
        s.addView(choice("Größenlimit gesamt", new String[]{"300 MB", "2 GB", "10 GB", "50 GB", "∞"}, new int[]{300, 2000, 10000, 50000, 1000000}, (int) (opt.maxBytes >> 20), v -> { opt.maxBytes = (long) v << 20; saveOptions(); }));
        s.addView(toggle("Bilder", opt.images, b -> { opt.images = b; saveOptions(); }));
        s.addView(toggle("Stile, Skripte und Schriften", opt.styles, b -> { opt.styles = b; saveOptions(); }));
        s.addView(toggle("Videos", opt.video, b -> { opt.video = b; saveOptions(); }));
        s.addView(toggle("Audio", opt.audio, b -> { opt.audio = b; saveOptions(); }));
        s.addView(toggle("PDF-Dateien", opt.pdf, b -> { opt.pdf = b; saveOptions(); }));
        s.addView(toggle("Office-Dokumente (Word, Excel, PowerPoint, Text)", opt.office, b -> { opt.office = b; saveOptions(); }));
        s.addView(toggle("Archive und Programme (ZIP, RAR, APK)", opt.archives, b -> { opt.archives = b; saveOptions(); }));
        s.addView(choice("Größte einzelne Datei", new String[]{"20 MB", "60 MB", "200 MB", "1 GB", "∞"}, new int[]{20, 60, 200, 1000, 100000}, (int) (opt.maxFile >> 20), v -> { opt.maxFile = (long) v << 20; saveOptions(); }));
        s.addView(toggle("Seiten vor dem Download auswählen", prefs.getBoolean("selectPages", false), b -> prefs.edit().putBoolean("selectPages", b).apply()));
        s.addView(toggle("Dateien von fremden Servern", opt.external, b -> { opt.external = b; saveOptions(); }));
        s.addView(toggle("robots.txt beachten", opt.robots, b -> { opt.robots = b; saveOptions(); }));
        p.addView(s);

        LinearLayout q = tile("🔎 Suchbegriffe (optional)", 3);
        q.addView(body("Gespeichert wird nur, was die Begriffe enthält: Seiten (Adresse oder Text), PDFs und Office-Dateien (Inhalt) sowie Videos, Audio und Archive (Dateiname). Verknüpfe mit „und“ und „oder“, zum Beispiel: Rezept und Kuchen oder Torte. Das heißt (Rezept und Kuchen) oder Torte. Wortgruppen in Anführungszeichen. Die Startseite wird immer gesichert. Gescannte PDFs ohne Text lassen sich nicht durchsuchen. Leer lassen = alles sichern."));
        termsField = new EditText(this);
        termsField.setHint("z. B. Rezept und Kuchen oder Torte");
        termsField.setSingleLine(true);
        termsField.setTextColor(INK);
        termsField.setBackground(gradient(new int[]{0xFFFFFDF6, 0xFFFFFDF6}, 11, 0xFFC9B57A));
        termsField.setPadding(dp(12), dp(10), dp(12), dp(10));
        termsField.setText(prefs.getString("terms", ""));
        termsField.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) { }
            @Override public void afterTextChanged(android.text.Editable e) { prefs.edit().putString("terms", e.toString()).apply(); }
        });
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.topMargin = dp(8);
        q.addView(termsField, tp);
        q.addView(choice("Ein Komma bedeutet", new String[]{"UND", "ODER"}, new int[]{1, 0}, prefs.getBoolean("termsAnd", true) ? 1 : 0, v -> prefs.edit().putBoolean("termsAnd", v == 1).apply()));
        addRow(q, smallButton("ℹ️ So funktionieren die Begriffe", GOLD, v -> new AlertDialog.Builder(this)
                .setTitle("Suchbegriffe verknüpfen")
                .setMessage("Du tippst die Begriffe als Ausdruck ein. UND bindet stärker als ODER.\n\n"
                        + "• Rezept und Kuchen oder Torte heißt (Rezept und Kuchen) oder Torte.\n\n"
                        + "• \"grüner Tee\" oder Salat behandelt die Wortgruppe in Anführungszeichen als einen Begriff.\n\n"
                        + "• Statt „und“ und „oder“ gehen auch & und |. Ein Komma wirkt wie UND oder ODER, je nachdem, was du bei „Ein Komma bedeutet“ wählst.")
                .setPositiveButton("OK", null).show()));
        p.addView(q);

        startBtn = goldButton("▶ Sicherung starten", v -> startCrawl());
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, dp(52));
        bl.bottomMargin = dp(11);
        p.addView(startBtn, bl);

        runTile = tile("⏳ Läuft …", 3);
        runBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        runBar.setIndeterminate(true);
        runTile.addView(runBar);
        runText = body("");
        runTile.addView(runText);
        nativeBox = new FrameLayout(this);
        nativeBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2);
        nl.topMargin = dp(8);
        runTile.addView(nativeBox, nl);
        cancelBtn = smallButton("Abbrechen", 0xFFE9A58F, v -> {
            if (crawler != null) {
                crawler.cancel();
                cancelBtn.setEnabled(false);
                cancelBtn.setText("Wird abgebrochen …");
                Toast.makeText(this, "Wird abgebrochen, bisher Geladenes bleibt erhalten", Toast.LENGTH_SHORT).show();
            }
        });
        pauseBtn = smallButton("⏸ Pause", GOLD, v -> {
            if (crawler == null) return;
            if (crawler.isPaused()) {
                crawler.resume();
                pauseBtn.setText("⏸ Pause");
                KeepAliveService.setPaused(getApplicationContext(), false);
            } else {
                crawler.pause();
                pauseBtn.setText("▶ Weiter");
                runText.setText("⏸ Pausiert. Mit „Weiter“ geht es dort weiter, wo es aufgehört hat.");
                KeepAliveService.setPaused(getApplicationContext(), true);
            }
        });
        addRow(runTile, pauseBtn, cancelBtn);
        runTile.setVisibility(View.GONE);
        p.addView(runTile);


        p.addView(footer(""));
        return p;
    }

    private interface IntSel { void on(int v); }
    private interface BoolSel { void on(boolean b); }

    private View choice(String label, String[] names, int[] values, int current, IntSel sel) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(4), 0, dp(6));
        box.addView(text(label, 13, CREAMTEXT, false));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] chips = new TextView[names.length];
        int curIdx = 0;
        for (int i = 0; i < values.length; i++) if (values[i] == current) curIdx = i;
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            TextView c = text(names[i], 13, INK, true);
            c.setGravity(Gravity.CENTER);
            chips[i] = c;
            c.setOnClickListener(v -> {
                for (int j = 0; j < chips.length; j++) styleChip(chips[j], j == k);
                sel.on(values[k]);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.rightMargin = dp(6);
            lp.topMargin = dp(4);
            row.addView(c, lp);
        }
        for (int j = 0; j < chips.length; j++) styleChip(chips[j], j == curIdx);
        box.addView(row);
        return box;
    }

    private void styleChip(TextView c, boolean on) {
        c.setBackground(face3d(on ? TILE3D[0] : new int[]{0xFF2F6A50, 0xFF1D4A33, 0xFF10301F}, on));
        c.setPadding(dp(4), dp(8), dp(8), dp(15));
        c.setTextColor(on ? 0xFF2A1A06 : CREAMTEXT);
    }

    private View toggle(String label, boolean on, BoolSel sel) {
        Switch sw = new Switch(this);
        sw.setText(label);
        sw.setTextSize(14);
        sw.setTextColor(CREAMTEXT);
        sw.setChecked(on);
        sw.setPadding(0, dp(6), 0, dp(6));
        sw.setThumbDrawable(switchPart(true));
        sw.setTrackDrawable(switchPart(false));
        sw.setOnCheckedChangeListener((b, checked) -> sel.on(checked));
        return sw;
    }

    /** Schalter in Gold und Dunkelgrün: Knopf rund mit Glanz, Schiene gold (an) oder dunkel mit Goldrand (aus). */
    private android.graphics.drawable.Drawable switchPart(boolean thumb) {
        android.graphics.drawable.StateListDrawable sl = new android.graphics.drawable.StateListDrawable();
        GradientDrawable on = new GradientDrawable(thumb ? GradientDrawable.Orientation.TOP_BOTTOM : GradientDrawable.Orientation.TL_BR,
                thumb ? new int[]{0xFFFFF3BD, 0xFFE0B040, 0xFF8A5A10} : new int[]{0xFFFFD75F, 0xFFE59B00});
        GradientDrawable off = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                thumb ? new int[]{0xFFD5DDD6, 0xFF8FA096, 0xFF55655B} : new int[]{0xFF0A2018, 0xFF143C2C});
        for (GradientDrawable d : new GradientDrawable[]{on, off}) {
            d.setShape(thumb ? GradientDrawable.OVAL : GradientDrawable.RECTANGLE);
            if (!thumb) d.setCornerRadius(dp(14));
            d.setStroke(dp(2), thumb ? 0xFF4A2E10 : (d == on ? 0xFF9A6A10 : 0xFFC9A53B));
            if (thumb) d.setSize(dp(26), dp(26)); else d.setSize(dp(52), dp(28));
        }
        sl.addState(new int[]{android.R.attr.state_checked}, on);
        sl.addState(new int[]{}, off);
        return sl;
    }

    private void loadOptions() {
        opt.depth = prefs.getInt("depth", 3);
        opt.maxPages = prefs.getInt("pages", 200);
        opt.maxBytes = prefs.getLong("bytes", 300L << 20);
        opt.images = prefs.getBoolean("images", true);
        opt.styles = prefs.getBoolean("styles", true);
        opt.video = prefs.getBoolean("video", false);
        opt.audio = prefs.getBoolean("audio", false);
        opt.pdf = prefs.getBoolean("pdf", true);
        opt.office = prefs.getBoolean("office", false);
        opt.archives = prefs.getBoolean("archives", false);
        opt.maxFile = prefs.getLong("maxFile", 60L << 20);
        opt.external = prefs.getBoolean("external", true);
        opt.robots = prefs.getBoolean("robots", true);
    }

    private void saveOptions() {
        prefs.edit().putInt("depth", opt.depth).putInt("pages", opt.maxPages).putLong("bytes", opt.maxBytes)
                .putBoolean("images", opt.images).putBoolean("styles", opt.styles).putBoolean("video", opt.video).putBoolean("audio", opt.audio).putBoolean("pdf", opt.pdf).putBoolean("office", opt.office).putBoolean("archives", opt.archives).putLong("maxFile", opt.maxFile)
                .putBoolean("external", opt.external).putBoolean("robots", opt.robots).apply();
    }

    private void startCrawl() {
        if (crawler != null) return;
        final Uri tree = folderUri();
        if (tree == null) {
            Toast.makeText(this, "Bitte zuerst den Speicherordner wählen", Toast.LENGTH_LONG).show();
            pickFolder(true);
            return;
        }
        final String url = Crawler.normalizeInput(urlField.getText().toString());
        if (url.isEmpty() || !url.contains(".")) {
            Toast.makeText(this, "Bitte eine Website-Adresse eingeben", Toast.LENGTH_SHORT).show();
            return;
        }
        prefs.edit().putString("lastUrl", urlField.getText().toString().trim()).apply();
        String host;
        try { host = new java.net.URI(url).getHost(); } catch (Exception e) { host = null; }
        if (host == null) {
            Toast.makeText(this, "Ungültige Adresse", Toast.LENGTH_SHORT).show();
            return;
        }
        final Options o = new Options();
        o.depth = opt.depth; o.maxPages = opt.maxPages; o.maxBytes = opt.maxBytes; o.maxFile = opt.maxFile;
        o.images = opt.images; o.styles = opt.styles; o.video = opt.video; o.audio = opt.audio; o.pdf = opt.pdf;
        o.office = opt.office; o.archives = opt.archives; o.external = opt.external; o.robots = opt.robots;
        o.groups = Options.parse(termsField.getText().toString(), prefs.getBoolean("termsAnd", true));
        o.extractor = TextExtract::pdf;
        // Speicher prüfen: bei knappem Platz nicht beginnen, sonst Grenze an den freien Platz anpassen
        final long free = getFilesDir().getUsableSpace();
        if (free < (1L << 30)) {
            new AlertDialog.Builder(this).setTitle("Speicher knapp")
                    .setMessage("Auf dem Gerät sind nur " + Store.size(free) + " frei. Die Sicherung wird nicht gestartet. Schaffe mindestens 1 GB Platz und versuche es noch einmal.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        boolean samePartition = DocumentsContract.getTreeDocumentId(tree).startsWith("primary:");
        long allowed = (free - (500L << 20)) / (samePartition ? 2 : 1); // Arbeitskopie plus Kopie im Ordner
        if (o.maxBytes > allowed) {
            o.maxBytes = allowed;
            Toast.makeText(this, "Gesamtgröße auf " + Store.size(allowed) + " begrenzt, weil der Speicher sonst nicht reicht", Toast.LENGTH_LONG).show();
        }
        if (prefs.getBoolean("selectPages", false)) scanPages(url, o, tree);
        else runCrawl(url, host, o, tree);
    }

    /** Räumt Reste abgebrochener Läufe auf (Ordner ohne fertige Kopie). */
    private void cleanupLeftovers() {
        new Thread(() -> {
            if (KeepAliveService.active != null) return;
            File[] dirs = Store.sitesDir(this).listFiles();
            if (dirs != null) for (File d : dirs) if (!new File(d, "meta.txt").isFile()) Store.deleteTree(d);
            File scan = new File(getCacheDir(), "scan");
            if (scan.exists()) Store.deleteTree(scan);
        }).start();
    }

    private long lastNote;

    private Crawler.Listener progressListener() {
        return (files, pg, bytes, cur) -> {
            long now = System.currentTimeMillis();
            if (now - lastUi < 200) return;
            lastUi = now;
            if (now - lastNote > 1500) {
                lastNote = now;
                KeepAliveService.update(getApplicationContext(), files + " Dateien · " + pg + " Seiten · " + Store.size(bytes));
            }
            ui.post(() -> runText.setText(files + " Dateien · " + pg + " Seiten · " + Store.size(bytes) + "\n" + cur));
        };
    }

    private void beginRun(String message) {
        startBtn.setEnabled(false);
        runTile.setVisibility(View.VISIBLE);
        runText.setText(message);
        cancelBtn.setEnabled(true);
        cancelBtn.setText("Abbrechen");
        pauseBtn.setText("⏸ Pause");
        pauseBtn.setEnabled(true);
        Ads.showNative(this, nativeBox);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        KeepAliveService.active = crawler;
        KeepAliveService.start(getApplicationContext());
    }

    /** Schritt 1 (optional): Seiten suchen, ohne etwas zu speichern, und zur Auswahl anzeigen. */
    private void scanPages(final String url, final Options o, final Uri tree) {
        final Options so = new Options();
        so.depth = o.depth; so.maxPages = o.maxPages; so.robots = o.robots; so.groups = o.groups; so.scanOnly = true;
        final Crawler c = new Crawler(new File(getCacheDir(), "scan"), so, progressListener());
        crawler = c;
        beginRun("Suche Seiten …");
        cancelBtn.setText("Abbrechen");
        new Thread(() -> {
            c.run(url);
            KeepAliveService.stop(getApplicationContext());
            ui.post(() -> {
                crawler = null;
                startBtn.setEnabled(true);
                runTile.setVisibility(View.GONE);
                Ads.clearNative(nativeBox);
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                if (c.cancelled()) { Toast.makeText(this, "Abgebrochen", Toast.LENGTH_SHORT).show(); return; }
                if (c.found.isEmpty()) {
                    new AlertDialog.Builder(this).setTitle("Nichts gefunden").setMessage(c.error != null ? c.error : "Es wurden keine passenden Seiten gefunden.").setPositiveButton("OK", null).show();
                    return;
                }
                chooseAndRun(url, o, tree, c.found);
            });
        }).start();
    }

    private void chooseAndRun(final String url, final Options o, final Uri tree, final List<String[]> found) {
        final int n = found.size();
        final String[] labels = new String[n];
        final boolean[] on = new boolean[n];
        for (int i = 0; i < n; i++) {
            labels[i] = found.get(i)[1] + (found.get(i)[1].equals(found.get(i)[0]) ? "" : "\n" + found.get(i)[0]);
            on[i] = true;
        }
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(n + " Seiten gefunden – auswählen")
                .setMultiChoiceItems(labels, on, (d, which, checked) -> on[which] = checked)
                .setPositiveButton("Auswahl laden", (d, w) -> {
                    java.util.Set<String> allowed = new java.util.HashSet<>();
                    for (int i = 0; i < n; i++) if (on[i]) allowed.add(found.get(i)[0]);
                    if (allowed.isEmpty()) { Toast.makeText(this, "Keine Seite gewählt", Toast.LENGTH_SHORT).show(); return; }
                    o.allowedPages = allowed;
                    String host;
                    try { host = new java.net.URI(url).getHost(); } catch (Exception e) { host = "seite"; }
                    runCrawl(url, host, o, tree);
                })
                .setNeutralButton("Alle / keine", null)
                .setNegativeButton("Abbrechen", null)
                .create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            boolean any = false;
            for (boolean b : on) any |= b;
            for (int i = 0; i < n; i++) { on[i] = !any; dlg.getListView().setItemChecked(i, !any); }
        });
    }

    /** Schritt 2: laden und speichern. */
    private void runCrawl(final String url, String host, final Options o, final Uri tree) {
        final String id = host.replaceAll("[^A-Za-z0-9.\\-]", "_") + "_" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.GERMANY).format(new Date());
        final File dir = new File(Store.sitesDir(this), id);
        final File site = new File(dir, "site");
        site.mkdirs();
        crawler = new Crawler(site, o, progressListener());
        final Crawler c = crawler;
        beginRun("Starte …");
        new Thread(() -> {
            c.run(url);
            Store.Site s = new Store.Site();
            s.id = id; s.dir = dir; s.url = url; s.start = c.startLocal; s.date = System.currentTimeMillis();
            s.files = c.files(); s.pages = c.pages(); s.bytes = c.bytes();
            boolean ok = c.startLocal != null;
            if (ok) {
                try { Store.writeMeta(s); } catch (Exception e) { ok = false; }
            }
            String warn = null;
            if (ok) {
                ui.post(() -> runText.setText("Speichere in deinen Ordner …"));
                KeepAliveService.update(getApplicationContext(), "Speichere in deinen Ordner …");
                try { copyToFolder(s, tree, c); } catch (Exception e) { warn = "Die Kopie konnte nicht in den gewählten Ordner geschrieben werden. Sie ist nur in der App gespeichert."; }
            }
            if (!ok) Store.deleteTree(dir);
            final boolean okF = ok;
            final String warnF = warn;
            KeepAliveService.done(getApplicationContext(), ok
                    ? (c.cancelled() ? "Abgebrochen, " + c.files() + " Dateien gespeichert" : "Fertig: " + c.files() + " Dateien gesichert")
                    : "Nicht gesichert");
            ui.post(() -> { finishCrawl(c, okF); if (warnF != null) Toast.makeText(this, warnF, Toast.LENGTH_LONG).show(); });
        }).start();
    }

    private void finishCrawl(Crawler c, boolean ok) {
        crawler = null;
        startBtn.setEnabled(true);
        runTile.setVisibility(View.GONE);
        Ads.clearNative(nativeBox);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (ok) {
            Toast.makeText(this, (c.cancelled() ? "Abgebrochen, bisher Geladenes gespeichert: " : "Fertig: ") + c.files() + " Dateien", Toast.LENGTH_LONG).show();
            showTab(1);
            String rep = c.limitReport();
            if (rep != null) {
                new AlertDialog.Builder(this).setTitle("Nicht alles geladen")
                        .setMessage(rep + "\n\nErhöhe die Grenzen unter „Einstellungen“ und sichere noch einmal, wenn du alles brauchst.")
                        .setPositiveButton("OK", null).show();
            }
        } else {
            String m = c.error != null ? c.error : (c.cancelled() ? "Abgebrochen." : "Die Seite konnte nicht gesichert werden.");
            new AlertDialog.Builder(this).setTitle("Nicht gesichert").setMessage(m).setPositiveButton("OK", null).show();
        }
    }


    // ---------- Speicherort (außerhalb der App, bleibt nach Deinstallation erhalten) ----------

    private Uri folderUri() {
        String u = prefs.getString("folder", null);
        if (u == null) return null;
        Uri uri = Uri.parse(u);
        for (android.content.UriPermission up : getContentResolver().getPersistedUriPermissions()) {
            if (up.getUri().equals(uri) && up.isWritePermission()) return uri;
        }
        return null;
    }

    private void updateFolderText() {
        Uri u = folderUri();
        if (u == null) {
            folderText.setText("Noch kein Ordner gewählt. Wähle vor der ersten Sicherung einen Ordner, zum Beispiel einen neuen Unterordner in „Downloads“. Dort bleiben deine Kopien auch erhalten, wenn du die App deinstallierst.");
        } else {
            String id = DocumentsContract.getTreeDocumentId(u);
            folderText.setText("Kopien werden gespeichert in:\n" + id.replace("primary:", "Interner Speicher/") + "\nSie bleiben auch nach dem Deinstallieren erhalten.");
        }
    }

    private void pickFolder(boolean thenStart) {
        startAfterPick = thenStart;
        Intent in = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        in.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        try {
            in.putExtra(DocumentsContract.EXTRA_INITIAL_URI, Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload"));
        } catch (Exception ignored) { }
        startActivityForResult(in, REQ_FOLDER);
    }

    /** Kopiert die fertige Kopie in den gewählten Ordner (eigener Unterordner je Kopie). */
    private void copyToFolder(Store.Site site, Uri tree, Crawler c) throws Exception {
        android.content.ContentResolver cr = getContentResolver();
        Uri root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        Uri dir = DocumentsContract.createDocument(cr, root, DocumentsContract.Document.MIME_TYPE_DIR, site.id);
        if (dir == null) throw new java.io.IOException("Ordner nicht beschreibbar");
        Uri meta = DocumentsContract.createDocument(cr, dir, "text/plain", META);
        if (meta != null) try (OutputStream o = cr.openOutputStream(meta)) { o.write(Store.metaText(site).getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
        int[] n = {0};
        copyDir(cr, site.content(), dir, n, site.files);
    }

    private void copyDir(android.content.ContentResolver cr, File src, Uri dstDir, int[] n, int total) throws Exception {
        File[] kids = src.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (k.isDirectory()) {
                Uri sub = DocumentsContract.createDocument(cr, dstDir, DocumentsContract.Document.MIME_TYPE_DIR, k.getName());
                if (sub != null) copyDir(cr, k, sub, n, total);
            } else {
                String name = k.getName();
                int d = name.lastIndexOf('.');
                String mime = d > 0 ? android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(d + 1).toLowerCase(Locale.ROOT)) : null;
                Uri f = DocumentsContract.createDocument(cr, dstDir, mime == null ? "application/octet-stream" : mime, name);
                if (f == null) continue;
                try (OutputStream o = cr.openOutputStream(f); java.io.FileInputStream in = new java.io.FileInputStream(k)) {
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = in.read(buf)) > 0) o.write(buf, 0, r);
                }
                n[0]++;
                if (n[0] % 10 == 0) {
                    final int done = n[0];
                    final String fname = name;
                    ui.post(() -> runText.setText("Speichere in deinen Ordner … " + done + " von " + total + " Dateien\n" + fname));
                }
            }
        }
    }


    // ---------- Aus Ordner laden ----------

    private List<String[]> children(Uri tree, String docId) {
        List<String[]> out = new java.util.ArrayList<>();
        Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        try (Cursor c = getContentResolver().query(kids, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE}, null, null, null)) {
            while (c != null && c.moveToNext()) out.add(new String[]{c.getString(0), c.getString(1), c.getString(2)});
        } catch (Exception ignored) { }
        return out;
    }

    private TextView impMsg;
    private volatile boolean impCancel;
    private volatile String impSite = "";
    private long impLast;

    private void impProgress(String file) {
        long now = System.currentTimeMillis();
        if (now - impLast < 150) return;
        impLast = now;
        final String m = "Lade: " + impSite + "\n" + file;
        ui.post(() -> { if (impMsg != null && !impCancel) impMsg.setText(m); });
    }

    /** Schritt 1: Kopien im Speicherordner suchen und zur Auswahl anzeigen. */
    private void importFolder() {
        final Uri tree = folderUri();
        if (tree == null) {
            Toast.makeText(this, "Bitte zuerst im Reiter „Sichern“ den Speicherordner wählen", Toast.LENGTH_LONG).show();
            return;
        }
        Toast.makeText(this, "Suche Kopien im Speicherordner …", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final List<String[]> dirs = new java.util.ArrayList<>();
            try {
                for (String[] d : children(tree, DocumentsContract.getTreeDocumentId(tree))) {
                    if (DocumentsContract.Document.MIME_TYPE_DIR.equals(d[2])) dirs.add(d);
                }
            } catch (Exception ignored) { }
            java.util.Collections.sort(dirs, (x, y) -> y[1].compareTo(x[1]));
            final java.util.Set<String> have = new java.util.HashSet<>();
            for (Store.Site s : Store.list(this)) have.add(s.id);
            ui.post(() -> chooseImport(tree, dirs, have));
        }).start();
    }

    private void chooseImport(final Uri tree, final List<String[]> dirs, java.util.Set<String> have) {
        if (dirs.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Aus Ordner laden")
                    .setMessage("Im gewählten Speicherordner liegen keine Kopie-Ordner. Wähle im Reiter „Sichern“ den Ordner, in dem die Ordner „seite_datum“ liegen.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        final int n = dirs.size();
        final String[] labels = new String[n];
        final boolean[] on = new boolean[n];
        for (int i = 0; i < n; i++) {
            boolean in = have.contains(dirs.get(i)[1]);
            labels[i] = dirs.get(i)[1] + (in ? "\n(schon in der App – ankreuzen zum Ersetzen)" : "");
            on[i] = !in;
        }
        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(n + " Kopie(n) im Ordner")
                .setMultiChoiceItems(labels, on, (d, which, checked) -> on[which] = checked)
                .setPositiveButton("Laden", (d, w) -> {
                    List<String[]> chosen = new java.util.ArrayList<>();
                    for (int i = 0; i < n; i++) if (on[i]) chosen.add(dirs.get(i));
                    if (chosen.isEmpty()) { Toast.makeText(this, "Nichts ausgewählt", Toast.LENGTH_SHORT).show(); return; }
                    runImport(tree, chosen);
                })
                .setNeutralButton("Alle / keine", null)
                .setNegativeButton("Abbrechen", null)
                .create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            boolean any = false;
            for (boolean b : on) any |= b;
            for (int i = 0; i < n; i++) { on[i] = !any; dlg.getListView().setItemChecked(i, !any); }
        });
    }

    /** Schritt 2: die gewählten Kopien in die App laden. */
    private void runImport(final Uri tree, final List<String[]> chosen) {
        impCancel = false;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(4));
        impMsg = body("Starte …");
        box.addView(impMsg);
        final FrameLayout adBox = new FrameLayout(this);
        adBox.setVisibility(View.GONE);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2);
        al.topMargin = dp(10);
        box.addView(adBox, al);
        final AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Aus Ordner laden").setView(box)
                .setCancelable(false).setNegativeButton("Abbrechen", null).show();
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            impCancel = true;
            impMsg.setText("Wird abgebrochen …");
            v.setEnabled(false);
            Toast.makeText(this, "Wird abgebrochen", Toast.LENGTH_SHORT).show();
        });
        Ads.showNative(this, adBox);
        new Thread(() -> {
            int added = 0, failed = 0;
            for (String[] d : chosen) {
                if (impCancel) break;
                impSite = d[1];
                impProgress("…");
                if (importSite(tree, d[0], d[1])) added++; else failed++;
            }
            final int a2 = added, fl = failed;
            final boolean was = impCancel;
            ui.post(() -> {
                dlg.dismiss();
                Ads.clearNative(adBox);
                impMsg = null;
                String m = (was ? "Abgebrochen. " : "") + a2 + " Kopie(n) geladen"
                        + (fl > 0 ? ", " + fl + " konnten nicht gelesen werden (keine Startseite oder Zugriff verweigert)" : "") + ".";
                new AlertDialog.Builder(this).setTitle("Aus Ordner laden").setMessage(m).setPositiveButton("OK", null).show();
                refreshList();
            });
        }).start();
    }

    private boolean importSite(Uri tree, String docId, String id) {
        File dir = new File(Store.sitesDir(this), id);
        if (dir.exists()) Store.deleteTree(dir); // vorhandene Kopie wird ersetzt
        File site = new File(dir, "site");
        site.mkdirs();
        try {
            String metaText = null;
            for (String[] c : children(tree, docId)) {
                if (META.equals(c[1])) {
                    try (java.io.InputStream in = getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, c[0]))) {
                        metaText = new String(readAll(in), java.nio.charset.StandardCharsets.UTF_8);
                    }
                }
            }
            importDir(tree, docId, site, true);
            Store.Site s = new Store.Site();
            s.id = id; s.dir = dir;
            if (metaText != null) {
                for (String line : metaText.split("\n")) {
                    int i = line.indexOf('=');
                    if (i < 0) continue;
                    String k = line.substring(0, i), v = line.substring(i + 1).trim();
                    if (k.equals("url")) s.url = v;
                    else if (k.equals("start")) s.start = v;
                    else if (k.equals("date")) { try { s.date = Long.parseLong(v); } catch (Exception ignored) { } }
                    else if (k.equals("pages")) { try { s.pages = Integer.parseInt(v); } catch (Exception ignored) { } }
                }
            }
            if (s.start == null || !new File(site, s.start).isFile()) {
                s.start = new File(site, "index.html").isFile() ? "index.html" : firstHtml(site, site);
            }
            if (s.start == null) { Store.deleteTree(dir); return false; }
            if (s.url == null) {
                int u = id.lastIndexOf('_');
                s.url = "https://" + (u > 0 ? id.substring(0, u) : id);
            }
            if (s.date == 0) s.date = System.currentTimeMillis();
            long[] cnt = new long[2];
            Store.count(site, cnt);
            s.files = (int) cnt[0]; s.bytes = cnt[1];
            if (s.pages == 0) s.pages = 1;
            Store.writeMeta(s);
            return true;
        } catch (Exception e) {
            Store.deleteTree(dir);
            return false;
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while (in != null && (n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return bo.toByteArray();
    }

    private static String firstHtml(File root, File dir) {
        File[] kids = dir.listFiles();
        if (kids == null) return null;
        for (File k : kids) {
            if (k.isFile() && k.getName().toLowerCase(Locale.ROOT).endsWith(".html")) {
                return root.toURI().relativize(k.toURI()).getPath();
            }
        }
        for (File k : kids) if (k.isDirectory()) {
            String r = firstHtml(root, k);
            if (r != null) return r;
        }
        return null;
    }

    private void importDir(Uri tree, String docId, File dst, boolean top) throws Exception {
        for (String[] c : children(tree, docId)) {
            if (DocumentsContract.Document.MIME_TYPE_DIR.equals(c[2])) {
                File sub = new File(dst, c[1]);
                sub.mkdirs();
                importDir(tree, c[0], sub, false);
            } else {
                if (impCancel) throw new java.io.InterruptedIOException("abgebrochen");
                impProgress(c[1]);
                if (top && META.equals(c[1])) continue;
                try (java.io.InputStream in = getContentResolver().openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, c[0]));
                     java.io.FileOutputStream o = new FileOutputStream(new File(dst, c[1]))) {
                    byte[] buf = new byte[16384];
                    int n;
                    while (in != null && (n = in.read(buf)) > 0) o.write(buf, 0, n);
                }
            }
        }
    }

    private void deleteEverywhere(Store.Site site) {
        final Uri tree = folderUri();
        Store.deleteTree(site.dir);
        refreshList();
        if (tree == null) {
            Toast.makeText(this, "Aus der App gelöscht. Kein Speicherordner gewählt, dort wurde nichts gelöscht.", Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            boolean found = false, ok = false;
            try {
                for (String[] d : children(tree, DocumentsContract.getTreeDocumentId(tree))) {
                    if (site.id.equals(d[1]) && DocumentsContract.Document.MIME_TYPE_DIR.equals(d[2])) {
                        found = true;
                        ok = DocumentsContract.deleteDocument(getContentResolver(), DocumentsContract.buildDocumentUriUsingTree(tree, d[0]));
                    }
                }
            } catch (Exception ignored) { }
            final String msg = ok ? "Aus App und Ordner gelöscht" : (found ? "Im Ordner konnte nicht gelöscht werden" : "Aus der App gelöscht, im Ordner war sie nicht vorhanden");
            ui.post(() -> Toast.makeText(this, msg, Toast.LENGTH_LONG).show());
        }).start();
    }

    // ---------- Beenden ----------

    private void confirmExit() {
        final boolean running = crawler != null;
        new AlertDialog.Builder(this)
                .setTitle("Webkopie beenden?")
                .setMessage(running ? "Die Sicherung läuft noch. Wenn du beendest, wird sie abgebrochen." : "Die App wird geschlossen. Deine Kopien bleiben gespeichert.")
                .setPositiveButton("Beenden", (d, w) -> { if (crawler != null) crawler.cancel(); finish(); })
                .setNegativeButton("Weiter", null)
                .show();
    }

    @Override
    public void onBackPressed() { confirmExit(); }

    // ---------- Meine Kopien ----------

    private View buildKopien() {
        listBox = page();
        return listBox;
    }

    private void refreshList() {
        if (listBox.getChildCount() > 1) listBox.removeViews(1, listBox.getChildCount() - 1); // Logo bleibt
        LinearLayout imp = tile("📥 Aus Ordner laden", 3);
        imp.addView(body("Lädt Kopien aus deinem Speicherordner wieder in die App, zum Beispiel nach einer Neuinstallation."));
        addRow(imp, smallButton("Aus Ordner laden", GOLD, v -> importFolder()));
        listBox.addView(imp);
        List<Store.Site> sites = Store.list(this);
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.GERMANY);
        if (sites.isEmpty()) {
            LinearLayout t = tile("📁 Noch keine Kopie", 0);
            t.addView(body("Sichere im Reiter „Sichern“ eine Website. Danach findest du sie hier und kannst sie offline ansehen."));
            listBox.addView(t);
            listBox.addView(footer(""));
            return;
        }
        int i = 0;
        for (Store.Site s : sites) {
            final Store.Site site = s;
            LinearLayout t = tile("🌐 " + s.title(), i++);
            t.addView(body(df.format(new Date(s.date)) + " · " + s.files + " Dateien · " + s.pages + " Seiten · " + Store.size(s.bytes)));
            addRow(t,
                    smallButton("👁 Offline ansehen", GOLD, v -> {
                        Intent in = new Intent(this, ViewerActivity.class);
                        in.putExtra("id", site.id);
                        startActivity(in);
                    }),
                    smallButton("🗑 Löschen", 0xFFE9A58F, v -> new AlertDialog.Builder(this)
                            .setTitle("Kopie löschen?")
                            .setMessage(site.title() + "\n\n„Nur aus der App“ entfernt die Arbeitskopie in der App. Die Dateien in deinem Speicherordner bleiben erhalten und lassen sich über „Aus Ordner laden“ zurückholen.\n\n„Auch aus dem Ordner“ löscht sie endgültig vom Gerät.")
                            .setPositiveButton("Auch aus dem Ordner", (d, w) -> deleteEverywhere(site))
                            .setNeutralButton("Nur aus der App", (d, w) -> { Store.deleteTree(site.dir); refreshList(); })
                            .setNegativeButton("Abbrechen", null).show()));
            addRow(t,
                    smallButton("↗ ZIP teilen", GOLD, v -> shareZip(site)),
                    smallButton("💾 ZIP speichern", GOLD, v -> saveZip(site)));
            listBox.addView(t);
        }
        listBox.addView(footer(""));
    }

    private String zipName(Store.Site s) {
        return s.title().replaceAll("[^A-Za-z0-9.\\-]", "_") + ".zip";
    }

    private void shareZip(Store.Site site) {
        Toast.makeText(this, "ZIP wird erstellt …", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                File dir = new File(getCacheDir(), "share");
                dir.mkdirs();
                File[] old = dir.listFiles();
                if (old != null) for (File f : old) f.delete();
                File zip = new File(dir, zipName(site));
                try (OutputStream o = new FileOutputStream(zip)) { Store.zip(site, o); }
                Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", zip);
                ui.post(() -> {
                    Intent in = new Intent(Intent.ACTION_SEND);
                    in.setType("application/zip");
                    in.putExtra(Intent.EXTRA_STREAM, uri);
                    in.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(in, "ZIP teilen"));
                });
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(this, "ZIP konnte nicht erstellt werden", Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void saveZip(Store.Site site) {
        pendingZipId = site.id;
        Intent in = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        in.addCategory(Intent.CATEGORY_OPENABLE);
        in.setType("application/zip");
        in.putExtra(Intent.EXTRA_TITLE, zipName(site));
        startActivityForResult(in, REQ_SAVE_ZIP);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FOLDER) {
            if (res == RESULT_OK && data != null && data.getData() != null) {
                Uri t = data.getData();
                try {
                    getContentResolver().takePersistableUriPermission(t, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                    prefs.edit().putString("folder", t.toString()).apply();
                } catch (Exception e) {
                    Toast.makeText(this, "Dieser Ordner kann nicht verwendet werden. Wähle einen Unterordner, zum Beispiel in „Downloads“.", Toast.LENGTH_LONG).show();
                    startAfterPick = false;
                }
                updateFolderText();
                if (startAfterPick && folderUri() != null) { startAfterPick = false; startCrawl(); }
            }
            startAfterPick = false;
            return;
        }
        if (req != REQ_SAVE_ZIP || res != RESULT_OK || data == null || data.getData() == null || pendingZipId == null) return;
        final Uri target = data.getData();
        Store.Site found = null;
        for (Store.Site s : Store.list(this)) if (s.id.equals(pendingZipId)) found = s;
        if (found == null) return;
        final Store.Site site = found;
        Toast.makeText(this, "ZIP wird gespeichert …", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try (OutputStream o = getContentResolver().openOutputStream(target)) {
                Store.zip(site, o);
                ui.post(() -> Toast.makeText(this, "ZIP gespeichert", Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                ui.post(() -> Toast.makeText(this, "Speichern fehlgeschlagen", Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    // ---------- Info ----------

    private View buildInfo() {
        LinearLayout p = page();
        LinearLayout a = tile("📌 So geht's", 0);
        a.addView(body("1. Adresse eingeben und Einstellungen wählen.\n2. Sicherung starten und die App geöffnet lassen, bis sie fertig ist.\n3. Unter „Meine Kopien“ offline ansehen, als ZIP teilen oder speichern."));
        p.addView(a);
        LinearLayout b = tile("⚖️ Hinweis", 2);
        b.addView(body("Sichere nur Seiten, die dir gehören oder deren Nutzung erlaubt ist, zum Beispiel als Datensicherung. Beachte Urheberrecht und Nutzungsbedingungen der Seite. Seiten mit Login, Warenkorb oder dynamischen Inhalten lassen sich nur begrenzt sichern."));
        p.addView(b);
        LinearLayout c = tile("🔒 Datenschutz und Werbung", 1);
        c.addView(body("Webkopie speichert alles nur auf deinem Gerät. Die App zeigt Werbung von Google AdMob."));
        addRow(c,
                smallButton("Datenschutz", GOLD, v -> openUrl("https://autoknigge.de/webkopie/datenschutz.html")),
                smallButton("Impressum", GOLD, v -> openUrl("https://autoknigge.de/impressum")));
        addRow(c, smallButton("Werbe-Einstellungen", GOLD, v -> Ads.privacyOptions(this)));
        p.addView(c);
        String ver = buildNumber();
        p.addView(footer("Build " + ver));
        return p;
    }

    /** Fußzeile: Impressum, Datenschutz und der Hinweis auf autoknigge.de. */
    private View footer(String extra) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(0, dp(6), 0, dp(10));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        String[] names = {"Impressum", "Datenschutz", "Eine Idee von autoknigge.de"};
        final String[] urls = {"https://autoknigge.de/impressum", "https://autoknigge.de/webkopie/datenschutz.html", "https://autoknigge.de"};
        for (int i = 0; i < 3; i++) {
            final int k = i;
            if (i > 0) row.addView(text("  ·  ", 12, 0xFFCFE3D6, false));
            TextView t = text(names[i], 12, 0xFFE8C766, false);
            t.setPaintFlags(t.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
            t.setPadding(dp(4), dp(8), dp(4), dp(8));
            t.setOnClickListener(v -> openUrl(urls[k]));
            row.addView(t);
        }
        box.addView(row);
        if (!extra.isEmpty()) box.addView(text(extra, 11, 0xFFCFE3D6, false));
        return box;
    }

    private void openUrl(String u) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception ignored) { }
    }
}
