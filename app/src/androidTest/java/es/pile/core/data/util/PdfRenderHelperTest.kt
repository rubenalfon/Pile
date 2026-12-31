package es.pile.core.data.util

import android.graphics.Color
import android.graphics.pdf.PdfDocument
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream

@RunWith(AndroidJUnit4::class)
class PdfRenderHelperTest {

    private val helper = PdfRenderHelper(Dispatchers.IO)

    private fun createTempPdf(name: String, pages: Int, width: Int = 600, height: Int = 800): File {
        val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File(cacheDir, "$name.pdf")
        val doc = PdfDocument()
        try {
            repeat(pages) { i ->
                val info = PdfDocument.PageInfo.Builder(width, height, i + 1).create()
                val page = doc.startPage(info)
                // Draw nothing on background to keep it transparent so we verify white fill
                doc.finishPage(page)
            }
            FileOutputStream(file).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        return file
    }

    @Test
    fun pdf01_negativePageIndexReturnsNull() = runBlocking {
        val file = createTempPdf("neg_index", pages = 1)
        try {
            assertNull(helper.renderPageToBitmap(file, -1))
        } finally {
            file.delete()
        }
    }

    @Test
    fun pdf02_outOfRangePageIndexReturnsNull() = runBlocking {
        val file = createTempPdf("oor_index", pages = 2)
        try {
            assertEquals(2, helper.getPageCount(file).getOrThrow())
            assertNull(helper.renderPageToBitmap(file, 2))
        } finally {
            file.delete()
        }
    }

    @Test
    fun pdf03_corruptPdfReturnsFailureAndNull() = runBlocking {
        val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val corrupt = File(cacheDir, "corrupt_test.pdf").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        }
        try {
            assertTrue(helper.getPageCount(corrupt).isFailure)
            assertNull(helper.renderPageToBitmap(corrupt, 0))
        } finally {
            corrupt.delete()
        }
    }

    @Test
    fun pdf05_transparentPageRendersWithWhiteBackground() = runBlocking {
        val file = createTempPdf("white_bg", pages = 1, width = 200, height = 200)
        try {
            val bitmap = helper.renderPageToBitmap(file, 0)
            assertNotNull(bitmap)
            bitmap!!
            assertEquals(Color.WHITE, bitmap.getPixel(10, 10))
            bitmap.recycle()
        } finally {
            file.delete()
        }
    }

    @Test
    fun pdf06_explicitWidthPreservesAspectRatio() = runBlocking {
        val file = createTempPdf("scaled", pages = 1, width = 600, height = 800)
        try {
            val bitmap = helper.renderPageToBitmap(file, 0, width = 1200)
            assertNotNull(bitmap)
            bitmap!!
            assertEquals(1200, bitmap.width)
            assertEquals(1600, bitmap.height)
            bitmap.recycle()
        } finally {
            file.delete()
        }
    }
}
