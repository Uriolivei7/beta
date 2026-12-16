package com.example

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import android.util.Log

@CloudstreamPlugin
class AnimelatinohdPlugin: Plugin() {
    override fun load(context: Context) {
        Log.i("AnimeLatinoHD", "BUILD v2 cargado - parser por item + links reales")
        registerMainAPI(AnimeLatinoHDProvider())
    }
}