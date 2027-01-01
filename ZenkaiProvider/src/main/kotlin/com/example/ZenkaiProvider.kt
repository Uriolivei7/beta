package com.example

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.net.Uri
import android.util.Base64
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.utils.*
import kotlinx.coroutines.*
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class ZenkaiProvider : MainAPI() {
    override var mainUrl = "https://zenkai.live"
    override var name = "Zenkai"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie, TvType.OVA)
    override var lang = "es"

    companion object {
        private const val TAG = "Zenkai"
        private const val PLAYER_ORIGIN = "https://embed.zdncloud.io"
        private const val PLAYER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36"

        private const val P256_SPKI_B64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE"
        private const val SESSION_INFO = "zk-session-v2"
        private const val STREAMS_INFO_PREFIX = "zk-streams-v2|"

        var pluginContext: Context? = null

        private val slugById = ConcurrentHashMap<Int, String>()
        private val titleById = ConcurrentHashMap<Int, String>()
        private val posterById = ConcurrentHashMap<Int, String>()
        private val aidByPoster = ConcurrentHashMap<String, Int>()
        private val slugByPoster = ConcurrentHashMap<String, String>()
        private val slugByTitle = ConcurrentHashMap<String, String>()

        private val turnstileLock = Any()
        private val httpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()

        @Volatile
        private var cachedTicket: String? = null
        @Volatile
        private var cachedTicketAt = 0L

        @Volatile
        private var watchCookie: String? = null
        @Volatile
        private var watchCookieAt = 0L

        private class SecureSession(val cid: String, val token: String, val key: ByteArray, val expiresAt: Long)
        private val sessionLock = Any()
        @Volatile
        private var secureSession: SecureSession? = null
    }

    private val browserHeaders = mapOf(
        "User-Agent" to PLAYER_UA,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Language" to "es-ES,es;q=0.9,en;q=0.8",
    )

    private val apiHeaders = mapOf(
        "User-Agent" to PLAYER_UA,
        "Accept" to "application/json",
        "Accept-Language" to "es-ES,es;q=0.9,en;q=0.8",
    )

    private val zillaHeaders = mapOf(
        "User-Agent" to PLAYER_UA,
        "Accept" to "*/*",
        "Accept-Language" to "es-ES,es;q=0.9,en;q=0.8",
        "Origin" to "https://player.zilla-networks.com",
        "Referer" to "https://player.zilla-networks.com/",
        "Sec-Fetch-Dest" to "empty",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Site" to "same-site",
        "Priority" to "u=1, i",
    )

    // ------------------------------------------------------------------
    // Catálogo: HTML real (slugs correctos) + RSC (anilistId y metadatos)
    // ------------------------------------------------------------------

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        if (page > 1) return newHomePageResponse(emptyList(), false)
        val resp = try {
            app.get(mainUrl, headers = browserHeaders, timeout = 30L)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "getMainPage HTTP fallo: ${e.message}")
            return newHomePageResponse(emptyList(), false)
        }
        val html = resp.text
        Log.d(TAG, "getMainPage HTTP ${resp.code} len=${html.length}")
        indexRscItems(html)

        val doc = Jsoup.parse(html, mainUrl)
        val htmlRows = parseHtmlSections(doc)
        Log.d(TAG, "getMainPage filas HTML=${htmlRows.size} tarjetas=${htmlRows.sumOf { it.second.size }}")

        val rscSections = parseRscSections(html)
        val names = htmlRows.map { it.first }.toHashSet()
        for ((title, items) in rscSections) {
            if (names.contains(title)) continue
            val cards = items.mapNotNull { it.toCard() }
            if (cards.isNotEmpty()) htmlRows.add(title to cards)
        }
        Log.d(TAG, "getMainPage FIN filas=${htmlRows.size} tarjetas=${htmlRows.sumOf { it.second.size }}")
        return newHomePageResponse(htmlRows.map { (title, cards) ->
            HomePageList(title, cards, isHorizontalImages = true)
        }, hasNext = false)
    }

    private fun parseHtmlSections(doc: org.jsoup.nodes.Document): MutableList<Pair<String, List<SearchResponse>>> {
        val rows = ArrayList<Pair<String, List<SearchResponse>>>()
        var section = "Tendencias"
        val bucket = LinkedHashMap<String, MutableList<SearchResponse>>()
        fun getOrPut(name: String) = bucket.getOrPut(name) { ArrayList() }

        for (el in doc.select("h2, a[href*=/anime/]")) {
            if (el.tagName() == "h2") {
                section = el.text().trim().ifBlank { section }
                getOrPut(section)
                continue
            }
            val a = el
            val href = a.attr("href")
            val slug = href.substringAfter("/anime/").substringBefore("?").trimEnd('/')
            if (slug.isBlank() || slug == "banner" || slug == "cover") continue
            val img = a.selectFirst("img")
            val poster = img?.attr("abs:src")?.ifBlank { img.attr("abs:data-src") }
            val title = img?.attr("alt")?.ifBlank { a.text() } ?: a.text()
            if (title.isBlank()) continue
            val pf = poster.fileName()
            val aid = aidByPoster[pf]
            if (aid != null) {
                slugById[aid] = slug
                titleById[aid] = title
                posterById[aid] = poster.orEmpty()
            }
            if (pf.isNotBlank()) slugByPoster[pf] = slug
            slugByTitle[title.trim().lowercase()] = slug
            val url = if (aid != null) "$mainUrl/anime/$aid" else "$mainUrl/anime/$slug"
            getOrPut(section).add(newAnimeSearchResponse(title, url, TvType.Anime) {
                this.posterUrl = poster
            })
        }
        for ((k, v) in bucket) if (v.isNotEmpty()) rows.add(k to v.distinctBy { it.url })
        return rows
    }

    private fun indexRscItems(html: String) {
        val u = html.replace("\\\"", "\"")
        val pat = Regex("\"anilistId\":(\\d+)[\\s\\S]{0,1400}?\"title\":\"([^\"]+)\"[\\s\\S]{0,600}?\"poster\":\"([^\"]+)\"")
        for (m in pat.findAll(u)) {
            val aid = m.groupValues[1].toIntOrNull() ?: continue
            val title = m.groupValues[2]
            val poster = m.groupValues[3]
            titleById.putIfAbsent(aid, title)
            posterById.putIfAbsent(aid, poster)
            aidByPoster.putIfAbsent(poster.fileName(), aid)
        }
    }

    private fun parseRscSections(html: String): List<Pair<String, List<JSONObject>>> {
        val unescaped = html.replace("\\\"", "\"")
        val out = ArrayList<Pair<String, List<JSONObject>>>()
        val pat = Regex("\"title\":\"([^\"]{2,60})\",\"items\":\\[")
        for (m in pat.findAll(unescaped)) {
            val start = m.range.last + 1
            val end = findMatchingBracket(unescaped, start) ?: continue
            val arr = runCatching { JSONArray(unescaped.substring(start, end + 1)) }.getOrNull() ?: continue
            val items = ArrayList<JSONObject>()
            for (i in 0 until arr.length()) {
                runCatching { arr.getJSONObject(i) }.getOrNull()?.let { items.add(it) }
            }
            if (items.isNotEmpty()) out.add(m.groupValues[1] to items)
        }
        return out
    }

    private fun findMatchingBracket(s: String, open: Int): Int? {
        if (open >= s.length || s[open] != '[') return null
        var depth = 0
        var inStr = false
        var esc = false
        for (i in open until s.length) {
            val c = s[i]
            if (inStr) {
                if (esc) esc = false
                else when (c) {
                    '\\' -> esc = true
                    '"' -> inStr = false
                }
                continue
            }
            when (c) {
                '"' -> inStr = true
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return null
    }

    private fun String?.fileName(): String =
        this?.substringAfterLast('/')?.substringBefore('?').orEmpty()

    private fun JSONObject.toCard(section: String = ""): SearchResponse? {
        val aid = optInt("anilistId").takeIf { it > 0 } ?: return null
        val title = optString("title").ifBlank { optString("secondaryTitle") }.ifBlank { return null }
        val poster = optString("poster").ifBlank { optString("cover") }
        val slug = optString("urlTitle")
        titleById.putIfAbsent(aid, title)
        posterById.putIfAbsent(aid, poster)
        if (poster.isNotBlank()) aidByPoster.putIfAbsent(poster.fileName(), aid)
        if (slug.isNotBlank()) slugByTitle.putIfAbsent(title.trim().lowercase(), slug)
        val type = when {
            optString("format").uppercase() == "MOVIE" || section.contains("Película", true) -> TvType.AnimeMovie
            optString("format").uppercase() in setOf("OVA", "ONA", "SPECIAL") -> TvType.OVA
            else -> TvType.Anime
        }
        return newAnimeSearchResponse(title, "$mainUrl/anime/$aid", type) {
            this.posterUrl = poster
            this.year = optInt("year").takeIf { it > 0 }
            this.score = optInt("score").takeIf { it > 0 }?.let { Score.from10(it / 10.0) }
        }
    }

    override suspend fun search(query: String): List<SearchResponse>? {

        val html = try {
            app.get("$mainUrl/browse?search=${Uri.encode(query)}", headers = browserHeaders, timeout = 30L).text
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "search '$query' HTML fallo: ${e.message}")
            return super.search(query)
        }
        indexRscItems(html)
        val doc = Jsoup.parse(html, mainUrl)
        val rows = parseHtmlSections(doc)
        val out = ArrayList<SearchResponse>()
        for ((_, cards) in rows) out.addAll(cards)
        if (out.isEmpty()) {
            for ((title, items) in parseRscSections(html)) {
                for (it in items) it.toCard(title)?.let { c -> out.add(c) }
            }
        }
        Log.d(TAG, "search '$query' -> ${out.distinctBy { it.url }.size}")
        return out.distinctBy { it.url }
    }

    // ------------------------------------------------------------------
    // load: siempre por anilistId (nunca depende del slug roto de la API)
    // ------------------------------------------------------------------

    override suspend fun load(url: String): LoadResponse? {
        Log.d(TAG, "load $url")
        val aid = resolveAnilistId(url) ?: run {
            Log.w(TAG, "load: sin anilistId")
            return null
        }
        val detail = getJson("$mainUrl/api/anime/detail?animeId=$aid&locale=es") ?: return null
        val title = detail.optString("title").ifBlank { detail.optString("secondaryTitle") }.ifBlank { return null }
        val poster = detail.optString("poster").ifBlank { detail.optString("cover") }
        val backdrop = detail.optString("backdropHd").ifBlank { detail.optString("backdrop") }
        val plot = detail.optString("overview")
        val year = detail.optInt("year").takeIf { it > 0 }
        val score = detail.optInt("score").takeIf { it > 0 }?.let { Score.from10(it / 10.0) }
        titleById[aid] = title
        if (poster.isNotBlank()) posterById[aid] = poster

        val seasonNums = ArrayList<Int>()
        val seasonsArr = detail.optJSONArray("playableSeasons")
            ?: detail.optJSONArray("animeSeasons")
            ?: detail.optJSONArray("seasons")
        if (seasonsArr != null) {
            for (i in 0 until seasonsArr.length()) {
                val s = runCatching { seasonsArr.getJSONObject(i) }.getOrNull() ?: continue
                val n = s.optInt("seasonNumber").takeIf { it > 0 }
                    ?: Regex("\\d+").find(s.optString("number") + " " + s.optString("label"))?.value?.toIntOrNull()
                if (n != null && !seasonNums.contains(n)) seasonNums.add(n)
            }
        }
        if (seasonNums.isEmpty()) seasonNums.add(detail.optInt("initialSeasonNumber").takeIf { it > 0 } ?: 1)
        Log.d(TAG, "load aid=$aid '$title' temporadas=$seasonNums")

        val seasonResults = seasonNums.take(15).amap { sn ->
            val sj = getJson("$mainUrl/api/anime/season?animeId=$aid&season=$sn&locale=es")
            sn to sj?.optJSONArray("episodes")
        }
        val episodes = ArrayList<Episode>()
        for ((sn, eps) in seasonResults) {
            if (eps == null) continue
            for (i in 0 until eps.length()) {
                val ep = runCatching { eps.getJSONObject(i) }.getOrNull() ?: continue
                val epNum = ep.optInt("episodeNumber").takeIf { it > 0 } ?: (i + 1)
                val streamEp = ep.optInt("streamEpisodeNumber").takeIf { it > 0 } ?: epNum
                val epTitle = ep.optString("title").ifBlank { "Episodio $epNum" }
                val thumb = ep.optString("thumbnailHd").ifBlank { ep.optString("thumbnail") }
                val data = """{"aid":$aid,"n":$epNum,"e":$streamEp}"""
                episodes.add(newEpisode(data) {
                    this.name = epTitle
                    this.season = sn
                    this.episode = epNum
                    this.description = ep.optString("overview").ifBlank { null }
                    this.posterUrl = thumb.ifBlank { null }
                })
            }
        }
        episodes.sortBy { (it.season ?: 0) * 100000 + (it.episode ?: 0) }
        Log.d(TAG, "load aid=$aid episodios=${episodes.size}")

        if (detail.optString("format").uppercase() == "MOVIE") {
            val data = """{"aid":$aid,"n":1,"e":1}"""
            return newMovieLoadResponse(title, url, TvType.AnimeMovie, data) {
                this.posterUrl = poster
                this.backgroundPosterUrl = backdrop
                this.plot = plot
                this.year = year
                this.score = score
            }
        }
        return newTvSeriesLoadResponse(title, url, TvType.Anime, episodes) {
            this.posterUrl = poster
            this.backgroundPosterUrl = backdrop
            this.plot = plot
            this.year = year
            this.score = score
        }
    }

    private suspend fun resolveAnilistId(url: String): Int? {

        Regex("/anime/(\\d+)$").find(url.trimEnd('/'))?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        val slug = url.trimEnd('/').substringAfterLast('/')
        slugById.entries.firstOrNull { it.value == slug }?.key?.let { return it }
        return try {
            val html = app.get(url, headers = browserHeaders, timeout = 30L).text.replace("\\\"", "\"")
            Regex("\"seriesAnilistId\":(\\d+)").find(html)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("\"anilistId\":(\\d+)").find(html)?.groupValues?.get(1)?.toIntOrNull()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "resolveAnilistId fallo: ${e.message}")
            null
        }
    }

    private suspend fun getJson(url: String): JSONObject? {
        return try {
            val txt = app.get(url, headers = apiHeaders, timeout = 25L).text
            if (!txt.trim().startsWith("{")) {
                Log.w(TAG, "JSON inválido ${url.substringAfter("zenkai.live")} -> ${txt.take(120)}")
                return null
            }
            JSONObject(txt)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "GET fallo ${url.substringAfter("zenkai.live")}: ${e.message}")
            null
        }
    }

    // ------------------------------------------------------------------
    // loadLinks: slug real -> Turnstile (1 toque/sesión) -> ECDH -> HLS
    // ------------------------------------------------------------------

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val info = runCatching { JSONObject(data) }.getOrNull() ?: return false
        val aid = info.optInt("aid").takeIf { it > 0 } ?: return false
        val epNum = info.optInt("n").takeIf { it > 0 } ?: 1
        val streamEp = info.optInt("e").takeIf { it > 0 } ?: epNum
        val cid = "anime:$aid"
        val slug = resolveRealSlug(aid)
        val returnTo = if (slug != null) "/watch/$slug/$epNum" else "/watch/one-piece-ruqphwd/1"
        Log.d(TAG, "loadLinks aid=$aid ep=$epNum streamEp=$streamEp slug=$slug")

        val payload = fetchStreamsWithSession(aid, streamEp, cid, returnTo)
        if (payload == null) {
            Log.w(TAG, "loadLinks sin streams")
            return false
        }
        var emitted = 0
        val streams = payload.optJSONArray("streams") ?: JSONArray()
        for (i in 0 until streams.length()) {
            val st = runCatching { streams.getJSONObject(i) }.getOrNull() ?: continue
            val url = st.optString("url").ifBlank { st.optString("proxy_url") }
            if (!url.startsWith("http")) continue
            val langLabel = st.optString("langLabel").ifBlank { st.optString("lang").ifBlank { "Multi" } }
            val provider = st.optString("provider").ifBlank { "ZDN" }
            val quality = st.optString("quality")
            val title = buildString {
                append("Zenkai - $langLabel [$provider]")
                if (quality.isNotBlank() && quality != "auto") append(" $quality")
            }
            callback(newExtractorLink(name, title, url, ExtractorLinkType.M3U8) {
                this.quality = Qualities.Unknown.value
                this.referer = "$mainUrl/"
                this.headers = playerLinkHeaders(url)
            })
            emitted++
        }
        val tracks = payload.optJSONArray("tracks") ?: JSONArray()
        for (i in 0 until tracks.length()) {
            val tr = runCatching { tracks.getJSONObject(i) }.getOrNull() ?: continue
            val url = tr.optString("url").ifBlank { tr.optString("file") }
            if (!url.startsWith("http")) continue
            val label = tr.optString("label").ifBlank { tr.optString("lang").ifBlank { "Subtítulo" } }
            subtitleCallback(newSubtitleFile(label, url) {
                this.headers = mapOf("User-Agent" to PLAYER_UA, "Referer" to "$mainUrl/")
            })
        }
        Log.d(TAG, "loadLinks FIN emitidos=$emitted subs=${tracks.length()}")
        return emitted > 0
    }

    private suspend fun resolveRealSlug(aid: Int): String? {
        slugById[aid]?.let { return it }
        val detail = getJson("$mainUrl/api/anime/detail?animeId=$aid&locale=es")
        val title = detail?.optString("title") ?: titleById[aid]
        val poster = detail?.optString("poster").orEmpty().ifBlank { posterById[aid].orEmpty() }
        val query = title ?: return null
        val html = try {
            app.get("$mainUrl/browse?search=${Uri.encode(query)}", headers = browserHeaders, timeout = 30L).text
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "resolveRealSlug browse fallo: ${e.message}")
            return null
        }
        indexRscItems(html)
        val doc = Jsoup.parse(html, mainUrl)
        val pf = poster.fileName()
        for (a in doc.select("a[href*=/anime/]")) {
            val slug = a.attr("href").substringAfter("/anime/").substringBefore("?").trimEnd('/')
            if (slug.isBlank() || slug == "banner" || slug == "cover") continue
            val img = a.selectFirst("img")
            val imgPf = (img?.attr("abs:src") ?: img?.attr("abs:data-src")).fileName()
            val cardTitle = img?.attr("alt")?.ifBlank { a.text() } ?: a.text()
            if (pf.isNotBlank() && imgPf == pf) {
                slugById[aid] = slug
                Log.d(TAG, "resolveRealSlug aid=$aid por póster -> $slug")
                return slug
            }
            if (slugByTitle[query.trim().lowercase()] == slug) {
                slugById[aid] = slug
                Log.d(TAG, "resolveRealSlug aid=$aid por título -> $slug")
                return slug
            }
            if (cardTitle.trim().equals(query.trim(), ignoreCase = true)) {
                slugById[aid] = slug
                return slug
            }
        }
        Log.w(TAG, "resolveRealSlug aid=$aid sin coincidencia (title=$query)")
        return null
    }

    private suspend fun fetchStreamsWithSession(
        aid: Int,
        streamEp: Int,
        cid: String,
        returnTo: String,
    ): JSONObject? {
        var attempt = 0
        while (attempt < 2) {
            var sess = obtainSession(cid, null)
            if (sess == null) {
                val ticket = ensureTicket(returnTo)
                if (ticket != null) sess = obtainSession(cid, ticket)
            }
            if (sess == null) return null
            val embedRef = "$PLAYER_ORIGIN/anime/$aid/$streamEp?embed=1&lang=es-MX&hostContent=1"
            val headers = mapOf(
                "User-Agent" to PLAYER_UA,
                "Referer" to embedRef,
                "Origin" to PLAYER_ORIGIN,
                "X-Requested-With" to "vidtex-player",
                "X-Player-Token" to sess.token,
                "X-Player-Envelope" to "3",
                "Accept" to "application/json",
            )
            try {
                val builder = Request.Builder()
                    .url("$PLAYER_ORIGIN/api/streams?type=anime&id=$aid&episode=$streamEp")
                for ((k, v) in headers) builder.header(k, v)
                val resp = httpClient.newCall(builder.get().build()).execute().use {
                    it.code to it.body?.string().orEmpty()
                }
                if (resp.first != 200) {
                    Log.w(TAG, "streams HTTP ${resp.first}: ${resp.second.take(140)}")
                    if (resp.first == 401) {
                        invalidateSession()
                        attempt++
                        continue
                    }
                    return null
                }
                val j = JSONObject(resp.second)
                val d = j.optString("d")
                if (d.isBlank()) return null
                val aad = "$STREAMS_INFO_PREFIX$cid:s0:e$streamEp".toByteArray(Charsets.UTF_8)
                val pt = decryptEnvelope(d, sess.key, aad, j.optInt("v"))
                Log.d(TAG, "streams descifrados len=${pt.length}")
                return JSONObject(pt)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "streams fallo: ${e.message}")
                return null
            }
        }
        return null
    }

    private fun obtainSession(cid: String, ticket: String?): SecureSession? {
        synchronized(sessionLock) {
            val now = System.currentTimeMillis()
            secureSession?.takeIf { it.cid == cid && it.expiresAt - 15_000L > now }?.let { return it }
            val t = ticket ?: cachedTicket?.takeIf { now - cachedTicketAt < 90_000L } ?: return null
            return try {
                createSecureSession(t, cid)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "session-token fallo: ${e.message}")
                null
            }
        }
    }

    private fun createSecureSession(ticket: String, cid: String): SecureSession {
        val kp = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        }.generateKeyPair()
        val pub = kp.public as ECPublicKey
        val cpkBytes = ByteArray(65)
        cpkBytes[0] = 4
        System.arraycopy(padded32(pub.w.affineX.toByteArray()), 0, cpkBytes, 1, 32)
        System.arraycopy(padded32(pub.w.affineY.toByteArray()), 0, cpkBytes, 33, 32)
        val body = JSONObject().apply {
            put("cpk", b64u(cpkBytes))
            put("ticket", ticket)
            put("cid", cid)
            put("env", 3)
        }.toString()
        val headers = mapOf(
            "User-Agent" to PLAYER_UA,
            "Referer" to "$PLAYER_ORIGIN/anime/$cid?embed=1",
            "Origin" to PLAYER_ORIGIN,
            "X-Requested-With" to "vidtex-player",
            "Accept" to "application/json",
            "Content-Type" to "application/json; charset=utf-8",
        )
        val req = Request.Builder().url("$PLAYER_ORIGIN/api/session-token")
        for ((k, v) in headers) req.header(k, v)
        val resp = httpClient.newCall(
            req.post(body.toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        ).execute().use { it.code to (it.body?.string().orEmpty()) }
        if (resp.first != 200) throw Exception("HTTP ${resp.first}: ${resp.second.take(140)}")
        val j = JSONObject(resp.second)
        val token = j.optString("token")
        val spk = b64uDecode(j.optString("spk"))
        val sn = b64uDecode(j.optString("sn"))
        if (token.isBlank() || spk.size < 65) throw Exception("session-token sin token/spk")
        val pubKeyBytes = b64uDecode(P256_SPKI_B64) + spk.take(65)
        val serverPub = KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(pubKeyBytes))
        val shared = KeyAgreement.getInstance("ECDH").apply {
            init(kp.private)
            doPhase(serverPub, true)
        }.generateSecret()
        val sessKey = hkdf(shared, sn, SESSION_INFO.toByteArray(Charsets.UTF_8))
        val exp = j.optLong("exp") * 1000L
        val expiresAt = if (exp > System.currentTimeMillis()) exp else System.currentTimeMillis() + 90_000L
        Log.d(TAG, "session-token OK confToken=${token.take(8)}... exp=${(expiresAt - System.currentTimeMillis()) / 1000}s")
        return SecureSession(cid, token, sessKey, expiresAt).also { secureSession = it }
    }

    private fun invalidateSession() {
        synchronized(sessionLock) {
            secureSession = null
            cachedTicket = null
        }
    }

    private suspend fun ensureTicket(returnTo: String): String? {
        val now = System.currentTimeMillis()
        cachedTicket?.takeIf { now - cachedTicketAt < 90_000L }?.let { return it }
        var acquired: String? = null
        synchronized(turnstileLock) {
            cachedTicket?.takeIf { System.currentTimeMillis() - cachedTicketAt < 90_000L }?.let { acquired = it }
        }
        if (acquired != null) return acquired

        if (watchCookie == null || now - watchCookieAt >= 30 * 60_000L) {
            val prefs = runCatching {
                pluginContext?.getSharedPreferences("zenkai_prefs", Context.MODE_PRIVATE)
            }.getOrNull()
            val saved = prefs?.getString("watch_cookie", null)
            val savedAt = prefs?.getLong("watch_cookie_at", 0L) ?: 0L
            if (!saved.isNullOrBlank() && now - savedAt < 30 * 60_000L) {
                watchCookie = saved
                watchCookieAt = savedAt
                Log.d(TAG, "zenkai_watch_access recuperada de disco len=${saved.length}")
            }
        }
        val cookie = watchCookie?.takeIf { now - watchCookieAt < 30 * 60_000L }
        if (cookie != null) {
            val html = fetchWatchHtml(returnTo, cookie)
            val t = extractTicket(html)
            if (t != null) {
                cachedTicket = t
                cachedTicketAt = System.currentTimeMillis()
                Log.d(TAG, "ticket por cookie watch_access (sin Turnstile) len=${t.length}")
                return t
            }
            Log.d(TAG, "cookie watch_access vencida o rechazada, abriendo Turnstile")
            watchCookie = null
        }

        val ctx = pluginContext ?: run {
            Log.w(TAG, "sin pluginContext para Turnstile")
            return null
        }
        val activity = ctx as? Activity ?: run {
            Log.w(TAG, "pluginContext no es Activity")
            return null
        }
        val url = "$mainUrl/watch/verify?returnTo=${Uri.encode(returnTo)}"
        Log.d(TAG, "Turnstile WebView -> $returnTo")
        acquired = solveTurnstile(activity, url)
        if (acquired != null) {
            cachedTicket = acquired
            cachedTicketAt = System.currentTimeMillis()
            Log.d(TAG, "Turnstile OK ticketLen=${acquired.length}")
        } else {
            Log.w(TAG, "Turnstile no devolvió ticket")
        }
        return acquired
    }

    private suspend fun fetchWatchHtml(returnTo: String, cookie: String): String {
        return try {
            val h = browserHeaders + mapOf(
                "Sec-Fetch-Dest" to "document",
                "Sec-Fetch-Mode" to "navigate",
                "Sec-Fetch-Site" to "same-origin",
                "Cookie" to cookie,
            )
            val resp = app.get("$mainUrl$returnTo", headers = h, timeout = 30L)
            Log.d(TAG, "watch HTTP ${resp.code} len=${resp.text.length} verify=${resp.text.contains("Verificando acceso")}")
            resp.text
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "watch HTTP fallo: ${e.message}")
            ""
        }
    }

    private fun saveWatchCookie() {
        val raw = runCatching { CookieManager.getInstance().getCookie("$mainUrl/") }.getOrNull() ?: return
        val value = Regex("(?:^|;\\s*)zenkai_watch_access=([^;]+)").find(raw)?.groupValues?.get(1)
        if (!value.isNullOrBlank()) {
            val cookie = "zenkai_watch_access=$value"
            val now = System.currentTimeMillis()
            watchCookie = cookie
            watchCookieAt = now
            runCatching {
                pluginContext?.getSharedPreferences("zenkai_prefs", Context.MODE_PRIVATE)
                    ?.edit()?.putString("watch_cookie", cookie)?.putLong("watch_cookie_at", now)?.apply()
            }
            Log.d(TAG, "zenkai_watch_access guardada len=${value.length}")
        }
    }

    private suspend fun solveTurnstile(activity: Activity, url: String): String? {
        return withContext(Dispatchers.Main) {
            val deferred = CompletableDeferred<String?>()
            val holder = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(0xFF0B0B0F.toInt())
            }
            val wv = WebView(activity).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.javaScriptCanOpenWindowsAutomatically = true
                settings.setSupportMultipleWindows(false)
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true

                setBackgroundColor(0xFF0B0B0F.toInt())
            }

            runCatching {
                CookieManager.getInstance().apply {
                    setAcceptCookie(true)
                    setAcceptThirdPartyCookies(wv, true)
                }
            }
            val seenSubHosts = HashSet<String>()
            var lastFinishedUrl = ""
            var lastFinishedAt = 0L
            wv.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(msg: android.webkit.ConsoleMessage?): Boolean {
                    runCatching {
                        Log.d(TAG, "WV console ${msg?.messageLevel()} ${msg?.message()?.take(160)}")
                    }
                    return true
                }
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (newProgress == 25 || newProgress == 50 || newProgress == 75 || newProgress == 100) {
                        Log.d(TAG, "WV progress $newProgress url=${view?.url?.take(100)}")
                    }
                }
            }
            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, pageUrl: String?) {
                    super.onPageFinished(view, pageUrl)
                    val now = System.currentTimeMillis()
                    val u = pageUrl.orEmpty()
                    Log.d(TAG, "WV page finished url=${u.take(110)} prevMs=${if (u == lastFinishedUrl) now - lastFinishedAt else -1}")
                    if (u == lastFinishedUrl && now - lastFinishedAt < 600L) {
                        Log.w(TAG, "WV bucle re-challenge detectado (${now - lastFinishedAt}ms), abortando")
                        if (deferred.isActive) deferred.complete(null)
                    }
                    lastFinishedUrl = u
                    lastFinishedAt = now
                }

                override fun onReceivedError(
                    view: WebView?, request: android.webkit.WebResourceRequest?, error: android.webkit.WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    Log.w(TAG, "WV resource error code=${error?.errorCode} desc=${error?.description} url=${request?.url.toString().take(140)}")
                }

                override fun onReceivedHttpError(
                    view: WebView?, request: android.webkit.WebResourceRequest?, response: android.webkit.WebResourceResponse?
                ) {
                    super.onReceivedHttpError(view, request, response)
                    Log.w(TAG, "WV http error ${response?.statusCode} url=${request?.url.toString().take(140)}")
                }

                override fun shouldInterceptRequest(
                    view: WebView?, request: android.webkit.WebResourceRequest?
                ): android.webkit.WebResourceResponse? {
                    val host = runCatching { request?.url?.host }.getOrNull()
                    if (host != null && (host.contains("cloudflare") || host.contains("zenkai")) && seenSubHosts.add(host)) {
                        Log.d(TAG, "WV subresource host=$host path=${request?.url?.path?.take(90)}")
                    }
                    return super.shouldInterceptRequest(view, request)
                }
            }
            val label = android.widget.TextView(activity).apply {
                text = "Verificación de Zenkai: tocá el recuadro si aparece"
                setTextColor(0xFFE0E0E0.toInt())
                setPadding(24, 20, 24, 12)
                textSize = 13f
            }
            holder.addView(label)
            holder.addView(wv, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ))
            val loader = ProgressBar(activity)
            holder.addView(loader, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = android.view.Gravity.CENTER })
            val dialog = AlertDialog.Builder(activity)
                .setTitle("Verificación de Zenkai")
                .setView(holder)
                .setCancelable(false)
                .create()
            dialog.show()
            wv.requestFocus()
            runCatching { wv.loadUrl(url) }

            val diagJs = """JSON.stringify({len:document.documentElement.outerHTML.length,
                ticket:(document.documentElement.outerHTML.match(/playerTicket[^a-zA-Z0-9_-]{0,12}(ey[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+)/)||[])[1]||'',
                widget:!!document.querySelector('input[name="cf-turnstile-response"]'),
                frames:[...document.querySelectorAll('iframe')].map(f=>f.src.slice(0,110)),
                txt:(document.body?document.body.innerText:'').slice(0,140)})"""
            val poller = CoroutineScope(Dispatchers.Main).launch {
                var ticks = 0
                while (deferred.isActive && ticks < 22) {
                    delay(2000L)
                    ticks++
                    if (ticks <= 3 || ticks % 3 == 0) Log.d(TAG, "WV poll tick=$ticks")
                    runCatching {
                        wv.evaluateJavascript(diagJs) { raw ->
                            if (raw.isNullOrBlank() || raw == "null") {
                                Log.d(TAG, "WV diag tick=$ticks sin respuesta JS")
                                return@evaluateJavascript
                            }
                            val d = runCatching { JSONObject(raw) }.getOrNull() ?: return@evaluateJavascript
                            val t = d.optString("ticket")
                            if (t.isNotBlank()) {
                                saveWatchCookie()
                                if (deferred.isActive) deferred.complete(t)
                            } else if (ticks <= 3 || ticks % 3 == 0) {
                                Log.d(TAG, "WV diag len=${d.optInt("len")} widget=${d.optBoolean("widget")} frames=${d.optJSONArray("frames")} txt=${d.optString("txt").replace("\n", " ")}")
                            }
                        }
                    }
                }
            }
            val result = withTimeoutOrNull(45_000L) { deferred.await() }
            poller.cancel()
            runCatching { dialog.dismiss() }
            runCatching {
                wv.stopLoading()
                wv.destroy()
            }
            if (result == null) Log.w(TAG, "Turnstile timeout sin ticket (ver WV diag)")
            result
        }
    }

    private fun extractTicket(html: String): String? {
        val norm = html.replace("\\\"", "\"")
        return Regex("\"playerTicket\"\\s*:\\s*\"([^\"]+)\"").find(norm)?.groupValues?.get(1)
    }

    // ------------------------------------------------------------------
    // Crypto: ECDH P-256 + HKDF-SHA256 + AES-256-GCM (+ gzip v3)
    // ------------------------------------------------------------------

    private fun padded32(v: ByteArray): ByteArray = when {
        v.size > 32 -> v.copyOfRange(v.size - 32, v.size)
        v.size < 32 -> ByteArray(32 - v.size) + v
        else -> v
    }

    private fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        val prk = hmacSha256(salt, ikm)
        val out = ByteArrayOutputStream()
        var t = ByteArray(0)
        var counter = 1
        while (out.size() < length) {
            t = hmacSha256(prk, t + info + byteArrayOf(counter.toByte()))
            out.write(t)
            counter++
        }
        return out.toByteArray().copyOfRange(0, length)
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun decryptEnvelope(d: String, sessionKey: ByteArray, aad: ByteArray, version: Int): String {
        val raw = b64uDecode(d)
        if (raw.size <= 44) throw Exception("envelope demasiado corto")
        val salt = raw.copyOfRange(0, 16)
        val iv = raw.copyOfRange(16, 28)
        val ct = raw.copyOfRange(28, raw.size)
        val key = hkdf(sessionKey, salt, aad)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad)
        var pt = cipher.doFinal(ct)
        if (version == 3) {
            GZIPInputStream(ByteArrayInputStream(pt)).use { gz ->
                pt = gz.readBytes()
            }
        }
        return String(pt, Charsets.UTF_8)
    }

    private fun b64u(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun b64uDecode(s: String): ByteArray =
        Base64.decode(s.replace('-', '+').replace('_', '/'), Base64.DEFAULT)

    // ------------------------------------------------------------------
    // Interceptor de video: master/variantes/segmentos HLS y ASS
    // ------------------------------------------------------------------

    private fun playerLinkHeaders(url: String): Map<String, String> = when {
        url.contains("zilla-networks.com") -> zillaHeaders
        else -> mapOf(
            "User-Agent" to PLAYER_UA,
            "Accept" to "*/*",
            "Origin" to mainUrl,
            "Referer" to "$mainUrl/",
        )
    }

    override fun getVideoInterceptor(extractorLink: ExtractorLink): Interceptor {
        return Interceptor { chain ->
            val request = chain.request()
            val host = request.url.host.lowercase()
            val extra = when {
                host.contains("zilla-networks.com") -> zillaHeaders
                host.contains("zd") && host.contains("cloud") -> mapOf(
                    "User-Agent" to PLAYER_UA,
                    "Accept" to "*/*",
                    "Origin" to mainUrl,
                    "Referer" to "$mainUrl/",
                )
                host.contains("zenkai.live") -> mapOf(
                    "User-Agent" to PLAYER_UA,
                    "Accept" to "*/*",
                    "Origin" to mainUrl,
                    "Referer" to "$mainUrl/",
                )
                else -> emptyMap()
            }
            val builder = request.newBuilder()
            for ((k, v) in extra) builder.header(k, v)
            chain.proceed(builder.build())
        }
    }
}
