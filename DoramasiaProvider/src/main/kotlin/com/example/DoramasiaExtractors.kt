package com.example

import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
class DoramasiaVidHide : ExtractorApi() {
    override var name = "DoramasiaVidHide"
    override var mainUrl = "https://ghbrisk.com"
    override val requiresReferer = false

    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
        val headers = mapOf(
            "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
            "Referer" to url,
            "Accept-Language" to "es",
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        )

        val html = app.get(url, headers = headers).text
        val m3u8Regex = Regex("""(https?://[^"'<>\s]+\.m3u8[^"'<>\s]*)""")

        val directM3u8 = m3u8Regex.find(html)
        if (directM3u8 != null) {
            callback.invoke(newExtractorLink("VidHide", "VidHide", directM3u8.value, ExtractorLinkType.M3U8) {
                this.referer = mainUrl
            })
            return
        }

        val evalMarker = "eval(function(p,a,c,k,e,d){"
        val evalStart = html.indexOf(evalMarker)
        Log.d("DoramasiaVidHide", "evalStart=$evalStart")
        if (evalStart < 0) { Log.d("DoramasiaVidHide", "marker not found"); return }

        val callStart = html.indexOf("}('", evalStart)
        Log.d("DoramasiaVidHide", "callStart='}' index=$callStart")
        if (callStart < 0) { Log.d("DoramasiaVidHide", "}(' not found"); return }

        var argIdx = callStart + 2
        if (argIdx >= html.length || html[argIdx] != '\'') { Log.d("DoramasiaVidHide", "no opening ' at argIdx=$argIdx"); return }
        argIdx++
        val pStart = argIdx

        while (argIdx < html.length && html[argIdx] != '\'') argIdx++
        if (argIdx >= html.length) return
        val p = html.substring(pStart, argIdx)
        Log.d("DoramasiaVidHide", "p len=${p.length} start='${p.take(50)}'")
        argIdx++

        if (argIdx < html.length && html[argIdx] == ',') argIdx++
        while (argIdx < html.length && html[argIdx] == ' ') argIdx++

        val aStart = argIdx
        while (argIdx < html.length && html[argIdx].isDigit()) argIdx++
        val a = html.substring(aStart, argIdx).toIntOrNull() ?: 36
        if (argIdx < html.length && html[argIdx] == ',') argIdx++
        while (argIdx < html.length && html[argIdx] == ' ') argIdx++

        // read c
        val cStart = argIdx
        while (argIdx < html.length && html[argIdx].isDigit()) argIdx++
        val c = html.substring(cStart, argIdx).toIntOrNull() ?: 0
        if (argIdx < html.length && html[argIdx] == ',') argIdx++
        while (argIdx < html.length && html[argIdx] == ' ') argIdx++

        if (argIdx >= html.length || html[argIdx] != '\'') { Log.d("DoramasiaVidHide", "no opening ' for k"); return }
        argIdx++
        val kStart = argIdx
        while (argIdx < html.length && html[argIdx] != '\'') argIdx++
        if (argIdx >= html.length) return
        val k = html.substring(kStart, argIdx).split("|")
        Log.d("DoramasiaVidHide", "a=$a c=$c k size=${k.size} first5=${k.take(5)}")

        var decoded = p
        for (idx in k.indices.reversed()) {
            if (k[idx].isBlank()) continue
            decoded = decoded.replace(Regex("\\b${idx.toString(a)}\\b"), k[idx])
        }
        Log.d("DoramasiaVidHide", "decoded len=${decoded.length}")

        val decodedM3u8 = m3u8Regex.find(decoded)?.value
        if (decodedM3u8 != null) {
            Log.d("DoramasiaVidHide", "M3U8: ${decodedM3u8.take(100)}")
            callback.invoke(newExtractorLink("VidHide", "VidHide", decodedM3u8, ExtractorLinkType.M3U8) {
                this.referer = mainUrl
            })
            return
        }
        val anyUrl = Regex("""https?://[^"'\s,;<>]+""").findAll(decoded).take(3).map { it.value }.toList()
        Log.d("DoramasiaVidHide", "No M3U8. URLs in decoded: $anyUrl")
    }
}

class DoramasiaUqload : ExtractorApi() {
    override val name = "DoramasiaUqload"
    override val mainUrl = "https://uqload.com"
    override val requiresReferer = true

    override suspend fun getUrl(url: String, referer: String?, subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit) {
        try {
            val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:151.0) Gecko/20100101 Firefox/151.0"
            val resp = app.get(
                url,
                referer = referer ?: mainUrl,
                headers = mapOf(
                    "User-Agent" to ua,
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language" to "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7",
                    "Upgrade-Insecure-Requests" to "1"
                )
            )
            val body = resp.text
            val cookies = resp.cookies
            val cookieHeader = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
            Log.d("DoramasiaUqload", "[Uqload] URL=$url len=${body.length} cookies=$cookieHeader")
            val unpacked = getAndUnpack(body)
            val msgpack = unpacked != body
            Log.d("DoramasiaUqload", "[Uqload] unpacked=$msgpack len=${unpacked.length}")
            val mp4Urls = Regex("""https?://[^\s"'<>\\]+\.mp4[^\s"'<>\\]*""").findAll(unpacked).map { it.value }.toList()
            val m3u8Urls = Regex("""https?://[^\s"'<>\\]+\.m3u8[^\s"'<>\\]*""").findAll(unpacked).map { it.value }.toList()
            Log.d("DoramasiaUqload", "[Uqload] m3u8=${m3u8Urls.size} mp4=${mp4Urls.size}")
            val videoUrl = m3u8Urls.firstOrNull() ?: mp4Urls.firstOrNull() ?: return
            val isM3u8 = videoUrl.contains(".m3u8")
            val streamHeaders = buildMap {
                put("User-Agent", ua)
                put("Accept", "*/*")
                put("Origin", mainUrl)
                put("Referer", "$mainUrl/")
                if (cookieHeader.isNotEmpty()) put("Cookie", cookieHeader)
            }
            callback.invoke(
                newExtractorLink(
                    source = name,
                    name = name,
                    url = videoUrl,
                    type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO
                ) {
                    this.referer = "$mainUrl/"
                    this.quality = if (isM3u8) Qualities.Unknown.value else Qualities.P1080.value
                    this.headers = streamHeaders
                }
            )
        } catch (e: Exception) {
            Log.e("DoramasiaUqload", "[Uqload] error: ${e.message}")
        }
    }
}
