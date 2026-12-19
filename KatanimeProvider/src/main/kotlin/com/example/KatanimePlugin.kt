package com.example

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin


@CloudstreamPlugin
class KatanimePlugin : Plugin() {
    override fun load(context: Context) {
        Log.i("Katanime", "BUILD v3 cargado - Filemoon via ByseExtractor")
        registerMainAPI(KatanimeProvider())
    }
}
