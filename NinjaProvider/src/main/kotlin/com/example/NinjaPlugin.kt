package com.example

import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import android.content.Context
import android.app.Activity

@CloudstreamPlugin
class NinjaPlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("AnimeNINJA", "BUILD v13 cargado - cf_clearance importable desde ajustes")
        val prefs = context.getSharedPreferences("AnimeNINJA", Context.MODE_PRIVATE)
        NinjaProvider.pluginContext = context
        NinjaProvider.cfPrefs = prefs
        registerMainAPI(NinjaProvider())
        openSettings = { ctx ->
            val activity = ctx as? Activity
            if (activity != null && !activity.isFinishing) NinjaCfSettings.show(activity, prefs)
        }
    }
}
