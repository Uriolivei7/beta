package com.example

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class NekowatchPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("NekoWatch", "BUILD v4 cargado - STRM.CX descarga master + banner")
        registerMainAPI(NekowatchProvider())
    }
}
