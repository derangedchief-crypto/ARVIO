package tv.streamguide.app

import android.view.KeyEvent

/** Preserve press/release, repeats and cancellation when accepting desktop equivalents. */
internal fun desktopKey(event: KeyEvent): KeyEvent {
    val code = when (event.keyCode) {
        KeyEvent.KEYCODE_ESCAPE -> KeyEvent.KEYCODE_BACK
        KeyEvent.KEYCODE_NUMPAD_ENTER -> KeyEvent.KEYCODE_ENTER
        else -> return event
    }
    return KeyEvent(event.downTime, event.eventTime, event.action, code, event.repeatCount,
        event.metaState, event.deviceId, event.scanCode, event.flags, event.source)
}
