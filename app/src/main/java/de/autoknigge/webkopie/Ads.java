package de.autoknigge.webkopie;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.graphics.Typeface;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdLoader;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.nativead.NativeAd;
import com.google.android.gms.ads.nativead.NativeAdView;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.ConsentRequestParameters;
import com.google.android.ump.UserMessagingPlatform;

/** Banner am Fuß der App mit Einwilligungsabfrage (UMP). */
final class Ads {
    private static boolean started;

    static AdView attach(Activity a, LinearLayout container) {
        AdView ad = new AdView(a);
        ad.setAdUnitId(a.getString(R.string.ad_banner_id));
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        ad.setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(a, (int) (dm.widthPixels / dm.density)));
        container.addView(ad, new LinearLayout.LayoutParams(-1, -2));
        ConsentInformation info = UserMessagingPlatform.getConsentInformation(a);
        info.requestConsentInfoUpdate(a, new ConsentRequestParameters.Builder().build(),
                () -> UserMessagingPlatform.loadAndShowConsentFormIfRequired(a, error -> start(info, ad)),
                error -> start(info, ad));
        start(info, ad); // gespeicherte Einwilligung aus früheren Starts
        return ad;
    }

    private static void start(ConsentInformation info, AdView ad) {
        if (!info.canRequestAds()) return;
        if (!started) {
            started = true;
            MobileAds.initialize(ad.getContext());
        }
        if (!ad.isLoading()) ad.loadAd(new AdRequest.Builder().build());
    }


    private static NativeAd currentNative;   // gerade angezeigt
    private static NativeAd ready;           // vorgeladen für den nächsten Lauf
    private static boolean loading;
    private static FrameLayout waitingBox;
    private static Activity waitingAct;
    private static final android.os.Handler HANDLER = new android.os.Handler(android.os.Looper.getMainLooper());

    /** Lädt eine native Anzeige im Voraus, damit sie beim nächsten Lauf sofort bereitsteht. */
    static void prefetch(Activity a) {
        if (ready != null || loading) return;
        ConsentInformation info = UserMessagingPlatform.getConsentInformation(a);
        if (!info.canRequestAds()) return;
        if (!started) {
            started = true;
            MobileAds.initialize(a);
        }
        loading = true;
        AdLoader loader = new AdLoader.Builder(a, a.getString(R.string.ad_native_id))
                .forNativeAd(ad -> {
                    loading = false;
                    if (a.isFinishing() || a.isDestroyed()) { ad.destroy(); return; }
                    ready = ad;
                    if (waitingBox != null) deliver(waitingAct, waitingBox);
                })
                .withAdListener(new AdListener() {
                    @Override
                    public void onAdFailedToLoad(LoadAdError error) { loading = false; }
                })
                .build();
        loader.loadAd(new AdRequest.Builder().build());
    }

    /** Zeigt in jedem Lauf eine Anzeige: sofort, wenn eine vorgeladen ist, sonst sobald sie geladen ist (mit Wiederholung). */
    static void showNative(Activity a, FrameLayout box) {
        if (ready != null) { deliver(a, box); return; }
        waitingBox = box;
        waitingAct = a;
        prefetch(a);
        for (int i = 1; i <= 4; i++) {
            HANDLER.postDelayed(() -> {
                if (waitingBox == box && ready == null) prefetch(a);
            }, 4000L * i);
        }
    }

    private static void deliver(Activity a, FrameLayout box) {
        if (ready == null || a.isFinishing() || a.isDestroyed()) return;
        NativeAd ad = ready;
        ready = null;
        waitingBox = null;
        box.removeAllViews();
        if (currentNative != null) currentNative.destroy();
        currentNative = ad;
        box.addView(nativeView(a, ad));
        box.setVisibility(android.view.View.VISIBLE);
        prefetch(a); // nächste Anzeige schon laden
    }

    static void clearNative(FrameLayout box) {
        if (waitingBox == box) waitingBox = null;
        box.removeAllViews();
        box.setVisibility(android.view.View.GONE);
        if (currentNative != null) { currentNative.destroy(); currentNative = null; }
    }

    private static NativeAdView nativeView(Activity a, NativeAd ad) {
        float d = a.getResources().getDisplayMetrics().density;
        NativeAdView v = new NativeAdView(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding((int) (10 * d), (int) (8 * d), (int) (10 * d), (int) (8 * d));
        box.setBackgroundColor(0xCCFFFFFF);

        TextView label = new TextView(a);
        label.setText("Anzeige");
        label.setTextSize(11);
        label.setTextColor(0xFF6B6350);
        box.addView(label);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(a);
        if (ad.getIcon() != null) {
            icon.setImageDrawable(ad.getIcon().getDrawable());
            LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams((int) (44 * d), (int) (44 * d));
            ip.rightMargin = (int) (10 * d);
            row.addView(icon, ip);
        }
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView head = new TextView(a);
        head.setTextSize(15);
        head.setTypeface(null, Typeface.BOLD);
        head.setTextColor(0xFF2A2418);
        head.setText(ad.getHeadline());
        col.addView(head);
        TextView body = new TextView(a);
        body.setTextSize(13);
        body.setTextColor(0xFF4D4433);
        body.setMaxLines(2);
        if (ad.getBody() != null) body.setText(ad.getBody());
        col.addView(body);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(row);

        Button cta = new Button(a);
        cta.setAllCaps(false);
        cta.setTextSize(13);
        if (ad.getCallToAction() != null) {
            cta.setText(ad.getCallToAction());
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
            cp.topMargin = (int) (6 * d);
            box.addView(cta, cp);
            v.setCallToActionView(cta);
        }
        v.addView(box);
        v.setHeadlineView(head);
        v.setBodyView(body);
        if (ad.getIcon() != null) v.setIconView(icon);
        v.setNativeAd(ad);
        return v;
    }

    /** Werbe-Einstellungen erneut öffnen (Pflicht in der EU). */
    static void privacyOptions(Activity a) {
        ConsentInformation info = UserMessagingPlatform.getConsentInformation(a);
        if (info.getPrivacyOptionsRequirementStatus()
                == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED) {
            UserMessagingPlatform.showPrivacyOptionsForm(a, error -> { });
        } else {
            Toast.makeText(a, "Keine Werbe-Einstellungen nötig", Toast.LENGTH_SHORT).show();
        }
    }
}
