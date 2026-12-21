package com.example

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import android.util.Log

@CloudstreamPlugin
class AnimeonsenPlugin: Plugin() {
    override fun load(context: Context) {
        Log.i("AnimeOnsen", "BUILD v9 cargado - CF dialog en API host + pantalla completa")
        AnimeonsenProvider.pluginContext = context
        registerMainAPI(AnimeonsenProvider())
    }
}