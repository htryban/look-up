package com.trydent.lookup

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.Text

/** The popup: text from PROCESS_TEXT (EXTRA_PROCESS_TEXT) or DEFINE (EXTRA_TEXT). */
class LookupActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
            ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: ""
        setContent { Text(text.toString()) }
    }
}
