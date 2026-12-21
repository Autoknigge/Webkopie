package de.autoknigge.webkopie;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;
import java.io.File;

/** Zeigt eine gespeicherte Kopie ohne Internetzugriff an. */
public class ViewerActivity extends Activity {
    private WebView web;
    private String startUrl;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        String id = getIntent().getStringExtra("id");
        File dir = new File(Store.sitesDir(this), id == null ? "_" : id);
        String start = null;
        for (Store.Site s : Store.list(this)) if (s.id.equals(id)) start = s.start;
        if (start == null) { finish(); return; }
        File first = new File(new File(dir, "site"), start);
        startUrl = Uri.fromFile(first).toString();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(0xFF0C2A1C);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(barButton("◀ Zurück", v -> { if (web.canGoBack()) web.goBack(); else finish(); }));
        bar.addView(barButton("⌂ Start", v -> web.loadUrl(startUrl)));
        View space = new View(this);
        bar.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
        bar.addView(barButton("✕ Schließen", v -> finish()));
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        web = new WebView(this);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setBlockNetworkLoads(true); // Offline-Ansicht: nichts wird nachgeladen
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        web.setBackgroundColor(Color.WHITE);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String u = request.getUrl().toString();
                if (u.startsWith("file://")) return false;
                askExternal(u);
                return true;
            }
        });
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        Ads.attach(this, root);
        web.loadUrl(startUrl);

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> {
                if (web.canGoBack()) web.goBack(); else finish();
            });
        }
    }

    private TextView barButton(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xFFE8C766);
        t.setTextSize(15);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        float d = getResources().getDisplayMetrics().density;
        t.setPadding((int) (14 * d), (int) (12 * d), (int) (14 * d), (int) (12 * d));
        t.setOnClickListener(l);
        return t;
    }

    private void askExternal(String u) {
        if (!u.startsWith("http")) return;
        new AlertDialog.Builder(this)
                .setTitle("Nicht in der Kopie")
                .setMessage("Diese Seite wurde nicht gespeichert:\n" + u + "\n\nIm Browser öffnen?")
                .setPositiveButton("Im Browser öffnen", (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception ignored) { }
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    @Override
    protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
