package com.example

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import android.util.Log

@CloudstreamPlugin
class AnimeonsenPlugin: Plugin() {
    override fun load(context: Context) {
        Log.i("AnimeOnsen", "BUILD v20 cargado - dialog con loader, sin JSON visible")
        AnimeonsenProvider.pluginContext = context
        registerMainAPI(AnimeonsenProvider())
    }
}