package com.trydent.lookup.dict

import android.content.Context
import android.util.Log
import com.trydent.lookup.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Offline WordNet first, Wiktionary as the fallback. Never throws. */
class LookUpDictionary(context: Context) : Dictionary {
    private val offline = WordNetDictionary(context)
    private val online = WiktionaryClient(offline)

    override suspend fun warmUp() {
        withContext(Dispatchers.IO) {
            try {
                offline.warmUp()
            } catch (e: Exception) {
                Log.e(TAG, "warmUp failed", e)
            }
        }
    }

    override suspend fun lookup(text: String, allowOnline: Boolean): LookupResult = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        try {
            val off = offline.lookup(text)
            if (BuildConfig.DEBUG) Log.d(TAG, "offline '${off.query}' ${off.entries.size} entries in ${(System.nanoTime() - t0) / 1000} us")
            if (off.entries.isNotEmpty() || !allowOnline) return@withContext off
            val c = TextCleanup.clean(text)
            if (!TextCleanup.plausibleOnline(c)) return@withContext off
            val on = online.lookup(c.text)
            if (on.entries.isNotEmpty()) on else off.copy(onlineError = on.onlineError)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "lookup failed", e)
            LookupResult(text.trim(), emptyList(), Source.WORDNET)
        }
    }

    override suspend fun lookupOnline(text: String): LookupResult = withContext(Dispatchers.IO) {
        try {
            val c = TextCleanup.clean(text)
            if (c.text.isEmpty() || TextCleanup.isTooLong(c)) LookupResult(c.text, emptyList(), Source.WIKTIONARY)
            else online.lookup(c.text)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "lookupOnline failed", e)
            LookupResult(text.trim(), emptyList(), Source.WIKTIONARY, onlineError = "Wiktionary didn't respond")
        }
    }
}
