package com.kheyr.sms

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KeyboardNavigationTest {
    @Test fun onlyTheExactInitialControlChordStartsNavigation() {
        fun key(code: Int, meta: Int = KeyEvent.META_CTRL_ON, repeats: Int = 0, action: Int = KeyEvent.ACTION_DOWN) =
            KeyEvent(100, 100, action, code, repeats, meta)
        assertEquals(KeyboardNavigation.Find, KeyboardNavigation.from(key(KeyEvent.KEYCODE_F)))
        assertEquals(KeyboardNavigation.NewMessage, KeyboardNavigation.from(key(KeyEvent.KEYCODE_N)))
        assertNull(KeyboardNavigation.from(key(KeyEvent.KEYCODE_N, 0)))
        assertNull(KeyboardNavigation.from(key(KeyEvent.KEYCODE_F, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)))
        assertNull(KeyboardNavigation.from(key(KeyEvent.KEYCODE_N, repeats = 1)))
        assertNull(KeyboardNavigation.from(key(KeyEvent.KEYCODE_N, action = KeyEvent.ACTION_UP)))
    }
}
