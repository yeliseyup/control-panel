package com.yeliseyup.controlpanel

import android.app.AlertDialog
import android.content.Context
import android.widget.ArrayAdapter
import android.widget.Toast
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin

@CloudstreamPlugin
class ControlPanelPlugin : Plugin() {
    override fun load(context: Context) {
        openSettings = { ctx ->
            val providers = APIHolder.allProviders
            val names = providers.map { it.name }.sorted()
            val builder = AlertDialog.Builder(ctx)
            builder.setTitle("Yeliseyup Kontrol Paneli (${providers.size})")
            builder.setAdapter(ArrayAdapter(ctx, android.R.layout.simple_list_item_1, names)) { _, which ->
                val provider = providers.sortedBy { it.name }[which]
                Toast.makeText(ctx, "${provider.name}: ${provider.mainUrl}", Toast.LENGTH_SHORT).show()
            }
            builder.setPositiveButton("Kapat") { dialog, _ -> dialog.dismiss() }
            builder.show()
        }
    }
}
