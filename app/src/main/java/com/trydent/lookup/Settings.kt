package com.trydent.lookup

import android.content.Context

/** App settings (SharedPreferences "settings"); cheap enough to read synchronously from the popup. */
object Settings {
    private const val FILE = "settings"
    private const val ONLINE_FALLBACK = "online_fallback"

    fun onlineFallback(context: Context): Boolean =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(ONLINE_FALLBACK, true)

    fun setOnlineFallback(context: Context, value: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(ONLINE_FALLBACK, value).apply()
    }
}
