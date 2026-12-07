package __PKG__

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import java.net.URLEncoder

/** 🌐 Web: app ke andar hi website kholo (browser jaisa). */
class MxWebActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var web: WebView
    private lateinit var url: EditText
    private lateinit var progress: TextView
    private lateinit var bar: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_web)
        UiKit.polish(this)
        findViewById<View>(R.id.mx_back).setOnClickListener { finish() }
        web = findViewById<WebView>(R.id.mx_web_view)
        url = findViewById<EditText>(R.id.mx_web_url)
        progress = findViewById<TextView>(R.id.mx_web_progress)
        bar = findViewById<ProgressBar>(R.id.mx_web_bar)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, u: String?, favicon: Bitmap?) {
                url.setText(u ?: "")
                bar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, u: String?) {
                progress.text = view.title ?: (u ?: "")
                bar.progress = 100
                bar.visibility = View.INVISIBLE
                if (u != null) prefs.edit().putString("mx_web_last", u).apply()
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                bar.progress = p
                if (p < 100) progress.text = "Load ho raha hai… $p%"
            }
        }
        findViewById<View>(R.id.mx_web_go).setOnClickListener { go() }
        url.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER)) {
                go()
                true
            } else false
        }
        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(prefs.getString("mx_web_last", HOME) ?: HOME)
    }

    private fun go() {
        val s = url.text.toString().trim().ifEmpty { HOME }
        val target = when {
            s.contains("://") -> s
            s.contains(".") && !s.contains(" ") -> "https://$s"
            else -> "https://www.google.com/search?q=" + URLEncoder.encode(s, "UTF-8")
        }
        web.loadUrl(target)
        (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(url.windowToken, 0)
        web.requestFocus()
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        web.stopLoading()
        web.destroy()
        super.onDestroy()
    }

    companion object {
        private const val HOME = "https://www.google.com"
    }
}
