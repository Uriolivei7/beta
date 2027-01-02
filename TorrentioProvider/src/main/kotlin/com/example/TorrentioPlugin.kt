package com.example

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.MainAPI

@CloudstreamPlugin
class TorrentioPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("Torrentio", "BUILD v2 cargado - trackers anime completos + timeouts en segundos")
        registerMainAPI(TorrentioProvider())
    }
}
