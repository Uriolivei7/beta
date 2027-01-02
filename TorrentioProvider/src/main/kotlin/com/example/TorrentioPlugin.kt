package com.example

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.MainAPI

@CloudstreamPlugin
class TorrentioPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("Torrentio", "BUILD v3 cargado - tag de audio/subs en enlaces + trackers completos")
        registerMainAPI(TorrentioProvider())
    }
}
