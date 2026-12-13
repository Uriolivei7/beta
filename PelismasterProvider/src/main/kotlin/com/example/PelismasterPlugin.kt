package com.example

import android.util.Log
import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class PelismasterPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("PelisMaster", "BUILD v8 cargado - ads a Cronet, menos peticiones")
        registerMainAPI(PelismasterProvider())
    }
}
