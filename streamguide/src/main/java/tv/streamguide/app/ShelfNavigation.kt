package tv.streamguide.app

import android.view.KeyEvent
import android.view.View

/** Move directly between cards, including cards outside the scroll viewport. */
internal fun connectShelfNavigation(rows: List<List<View>>, above: () -> View?) {
    rows.forEachIndexed { rowIndex, row ->
        row.forEachIndexed { column, card ->
            card.setOnKeyListener { _, code, event ->
                if (code !in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)) {
                    false
                } else if (event.action == KeyEvent.ACTION_UP) {
                    true
                } else if (event.action == KeyEvent.ACTION_DOWN) {
                    val target = when (code) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> row.getOrNull(column - 1)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> row.getOrNull(column + 1)
                        KeyEvent.KEYCODE_DPAD_UP -> if (rowIndex == 0) above()
                            else rows[rowIndex - 1].let { it.getOrNull(column.coerceAtMost(it.lastIndex)) }
                        else -> rows.getOrNull(rowIndex + 1)?.let { it.getOrNull(column.coerceAtMost(it.lastIndex)) }
                    }
                    target?.requestFocus()
                    true
                } else false
            }
        }
    }
}
