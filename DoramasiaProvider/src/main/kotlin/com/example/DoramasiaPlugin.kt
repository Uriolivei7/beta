package com.example

import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class DoramasiaPlugin: Plugin() {
    override fun load(context: Context) {
        Log.i("Doramasia", "BUILD v8 cargado - decodeEmbed con URL completa + logs de version")
        registerMainAPI(DoramasiaProvider())
    }
}
