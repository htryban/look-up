package com.trydent.lookup.dict

import android.text.Html
import android.util.Log
import com.trydent.lookup.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.Locale

/** Online fallback: the Wiktionary REST "definition" endpoint. */
internal class WiktionaryClient(private val offline: WordNetDictionary?) {
    private class Fetched(val entries: List<WordEntry>, val error: String?)

    private val cache = object : LinkedHashMap<String, List<WordEntry>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<WordEntry>>?) = size > CACHE_SIZE
    }

    fun lookup(raw: String): LookupResult {
        val c = TextCleanup.clean(raw)
        if (c.text.isEmpty()) return LookupResult("", emptyList(), Source.WIKTIONARY)
        val cached = synchronized(cache) { cache[c.text] }
        if (cached != null) return LookupResult(c.text, cached, Source.WIKTIONARY)
        val lower = c.text.lowercase(Locale.ROOT)
        // Text selected from buttons and headings is often ALL CAPS ("THE" is a symbol page on Wiktionary):
        // try the lowercase word first, but keep it only if it has an English section (acronyms stay as typed).
        val allCaps = c.text.length > 1 && c.text.any { it.isLetter() } && c.text == c.text.uppercase(Locale.ROOT)
        val titles = if (allCaps) linkedSetOf(lower, c.text, TextCleanup.capitalize(lower))
        else linkedSetOf(c.text, lower, TextCleanup.capitalize(lower))
        var notEnglish: List<WordEntry>? = null
        for (title in titles) {
            val f = fetch(title)
            if (f.error != null) {
                if (notEnglish != null) break
                return LookupResult(c.text, emptyList(), Source.WIKTIONARY, onlineError = f.error)
            }
            if (f.entries.isNotEmpty()) {
                if (allCaps && title == lower && f.entries.any { e -> e.groups.any { " · " in it.partOfSpeech } }) {
                    notEnglish = f.entries
                    continue
                }
                val all = f.entries + formTargets(f.entries, c.text)
                synchronized(cache) { cache[c.text] = all }
                return LookupResult(c.text, all, Source.WIKTIONARY)
            }
        }
        if (notEnglish != null) {
            synchronized(cache) { cache[c.text] = notEnglish }
            return LookupResult(c.text, notEnglish, Source.WIKTIONARY)
        }
        synchronized(cache) { cache[c.text] = emptyList() }
        return LookupResult(c.text, emptyList(), Source.WIKTIONARY)
    }

    private val targets = ThreadLocal<MutableList<String>>()

    private fun fetch(title: String): Fetched {
        if (BuildConfig.DEBUG) Log.d(TAG, "wiktionary GET $title")
        var conn: HttpURLConnection? = null
        try {
            val path = URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
            conn = (URL("https://en.wiktionary.org/api/rest_v1/page/definition/$path?redirect=true").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 6000
                setRequestProperty("User-Agent", "LookUp/${BuildConfig.VERSION_NAME} (Android dictionary app)")
                setRequestProperty("Accept", "application/json")
            }
            val code = conn.responseCode
            if (code == 404) return Fetched(emptyList(), null)
            if (code !in 200..299) return Fetched(emptyList(), "Wiktionary didn't respond")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            return Fetched(parse(title, JSONObject(body)), null)
        } catch (e: FileNotFoundException) {
            return Fetched(emptyList(), null)
        } catch (e: UnknownHostException) {
            Log.w(TAG, "wiktionary: no connection (${e.message})")
            return Fetched(emptyList(), "No connection")
        } catch (e: ConnectException) {
            Log.w(TAG, "wiktionary: connect failed (${e.message})")
            return Fetched(emptyList(), "No connection")
        } catch (e: SocketTimeoutException) {
            return Fetched(emptyList(), "Wiktionary didn't respond")
        } catch (e: IOException) {
            Log.w(TAG, "wiktionary io", e)
            return Fetched(emptyList(), "Wiktionary didn't respond")
        } catch (e: Exception) {
            Log.w(TAG, "wiktionary parse", e)
            return Fetched(emptyList(), "Wiktionary didn't respond")
        } finally {
            conn?.disconnect()
        }
    }

    private val nestedList = Regex("<(ul|ol|dl)\\b.*?</\\1>", RegexOption.DOT_MATCHES_ALL)

    /** HTML to plain text; nested sub-definition lists are dropped (the popup shows one level). */
    private fun plain(html: String?): String {
        if (html.isNullOrBlank()) return ""
        var h = html.replace(nestedList, "")
        // The API sometimes sends a sub-sense list that is never closed ("…writer(s).<ol><li>Excluding…"):
        // drop from the stray opening tag on (those sub-senses come again as their own definitions).
        openList.find(h)?.let { h = h.substring(0, it.range.first) }
        return Html.fromHtml(h, Html.FROM_HTML_MODE_COMPACT).toString().replace(Regex("\\s*\\n\\s*"), " ").trim()
    }

    private val openList = Regex("<(ul|ol|dl)\\b", RegexOption.IGNORE_CASE)

    private val formWord = Regex("\\bof\\b", RegexOption.IGNORE_CASE)
    private val href = Regex("href=\"(?:\\./|/wiki/)([^\"#?]+)")

    private fun parse(title: String, root: JSONObject): List<WordEntry> {
        val sections = ArrayList<Triple<String, String, JSONObject>>() // lang code, language name, section
        val keys = root.keys().asSequence().toList()
        for (code in listOf("en") + keys.filter { it != "en" }) {
            val arr: JSONArray = root.optJSONArray(code) ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                sections += Triple(code, o.optString("language", code), o)
            }
        }
        val hasEnglish = sections.any { it.first == "en" }
        val wanted = if (hasEnglish) sections.filter { it.first == "en" } else sections
        val formTargets = ArrayList<String>()
        val groups = ArrayList<PosGroup>()
        for ((code, language, sec) in wanted) {
            val pos = sec.optString("partOfSpeech", "").lowercase(Locale.ROOT).ifEmpty { "entry" }
            val label = if (code == "en") pos else "$language · $pos"
            val defs = sec.optJSONArray("definitions") ?: continue
            val senses = ArrayList<Sense>()
            for (j in 0 until defs.length()) {
                val dobj = defs.optJSONObject(j) ?: continue
                val html = dobj.optString("definition")
                val text = plain(html)
                if (text.isEmpty()) continue
                val ex = ArrayList<String>()
                dobj.optJSONArray("parsedExamples")?.let { pe ->
                    for (k in 0 until pe.length()) plain(pe.optJSONObject(k)?.optString("example")).takeIf { it.isNotEmpty() }?.let(ex::add)
                }
                if (ex.isEmpty()) dobj.optJSONArray("examples")?.let { pe ->
                    for (k in 0 until pe.length()) plain(pe.optString(k)).takeIf { it.isNotEmpty() }?.let(ex::add)
                }
                senses += Sense(text, examples = ex.take(3))
                if (code == "en" && text.length < 90) formOfTarget(html, text)?.let { if (it !in formTargets) formTargets += it }
            }
            if (senses.isNotEmpty()) groups += PosGroup(label, senses.take(MAX_SENSES))
        }
        targets.set(formTargets)
        if (groups.isEmpty()) return emptyList()
        return listOf(WordEntry(headword = title, groups = groups))
    }

    /** "present participle of run" -> "run": the first wiki link after the word "of". */
    private fun formOfTarget(html: String, text: String): String? {
        Regex("form-of-definition-link[^>]*>.*?href=\"(?:\\./|/wiki/)([^\"#?]+)", RegexOption.DOT_MATCHES_ALL).find(html)?.let { m ->
            runCatching { URLDecoder.decode(m.groupValues[1].replace("+", "%2B"), "UTF-8") }.getOrNull()
                ?.replace('_', ' ')?.takeIf { it.isNotBlank() && it.length < 40 }?.let { return it }
        }
        val m = formWord.find(text) ?: return null
        if (m.range.first > 60) return null
        val ofHtml = formWord.find(html) ?: return null
        val link = href.find(html, ofHtml.range.last) ?: return null
        val t = runCatching { URLDecoder.decode(link.groupValues[1].replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
        return t.replace('_', ' ').takeIf { it.isNotBlank() && it.length < 40 }
    }

    private fun formTargets(entries: List<WordEntry>, query: String): List<WordEntry> {
        val list = targets.get().orEmpty().take(2)
        targets.remove()
        val have = entries.map { it.headword.lowercase(Locale.ROOT) }.toSet()
        val out = ArrayList<WordEntry>()
        for (t in list) {
            if (t.lowercase(Locale.ROOT) in have) continue
            try {
                // Offline first; else the target's own Wiktionary page.
                val e = offline?.lookupLemma(t, query)?.firstOrNull()
                    ?: fetch(t).entries.firstOrNull()?.copy(formOf = query)
                targets.remove()
                if (e != null) out += e
            } catch (e: Exception) {
                Log.w(TAG, "form target lookup failed", e)
            }
        }
        return out
    }

    companion object {
        private const val CACHE_SIZE = 50
        private const val MAX_SENSES = 12
    }
}
