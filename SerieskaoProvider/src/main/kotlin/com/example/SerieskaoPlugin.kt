package com.example

import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class SerieskaoPlugin : Plugin() {
    override fun load(context: Context) {
        android.util.Log.i("SeriesKao", "BUILD v49 cargado - soporte player playServerVast/data-url (Titan Sim-Bionico)")
        SerieskaoProvider.pluginContext = context
        registerMainAPI(SerieskaoProvider())
    }
}