package com.example

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class BlogdepelisPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("BlogDePelis", "BUILD v3 cargado - BANDWIDTH saneado para ExoPlayer")
        registerMainAPI(BlogdepelisProvider())
    }
}
