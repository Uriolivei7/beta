package com.example

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import android.util.Log

@CloudstreamPlugin
class AnimeonsenPlugin: Plugin() {
    override fun load(context: Context) {
        Log.i("AnimeOnsen", "BUILD v22 cargado - proxy posters en puerto fijo")
        AnimeOnsenImageProxy.ensureStarted()
        AnimeonsenProvider.pluginContext = context
        registerMainAPI(AnimeonsenProvider())
    }
}