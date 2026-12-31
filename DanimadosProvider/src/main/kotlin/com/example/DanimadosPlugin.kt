package com.example

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class DanimadosPlugin: Plugin() {
    override fun load(context: Context) {
        android.util.Log.i("Danimados", "BUILD v20 cargado - StreamWish y VidHide via Turbovio")
        DanimadosProvider.pluginContext = context
        registerMainAPI(DanimadosProvider())
    }
}
