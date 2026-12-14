package com.example

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

object CfBypass {

    private const val TAG = "AnimeNINJA"

    private val bypassMutex = Mutex()
    private var cachedClearance: Pair<String, Long>? = null
    private const val CACHE_TTL = 20 * 60 * 1000L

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

    private fun cleanUa(wv: WebView): String {
        var ua = wv.settings.userAgentString.orEmpty()
            .replace("; wv", "")
            .replace(Regex("Version/[0-9.]+\\s*"), "")
            .replace("Android TV", "Android")
        if (ua.contains("Android") && !ua.contains("Mobile")) {
            ua = ua.replace("Safari/", "Mobile Safari/")
        }
        return ua
    }

    suspend fun solve(pageUrl: String, appCtx: Context, waitMs: Long = 45000L): String? {
        val host = pageUrl.substringAfter("//").substringBefore("/")
        cachedClearance?.let { (cookies, ts) ->
            if (System.currentTimeMillis() - ts < CACHE_TTL && cookies.contains(host)) {
                Log.d(TAG, "CF clearance reutilizada de cache (${cookies.length} chars)")
                return cookies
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
