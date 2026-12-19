package com.example

import android.util.Log
import android.content.Context
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class ReanimePlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("Reanime", "BUILD v5 cargado - posters de episodio desde thumbnail")
        registerMainAPI(ReanimeProvider())
    }
}
