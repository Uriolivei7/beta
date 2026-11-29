package com.example

import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class DoramasiaPlugin: Plugin() {
    override fun load(context: Context) {
        Log.i("Doramasia", "BUILD v10 cargado - extractores Byse/VidHide propios")
        registerMainAPI(DoramasiaProvider())
        registerExtractorAPI(DoramasiaVidHide())
    }
}
