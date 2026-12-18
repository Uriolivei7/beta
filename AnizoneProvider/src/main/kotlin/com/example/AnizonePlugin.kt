package com.example

import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import android.util.Log

@CloudstreamPlugin
class AnizonePlugin: Plugin() {
    override fun load(context: Context) {
        Log.i("AniZone", "BUILD v13 cargado - headers Livewire + retry 419 (port Aniyomi)")
        registerMainAPI(AnizoneProvider())
    }
}