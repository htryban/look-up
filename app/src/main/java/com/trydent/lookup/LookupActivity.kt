package com.trydent.lookup

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.trydent.lookup.ui.LookUpTheme
import com.trydent.lookup.ui.LookupModel
import com.trydent.lookup.ui.PopupSheet
import com.trydent.lookup.ui.Speaker
import com.trydent.lookup.ui.makeActions

/** The popup: text from PROCESS_TEXT (EXTRA_PROCESS_TEXT) or the Motorola selection-bar slot ("action_text"). */
class LookupActivity : ComponentActivity() {
    private lateinit var model: LookupModel
    private lateinit var speaker: Speaker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        noTransitions()
        val text = textOf(intent)
        if (text.isBlank()) {
            finish()
            return
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        speaker = Speaker(this)
        model = LookupModel(applicationContext, lifecycleScope)
        model.warmUp()
        model.reset(text)
        val actions = makeActions(
            context = this,
            speaker = speaker,
            onWord = { model.push(it) },
            onWiktionary = { model.push(it, online = true) },
        )
        setContent {
            LookUpTheme {
                PopupSheet(model, actions, onFinished = { finish() })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val text = textOf(intent)
        if (text.isBlank()) return
        if (::model.isInitialized) model.reset(text) else recreate()
    }

    override fun onStop() {
        super.onStop()
        // A popup shouldn't linger once the user goes elsewhere.
        if (!isChangingConfigurations && !isFinishing) finish()
    }

    override fun onDestroy() {
        if (::speaker.isInitialized) speaker.shutdown()
        super.onDestroy()
    }

    override fun finish() {
        super.finish()
        noTransitions()
    }

    private fun noTransitions() {
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        }
    }

    private fun textOf(intent: Intent): String =
        (
            intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
                ?: intent.getStringExtra("action_text")
                ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
            )
            ?.toString()?.trim().orEmpty()
}
