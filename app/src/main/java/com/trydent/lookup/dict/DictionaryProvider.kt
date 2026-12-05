package com.trydent.lookup.dict

import android.content.Context

/** The app-wide dictionary. Placeholder: returns canned data until the real engine lands. */
object DictionaryProvider {
    @Volatile private var instance: Dictionary? = null

    fun get(context: Context): Dictionary =
        instance ?: synchronized(this) {
            instance ?: FakeDictionary().also { instance = it }
        }
}

/** Canned results so the UI can be built and tried before the engine exists. */
class FakeDictionary : Dictionary {
    override suspend fun warmUp() {}

    override suspend fun lookup(text: String, allowOnline: Boolean): LookupResult {
        val q = text.trim().trim { !it.isLetterOrDigit() }.lowercase()
        if (q.isEmpty() || q == "xyzzy") return LookupResult(q, emptyList(), Source.WORDNET)
        if (q.contains(' ')) return LookupResult(q, emptyList(), Source.WORDNET, suggestions = q.split(' ').distinct())
        return LookupResult(
            query = q,
            source = Source.WORDNET,
            entries = listOf(
                WordEntry(
                    headword = "run",
                    pronunciations = listOf(Pronunciation("ɹʌn")),
                    formOf = if (q != "run") q else null,
                    groups = listOf(
                        PosGroup("verb", listOf(
                            Sense("move fast by using one's feet, with one foot off the ground at any given time",
                                examples = listOf("Don't run--you'll be out of breath", "The children ran to the store")),
                            Sense("flee; take to one's heels; cut and run",
                                examples = listOf("If you see this man, run!"),
                                synonyms = listOf("scarper", "turn tail", "lam", "head for the hills")),
                            Sense("be in charge of or deal with", synonyms = listOf("operate", "manage"), labels = listOf("business")),
                        )),
                        PosGroup("noun", listOf(
                            Sense("a score in baseball made by a runner touching all four bases safely",
                                examples = listOf("the Yankees scored 3 runs in the bottom of the 9th"),
                                synonyms = listOf("tally"), labels = listOf("baseball")),
                        )),
                    ),
                ),
            ),
        )
    }

    override suspend fun lookupOnline(text: String): LookupResult =
        LookupResult(text, emptyList(), Source.WIKTIONARY, onlineError = "Not available in the placeholder")
}
