package de.autoknigge.webkopie;

import android.app.Activity;
import android.util.DisplayMetrics;
import android.widget.LinearLayout;
import android.widget.Toast;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.MobileAds;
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
