package com.trydent.lookup.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import com.trydent.lookup.Settings
import com.trydent.lookup.dict.DictionaryProvider
import com.trydent.lookup.dict.LookupResult
import com.trydent.lookup.dict.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One page of the in-popup history. [result] is null while loading. */
class Page(val query: String, val online: Boolean = false) {
    var result by mutableStateOf<LookupResult?>(null)
}

/** Holds the page stack and runs lookups. Shared by the popup and the main screen. */
class LookupModel(private val context: Context, private val scope: CoroutineScope) {
    val pages = mutableStateListOf<Page>()
    val current: Page? get() = pages.lastOrNull()

    fun warmUp() {
        scope.launch(Dispatchers.Default) {
            try { DictionaryProvider.get(context).warmUp() } catch (_: Exception) {}
        }
    }

    /** Replace the whole history with a fresh lookup. */
    fun reset(text: String, online: Boolean = false) {
        pages.clear()
        push(text, online)
    }

    fun push(text: String, online: Boolean = false) {
        val page = Page(text, online)
        pages.add(page)
        scope.launch {
            page.result = withContext(Dispatchers.Default) {
                try {
                    val dict = DictionaryProvider.get(context)
                    if (online) dict.lookupOnline(text) else dict.lookup(text, Settings.onlineFallback(context))
                } catch (e: Exception) {
                    LookupResult(text, emptyList(), if (online) Source.WIKTIONARY else Source.WORDNET)
                }
            }
        }
    }

    fun pop(): Boolean {
        if (pages.size <= 1) return false
        pages.removeAt(pages.lastIndex)
        return true
    }
}
