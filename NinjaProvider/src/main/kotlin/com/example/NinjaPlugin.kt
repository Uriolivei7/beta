package com.example

import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class NinjaPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("AnimeNINJA", "BUILD v11 cargado - CF como AnimeOnsen: UA nativo + fetch oculto")
        NinjaProvider.pluginContext = context
        registerMainAPI(NinjaProvider())
    }
}
