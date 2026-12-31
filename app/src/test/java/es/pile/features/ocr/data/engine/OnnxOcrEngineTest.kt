package es.pile.features.ocr.data.engine

import android.graphics.Bitmap
import es.pile.core.domain.models.ocr.OcrResult
import es.pile.core.domain.repositories.OcrModelRepository
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.test.assertFailsWith

class OnnxOcrEngineTest {

    private val ocrModelRepository: OcrModelRepository = mockk(relaxed = true)
    private val engine = OnnxOcrEngine(ocrModelRepository)

    @Test
    fun `OCR-01 initModels with empty set throws IllegalArgumentException`() = runTest {
        assertFailsWith<IllegalArgumentException> {
            engine.initModels(emptySet())
        }
    }

    @Test
    fun `OCR-02 runOcr with empty modelGroupIds returns empty result without touching repository`() = runTest {
        val bitmap: Bitmap = mockk(relaxed = true)

        val result = engine.runOcr(bitmap, emptySet())

        assertEquals(OcrResult(fullText = "", blocks = emptyList()), result)
    }

    @Test
    fun `OCR-04 close is idempotent when no sessions are initialized`() {
        engine.close()
        engine.close()
    }

    @Test
    fun `OCR-10 calculateDetectionSize enforces stride 32 minimum and max side 960`() {
        val cases = listOf(
            1000 to 500,
            1920 to 1080,
            10 to 10,
            1 to 5000,
            960 to 960,
            4032 to 3024
        )

        for ((w, h) in cases) {
            val (detW, detH) = engine.calculateDetectionSize(w, h)
            assertTrue("detW=$detW should be >= 32 for ($w,$h)", detW >= 32)
            assertTrue("detH=$detH should be >= 32 for ($w,$h)", detH >= 32)
            assertEquals("detW=$detW must be multiple of 32", 0, detW % 32)
            assertEquals("detH=$detH must be multiple of 32", 0, detH % 32)
            assertTrue("detW=$detW should be <= 960", detW <= 960)
            assertTrue("detH=$detH should be <= 960", detH <= 960)
        }
    }

    @Test
    fun `OCR-11 findTextBoxes handles empty heatmap, low noise, and expands high-score component`() {
        assertTrue(engine.findTextBoxes(emptyArray()).isEmpty())
        assertTrue(engine.findTextBoxes(arrayOf(FloatArray(0))).isEmpty())

        // All zeros
        val zeros = Array(10) { FloatArray(10) }
        assertTrue(engine.findTextBoxes(zeros).isEmpty())

        // Above pixel threshold (0.3) but below box threshold (0.5)
        val noise = Array(10) { FloatArray(10) }
        noise[2][2] = 0.35f
        noise[2][3] = 0.40f
        assertTrue(engine.findTextBoxes(noise).isEmpty())

        // Solid high-probability box in the center: x=[10..14], y=[10..14]
        val heatMap = Array(30) { FloatArray(30) }
        for (y in 10..14) {
            for (x in 10..14) {
                heatMap[y][x] = 0.9f
            }
        }
        val boxes = engine.findTextBoxes(heatMap)
        assertEquals(1, boxes.size)
        val box = boxes.first()
        // DET_UNCLIP_RATIO = 1.5 -> boxW=4 -> expandW = (4 * 0.5)/2 = 1
        assertEquals(9, box.minX)
        assertEquals(9, box.minY)
        assertEquals(15, box.maxX)
        assertEquals(15, box.maxY)
        assertEquals(0.9f, box.score, 0.001f)
    }

    @Test
    fun `OCR-11 findTextBoxes clamps expanded box to heatmap bounds`() {
        val heatMap = Array(10) { FloatArray(10) }
        for (y in 0..4) {
            for (x in 0..4) {
                heatMap[y][x] = 0.85f
            }
        }

        val boxes = engine.findTextBoxes(heatMap)
        assertEquals(1, boxes.size)
        assertEquals(0, boxes[0].minX)
        assertEquals(0, boxes[0].minY)
    }

    @Test
    fun `OCR-12 sortBoxesInReadingOrder groups rows and handles many boxes without TimSort violation`() {
        val row1Right = OnnxOcrEngine.Box(minX = 200, minY = 12, maxX = 260, maxY = 32, score = 0.9f)
        val row1Left = OnnxOcrEngine.Box(minX = 10, minY = 10, maxX = 80, maxY = 30, score = 0.9f)
        val row2Right = OnnxOcrEngine.Box(minX = 150, minY = 60, maxX = 220, maxY = 80, score = 0.9f)
        val row2Left = OnnxOcrEngine.Box(minX = 5, minY = 62, maxX = 70, maxY = 82, score = 0.9f)

        val sorted = engine.sortBoxesInReadingOrder(listOf(row2Right, row1Right, row2Left, row1Left))
        assertEquals(listOf(row1Left, row1Right, row2Left, row2Right), sorted)

        // Single box and empty list
        assertEquals(emptyList<OnnxOcrEngine.Box>(), engine.sortBoxesInReadingOrder(emptyList()))
        assertEquals(listOf(row1Left), engine.sortBoxesInReadingOrder(listOf(row1Left)))

        // > 64 boxes with overlapping Y coordinates to stress TimSort transitivity
        val manyBoxes = (0 until 100).map { i ->
            OnnxOcrEngine.Box(
                minX = (100 - i) * 10,
                minY = (i % 10) * 3,
                maxX = (100 - i) * 10 + 20,
                maxY = (i % 10) * 3 + 20,
                score = 0.9f
            )
        }
        val manySorted = engine.sortBoxesInReadingOrder(manyBoxes)
        assertEquals(100, manySorted.size)
    }
}
