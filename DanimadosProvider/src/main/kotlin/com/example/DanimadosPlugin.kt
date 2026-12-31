package com.example

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class DanimadosPlugin: Plugin() {
    override fun load(context: Context) {
        android.util.Log.i("Danimados", "BUILD v22 cargado - Byse huella estable + VidHide sigue redirect 301/302")
        DanimadosProvider.pluginContext = context
        registerMainAPI(DanimadosProvider())
    }
}
