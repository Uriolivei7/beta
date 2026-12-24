package com.example

import android.content.Context
import android.util.Base64
import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class NekowatchProvider : MainAPI() {
    companion object {
        private const val MAIN_URL = "https://nekowatch.xyz"
        private const val FLIX_BASE = "https://flixcloud.cc"
        private const val FLIX_REFERER = "https://flixcloud.cc/"

        private const val STRM_ORIGIN = "https://strm.cx"
        private const val STRM_REFERER = "https://strm.cx/"
        private val strmHeaders = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36",
            "Accept" to "*/*",
            "Origin" to STRM_ORIGIN,
            "Referer" to STRM_REFERER,
        )
        private val subCache = ConcurrentHashMap<Int, String>()
        private val subCounter = java.util.concurrent.atomic.AtomicInteger(0)
        private val metaCache = ConcurrentHashMap<Int, JSONObject>()
        @Volatile private var homeMetaLoaded = false

        private fun decodeDecimalPlaylist(text: String): String? {
            val t = text.trim()
            if (!Regex("""^\d+(,\d+)+$""").matches(t)) return null
            return try {
                val bytes = ByteArray(t.count { it == ',' } + 1)
                var n = 0
                for (part in t.split(',')) {
                    val v = part.toIntOrNull() ?: return null
                    if (v !in 0..255) return null
                    bytes[n++] = v.toByte()
                }
                String(bytes, 0, n, Charsets.UTF_8).takeIf { it.startsWith("#EXTM3U") }
            } catch (_: Exception) {
                null
            }
        }

        private val browserHeaders = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36",
            "Accept-Language" to "es-ES,es;q=0.9,en;q=0.8",
            "Sec-Fetch-Dest" to "iframe",
            "Sec-Fetch-Mode" to "navigate",
            "Sec-Fetch-Site" to "cross-site",
        )

        private fun sha256Hex(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        private fun pbkdf2Sha256(password: ByteArray, salt: ByteArray, iterations: Int, dkLen: Int): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(password, "HmacSHA256"))
            val blocks = (dkLen + 31) / 32
            val out = ByteArray(blocks * 32)
            var offset = 0
            for (block in 1..blocks) {
                mac.update(salt)
                val intBlock = byteArrayOf(
                    (block ushr 24).toByte(), (block ushr 16).toByte(),
                    (block ushr 8).toByte(), block.toByte()
                )
                var u = mac.doFinal(intBlock)
                val t = u.copyOf()
                for (i in 2..iterations) {
                    u = mac.doFinal(u)
                    for (j in t.indices) t[j] = (t[j].toInt() xor u[j].toInt()).toByte()
                }
                System.arraycopy(t, 0, out, offset, 32)
                offset += 32
            }
            return out.copyOf(dkLen)
        }

        private fun b64decode(s: String): ByteArray =
            Base64.decode(s.trim(), Base64.DEFAULT)

        class MiniWasm(data: ByteArray) {
            val mem = ByteArray(65536)
            private var global0 = 0
            private val funcs = mutableListOf<Triple<Int, Int, ByteArray>>()
            private val endsList = mutableListOf<Map<Int, Int>>()
            private val exports = HashMap<String, Int>()

            private fun lebU(buf: ByteArray, p: Int): Pair<Int, Int> {
                var result = 0
                var shift = 0
                var pos = p
                while (true) {
                    val b = buf[pos].toInt() and 0xFF
                    pos++
                    result = result or ((b and 0x7F) shl shift)
                    if (b and 0x80 == 0) break
                    shift += 7
                }
                return result to pos
            }

            private fun lebS(buf: ByteArray, p: Int): Pair<Int, Int> {
                var result = 0
                var shift = 0
                var pos = p
                while (true) {
                    val b = buf[pos].toInt() and 0xFF
                    pos++
                    result = result or ((b and 0x7F) shl shift)
                    shift += 7
                    if (b and 0x80 == 0) {
                        if (shift < 64 && b and 0x40 != 0) result -= (1 shl shift)
                        break
                    }
                }
                return result to pos
            }

            init {
                var pos = 8
                while (pos < data.size) {
                    val secId = data[pos].toInt() and 0xFF
                    pos++
                    val (size, np) = lebU(data, pos)
                    pos = np
                    val bodyEnd = minOf(pos + size, data.size)
                    when (secId) {
                        7 -> {
                            var p = pos
                            val (cnt, p1) = lebU(data, p); p = p1
                            repeat(cnt) {
                                val (nl, pa) = lebU(data, p); p = pa
                                val name = String(data, p, nl, Charsets.UTF_8); p += nl
                                val kind = data[p].toInt() and 0xFF; p += 1
                                val (idx, pb) = lebU(data, p); p = pb
                                if (kind == 0) exports[name] = idx
                            }
                        }
                        11 -> {
                            var p = pos
                            val (cnt, p1) = lebU(data, p); p = p1
                            repeat(cnt) {
                                val (_, pf) = lebU(data, p); p = pf
                                require(data[p].toInt() == 0x41) { "data offset expr" }
                                p += 1
                                val (off, po) = lebS(data, p); p = po
                                require(data[p].toInt() == 0x0b) { "offset end" }
                                p += 1
                                val (dsz, pd) = lebU(data, p); p = pd
                                System.arraycopy(data, p, mem, off, dsz)
                                p += dsz
                            }
                        }
                        10 -> {
                            var p = pos
                            val (cnt, p1) = lebU(data, p); p = p1
                            repeat(cnt) {
                                val (bs, pa) = lebU(data, p); p = pa
                                val fb = data.copyOfRange(p, p + bs); p += bs
                                var fp = 0
                                val (ng, pb) = lebU(fb, fp); fp = pb
                                var totalLocals = 0
                                repeat(ng) {
                                    val (c, pc1) = lebU(fb, fp); fp = pc1
                                    fp += 1
                                    totalLocals += c
                                }

                                val ends = HashMap<Int, Int>()
                                val stack = ArrayList<Int>()
                                var q = fp
                                while (q < fb.size) {
                                    val op = fb[q].toInt() and 0xFF
                                    q++
                                    when (op) {
                                        0x02, 0x03, 0x04 -> { q++; stack.add(q - 1) }
                                        0x05 -> {}
                                        0x0b -> {
                                            if (stack.isNotEmpty()) ends[stack.removeAt(stack.size - 1)] = q
                                            else break
                                        }
                                        0x0c, 0x0d, 0x10 -> { val (_, q1) = lebU(fb, q); q = q1 }
                                        0x11 -> { val (_, q1) = lebU(fb, q); q = q1; val (_, q2) = lebU(fb, q); q = q2 }
                                        0x20, 0x21, 0x22, 0x23, 0x24 -> { val (_, q1) = lebU(fb, q); q = q1 }
                                        0x41 -> { val (_, q1) = lebS(fb, q); q = q1 }
                                        in 0x28..0x3e -> { val (_, q1) = lebU(fb, q); q = q1; val (_, q2) = lebU(fb, q); q = q2 }
                                    }
                                }
                                funcs.add(Triple(totalLocals, fp, fb))
                                endsList.add(ends)
                            }
                        }
                    }
                    pos += size
                }
            }

            fun call(name: String, args: IntArray): List<Int> {
                val idx = exports[name] ?: throw Exception("funcion $name no exportada")
                val (nlocals, start, code) = funcs[idx]
                val ends = endsList[idx]
                val loc = IntArray(args.size + nlocals)
                System.arraycopy(args, 0, loc, 0, args.size)
                val stack = ArrayList<Int>()
                val labels = ArrayList<Triple<Boolean, Int, Int>>()
                var pc = start

                while (true) {
                    val op = code[pc].toInt() and 0xFF
                    pc++
                    when (op) {
                        0x20 -> { val (v, np) = lebU(code, pc); pc = np; stack.add(loc[v]) }
                        0x21 -> { val (v, np) = lebU(code, pc); pc = np; loc[v] = stack.removeAt(stack.size - 1) }
                        0x22 -> { val (v, np) = lebU(code, pc); pc = np; loc[v] = stack[stack.size - 1] }
                        0x23 -> { val (_, np) = lebU(code, pc); pc = np; stack.add(global0) }
                        0x24 -> { val (_, np) = lebU(code, pc); pc = np; global0 = stack.removeAt(stack.size - 1) }
                        0x41 -> { val (v, np) = lebS(code, pc); pc = np; stack.add(v) }
                        0x2d -> {
                            var np = pc
                            val (_, na) = lebU(code, np); np = na
                            val (_, nb) = lebU(code, np); pc = nb
                            val addr = stack.removeAt(stack.size - 1) and 0xFFFFFFFF.toInt()
                            stack.add(mem[addr].toInt() and 0xFF)
                        }
                        0x3a -> {
                            var np = pc
                            val (_, na) = lebU(code, np); np = na
                            val (_, nb) = lebU(code, np); pc = nb
                            val value = stack.removeAt(stack.size - 1) and 0xFF
                            val addr = stack.removeAt(stack.size - 1) and 0xFFFFFFFF.toInt()
                            mem[addr] = value.toByte()
                        }
                        0x6a -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(a + b) }
                        0x6b -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(a - b) }
                        0x6c -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(a * b) }
                        0x71 -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(a and b) }
                        0x72 -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(a or b) }
                        0x73 -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(a xor b) }
                        0x74 -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(a shl (b and 31)) }
                        0x75 -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(a shr (b and 31)) }
                        0x76 -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(a ushr (b and 31)) }
                        0x77 -> { // rotl
                            val b = stack.removeAt(stack.size - 1) and 31
                            val a = stack.removeAt(stack.size - 1)
                            stack.add(if (b == 0) a else (a shl b) or (a ushr (32 - b)))
                        }
                        0x78 -> {
                            val b = stack.removeAt(stack.size - 1) and 31
                            val a = stack.removeAt(stack.size - 1)
                            stack.add(if (b == 0) a else (a ushr b) or (a shl (32 - b)))
                        }
                        0x45 -> stack.add(if (stack.removeAt(stack.size - 1) == 0) 1 else 0)
                        0x46 -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(if (a == b) 1 else 0) }
                        0x47 -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(if (a != b) 1 else 0) }
                        0x4e -> { val b = stack.removeAt(stack.size - 1); val a = stack.removeAt(stack.size - 1); stack.add(if (a >= b) 1 else 0) }
                        0x4f -> {
                            val b = stack.removeAt(stack.size - 1).toLong() and 0xFFFFFFFFL
                            val a = stack.removeAt(stack.size - 1).toLong() and 0xFFFFFFFFL
                            stack.add(if (a >= b) 1 else 0)
                        }
                        0x02, 0x03, 0x04 -> {
                            val hdr = pc - 1
                            val btIdx = pc
                            pc++
                            labels.add(Triple(op == 0x03, hdr, ends[btIdx] ?: -1))
                        }
                        0x0b -> {
                            if (labels.isNotEmpty()) labels.removeAt(labels.size - 1) else return stack
                        }
                        0x0c -> {
                            val (d, np) = lebU(code, pc); pc = np
                            val target = labels[labels.size - 1 - d]
                            for (k in labels.size - 1 downTo labels.size - 1 - d) labels.removeAt(k)
                            if (target.first) pc = target.second
                            else pc = target.third
                        }
                        0x0d -> {
                            val (d, np) = lebU(code, pc); pc = np
                            val cond = stack.removeAt(stack.size - 1)
                            if (cond != 0) {
                                val target = labels[labels.size - 1 - d]
                                for (k in labels.size - 1 downTo labels.size - 1 - d) labels.removeAt(k)
                                if (target.first) pc = target.second
                                else pc = target.third
                            }
                        }
                        0x00 -> throw Exception("wasm unreachable")
                        else -> throw Exception("wasm opcode no soportado 0x${op.toString(16)}")
                    }
                }
            }
        }
    }

    override var mainUrl = MAIN_URL
    override var name = "NekoWatch"
    override var lang = "en"
    override val hasMainPage = true
    override val hasChromecastSupport = true
    override val hasDownloadSupport = true
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie)

    override val mainPage = mainPageOf("/" to "Inicio")

    private val nwHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/146.0.0.0 Safari/537.36",
        "Accept" to "application/json",
        "X-Requested-With" to "NekoWatch",
        "Origin" to "https://nekowatch.xyz",
        "Referer" to "https://nekowatch.xyz/"
    )

    private fun artUrl(path: String?): String? {
        if (path.isNullOrBlank()) return null
        return if (path.startsWith("http")) path else "$mainUrl$path"
    }

    private fun nwItemToCard(o: JSONObject): SearchResponse? {
        val id = o.optInt("id", 0).takeIf { it > 0 } ?: return null
        val title = o.optString("title").trim().takeIf { it.isNotBlank() } ?: return null
        metaCache[id] = o
        val poster = artUrl(o.optString("posterUrl").ifBlank { o.optString("coverImage") })
        val year = o.optInt("seasonYear", 0).takeIf { it > 0 }
        val score = o.optInt("averageScore", 0).takeIf { it > 0 }
        val isMovie = o.optString("format").equals("MOVIE", ignoreCase = true)
        return newAnimeSearchResponse(title, "$mainUrl/anime/$id",
            if (isMovie) TvType.AnimeMovie else TvType.Anime) {
            this.posterUrl = poster
            if (year != null) this.year = year
            if (score != null) this.score = Score.from10(score / 10.0)
        }
    }

    private fun addRail(
        rows: MutableList<HomePageList>,
        label: String,
        arr: JSONArray?,
        seen: MutableSet<String>
    ) {
        if (arr == null) return
        val items = mutableListOf<SearchResponse>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val card = nwItemToCard(o) ?: continue
            if (seen.add(card.url)) items.add(card)
        }
        if (items.isNotEmpty()) rows.add(HomePageList(label, items))
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        if (page > 1) return null
        return try {
            val resp = app.get("$mainUrl/api/home?v=2", headers = nwHeaders, timeout = 30L)
            val json = JSONObject(resp.text)
            Log.d("NekoWatch", "getMainPage code=${resp.code} len=${resp.text.length}")
            val rows = mutableListOf<HomePageList>()
            val seen = mutableSetOf<String>()
            val labels = linkedMapOf(
                "hero" to "Destacados",
                "featured" to "Destacados de la semana",
                "top10" to "Top 10",
                "trending" to "Tendencias",
                "popular" to "Populares",
                "airing" to "En emisión",
                "topRated" to "Mejor valorados",
                "seasonal" to "De temporada",
                "recentlyUpdated" to "Actualizados recientemente"
            )
            for ((key, label) in labels) {
                addRail(rows, label, json.optJSONArray(key), seen)
            }
            val rails = json.optJSONObject("rankedRails")
            if (rails != null) {
                for (k in rails.keys()) {
                    val sub = rails.optJSONObject(k) ?: continue
                    val name = when (k) {
                        "anime" -> "Ranks Anime"
                        "movie" -> "Ranks Películas"
                        else -> "Ranks ${k.replaceFirstChar { it.uppercaseChar() }}"
                    }
                    addRail(rows, name, sub.optJSONArray("items"), seen)
                }
            }
            if (rows.isEmpty()) {
                Log.w("NekoWatch", "getMainPage sin filas (code=${resp.code})")
                return null
            }
            Log.d("NekoWatch", "getMainPage -> ${rows.size} filas, ${seen.size} títulos")
            newHomePageResponse(rows, hasNext = false)
        } catch (e: Exception) {
            Log.e("NekoWatch", "getMainPage fallo: ${e.message}")
            null
        }
    }

    override suspend fun search(query: String): List<SearchResponse>? {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val results = mutableListOf<SearchResponse>()
        try {
            val url = "$mainUrl/api/anime/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}"
            val resp = app.get(url, headers = nwHeaders, timeout = 25L)
            if (resp.code in 200..299) {
                val arr = JSONObject(resp.text).optJSONArray("items")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        nwItemToCard(o)?.let { results.add(it) }
                    }
                }
            }
            Log.d("NekoWatch", "search '$q' -> API ${results.size}")
        } catch (e: Exception) {
            Log.w("NekoWatch", "search '$q' API fallo: ${e.message}")
        }
        if (results.isEmpty()) {
            try {
                val url = "$mainUrl/.well-known/search?q=${java.net.URLEncoder.encode(q, "UTF-8")}"
                val text = app.get(url, headers = nwHeaders, timeout = 25L).text
                val seen = mutableSetOf<String>()
                for (m in Regex("""\{"@context":"https://schema\.org"[^}]*\}""").findAll(text)) {
                    val o = JSONObject(m.value)
                    val id = Regex("""/anime/(\d+)""").find(o.optString("url"))?.groupValues?.get(1)
                        ?.toIntOrNull() ?: continue
                    val title = o.optString("name").trim().takeIf { it.isNotBlank() } ?: continue
                    if (!seen.add("$mainUrl/anime/$id")) continue
                    val img = o.optJSONArray("image")?.optString(0)
                    results.add(newAnimeSearchResponse(title, "$mainUrl/anime/$id", TvType.Anime) {
                        this.posterUrl = artUrl(img)
                    })
                }
                Log.d("NekoWatch", "search '$q' -> well-known ${results.size}")
            } catch (e: Exception) {
                Log.w("NekoWatch", "search '$q' well-known fallo: ${e.message}")
            }
        }
        return results.distinctBy { it.url }
    }

    private fun normalizeAniList(o: JSONObject): JSONObject {
        val t = o.optJSONObject("title")
        val cover = o.optJSONObject("coverImage")
        val title = listOf("english", "romaji", "native")
            .mapNotNull { t?.optString(it)?.trim()?.takeIf { s -> s.isNotBlank() } }
            .firstOrNull() ?: ""
        return JSONObject().apply {
            put("title", title)
            put("posterUrl", cover?.optString("extraLarge")?.takeIf { it.isNotBlank() }
                ?: cover?.optString("large") ?: "")
            put("bannerImage", o.optString("bannerImage"))
            put("description", o.optString("description"))
            put("averageScore", o.optInt("averageScore", 0))
            put("seasonYear", o.optInt("seasonYear", 0))
            put("genres", o.optJSONArray("genres") ?: JSONArray())
            put("status", o.optString("status"))
        }
    }

    private suspend fun loadHomeMeta() {
        if (homeMetaLoaded) return
        homeMetaLoaded = true
        try {
            val json = JSONObject(app.get("$mainUrl/api/home?v=2", headers = nwHeaders, timeout = 25L).text)
            fun store(arr: JSONArray?) {
                if (arr == null) return
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optInt("id", 0)
                    if (id <= 0) continue
                    val prev = metaCache[id]
                    if (prev == null) {
                        metaCache[id] = o
                    } else {
                        val merged = JSONObject(prev.toString())
                        for (k in listOf("bannerImage", "description", "posterUrl", "coverImage")) {
                            val v = o.optString(k)
                            if (v.isNotBlank() && merged.optString(k).isBlank()) merged.put(k, v)
                        }
                        for (k in listOf("averageScore", "seasonYear")) {
                            val v = o.optInt(k, 0)
                            if (v > 0 && merged.optInt(k, 0) <= 0) merged.put(k, v)
                        }
                        val g = o.optJSONArray("genres")
                        if (g != null && g.length() > 0 && (merged.optJSONArray("genres")?.length() ?: 0) == 0) {
                            merged.put("genres", g)
                        }
                        metaCache[id] = merged
                    }
                }
            }
            for (k in json.keys()) store(json.optJSONArray(k))
            val rails = json.optJSONObject("rankedRails")
            if (rails != null) for (k in rails.keys()) store(rails.optJSONObject(k)?.optJSONArray("items"))
            Log.d("NekoWatch", "loadHomeMeta -> ${metaCache.size} metadatos")
        } catch (e: Exception) {
            Log.w("NekoWatch", "loadHomeMeta fallo: ${e.message}")
        }
    }

    private suspend fun fetchAniListMeta(id: Int): JSONObject? {
        return try {
            val body = """{"query":"query (\$id: Int) { Media(id: \$id, type: ANIME) { id title { english romaji native } description(asHtml: false) coverImage { extraLarge large } bannerImage averageScore seasonYear status genres format } }","variables":{"id":$id}}"""
            val resp = app.post(
                "https://graphql.anilist.co",
                headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
                requestBody = body.toRequestBody("application/json".toMediaTypeOrNull()),
                timeout = 20L
            )
            val media = JSONObject(resp.text).optJSONObject("data")?.optJSONObject("Media") ?: return null
            normalizeAniList(media)
        } catch (e: Exception) {
            Log.w("NekoWatch", "AniList meta $id fallo: ${e.message}")
            null
        }
    }

    private fun hasPlot(meta: JSONObject?): Boolean =
        !meta?.optString("description").isNullOrBlank()

    private fun mergeMeta(base: JSONObject?, extra: JSONObject): JSONObject {
        val out = if (base != null) JSONObject(base.toString()) else JSONObject()
        for (k in extra.keys()) {
            val v = extra.opt(k)
            val cur = out.opt(k)
            val empty = cur == null || cur == JSONObject.NULL ||
                (cur is String && cur.isBlank()) ||
                (cur is JSONArray && cur.length() == 0)
            val useful = v != null && v != JSONObject.NULL &&
                !(v is String && v.isBlank()) &&
                !(v is JSONArray && v.length() == 0)
            if (empty && useful) out.put(k, v)
        }
        return out
    }

    private suspend fun fetchWellKnownMeta(id: Int, title: String): JSONObject? {
        return try {
            val url = "$mainUrl/.well-known/search?q=${java.net.URLEncoder.encode(title, "UTF-8")}"
            val text = app.get(url, headers = nwHeaders, timeout = 15L).text
            val blocks = Regex("""```json\s*(\{[\s\S]*?\})\s*```""").findAll(text)
                .map { it.groupValues[1] }.toList()
            for (b in blocks) {
                val o = try { JSONObject(b) } catch (_: Exception) { continue }
                if (o.optString("url").endsWith("/anime/$id")) {
                    val desc = o.optString("description").trim()
                    if (desc.isNotBlank()) return JSONObject().put("description", desc)
                }
            }
            null
        } catch (e: Exception) {
            Log.w("NekoWatch", "well-known meta $id fallo: ${e.message}")
            null
        }
    }

    override suspend fun load(url: String): LoadResponse? {
        val id = Regex("""/anime/(\d+)""").find(url)?.groupValues?.get(1)?.toIntOrNull()
            ?: url.toIntOrNull()
            ?: return null

        val epsUrl = "$mainUrl/api/anime/episodes/lunarx/$id?map=true"
        val epsJson = try {
            JSONObject(app.get(epsUrl, headers = nwHeaders, timeout = 30L).text)
        } catch (e: Exception) {
            Log.e("NekoWatch", "load episodios $id fallo: ${e.message}")
            return null
        }
        val episodes = mutableListOf<Episode>()
        val epGroups = epsJson.optJSONObject("lunarx")?.optJSONObject("episodes")
        val seen = mutableSetOf<Int>()
        for (audio in listOf("sub", "dub")) {
            val arr = epGroups?.optJSONArray(audio) ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val num = o.optInt("number", 0).takeIf { it > 0 } ?: continue
                val epId = o.optString("id").trim()
                if (epId.isBlank() || !seen.add(num)) continue
                val data = JSONObject().apply {
                    put("aid", id)
                    put("n", num)
                    put("e", epId)
                    put("audio", audio)
                }.toString()
                val rawTitle = o.optString("title").trim()
                val cleanTitle = rawTitle.replace(Regex("""^\d+[.\-–]\s*"""), "").trim()
                episodes.add(newEpisode(data) {
                    this.name = cleanTitle.ifBlank { "Episodio $num" }
                    this.episode = num
                    this.season = 1
                    this.posterUrl = o.optString("image").takeIf { it.startsWith("http") }
                })
            }
        }
        if (episodes.isEmpty()) {
            Log.w("NekoWatch", "load $id: sin episodios lunarx")
            return null
        }
        episodes.sortBy { it.episode }

        var meta = metaCache[id]
        var metaSrc = "cache"
        if (meta == null || meta.optString("bannerImage").isBlank() || !hasPlot(meta)) {
            loadHomeMeta()
            metaCache[id]?.let { meta = it }
        }
        if (!hasPlot(meta)) {
            val ani = fetchAniListMeta(id)
            if (ani != null) {
                meta = mergeMeta(meta, ani)
                metaSrc = "anilist"
            }
        }
        if (meta == null) {
            val mappings = epsJson.optJSONObject("mappings")
            if (mappings != null) {
                meta = JSONObject().apply { put("title", mappings.optString("title")) }
                metaSrc = "mappings"
            }
        }
        val title = meta?.optString("title")?.trim()?.takeIf { it.isNotBlank() } ?: "Anime $id"
        if (!hasPlot(meta) && !title.startsWith("Anime ")) {
            val wk = fetchWellKnownMeta(id, title)
            if (wk != null) {
                meta = mergeMeta(meta, wk)
                metaSrc = "$metaSrc+wellknown"
            }
        }
        val posterRaw = listOfNotNull(
            meta?.optString("posterUrl"),
            meta?.optString("coverImage"),
            meta?.optJSONObject("coverImage")?.optString("extraLarge"),
            meta?.optJSONObject("coverImage")?.optString("large")
        ).firstOrNull { it.isNotBlank() }
        val poster = artUrl(posterRaw)
        val banner = artUrl(meta?.optString("bannerImage"))
        val genres = meta?.optJSONArray("genres")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.isNotBlank() } }
        } ?: meta?.optString("genres")?.split(Regex("""[,\s]+"""))?.filter { it.isNotBlank() }
        Log.d("NekoWatch", "load $id '$title' [$metaSrc]: ${episodes.size} eps poster=${poster != null} banner=${banner != null} plot=${hasPlot(meta)}")

        return newTvSeriesLoadResponse(title, "$mainUrl/anime/$id", TvType.Anime, episodes) {
            this.posterUrl = poster
            this.backgroundPosterUrl = banner
            this.plot = meta?.optString("description")?.trim()?.takeIf { it.isNotBlank() }
            this.tags = genres?.takeIf { it.isNotEmpty() }
            this.year = meta?.optInt("seasonYear", 0)?.takeIf { it > 0 }
            this.score = meta?.optInt("averageScore", 0)?.takeIf { it > 0 }
                ?.let { Score.from10(it / 10.0) }
            this.showStatus = when (meta?.optString("status")?.uppercase()) {
                "RELEASING" -> ShowStatus.Ongoing
                "FINISHED" -> ShowStatus.Completed
                else -> null
            }
        }
    }

    private data class FlixResolve(val masterUrl: String, val subtitles: List<Pair<String, String>>)

        private val activePks = mutableListOf<ByteArray>()

        private val SEG_XOR_KEY = byteArrayOf(
            0x9d.toByte(), 0x2a.toByte(), 0xf1.toByte(), 0x47,
            0xb3.toByte(), 0x8e.toByte(), 0x5c.toByte(), 0x70.toByte(),
            0xa6.toByte(), 0x19.toByte(), 0xe4.toByte(), 0x3b.toByte(),
            0xd8.toByte(), 0x62.toByte(), 0x0f.toByte(), 0xc5.toByte(),
        )

    private fun extractField(html: String, name: String): String? =
        Regex("\"$name\":\"([^\"]*)\"").find(html)?.groupValues?.get(1)
            ?: Regex("$name:\"([^\"]*)\"").find(html)?.groupValues?.get(1)


    private suspend fun resolveFlix(embedUrl: String): FlixResolve? {

        repeat(3) { attempt ->
            try {
                val html = app.get(embedUrl, headers = browserHeaders).text

                val seed = Regex("""obfuscation_seed:"([^"]+)"""").find(html)?.groupValues?.get(1)
                    ?: return@repeat
                val wPayloadB64 = Regex("""w_payload:"([A-Za-z0-9+/=]+)"""").find(html)?.groupValues?.get(1)
                    ?: return@repeat
                val odBlock = Regex(
                    """obfuscated_crypto_data:\{cd_[0-9a-f]+:\{ad_[0-9a-f]+:\[\{od_[0-9a-f]+:\{(.{50,600}?)\}\}\]""",
                    RegexOption.DOT_MATCHES_ALL
                ).find(html)?.groupValues?.get(1) ?: return@repeat
                val kfB64 = Regex("""kf_[0-9a-f]+:"([^"]+)"""").find(odBlock)?.groupValues?.get(1)
                    ?: return@repeat
                val ivB64 = Regex("""ivf_[0-9a-f]+:"([^"]+)"""").find(odBlock)?.groupValues?.get(1)
                    ?: return@repeat

                var eS = seed
                for (o in 0..2) eS = sha256Hex(eS + o.toString())
                var sS = eS
                for (o in 0..2) sS = sha256Hex(sS + o.toString())
                val tokenField = eS.substring(48) + "_" + eS.substring(56)
                val frag2Field = sS.substring(0, 16) + "_" + sS.substring(16, 24)

                val token = extractField(html, tokenField) ?: return@repeat
                val frag2B64 = extractField(html, frag2Field) ?: return@repeat

                val apiJson = JSONObject(app.get("$FLIX_BASE/api/m3u8/$token", headers = browserHeaders).text)
                val vidKey = sha256Hex(token + "vid").take(10)
                val keyKey = sha256Hex(token + "key").take(10)
                val encUrlB64 = apiJson.optString(vidKey).takeIf { it.isNotEmpty() } ?: return@repeat
                val keyMatB64 = apiJson.optString(keyKey).takeIf { it.isNotEmpty() } ?: return@repeat

                val wasm = MiniWasm(b64decode(wPayloadB64))
                val a = b64decode(kfB64)
                val b = b64decode(frag2B64)
                val c = b64decode(keyMatB64)
                val k = minOf(a.size, b.size, c.size)
                val seedInt = seed.substring(0, 8).toLong(16).toInt()

                System.arraycopy(a, 0, wasm.mem, 1000, a.size)
                System.arraycopy(b, 0, wasm.mem, 1000 + k, b.size)
                System.arraycopy(c, 0, wasm.mem, 1000 + 2 * k, c.size)

                wasm.call("_s", intArrayOf(seedInt))
                wasm.call("_r", intArrayOf(1000, 1000 + k, 1000 + 2 * k, 1000 + 3 * k, k))

                val p = wasm.mem.copyOfRange(1000 + 3 * k, 1000 + 4 * k)

                val pk = ByteArray(32)
                for (i in 0 until 32) {
                    pk[i] = (wasm.mem[2000 + i].toInt() xor wasm.mem[2032 + i].toInt()).toByte()
                }
                synchronized(activePks) {
                    if (activePks.size > 6) activePks.clear()
                    activePks.add(pk)
                }

                val derived = pbkdf2Sha256(p, seed.toByteArray(Charsets.UTF_8), 1000, 32)
                val seedBytes = seed.toByteArray(Charsets.UTF_8)
                val j = ByteArray(32)
                for (i in 0 until 32) {
                    j[i] = (derived[i].toInt() xor seedBytes[i % seedBytes.size].toInt()).toByte()
                }
                val aesKey = MessageDigest.getInstance("SHA-256").digest(j)

                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(b64decode(ivB64)))
                val masterUrl = String(cipher.doFinal(b64decode(encUrlB64)), Charsets.UTF_8).trim()
                if (!masterUrl.startsWith("http")) return@repeat

                val subs = mutableListOf<Pair<String, String>>()
                Regex("""subtitles:\[(.*?)\]""", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)?.let { subArr ->
                    Regex("""\{url:"([^"]+)",language:"([^"]*)",format:"([^"]*)"""").findAll(subArr).forEach { m ->
                        subs.add(m.groupValues[2] to m.groupValues[1])
                    }
                }

                if (attempt > 0) Log.w("NekoWatch", "resolveFlix OK en intento ${attempt + 1}")
                return FlixResolve(masterUrl, subs)
            } catch (e: Exception) {
                Log.e("NekoWatch", "resolveFlix intento fallo: ${e.message}")
            }
        }
        Log.w("NekoWatch", "resolveFlix: 3 intentos fallidos para $embedUrl")
        return null
    }

    private data class StrmResolve(val masterUrl: String, val audios: Int, val subtitles: List<Pair<String, String>>)

    private suspend fun resolveStrmCx(aid: Int, num: Int, audio: String): StrmResolve? {
        return try {
            val watchUrl = "$mainUrl/api/anime/watch/strm-cx/$aid/$audio/strm-cx-$num?embed=1"
            val resp = app.get(
                watchUrl,
                headers = nwHeaders + ("X-Neko-Provider-Purpose" to "manual"),
                timeout = 20L
            )
            if (resp.code !in 200..299) {
                Log.w("NekoWatch", "strm-cx watch HTTP=${resp.code} ep=$num")
                return null
            }
            val arr = JSONObject(resp.text).optJSONArray("streams") ?: return null
            val playerUrl = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("url") }
                .firstOrNull { it.startsWith("https://strm.cx/stream/") } ?: return null
            val html = app.get(playerUrl, headers = strmHeaders, timeout = 20L).text
            val jsonStr = Regex(
                """<script type="application/json" id="strmcx-stream">(.*?)</script>""",
                RegexOption.DOT_MATCHES_ALL
            ).find(html)?.groupValues?.get(1) ?: return null
            val data = JSONObject(jsonStr)
            val src = data.optString("src").trim()
            val masterUrl = src
            val masterText: String? = if (src.startsWith("http")) {
                try {
                    val raw = app.get(src, headers = strmHeaders, timeout = 20L).text
                    decodeDecimalPlaylist(raw) ?: raw.takeIf { it.trimStart().startsWith("#EXTM3U") }
                } catch (e: Exception) {
                    Log.w("NekoWatch", "strm-cx master fetch fallo ep=$num: ${e.message}")
                    null
                }
            } else {
                decodeDecimalPlaylist(src) ?: src.takeIf { it.startsWith("#EXTM3U") }
            }
            if (masterText == null) {
                Log.w("NekoWatch", "strm-cx master no decodificado ep=$num src=${src.take(50)}")
                if (!masterUrl.startsWith("http")) return null
            }
            val tracks = data.optJSONArray("tracks")
            val subs = mutableListOf<Pair<String, String>>()
            if (tracks != null) for (i in 0 until tracks.length()) {
                val tr = tracks.optJSONObject(i) ?: continue
                if (!tr.optString("kind").equals("subtitles", true)) continue
                val u = tr.optString("file").trim()
                if (!u.startsWith("http")) continue
                val label = tr.optString("label").ifBlank { "Sub $i" }
                if (label.contains("Forced", true) || label.contains("SDH", true)) continue
                subs.add(label to u)
            }
            val audios = masterText?.lines()?.count { it.startsWith("#EXT-X-MEDIA:TYPE=AUDIO") } ?: 0
            Log.d("NekoWatch", "strm-cx ep $num ($audio): $audios audios, ${subs.size} subs ASS")
            StrmResolve(masterUrl, audios, subs)
        } catch (e: Exception) {
            Log.w("NekoWatch", "strm-cx ep $num fallo: ${e.message}")
            null
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val obj = try {
            JSONObject(data)
        } catch (_: Exception) {
            Log.e("NekoWatch", "loadLinks data inválido")
            return false
        }
        val aid = obj.optInt("aid", 0)
        val num = obj.optInt("n", 0)
        val audio = obj.optString("audio").ifBlank { "sub" }
        if (aid <= 0 || num <= 0) return false

        val strm = resolveStrmCx(aid, num, audio)
        val flixEmbed = try {
            val epId = "watch/lunarx/$aid/$audio/lunarx-$num"
            val resp = app.get(
                "$mainUrl/api/anime/$epId?embed=1",
                headers = nwHeaders + ("X-Neko-Provider-Purpose" to "manual"),
                timeout = 20L
            )
            if (resp.code in 200..299) {
                val arr = JSONObject(resp.text).optJSONArray("streams")
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("url") }
                    .firstOrNull { it.contains("flixcloud.cc/e/") }
            } else null
        } catch (e: Exception) {
            Log.w("NekoWatch", "lunarx watch ep $num fallo: ${e.message}")
            null
        }
        val flix = flixEmbed?.let { resolveFlix(it) }
        if (strm == null && flix == null) {
            Log.w("NekoWatch", "loadLinks ep $num: ningún proveedor resolvió")
            return false
        }

        var emitted = false
        if (strm != null) {
            val label = if (strm.audios > 0) "NekoWatch [STRM.CX ${strm.audios} audios]" else "NekoWatch [STRM.CX]"
            callback(newExtractorLink(name, label, strm.masterUrl, ExtractorLinkType.M3U8) {
                this.referer = STRM_REFERER
                this.headers = strmHeaders
                this.quality = Qualities.P1080.value
            })
            emitted = true
        }
        if (flix != null) {
            callback(newExtractorLink(name, "NekoWatch [FlixCloud]", flix.masterUrl, ExtractorLinkType.M3U8) {
                this.referer = FLIX_REFERER
                this.headers = browserHeaders + mapOf(
                    "Referer" to FLIX_REFERER,
                    "Origin" to FLIX_BASE,
                    "Accept" to "*/*",
                )
                this.quality = Qualities.P1080.value
            })
            emitted = true
        }

        val seenSubs = mutableSetOf<String>()
        strm?.subtitles?.forEach { (label, assUrl) ->
            if (!seenSubs.add(label.lowercase())) return@forEach
            val key = subCounter.getAndIncrement()
            subCache[key] = assUrl
            subtitleCallback(newSubtitleFile(label, "$mainUrl/__nwsub/$key.ass") {
                this.headers = strmHeaders
            })
        }
        flix?.subtitles?.forEach { (lang, subUrl) ->
            if (!seenSubs.add(lang.lowercase())) return@forEach
            val ext = subUrl.substringAfterLast(".", "").substringBefore("?").uppercase()
                .takeIf { it in listOf("ASS", "SSA", "SRT", "VTT") }
            val subName = if (ext != null) "$lang ($ext)" else lang
            subtitleCallback(newSubtitleFile(subName, subUrl) {
                this.headers = mapOf(
                    "Referer" to FLIX_REFERER,
                    "User-Agent" to (browserHeaders["User-Agent"] ?: "")
                )
            })
        }
        Log.d("NekoWatch", "loadLinks ep $num: strm=${strm != null} flix=${flix != null} subs=${seenSubs.size}")
        return emitted
    }

    // ------------------------------------------------------------------
    // Interceptor: los playlists de flixcloud responden en Base64
    // ------------------------------------------------------------------

    @Suppress("ObjectLiteralToLambda")
    override fun getVideoInterceptor(extractorLink: ExtractorLink): Interceptor? {
        val isStrm = extractorLink.referer?.contains("strm.cx") == true
        return object : Interceptor {
            override fun intercept(chain: Interceptor.Chain): Response {
                val request = chain.request()
                val url = request.url.toString()

                if (url.contains("__nwsub/")) {
                    val key = Regex("""__nwsub/(\d+)\.ass""").find(url)?.groupValues?.get(1)?.toIntOrNull()
                    val ass = key?.let { subCache[it] }
                    if (ass.isNullOrBlank()) {
                        Log.w("NekoWatch", "interceptor ASS $key no cacheado")
                        return chain.proceed(request)
                    }
                    val bodyStr = try {
                        val client = okhttp3.OkHttpClient.Builder()
                            .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                            .build()
                        val req = okhttp3.Request.Builder().url(ass).apply {
                            for ((k, v) in strmHeaders) header(k, v)
                        }.build()
                        client.newCall(req).execute().use { r ->
                            if (r.isSuccessful) r.body?.string().orEmpty() else ""
                        }
                    } catch (e: Exception) {
                        Log.w("NekoWatch", "interceptor ASS fetch fallo: ${e.message}")
                        ""
                    }
                    if (bodyStr.isBlank()) return chain.proceed(request)
                    return Response.Builder()
                        .request(request)
                        .protocol(okhttp3.Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(okhttp3.ResponseBody.create("text/plain; charset=utf-8".toMediaTypeOrNull(), bodyStr))
                        .build()
                }

                if (isStrm) {
                    val newReq = request.newBuilder().apply {
                        for ((k, v) in strmHeaders) header(k, v)
                    }.build()
                    val response = chain.proceed(newReq)
                    return try {
                        if (url.contains(".m3u8")) {
                            val txt = response.peekBody(2L * 1024 * 1024).string()
                            val dec = decodeDecimalPlaylist(txt)
                            if (dec != null) {
                                Log.d("NekoWatch", "interceptor strm master decodificado len=${dec.length}")
                                return response.newBuilder()
                                    .body(okhttp3.ResponseBody.create("application/vnd.apple.mpegurl".toMediaTypeOrNull(), dec))
                                    .removeHeader("Content-Length")
                                    .removeHeader("Content-Encoding")
                                    .build()
                            }
                            return response
                        }
                        if (url.contains(".jpg") || url.contains(".jpeg")) {
                            val bytes = response.body?.bytes() ?: return response
                            if (bytes.isNotEmpty() && bytes[0] == 0x47.toByte()) {
                                return response.newBuilder()
                                    .body(okhttp3.ResponseBody.create("video/MP2T".toMediaTypeOrNull(), bytes))
                                    .removeHeader("Content-Length")
                                    .build()
                            }
                        }
                        response
                    } catch (e: Exception) {
                        Log.w("NekoWatch", "interceptor strm error: ${e.message}")
                        response
                    }
                }

                if (url.contains("slopnet.site")) {
                    val newReq = request.newBuilder()
                        .header("User-Agent", browserHeaders["User-Agent"]!!)
                        .header("Referer", FLIX_REFERER)
                        .build()
                    return chain.proceed(newReq)
                }

                if (url.contains("flixcloud.cc") && url.contains(".m3u8")) {
                    val response = chain.proceed(request)
                    return try {
                    val bodyText = response.peekBody(2L * 1024 * 1024).string()
                    if (bodyText.trimStart().startsWith("#EXTM3U")) return response

                    val clean = bodyText.trim().replace(Regex("[^A-Za-z0-9+/=]"), "")
                    if (clean.length < 16) {
                        Log.w("NekoWatch", "interceptor m3u8: no b64 (code=${response.code})")
                        return response
                    }
                    val raw = Base64.decode(clean, Base64.DEFAULT)

                    var decodedBody: String? = null
                    val pks = synchronized(activePks) { activePks.toList() }
                    for (pk in pks) {
                        val dec = ByteArray(raw.size) { i ->
                            (raw[i].toInt() xor pk[i % pk.size].toInt()).toByte()
                        }
                        if (String(dec, 0, 7, Charsets.UTF_8) == "#EXTM3U") {
                            decodedBody = String(dec, Charsets.UTF_8)
                            break
                        }
                    }
                    if (decodedBody == null) {
                        Log.w("NekoWatch", "interceptor m3u8: ningun PK valido (pks=${pks.size})")
                        return response
                    }

                    val contentType = response.body?.contentType()
                    response.newBuilder()
                        .body(okhttp3.ResponseBody.create(contentType, decodedBody))
                        .build()
                    } catch (e: Exception) {
                        Log.w("NekoWatch", "interceptor m3u8 error: ${e.message}")
                        response
                    }
                }

                val response = chain.proceed(request)
                return try {

                    val head = try {
                        response.peekBody(12).bytes()
                    } catch (_: Exception) {
                        return response
                    }

                    val isPng = head.size >= 4 &&
                        head[0] == 0x89.toByte() && head[1] == 0x50.toByte() &&
                        head[2] == 0x4e.toByte() && head[3] == 0x47.toByte()
                    val isRiffWebp = head.size >= 12 &&
                        head[0] == 0x52.toByte() && head[1] == 0x49.toByte() &&
                        head[2] == 0x46.toByte() && head[3] == 0x46.toByte() &&
                        head[8] == 0x57.toByte() && head[9] == 0x45.toByte() &&
                        head[10] == 0x42.toByte() && head[11] == 0x50.toByte()

                    if (!isPng && !isRiffWebp) return response

                    val bytes = response.body?.bytes() ?: return response

                    val skip = if (isRiffWebp) 12 else 8
                    val payload = bytes.copyOfRange(skip, bytes.size)

                    val transformed = if (payload.isNotEmpty() && payload[0] == 0x47.toByte()) {
                        payload
                    } else {
                        ByteArray(payload.size) { i ->
                            (payload[i].toInt() xor SEG_XOR_KEY[i and 15].toInt()).toByte()
                        }
                    }

                    response.newBuilder()
                        .body(okhttp3.ResponseBody.create(response.body?.contentType(), transformed))
                        .build()
                } catch (e: Exception) {
                    Log.w("NekoWatch", "interceptor segmento error: ${e.message}")
                    response
                }
            }
        }
    }
}