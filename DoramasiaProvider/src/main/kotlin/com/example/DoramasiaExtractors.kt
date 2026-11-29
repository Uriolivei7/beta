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
