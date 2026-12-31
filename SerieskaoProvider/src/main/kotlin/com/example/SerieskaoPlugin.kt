package com.example

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class SerieskaoPlugin : Plugin() {
    override fun load(context: Context) {
        android.util.Log.i("SeriesKao", "BUILD v48 cargado - ramas vidhigh-player/filesunny-play/uqload.vc")
        SerieskaoProvider.pluginContext = context
        registerMainAPI(SerieskaoProvider())
    }
}