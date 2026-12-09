package com.example

import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class DoramasflixPlugin: Plugin() {
    override fun load(context: Context) {
        Log.i("DoramasFlix", "BUILD v10 cargado - VidHide con probe de variantes")
        registerMainAPI(DoramasflixProvider())
        registerExtractorAPI(DoramasiaVidHide())
    }
}