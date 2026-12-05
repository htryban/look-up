package com.trydent.lookup.dict

// Shared contract between the dictionary engine (dict/) and the UI (ui/, activities).
// Change it only together with both sides.

/** What the popup shows for one selection. */
data class LookupResult(
    /** The cleaned-up text that was looked up ("running", not " Running,"). */
    val query: String,
    /** Headword entries, best match first. Empty when nothing was found. */
    val entries: List<WordEntry>,
    /** Where the entries came from. */
    val source: Source,
    /**
     * Offered as taps when nothing matched: the words of a multi-word selection, or close
     * spellings. Also filled for a long selection (a sentence) instead of looking it all up.
     */
    val suggestions: List<String> = emptyList(),
    /** Set when Wiktionary was tried and failed (offline, HTTP error, timeout): a short user-facing reason. */
    val onlineError: String? = null,
)

enum class Source { WORDNET, WIKTIONARY }

data class WordEntry(
    /** "run", "ice cream", "Paris". */
    val headword: String,
    val pronunciations: List<Pronunciation> = emptyList(),
    /** The looked-up form when it differs from the headword: "running" on the entry for "run". */
    val formOf: String? = null,
    val groups: List<PosGroup>,
)

data class Pronunciation(
    /** IPA without slashes: "ɹʌn". */
    val ipa: String,
    /** "US", "GB" or null. */
    val variety: String? = null,
)

data class PosGroup(
    /** "noun", "verb", "adjective", "adverb", or Wiktionary's own ("interjection", "pronoun"). */
    val partOfSpeech: String,
    val senses: List<Sense>,
)

data class Sense(
    val definition: String,
    val examples: List<String> = emptyList(),
    val synonyms: List<String> = emptyList(),
    val antonyms: List<String> = emptyList(),
    /** Tags shown before the definition: "baseball", "British", "informal". */
    val labels: List<String> = emptyList(),
)

interface Dictionary {
    /** Gets the offline dictionary ready (first run copies it out of the APK). Safe to call repeatedly. */
    suspend fun warmUp()

    /**
     * Offline first; Wiktionary when the offline dictionary has nothing and [allowOnline].
     * Never throws: failures come back as an empty result (with [LookupResult.onlineError] when online failed).
     */
    suspend fun lookup(text: String, allowOnline: Boolean): LookupResult

    /** Wiktionary only, for the popup's "More on Wiktionary" button. Never throws. */
    suspend fun lookupOnline(text: String): LookupResult
}
