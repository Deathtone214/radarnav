package io.github.deathtone214.radarnav

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/** Phone screen: the RadarNav web app, with GPS and read-aloud wired to Android. */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private var speech: Speech? = null
    private var geoCallback: GeolocationPermissions.Callback? = null
    private var geoOrigin: String? = null

    // Gives the web app a working speechSynthesis (Android WebView has none).
    private val ttsShim = """
        (function(){
          if (window.__rnTts) return; window.__rnTts = true;
          var cbs = {}, n = 0;
          window.__rnTtsDone = function(id){ var u = cbs[id]; delete cbs[id]; if (u && u.onend) try { u.onend({}); } catch(e){} };
          window.SpeechSynthesisUtterance = function(t){ this.text = t || ''; this.lang = 'en-US'; this.rate = 1; this.pitch = 1; this.volume = 1; };
          window.speechSynthesis = {
            speaking: false, pending: false, paused: false,
            speak: function(u){ var id = 'w' + (++n); cbs[id] = u; RadarNavAndroid.speak(String(u.text || ''), id); },
            cancel: function(){ cbs = {}; RadarNavAndroid.stop(); },
            pause: function(){}, resume: function(){},
            getVoices: function(){ return []; },
            addEventListener: function(){}, removeEventListener: function(){}
          };
        })();
    """.trimIndent()

    inner class Bridge {
        @JavascriptInterface
        fun speak(text: String, id: String) {
            runOnUiThread { speech?.say(text, flush = false, id = id) }
        }

        @JavascriptInterface
        fun stop() {
            runOnUiThread { speech?.stop() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speech = Speech(this) { id ->
            runOnUiThread { web.evaluateJavascript("window.__rnTtsDone && window.__rnTtsDone(${JSONObject.quote(id)})", null) }
        }
        web = WebView(this)
        setContentView(web)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            setGeolocationEnabled(true)
            userAgentString = "$userAgentString RadarNavAndroid/${BuildConfig.VERSION_NAME}"
        }
        web.addJavascriptInterface(Bridge(), "RadarNavAndroid")
        val docStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (docStart) WebViewCompat.addDocumentStartJavaScript(web, ttsShim, setOf("https://deathtone214.github.io"))

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.host == "deathtone214.github.io") return false
                try { startActivity(Intent(Intent.ACTION_VIEW, u)) } catch (e: Exception) { }
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (!docStart) view.evaluateJavascript(ttsShim, null)
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                if (hasLocation()) callback.invoke(origin, true, false)
                else { geoOrigin = origin; geoCallback = callback; askLocation() }
            }
        }
        if (!hasLocation()) askLocation()
        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else {
            // Always open the newest web app build, never a cached copy
            web.clearCache(true)
            web.loadUrl("https://deathtone214.github.io/radarnav/?app=" + System.currentTimeMillis())
        }
    }

    private fun hasLocation() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun askLocation() {
        val perms = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(perms.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        geoCallback?.invoke(geoOrigin, hasLocation(), false)
        geoCallback = null
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    override fun onDestroy() {
        speech?.shutdown()
        web.destroy()
        super.onDestroy()
    }
}
