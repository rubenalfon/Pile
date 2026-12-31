package es.pile.core.data.util

import android.graphics.BitmapFactory
import org.junit.Assert.assertEquals
import org.junit.Test

class BitmapUtilsTest {

    private fun options(width: Int, height: Int) = BitmapFactory.Options().apply {
        outWidth = width
        outHeight = height
    }

    @Test
    fun `BMP-01 calculateInSampleSize returns expected power-of-two values`() {
        assertEquals(4, options(4000, 3000).calculateInSampleSize(960))
        assertEquals(1, options(960, 960).calculateInSampleSize(960))
        assertEquals(1, options(500, 400).calculateInSampleSize(960))
        assertEquals(1, options(0, 0).calculateInSampleSize(960))
        assertEquals(2, options(2000, 1920).calculateInSampleSize(960))
        assertEquals(8, options(8000, 6000).calculateInSampleSize(960))
    }
}
