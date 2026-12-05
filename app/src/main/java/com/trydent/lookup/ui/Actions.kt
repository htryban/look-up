package com.trydent.lookup.ui

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.speech.tts.TextToSpeech
import android.widget.Toast
import com.trydent.lookup.R
import java.util.Locale

/** What the result composables can ask their host to do. */
class ResultActions(
    val onWord: (String) -> Unit,
    val onCopy: (String) -> Unit,
    val onWebSearch: (String) -> Unit,
    val onWiktionary: (String) -> Unit,
    val onOpenBrowser: (String) -> Unit,
    /** Null when no TTS engine is installed: the speaker button is hidden. */
    val onSpeak: ((String) -> Unit)?,
)

fun makeActions(
    context: Context,
    speaker: Speaker,
    onWord: (String) -> Unit,
    onWiktionary: (String) -> Unit,
) = ResultActions(
    onWord = onWord,
    onCopy = { copyText(context, it) },
    onWebSearch = { webSearch(context, it) },
    onWiktionary = onWiktionary,
    onOpenBrowser = { openUrl(context, "https://en.wiktionary.org/wiki/" + Uri.encode(it)) },
    onSpeak = if (speaker.available) speaker::speak else null,
)

fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText(text, text))
    // Android 13+ shows its own confirmation.
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
}

fun webSearch(context: Context, word: String) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, "define $word")
        )
    } catch (_: Exception) {
        openUrl(context, "https://www.google.com/search?q=" + Uri.encode("define $word"))
    }
}

fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
    }
}

/** Lazy text-to-speech: the engine is only started on the first tap. */
class Speaker(private val context: Context) {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: String? = null

    val available: Boolean by lazy {
        context.packageManager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0).isNotEmpty()
    }

    fun speak(text: String) {
        val engine = tts
        if (engine == null) {
            pending = text
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.US
                    ready = true
                    pending?.let { say(it) }
                    pending = null
                }
            }
        } else if (ready) say(text) else pending = text
    }

    private fun say(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lookup")
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        ready = false
    }
}
