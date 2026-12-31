package com.example

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context

@CloudstreamPlugin
class LacartoonsPlugin: Plugin() {
    override fun load(context: Context) {
        android.util.Log.i("LACartoons", "BUILD v35 cargado - VidHide espejos sin reescribir + extractores")
        LacartoonsProvider.pluginContext = context.applicationContext
        registerMainAPI(LacartoonsProvider())
        registerExtractorAPI(Cubeembed())
        registerExtractorAPI(Turboembed())
        registerExtractorAPI(EmbedOrigin())
        registerExtractorAPI(Sendvid())
        registerExtractorAPI(LacartoonsVidHide())
        registerExtractorAPI(LacartoonsVidHideMorencius())
        registerExtractorAPI(LacartoonsVidHideMinochinos())
        registerExtractorAPI(LacartoonsVidHideCallistanise())
        registerExtractorAPI(LacartoonsVidHideMivalyo())
        registerExtractorAPI(LacartoonsVidHideDinisglows())
        registerExtractorAPI(LacartoonsVidHideVidhigh())
    }
}
