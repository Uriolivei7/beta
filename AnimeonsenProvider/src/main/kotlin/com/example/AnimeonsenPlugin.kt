package com.example

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import android.util.Log

@CloudstreamPlugin
class AnimeonsenPlugin: Plugin() {
    override fun load(context: Context) {
        Log.i("AnimeOnsen", "BUILD v31 cargado - proxy fijo 17866 estable + arranque asincrono")
        AnimeonsenProvider.pluginContext = context
        Thread { runCatching { AnimeOnsenImageProxy.ensureStarted() } }.apply { isDaemon = true }.start()
        registerMainAPI(AnimeonsenProvider())
    }
}