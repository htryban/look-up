package com.trydent.lookup.dict

import android.content.Context

/** The app-wide dictionary. */
object DictionaryProvider {
    @Volatile private var instance: Dictionary? = null

    fun get(context: Context): Dictionary =
        instance ?: synchronized(this) {
            instance ?: LookUpDictionary(context.applicationContext).also { instance = it }
        }
}
