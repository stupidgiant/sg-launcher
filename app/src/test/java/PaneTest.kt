package app.stupidgiant.launcher

import org.junit.Assert.*
import org.junit.Test

class PaneTest {
    @Test fun normalPhonesKeepMosaic() {
        assertFalse(shortPane(390f, 844f))
        assertFalse(shortPane(360f, 800f))
    }

    @Test fun dividerAndKeyboardSizes() {
        for (width in listOf(320f, 390f, 700f)) {
            for (height in listOf(150f, 310f, 422f, 560f)) {
                assertTrue(shortPane(width, height))
                val scale = paneScale(width)
                assertTrue(390 * scale <= width + 0.01f)
                val canvas = paneHeight(height, scale)
                assertTrue(canvas - 64 - 52 - 54 >= 140)
                assertTrue(canvas - 64 - 224 >= 0)
                assertTrue(canvas == 310 || canvas * scale <= height + 0.01f)
            }
        }
    }
}
