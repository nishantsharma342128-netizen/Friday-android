package __PKG__;

import android.annotation.SuppressLint;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Typical WebView configuration. */
public final class SnWebViewSetup {
    private SnWebViewSetup() {}

    @SuppressLint("SetJavaScriptEnabled")
    public static void setup(WebView w) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        w.setWebViewClient(new WebViewClient());
    }

    /** Returns true if it went back inside the WebView. */
    public static boolean back(WebView w) {
        if (w.canGoBack()) { w.goBack(); return true; }
        return false;
    }
}
