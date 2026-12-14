package com.example

import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class NinjaPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("AnimeNINJA", "BUILD v8 cargado - CF reusa HTML del dialog")
        NinjaProvider.pluginContext = context
        registerMainAPI(NinjaProvider())
    }
}
