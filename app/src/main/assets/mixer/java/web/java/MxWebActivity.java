package __PKG__;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.net.URLEncoder;

/** 🌐 Web: app ke andar hi website kholo (browser jaisa). */
public class MxWebActivity extends Activity {
    private static final String HOME = "https://www.google.com";
    private SharedPreferences prefs;
    private WebView web;
    private EditText url;
    private TextView progress;
    private ProgressBar bar;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_web);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        web = (WebView) findViewById(R.id.mx_web_view);
        url = (EditText) findViewById(R.id.mx_web_url);
        progress = (TextView) findViewById(R.id.mx_web_progress);
        bar = (ProgressBar) findViewById(R.id.mx_web_bar);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageStarted(WebView view, String u, Bitmap favicon) {
                url.setText(u);
                bar.setVisibility(View.VISIBLE);
            }
            @Override public void onPageFinished(WebView view, String u) {
                progress.setText(view.getTitle() == null ? u : view.getTitle());
                bar.setProgress(100);
                bar.setVisibility(View.INVISIBLE);
                prefs.edit().putString("mx_web_last", u).apply();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int p) {
                bar.setProgress(p);
                if (p < 100) progress.setText("Load ho raha hai… " + p + "%");
            }
        });
        findViewById(R.id.mx_web_go).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { go(); }
        });
        url.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    go();
                    return true;
                }
                return false;
            }
        });
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl(prefs.getString("mx_web_last", HOME));
    }

    private void go() {
        String s = url.getText().toString().trim();
        if (s.length() == 0) s = HOME;
        String target;
        if (s.contains("://")) target = s;
        else if (s.contains(".") && !s.contains(" ")) target = "https://" + s;
        else {
            try { target = "https://www.google.com/search?q=" + URLEncoder.encode(s, "UTF-8"); }
            catch (Exception e) { target = HOME; }
        }
        web.loadUrl(target);
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(url.getWindowToken(), 0);
        web.requestFocus();
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        web.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        web.stopLoading();
        web.destroy();
        super.onDestroy();
    }
}
