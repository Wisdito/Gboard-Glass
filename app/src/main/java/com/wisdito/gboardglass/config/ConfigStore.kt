package com.wisdito.gboardglass.config

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.inputmethod.InputMethodManager

/** Runs in the settings app. */
object ConfigStore {
    private const val PREFS = "gboard_glass"

    fun read(context: Context): GlassConfig = GlassConfig.parseOrNull(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("config", null),
    ) ?: GlassConfig.defaults()

    /** Stock Gboard plus any renamed clone that is installed. */
    fun targets(context: Context): List<String> {
        val imm = context.getSystemService(InputMethodManager::class.java)
        val installed = imm?.inputMethodList.orEmpty().map { it.packageName }.filter { it.startsWith(Contract.GBOARD) }
        return (installed + Contract.GBOARD).distinct()
    }

    fun save(context: Context, config: GlassConfig) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("config", config.toJson()).apply()
        val json = config.toJson()
        targets(context).forEach { pkg ->
            grant(context, pkg)
            context.sendBroadcast(
                Intent(Contract.ACTION_CONFIG).setPackage(pkg).putExtra(Contract.EXTRA_JSON, json),
            )
        }
    }

    /** The grant lets that package read the provider and also makes this app visible to it. */
    fun grant(context: Context, pkg: String) {
        runCatching {
            context.grantUriPermission(pkg, Uri.parse(Contract.CONFIG_URI), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
