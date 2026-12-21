package com.example

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.util.Log
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

object CfBypass {

    private const val TAG = "AnimeNINJA"

    private const val CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/127.0.0.0 Safari/537.36"

    private val bypassMutex = Mutex()
    private val htmlMutex = Mutex()
    private val htmlCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private var cachedClearance: Pair<String, Long>? = null
    private const val CACHE_TTL = 20 * 60 * 1000L
    private var renderedHtml: String? = null
    private var challengeUnresolved = false

    fun wasChallengeUnresolved(): Boolean = challengeUnresolved

    fun takeRenderedHtml(): String? {
        val h = renderedHtml
        renderedHtml = null
        return h
    }

    private const val PROBE_JS = """
(function(){
  try {
    var t = ((document.body && document.body.innerText) || '').toLowerCase();
    var title = (document.title || '').toLowerCase();
    var has = function(list){ return list.some(function(p){ return t.indexOf(p)>=0 || title.indexOf(p)>=0; }); };
    if (has(['access denied','you have been blocked','error 1020','error 1015','sorry, you have been blocked'])) return 'blocked';
    var click = has(['completing the action below','verify you are human by','click to verify','click the checkbox','confirm you are human','press and hold',"i'm not a robot",'i am not a robot','select all images','solve the challenge','tick the box']);
    var visibleWidget = false;
    var nodes = document.querySelectorAll('iframe[src*="challenges.cloudflare.com"], iframe[src*="hcaptcha.com"], iframe[src*="recaptcha"], .cf-turnstile, .h-captcha, .g-recaptcha, #turnstile-wrapper');
    for (var i=0;i<nodes.length;i++){ var r=nodes[i].getBoundingClientRect(); if(r.width>=100&&r.height>=40){ visibleWidget=true; break; } }
    var auto = has(['verifying you are human','this may take a few seconds','checking your browser','checking if the site connection is secure','please wait','ddos-guard','performing security verification','just a moment']);
    if (click) return 'click';
    if (visibleWidget && !auto) return 'click';
    if (auto) return 'auto';
    return 'none';
  } catch(e) { return 'none'; }
})()
"""

    private const val CLICK_JS = """
(function(){
  var sels=['.cf-turnstile iframe','#turnstile-wrapper iframe','iframe[src*="challenges.cloudflare.com"]','.cf-turnstile','.h-captcha','.g-recaptcha','#challenge-stage input[type="checkbox"]','input[type="checkbox"]'];
  for (var s=0;s<sels.length;s++){
    var n=document.querySelector(sels[s]);
    if(n){ try{ n.click(); return 'clicked:'+sels[s]; }catch(e){} }
  }
  return 'no-target';
})()
"""

    /** Igual que en AnimeOnsen: el UA nativo de Android pasa el challenge, el de Windows no. */
    private fun cleanUa(wv: WebView): String =
        wv.settings.userAgentString.orEmpty().replace("; wv", "").ifBlank { CHROME_UA }

    /** Igual criterio que el provider: `challenge-platform` solo es un script, no un challenge. */
    private fun isChallengeHtml(html: String): Boolean {
        val l = html.lowercase()
        val title = l.contains("<title>just a moment") || l.contains("just a moment...") ||
            l.contains("<title>un momento") || l.contains("attention required")
        val box = l.contains("cf-challenge-running") || l.contains("challenge-error-text") ||
            l.contains("cf_chl_opt") || l.contains("verify you are human")
        return title && (box || html.length < 15000)
    }

    fun cachedHtml(url: String): String? = htmlCache[url]

    /** Trae el HTML renderizado con un WebView oculto y UA nativo; cachea por URL. */
    suspend fun fetchHtml(
        url: String,
        appCtx: Context,
        headers: Map<String, String>,
        waitMs: Long = 10000L
    ): String? {
        htmlCache[url]?.let { return it }
        if (challengeUnresolved) return null
        htmlMutex.lock()
        try {
            htmlCache[url]?.let { return it }
            if (challengeUnresolved) return null
            return withContext(Dispatchers.Main) {
                var wv: WebView? = null
                try {
                    wv = WebView(appCtx)
                    val w = wv
                    w.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        loadsImagesAutomatically = true
                        userAgentString = cleanUa(w)
                    }
                    val state = CompletableDeferred<String?>()
                    w.webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, u: String?) {
                            super.onPageFinished(view, u)
                            w.evaluateJavascript("JSON.stringify(document.documentElement.outerHTML)") { raw ->
                                val html = try {
                                    JSONObject("{\"h\":$raw}").getString("h")
                                } catch (_: Exception) {
                                    ""
                                }
                                if (isChallengeHtml(html)) {
                                    challengeUnresolved = true
                                    Log.w(TAG, "fetchHtml: challenge real detectado, abortando")
                                    if (!state.isCompleted) state.complete(null)
                                } else if (html.length > 500 && !state.isCompleted) state.complete(html)
                            }
                        }
                    }
                    Log.d(TAG, "fetchHtml oculto: ${url.take(90)} UA=${w.settings.userAgentString.orEmpty().take(45)}")
                    w.loadUrl(url, headers)
                    val html = withTimeoutOrNull(waitMs) { state.await() }
                    if (!html.isNullOrBlank()) {
                        htmlCache[url] = html
                        Log.d(TAG, "fetchHtml OK len=${html.length}")
                    } else {
                        Log.w(TAG, "fetchHtml sin HTML válido tras ${waitMs}ms")
                    }
                    html
                } catch (t: Throwable) {
                    Log.w(TAG, "fetchHtml error: ${t::class.simpleName}: ${t.message}")
                    null
                } finally {
                    try { wv?.destroy() } catch (_: Exception) {}
                }
            }
        } finally {
            htmlMutex.unlock()
        }
    }

    private suspend fun solveWithDialog(activity: Activity, pageUrl: String, waitMs: Long): String? =
        withContext(Dispatchers.Main) {
            var dialog: Dialog? = null
            var webView: WebView? = null
            try {
                val wv = WebView(activity)
                webView = wv
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(wv, true)
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mediaPlaybackRequiresUserGesture = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    loadsImagesAutomatically = true
                    userAgentString = cleanUa(wv)
                }
                val ua = wv.settings.userAgentString.orEmpty()
                wv.visibility = View.INVISIBLE
                val overlay = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setBackgroundColor(Color.parseColor("#E6212129"))
                    addView(ProgressBar(activity).apply {
                        layoutParams = LinearLayout.LayoutParams(96, 96)
                    })
                    addView(TextView(activity).apply {
                        text = "Verificando Cloudflare…"
                        setTextColor(Color.WHITE)
                        textSize = 16f
                        gravity = Gravity.CENTER
                        setPadding(0, 24, 0, 0)
                    })
                }
                val holder = FrameLayout(activity).apply {
                    layoutParams = ViewGroup.LayoutParams(900, 1100)
                    addView(wv, ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    ))
                    addView(overlay, ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    ))
                }
                dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog).apply {
                    setContentView(holder)
                    setTitle("Verificación de Cloudflare")
                    setOnDismissListener { Log.d(TAG, "CF dialog cerrado") }
                }
                var htmlReady = false
                var challengeSeen = false
                wv.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        Log.d(TAG, "dialog page finished=$url")
                        wv.evaluateJavascript(PROBE_JS) { raw ->
                            Log.d(TAG, "dialog probe=" + raw)
                            val state = raw?.trim('"') ?: ""
                            if (state == "click" || state == "blocked") {
                                wv.visibility = View.VISIBLE
                                overlay.visibility = View.GONE
                            }
                        }
                        wv.evaluateJavascript("JSON.stringify(document.documentElement.outerHTML)") { raw ->
                            val html = try {
                                JSONObject("{\"h\":$raw}").getString("h")
                            } catch (_: Exception) {
                                ""
                            }
                            renderedHtml = html
                            val challenge = isChallengeHtml(html)
                            Log.d(TAG, "dialog html len=${html.length} challenge=$challenge")
                            if (html.isNotBlank() && !challenge) htmlReady = true
                            if (challenge) {
                                challengeSeen = true
                                challengeUnresolved = true
                                Log.w(TAG, "CF dialog: challenge real, abortando sin esperar")
                            }
                        }
                    }
                }
                Log.d(TAG, "CF dialog visible: ${pageUrl.take(90)} UA=${ua.take(50)}")
                dialog.show()
                wv.loadUrl(pageUrl, mapOf("User-Agent" to ua))

                val deadline = System.currentTimeMillis() + waitMs
                val startedAt = deadline - waitMs
                while (System.currentTimeMillis() < deadline) {
                    if (System.currentTimeMillis() - startedAt > 5000L && wv.visibility != View.VISIBLE) {
                        wv.visibility = View.VISIBLE
                        overlay.visibility = View.GONE
                        Log.d(TAG, "CF dialog: mostrando WebView tras 5s")
                    }
                    val cookies = cm.getCookie(pageUrl).orEmpty()
                    if (Regex("cf_clearance=[^;]{15,}").containsMatchIn(cookies)) {
                        Log.d(TAG, "cf_clearance obtenida en dialog (${cookies.length} chars)")
                        return@withContext cookies
                    }
                    if (htmlReady) {
                        Log.d(TAG, "CF dialog: HTML renderizado listo, reutilizando sin clearance")
                        break
                    }
                    // Antes abortábamos aquí; el challenge es automático y se resuelve solo.
                    delay(1000L)
                }
                if (!htmlReady) Log.w(TAG, "CF dialog timeout sin cf_clearance ni HTML")
                null
            } catch (t: Throwable) {
                Log.w(TAG, "CF dialog error: ${t::class.simpleName}: ${t.message}")
                null
            } finally {
                try { dialog?.dismiss() } catch (_: Exception) {}
                try { webView?.destroy() } catch (_: Exception) {}
            }
        }

    suspend fun solve(pageUrl: String, appCtx: Context, waitMs: Long = 45000L): String? {
        challengeUnresolved = false
        val host = pageUrl.substringAfter("//").substringBefore("/")
        cachedClearance?.let { (cookies, ts) ->
            if (System.currentTimeMillis() - ts < CACHE_TTL && cookies.contains(host)) {
                Log.d(TAG, "CF clearance reutilizada de cache (${cookies.length} chars)")
                return cookies
            }
        }
        val activity = appCtx as? Activity
        if (activity != null && !activity.isFinishing) {
            bypassMutex.lock()
            return try {
                val cached = cachedClearance
                if (cached != null && System.currentTimeMillis() - cached.second < CACHE_TTL && cached.first.contains(host)) {
                    return cached.first
                }
                val result = withContext<String?>(Dispatchers.Main) {
                    solveWithDialog(activity, pageUrl, 30000L)
                }
                if (!result.isNullOrBlank()) cachedClearance = result to System.currentTimeMillis()
                result
            } finally {
                bypassMutex.unlock()
            }
        }
        bypassMutex.lock()
        return try {
            val cached = cachedClearance
            if (cached != null && System.currentTimeMillis() - cached.second < CACHE_TTL && cached.first.contains(host)) {
                return cached.first
            }
            val result = withContext<String?>(Dispatchers.Main) {
        var webView: WebView? = null
        try {
            webView = WebView(appCtx)
            val wv = webView
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(wv, true)
            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                loadsImagesAutomatically = true
                userAgentString = cleanUa(wv)
            }
            val ua = wv.settings.userAgentString.orEmpty()
            val handler = Handler(Looper.getMainLooper())
            val state = CompletableDeferred<String?>()
            var done = false
            fun finish(value: String?) {
                if (done) return
                done = true
                if (!state.isCompleted) state.complete(value)
            }
            fun probe() {
                if (done) return
                try {
                    wv.evaluateJavascript(PROBE_JS) { raw ->
                        val st = raw?.trim('"') ?: "none"
                        Log.d(TAG, "probe=$st")
                        when (st) {
                            "blocked" -> finish(null)
                            "click" -> wv.evaluateJavascript(CLICK_JS) { r -> Log.d(TAG, "click=$r") }
                            "auto", "none" -> {
                                val cookies = cm.getCookie(pageUrl).orEmpty()
                                if (Regex("cf_clearance=[^;]{15,}").containsMatchIn(cookies)) {
                                    Log.d(TAG, "cf_clearance obtenida (${cookies.length} chars)")
                                    finish(cookies)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "probe error: ${e.message}")
                }
            }
            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    Log.d(TAG, "page finished=$url")
                    probe()
                }
            }
            Log.d(TAG, "renderizando ${pageUrl.take(100)} UA=${ua.take(60)}")
            wv.loadUrl(pageUrl, mapOf("User-Agent" to ua))
            val ticks = (waitMs / 800L).toInt().coerceAtLeast(1)
            repeat(ticks) {
                if (done) return@repeat
                handler.post { probe() }
                val got = withTimeoutOrNull(800L) { state.await() }
                if (got != null) return@withContext got
            }
            Log.w(TAG, "timeout esperando cf_clearance")
            null
        } catch (t: Throwable) {
            Log.w(TAG, "error grave: ${t::class.simpleName}: ${t.message}")
            null
        } finally {
            try { webView?.destroy() } catch (_: Exception) {}
            }
        }
        if (!result.isNullOrBlank()) cachedClearance = result to System.currentTimeMillis()
        result
    } finally {
        bypassMutex.unlock()
    }
}
}
