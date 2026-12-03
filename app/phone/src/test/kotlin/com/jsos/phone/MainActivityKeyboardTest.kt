package com.jsos.phone

import android.content.ComponentName
import android.content.Context
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class)
class MainActivityKeyboardTest {
    @Test
    @Suppress("DEPRECATION") // Check the actual manifest flag on every supported Android version.
    fun mainWindowResizesForTheKeyboard() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val activity = app.packageManager.getActivityInfo(ComponentName(app, MainActivity::class.java), 0)

        assertEquals(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
            activity.softInputMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST,
        )
    }
}
