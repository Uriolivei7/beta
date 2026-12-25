package com.example

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class PrincesastvPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("PrincesasTV", "BUILD v2 cargado - solo SRT, sin thumbnail VTT")
        registerMainAPI(PrincesastvProvider())
    }
}
