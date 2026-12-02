package com.kheyr.sms

import android.view.KeyEvent

internal enum class KeyboardNavigation(val keyCode: Int, val label: Int) {
    Find(KeyEvent.KEYCODE_F, R.string.hardware_search),
    NewMessage(KeyEvent.KEYCODE_N, R.string.hardware_new_message);

    companion object {
        fun from(event: KeyEvent): KeyboardNavigation? {
            if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0 ||
                !event.hasModifiers(KeyEvent.META_CTRL_ON)) return null
            return entries.firstOrNull { it.keyCode == event.keyCode }
        }
    }
}
