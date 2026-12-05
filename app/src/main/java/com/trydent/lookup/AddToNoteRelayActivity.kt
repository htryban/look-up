package com.trydent.lookup

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * Invisible relay for "Add to note" in the ⋮ menu. Moto Notes only accepts being started by the
 * system, so the selected text goes to the LSPosed module in system_server as an ordered broadcast
 * (result code 1 = handled). No answer means the module isn't running: the entry hides itself.
 */
class AddToNoteRelayActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()?.trim().orEmpty()
        if (text.isBlank()) {
            finish()
            return
        }
        val result = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (resultCode != 1) {
                    Toast.makeText(applicationContext, R.string.add_to_note_unavailable, Toast.LENGTH_LONG).show()
                    packageManager.setComponentEnabledSetting(
                        ComponentName(this@AddToNoteRelayActivity, "com.trydent.lookup.AddToNoteAlias"),
                        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                        PackageManager.DONT_KILL_APP,
                    )
                }
                finish()
            }
        }
        sendOrderedBroadcast(
            Intent("com.trydent.lookup.action.ADD_TO_NOTE").setPackage("android").putExtra("action_text", text),
            null, result, Handler(Looper.getMainLooper()), 0, null, null,
        )
    }
}
