package com.futureink.teslashortcuts.run

import android.app.Activity
import android.os.Bundle

/**
 * Invisible trampoline used by home-screen (pinned) shortcuts: starts the run and closes
 * immediately, so tapping the icon never opens the app.
 */
class RunShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent.getStringExtra(RunService.EXTRA_SHORTCUT_ID)?.let { RunService.start(this, it) }
        finish()
    }
}
