package com.trydent.lookup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.trydent.lookup.dict.DictionaryProvider
import com.trydent.lookup.dict.LookupResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Debug-only on-device test bench:
 *   am broadcast -n com.trydent.lookup/.DebugLookupReceiver --es q 'running' [--ez online true] [--ez onlineOnly true]
 * Logs the result to logcat tag LookUpDebug.
 */
class DebugLookupReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val q = intent.getStringExtra("q") ?: return
        val online = intent.getBooleanExtra("online", false)
        val onlineOnly = intent.getBooleanExtra("onlineOnly", false)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dict = DictionaryProvider.get(context)
                val t0 = System.nanoTime()
                val r = if (onlineOnly) dict.lookupOnline(q) else dict.lookup(q, online)
                val ms = (System.nanoTime() - t0) / 1_000_000.0
                Log.i(TAG, "=== '$q' online=$online -> ${format(r)}  [${"%.1f".format(ms)} ms]")
                if (intent.getBooleanExtra("twice", false)) {
                    val t1 = System.nanoTime()
                    dict.lookup(q, online)
                    Log.i(TAG, "warm repeat '$q': ${"%.2f".format((System.nanoTime() - t1) / 1_000_000.0)} ms")
                }
            } catch (e: Throwable) {
                Log.e(TAG, "debug lookup failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun format(r: LookupResult): String {
        val sb = StringBuilder("query='${r.query}' source=${r.source} entries=${r.entries.size} suggestions=${r.suggestions} onlineError=${r.onlineError}")
        for (e in r.entries) {
            sb.append("\n  ENTRY ${e.headword} formOf=${e.formOf} pron=${e.pronunciations.joinToString { "${it.variety ?: "-"}:${it.ipa}" }}")
            for (g in e.groups) {
                sb.append("\n   ${g.partOfSpeech} (${g.senses.size})")
                g.senses.take(MAX_SENSES).forEachIndexed { i, s ->
                    sb.append("\n    ${i + 1}. ")
                    if (s.labels.isNotEmpty()) sb.append("[${s.labels.joinToString()}] ")
                    sb.append(s.definition.take(110))
                    if (s.synonyms.isNotEmpty()) sb.append(" | syn=${s.synonyms}")
                    if (s.antonyms.isNotEmpty()) sb.append(" | ant=${s.antonyms}")
                    if (s.examples.isNotEmpty()) sb.append(" | ex=\"${s.examples.first().take(50)}\"")
                }
            }
        }
        return sb.toString()
    }

    private companion object {
        const val TAG = "LookUpDebug"
        const val MAX_SENSES = 4
    }
}
