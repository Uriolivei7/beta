package com.example

import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class NinjaPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("AnimeNINJA", "BUILD v3 cargado - AJAX same-origin www")
        NinjaProvider.pluginContext = context
        registerMainAPI(NinjaProvider())
    }
}
