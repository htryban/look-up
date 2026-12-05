package com.trydent.lookup.dict

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

internal const val TAG = "LookUp"

/** The offline engine: Open English WordNet in a SQLite file copied out of the APK on first use. */
internal class WordNetDictionary(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()
    @Volatile private var db: SQLiteDatabase? = null

    // ---- database lifecycle -------------------------------------------------------------

    fun warmUp() {
        database()
    }

    private fun database(): SQLiteDatabase = db ?: synchronized(lock) { db ?: openOrCopy().also { db = it } }

    private fun openOrCopy(): SQLiteDatabase {
        val dir = appContext.noBackupFilesDir
        val target = File(dir, DB_FILE)
        if (!target.isFile || target.length() == 0L) copyAsset(dir, target)
        val opened = try {
            openVerified(target)
        } catch (e: SQLiteException) {
            Log.w(TAG, "offline dictionary unreadable, re-copying", e)
            target.delete()
            copyAsset(dir, target)
            openVerified(target)
        }
        // Older copies / leftovers from an interrupted copy.
        dir.listFiles()?.forEach { f ->
            if (f.name.startsWith("oewn-") && f.name != DB_FILE) f.delete()
        }
        return opened
    }

    private fun openVerified(f: File): SQLiteDatabase {
        val d = SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        try {
            val v = d.rawQuery("SELECT v FROM meta WHERE k='schema_version'", null).use { if (it.moveToFirst()) it.getString(0) else null }
            if (v != DB_SCHEMA_VERSION.toString()) throw SQLiteException("schema $v != $DB_SCHEMA_VERSION")
        } catch (e: Throwable) {
            d.close()
            throw if (e is SQLiteException) e else SQLiteException(e.toString())
        }
        return d
    }

    /** Copy via a temp file and an atomic rename, so the target only ever exists complete. */
    private fun copyAsset(dir: File, target: File) {
        dir.mkdirs()
        val tmp = File(dir, "$DB_FILE.tmp")
        tmp.delete()
        val t0 = System.nanoTime()
        appContext.assets.open(ASSET_NAME).use { input ->
            FileOutputStream(tmp).use { out ->
                input.copyTo(out, 256 * 1024)
                out.flush()
                out.fd.sync()
            }
        }
        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        Log.i(TAG, "copied offline dictionary (${target.length() / 1024} KB) in ${(System.nanoTime() - t0) / 1_000_000} ms")
    }

    // ---- lookup ---------------------------------------------------------------------------

    private class Row(val id: Long, val lemma: String, val pos: Int, val pron: String, val form: Boolean, val key: String)

    private class Hit(val row: Row, val tier: Int)

    fun lookup(raw: String): LookupResult {
        val c = TextCleanup.clean(raw)
        if (c.text.isEmpty()) return LookupResult("", emptyList(), Source.WORDNET)
        if (TextCleanup.isTooLong(c)) {
            return LookupResult(c.text, emptyList(), Source.WORDNET, suggestions = TextCleanup.contentWords(c))
        }
        val d = database()
        var entries = emptyList<WordEntry>()
        for (v in TextCleanup.variants(c)) {
            entries = findEntries(d, v, c.text)
            if (entries.isNotEmpty()) break
        }
        if (entries.isEmpty()) {
            for (v in TextCleanup.contractionVariants(c.text)) {
                entries = findEntries(d, v, c.text)
                if (entries.isNotEmpty()) break
            }
        }
        if (entries.isNotEmpty()) return LookupResult(c.text, entries, Source.WORDNET)
        val suggestions = if (c.words.size == 1 && !c.text.contains('-')) closeSpellings(d, c.text) else TextCleanup.contentWords(c)
        return LookupResult(c.text, emptyList(), Source.WORDNET, suggestions = suggestions)
    }

    /** Lemma-only lookup (no morphology), used for Wiktionary "form of" targets. */
    fun lookupLemma(word: String, formOf: String?): List<WordEntry> {
        val d = database()
        val rows = queryKeys(d, listOf(word.lowercase(Locale.ROOT))).filter { !it.form }
        return assemble(d, rows.map { Hit(it, 0) }, word, formOf)
    }

    private fun findEntries(d: SQLiteDatabase, typed: String, shown: String): List<WordEntry> {
        val key = typed.lowercase(Locale.ROOT)
        val direct = queryKeys(d, listOf(key))
        val hits = ArrayList<Hit>()
        for (r in direct) hits += Hit(r, if (r.form) 1 else 0)
        // Regular inflections are not in the form index: detach suffixes (lighter rules if the word is itself a lemma).
        val haveLemma = direct.any { !it.form }
        val cands = Morphology.candidates(key, lightOnly = haveLemma)
        if (cands.isNotEmpty()) {
            val wanted = cands.groupBy({ it.first }, { it.second })
            for (r in queryKeys(d, wanted.keys.toList())) {
                if (!r.form && r.pos in wanted[r.key].orEmpty() && hits.none { it.row.id == r.id }) hits += Hit(r, 2)
            }
        }
        if (hits.isEmpty()) return emptyList()
        return assemble(d, hits, typed, shown)
    }

    private fun queryKeys(d: SQLiteDatabase, keys: List<String>): List<Row> {
        if (keys.isEmpty()) return emptyList()
        val sql = "SELECT e.id, e.lemma, e.pos, e.pron, k.form, k.k FROM key k JOIN entry e ON e.id = k.entry WHERE k.k IN (" +
            keys.joinToString(",") { "?" } + ")"
        val out = ArrayList<Row>()
        d.rawQuery(sql, keys.toTypedArray()).use { c ->
            while (c.moveToNext()) out += Row(c.getLong(0), c.getString(1), c.getInt(2), c.getString(3), c.getInt(4) == 1, c.getString(5))
        }
        return out
    }

    private fun loadSenses(d: SQLiteDatabase, rows: List<Row>): Map<Long, List<Sense>> {
        val ids = rows.map { it.id }.distinct()
        val lemmaOf = rows.associate { it.id to it.lemma }
        val sql = "SELECT s.entry, y.def, y.ex, y.labels, y.members, s.labels, s.ant FROM sense s JOIN synset y ON y.id = s.synset " +
            "WHERE s.entry IN (" + ids.joinToString(",") + ") ORDER BY s.entry, s.rank"
        val out = LinkedHashMap<Long, MutableList<Sense>>()
        d.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                val entry = c.getLong(0)
                val head = lemmaOf[entry].orEmpty()
                val labels = (split(c.getString(3)) + split(c.getString(5))).distinct().take(3)
                val syn = split(c.getString(4)).filter { !it.equals(head, ignoreCase = true) }.distinct().take(MAX_SYNONYMS)
                out.getOrPut(entry) { ArrayList() } += Sense(
                    definition = c.getString(1),
                    examples = split(c.getString(2)),
                    synonyms = syn,
                    antonyms = split(c.getString(6)),
                    labels = labels,
                )
            }
        }
        return out
    }

    private fun split(s: String?): List<String> = if (s.isNullOrEmpty()) emptyList() else s.split('\u001f')

    private fun caseRank(lemma: String, typed: String): Int = when (lemma) {
        typed -> 0
        typed.lowercase(Locale.ROOT) -> 1
        TextCleanup.capitalize(typed.lowercase(Locale.ROOT)) -> 2
        else -> 3
    }

    private fun assemble(d: SQLiteDatabase, hits: List<Hit>, typed: String, shown: String?): List<WordEntry> {
        val senses = loadSenses(d, hits.map { it.row })
        val posNames = arrayOf("noun", "verb", "adjective", "adverb")
        // one headword per original-case lemma
        class Head(val lemma: String) {
            var tier = 9
            val rows = ArrayList<Row>()
        }
        val heads = LinkedHashMap<String, Head>()
        for (h in hits) {
            if (senses[h.row.id].isNullOrEmpty()) continue
            val head = heads.getOrPut(h.row.lemma) { Head(h.row.lemma) }
            head.tier = minOf(head.tier, h.tier)
            if (head.rows.none { it.id == h.row.id }) head.rows += h.row
        }
        fun total(h: Head) = h.rows.sumOf { senses[it.id]?.size ?: 0 }
        val ordered = heads.values.sortedWith(
            compareBy<Head>({ it.tier }, { caseRank(it.lemma, typed) }).thenByDescending { total(it) },
        )
        return ordered.map { h ->
            val groups = h.rows.groupBy { it.pos }.map { (pos, rs) ->
                PosGroup(posNames[pos], rs.flatMap { senses[it.id].orEmpty() })
            }.sortedByDescending { it.senses.size }
            WordEntry(
                headword = h.lemma,
                pronunciations = pronunciations(h.rows),
                formOf = if (h.tier > 0 && shown != null && !shown.equals(h.lemma, ignoreCase = true)) shown else null,
                groups = groups,
            )
        }
    }

    private fun pronunciations(rows: List<Row>): List<Pronunciation> {
        val seen = LinkedHashMap<String, String?>()
        for (r in rows) for (p in split(r.pron)) {
            val i = p.indexOf(':')
            if (i < 0) continue
            val variety = p.substring(0, i).takeIf { it == "US" || it == "GB" }
            val ipa = p.substring(i + 1)
            if (ipa.isEmpty()) continue
            if (ipa in seen) {
                if (seen[ipa] != variety) seen[ipa] = null // same sound for US and GB: no label
            } else seen[ipa] = variety
        }
        return seen.entries.map { Pronunciation(it.key, it.value) }.sortedBy { if (it.variety == "US") 0 else if (it.variety == null) 1 else 2 }.take(3)
    }

    // ---- close spellings --------------------------------------------------------------------

    private fun closeSpellings(d: SQLiteDatabase, word: String): List<String> {
        val w = word.lowercase(Locale.ROOT)
        if (w.length < 4 || w.length > 24) return emptyList()
        val prefix = w.take(if (w.length >= 5) 3 else 2)
        val out = ArrayList<Pair<String, Int>>()
        d.rawQuery(
            "SELECT DISTINCT e.lemma FROM key k JOIN entry e ON e.id = k.entry WHERE k.k >= ? AND k.k < ? AND k.form = 0 " +
                "AND length(k.k) BETWEEN ${w.length - 1} AND ${w.length + 1} LIMIT 6000",
            arrayOf(prefix, prefix + "\uFFFF"),
        ).use { c ->
            val maxDist = if (w.length >= 8) 2 else 1
            while (c.moveToNext()) {
                val lemma = c.getString(0)
                if (lemma.contains(' ') || lemma.contains('-')) continue
                if (lemma.drop(1).any { it.isUpperCase() } && !word.drop(1).any { it.isUpperCase() }) continue
                val dist = editDistance(w, lemma.lowercase(Locale.ROOT), maxDist)
                if (dist in 1..maxDist) out += lemma to dist
            }
        }
        return out.sortedWith(compareBy({ it.second }, { it.first.length }, { it.first })).map { it.first }.distinct().take(5)
    }

    /** Optimal string alignment distance (insert/delete/substitute/transpose), or maxDist+1 early. */
    private fun editDistance(a: String, b: String, maxDist: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > maxDist) return maxDist + 1
        var prev2 = IntArray(b.length + 1)
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
                cur[j] = v
            }
            prev2 = prev
            prev = cur
        }
        return prev[b.length]
    }

    companion object {
        /** Bump DATA_REV whenever tools/build_dict.py output changes without a schema change. */
        private const val DB_SCHEMA_VERSION = 1
        private const val DATA_REV = 1
        private const val DB_FILE = "oewn-s$DB_SCHEMA_VERSION-r$DATA_REV.db"
        private const val ASSET_NAME = "oewn.db"
        private const val MAX_SYNONYMS = 6
    }
}
