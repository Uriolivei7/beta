package com.example

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Diálogo de ajustes: permite pegar cf_clearance y el UA del navegador que la generó. */
object NinjaCfSettings {
    fun show(activity: Activity, prefs: SharedPreferences) {
        val pad = 24
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP
            setPadding(pad, pad, pad, pad)
        }
        box.addView(TextView(activity).apply {
            text = "Copia cf_clearance y el User-Agent desde el navegador donde veranime.ninja sí abre. Cloudflare liga la cookie al UA."
            textSize = 13f
        })
        val cookieInput = EditText(activity).apply {
            hint = "cf_clearance"
            setText(prefs.getString("cf_clearance", "").orEmpty())
        }
        val uaInput = EditText(activity).apply {
            hint = "User-Agent del navegador"
            setText(prefs.getString("cf_ua", "").orEmpty())
        }
        box.addView(cookieInput)
        box.addView(uaInput)

        AlertDialog.Builder(activity)
            .setTitle("AnimeNINJA · Cloudflare")
            .setView(box)
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit()
                    .putString("cf_clearance", cookieInput.text?.toString()?.trim().orEmpty())
                    .putString("cf_ua", uaInput.text?.toString()?.trim().orEmpty())
                    .apply()
            }
            .setNeutralButton("Borrar") { _, _ ->
                prefs.edit().remove("cf_clearance").remove("cf_ua").apply()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
