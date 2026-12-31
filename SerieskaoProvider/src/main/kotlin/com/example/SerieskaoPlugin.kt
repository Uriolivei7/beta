package com.example

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class SerieskaoPlugin : Plugin() {
    override fun load(context: Context) {
        android.util.Log.i("SeriesKao", "BUILD v46 cargado - StreamWish y VidHide via Turbovio")
        SerieskaoProvider.pluginContext = context
        registerMainAPI(SerieskaoProvider())
    }
}