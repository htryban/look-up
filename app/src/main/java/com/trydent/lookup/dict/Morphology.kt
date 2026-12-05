package com.trydent.lookup.dict

/** WordNet "morphy" suffix detachment. POS codes match the DB: 0 noun, 1 verb, 2 adjective, 3 adverb. */
internal object Morphology {
    const val NOUN = 0
    const val VERB = 1
    const val ADJ = 2
    const val ADV = 3

    private class Rule(val pos: Int, val suffix: String, val repl: String, val light: Boolean = false, val undouble: Boolean = false)

    private val RULES = listOf(
        Rule(NOUN, "s", "", light = true), Rule(NOUN, "ses", "s", light = true), Rule(NOUN, "xes", "x", light = true),
        Rule(NOUN, "zes", "z", light = true), Rule(NOUN, "ches", "ch", light = true), Rule(NOUN, "shes", "sh", light = true),
        Rule(NOUN, "men", "man", light = true), Rule(NOUN, "ies", "y", light = true),
        Rule(VERB, "s", "", light = true), Rule(VERB, "ies", "y", light = true), Rule(VERB, "es", "e", light = true),
        Rule(VERB, "es", "", light = true), Rule(VERB, "ied", "y"),
        Rule(VERB, "ed", "e"), Rule(VERB, "ed", "", undouble = true),
        Rule(VERB, "ing", "e"), Rule(VERB, "ing", "", undouble = true),
        Rule(ADJ, "er", "", undouble = true), Rule(ADJ, "est", "", undouble = true),
        Rule(ADJ, "er", "e"), Rule(ADJ, "est", "e"), Rule(ADJ, "ier", "y"), Rule(ADJ, "iest", "y"),
    )

    private fun isVowel(c: Char) = c in "aeiou"

    /** Candidate (stem, pos) pairs for [word] (lowercase). [lightOnly]: only plural / third-person rules. */
    fun candidates(word: String, lightOnly: Boolean): List<Pair<String, Int>> {
        val out = LinkedHashSet<Pair<String, Int>>()
        for (r in RULES) {
            if (lightOnly && !r.light) continue
            if (!word.endsWith(r.suffix) || word.length - r.suffix.length < 2) continue
            val stem = word.dropLast(r.suffix.length) + r.repl
            out += stem to r.pos
            if (r.undouble && stem.length >= 3) {
                val a = stem[stem.length - 1]
                val b = stem[stem.length - 2]
                if (a == b && !isVowel(a)) out += stem.dropLast(1) to r.pos
            }
        }
        if (!lightOnly && word.length > 4 && word.endsWith("ly")) {
            out += word.dropLast(2) to ADJ
            if (word.endsWith("ily")) out += (word.dropLast(3) + "y") to ADJ
        }
        return out.toList()
    }
}
