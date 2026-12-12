package com.example

import android.util.Log
import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class ReanimePlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("Reanime", "BUILD v3 cargado - Referer en subtitulos flixcloud")
        registerMainAPI(ReanimeProvider())
    }
}
