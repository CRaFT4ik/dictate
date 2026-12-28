package ru.er_log.dictate.core.overlay

import android.app.Activity
import android.os.Bundle
import android.view.WindowManager

/**
 * Android 11+ requires a foreground caller for microphone access. Enter only
 * from a user gesture and return as soon as the recording service takes over.
 * Keep the editor's input focus and leave its keyboard and task untouched.
 */
class RecordingStartActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED)
    }

    override fun onPostResume() {
        super.onPostResume()
        try {
            FloatingButtonService.confirmStart(intent.getLongExtra(REQUEST, 0))
        } finally {
            finish()
        }
    }

    internal companion object {
        const val REQUEST = "recording_request"
    }
}
