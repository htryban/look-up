package com.trydent.lookup.dict

import java.util.Locale

/** Turns whatever another app selected into something we can look up. Pure Kotlin. */
internal object TextCleanup {
    const val MAX_WORDS = 6
    const val MAX_CHARS = 60

    private val SPACE = Regex("[\\s\\u00A0\\u2000-\\u200D\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+")

    private val STOP = setOf(
        "a", "an", "the", "and", "or", "but", "of", "to", "in", "on", "at", "by", "for", "with", "from", "as",
        "is", "are", "was", "were", "be", "been", "am", "it", "its", "this", "that", "these", "those", "i", "you",
        "he", "she", "we", "they", "me", "him", "her", "us", "them", "my", "your", "his", "our", "their", "so",
        "if", "then", "than", "not", "no", "do", "does", "did", "has", "have", "had", "will", "would", "can",
        "could", "should", "shall", "may", "might", "must", "there", "here", "what", "which", "who", "whom",
    )

    /** Cleaned text plus whether a trailing '.' was removed ("etc."). */
    data class Cleaned(val text: String, val trailingDot: Boolean) {
        val words: List<String> get() = if (text.isEmpty()) emptyList() else text.split(' ')
    }

    fun normalizeChars(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            sb.append(
                when (c) {
                    '‘', '’', '‛', 'ʼ', '′', '´', '`' -> '\''
                    '“', '”', '„', '«', '»', '″' -> '"'
                    '‐', '‑', '‒', '–', '—', '−', '­' -> '-'
                    else -> c
                },
            )
        }
        return sb.toString()
    }

    fun clean(raw: String): Cleaned {
        var s = normalizeChars(raw).replace(SPACE, " ").trim()
        // Strip surrounding punctuation, quotes and brackets (anything that is not a letter or digit).
        var dot = false
        var start = 0
        var end = s.length
        while (start < end && !s[start].isLetterOrDigit()) start++
        while (end > start && !s[end - 1].isLetterOrDigit()) end--
        if (s.substring(end).startsWith(".")) dot = true
        s = s.substring(start, end)
        // Possessives: dog's -> dog
        if (s.length > 2 && s.endsWith("'s", ignoreCase = true)) s = s.dropLast(2)
        s = s.replace(Regex("''+"), "'")
        if (s.none { it.isLetter() }) return Cleaned("", false)
        return Cleaned(s, dot)
    }

    fun isTooLong(c: Cleaned) = c.text.length > MAX_CHARS || c.words.size > MAX_WORDS

    fun capitalize(s: String): String = s.replaceFirstChar { it.titlecase(Locale.ROOT) }

    /** Spelling variants to try, in order: as typed, hyphen/space swapped, joined. */
    fun variants(c: Cleaned): List<String> {
        val t = c.text
        val out = LinkedHashSet<String>()
        out += t
        if (c.trailingDot && !t.contains(' ')) out += "$t."
        if (t.contains('-')) {
            out += t.replace('-', ' ')
            out += t.replace("-", "")
        }
        if (t.contains(' ') && t.count { it == ' ' } <= 2) {
            out += t.replace(' ', '-')
            out += t.replace(" ", "")
        }
        return out.toList()
    }

    private val CONTRACTIONS = listOf(
        "can't" to "can", "won't" to "will", "shan't" to "shall", "ain't" to "be",
    )
    private val CONTRACTION_SUFFIXES = listOf("n't", "'re", "'ve", "'ll", "'d", "'m")

    /** Fallback variants for contractions: don't -> do, they're -> they. */
    fun contractionVariants(t: String): List<String> {
        val l = t.lowercase(Locale.ROOT)
        CONTRACTIONS.firstOrNull { it.first == l }?.let { return listOf(it.second) }
        for (suf in CONTRACTION_SUFFIXES) {
            if (l.endsWith(suf) && l.length > suf.length) return listOf(t.dropLast(suf.length))
        }
        return emptyList()
    }

    /** Content words for tap suggestions: distinct, original order, stop words dropped, max [max]. */
    fun contentWords(c: Cleaned, max: Int = 8): List<String> {
        val words = c.text.split(' ', '-').map { clean(it).text }.filter { it.isNotEmpty() }
        val seen = HashSet<String>()
        val distinct = words.filter { seen.add(it.lowercase(Locale.ROOT)) }
        val content = distinct.filter { it.lowercase(Locale.ROOT) !in STOP }
        return (content.ifEmpty { distinct }).take(max)
    }

    /** Whether it is worth asking Wiktionary. */
    fun plausibleOnline(c: Cleaned) = c.text.isNotEmpty() && c.text.length <= 40 && c.words.size <= 3
}
