package com.yeliseyup.controlpanel

import android.content.Context
import android.widget.Toast
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class ControlPanelPlugin : Plugin() {
    override fun load(context: Context) {
        openSettings = { ctx ->
            val providers = APIHolder.getAllProviders()
            val aktif = providers.count { it.name.isNotEmpty() }
            Toast.makeText(
                ctx,
                "Yeliseyup Kontrol Paneli: $aktif aktif saglayici",
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
