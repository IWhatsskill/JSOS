package com.jsos.glasses

import android.view.KeyEvent
import com.jsos.core.protocol.RingKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HudKeyDispatchTest {
    private val navigationKeys =
        listOf(
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_NOTIFICATION,
        )
    private val ringKeys =
        listOf(
            RingKeys.KEY_PREVIOUS,
            RingKeys.KEY_NEXT,
            RingKeys.KEY_PLAY,
            RingKeys.KEY_PAUSE,
            RingKeys.KEY_PLAY_PAUSE,
            RingKeys.KEY_HEADSET_HOOK,
        )

    @Test
    fun backEscapeAndTempleReachTheHudBeforeAConsumingView() {
        for (key in navigationKeys) {
            val events = mutableListOf<String>()
            assertTrue(
                HudKeyDispatch.dispatch(
                    key,
                    KeyEvent.ACTION_DOWN,
                    0,
                    onFirstDown = { events += "hud" },
                    fallback = {
                        events += "view"
                        true
                    },
                ),
            )
            assertEquals(listOf("hud"), events)
        }
    }

    @Test
    fun ringMediaKeysReachTheExistingCounterWithoutViewDispatch() {
        for (key in ringKeys) {
            val receivedKeys = mutableListOf<Int>()
            var viewCalls = 0
            assertTrue(
                HudKeyDispatch.dispatch(
                    key,
                    KeyEvent.ACTION_DOWN,
                    0,
                    onFirstDown = { receivedKeys += key },
                    fallback = {
                        viewCalls++
                        false
                    },
                ),
            )
            assertEquals(listOf(key), receivedKeys)
            assertEquals(0, viewCalls)
        }
    }

    @Test
    @Suppress("DEPRECATION") // Explicitly cover the legacy event without executing an action.
    fun ownedKeyRepeatsReleasesAndMultipleEventsNeverRepeatTheAction() {
        val events =
            listOf(
                KeyEvent.ACTION_DOWN to 1,
                KeyEvent.ACTION_DOWN to 4,
                KeyEvent.ACTION_UP to 0,
                KeyEvent.ACTION_MULTIPLE to 0,
            )
        for (key in navigationKeys + ringKeys) {
            for ((action, repeats) in events) {
                var hudCalls = 0
                var viewCalls = 0
                assertTrue(
                    HudKeyDispatch.dispatch(
                        key,
                        action,
                        repeats,
                        onFirstDown = { hudCalls++ },
                        fallback = {
                            viewCalls++
                            false
                        },
                    ),
                )
                assertEquals(0, hudCalls)
                assertEquals(0, viewCalls)
            }
        }
    }

    @Test
    fun aCompleteBackPressInvokesTheHudExactlyOnce() {
        var exits = 0
        var viewCalls = 0
        val events =
            listOf(
                KeyEvent.ACTION_DOWN to 0,
                KeyEvent.ACTION_DOWN to 1,
                KeyEvent.ACTION_UP to 0,
            )
        for ((action, repeats) in events) {
            assertTrue(
                HudKeyDispatch.dispatch(
                    KeyEvent.KEYCODE_BACK,
                    action,
                    repeats,
                    onFirstDown = { exits++ },
                    fallback = {
                        viewCalls++
                        true
                    },
                ),
            )
        }
        assertEquals(1, exits)
        assertEquals(0, viewCalls)
    }

    @Test
    fun unrelatedKeysKeepTheirFallbackResultAndAreNotSwallowed() {
        val unrelated =
            listOf(
                KeyEvent.KEYCODE_HOME,
                KeyEvent.KEYCODE_POWER,
                KeyEvent.KEYCODE_VOLUME_UP,
                KeyEvent.KEYCODE_VOLUME_DOWN,
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_A,
                -1,
                10_000,
            )
        for (key in unrelated) {
            assertFalse(HudKeyDispatch.handles(key))
            for (fallbackResult in listOf(false, true)) {
                var hudCalls = 0
                var viewCalls = 0
                val actual =
                    HudKeyDispatch.dispatch(
                        key,
                        KeyEvent.ACTION_DOWN,
                        0,
                        onFirstDown = { hudCalls++ },
                        fallback = {
                            viewCalls++
                            fallbackResult
                        },
                    )
                assertEquals(fallbackResult, actual)
                assertEquals(0, hudCalls)
                assertEquals(1, viewCalls)
            }
        }
    }
}
