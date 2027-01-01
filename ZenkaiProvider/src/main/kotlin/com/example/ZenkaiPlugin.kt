package com.example

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

private const val TAG = "ZenkaiPlugin"

@CloudstreamPlugin
class ZenkaiPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i(TAG, "BUILD v3 cargado - URL por anilistId + slug real del HTML")
        ZenkaiProvider.pluginContext = context
        registerMainAPI(ZenkaiProvider())
    }
}
