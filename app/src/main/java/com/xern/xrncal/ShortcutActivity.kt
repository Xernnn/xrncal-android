package com.xern.xrncal

import android.app.Activity
import android.os.Bundle

/**
 * Where the icon's shortcuts come in (res/xml/shortcuts.xml). Android clears the task a shortcut
 * from that file starts, and with it an event being written; this one, which shows nothing, has a
 * task of its own to clear, and passes what was asked on to the calendar as a widget's tap does.
 */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra(MainActivity.ASK)?.let { startActivity(MainActivity.asking(this, it)) }
        finish()
    }
}
