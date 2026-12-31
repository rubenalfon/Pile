package es.pile.features.ocr.data.engine

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CtcLabelDecoderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createDictFile(lines: List<String>, rawContent: String? = null): File {
        val file = tempFolder.newFile("dict.txt")
        file.writeText(rawContent ?: lines.joinToString("\n"), Charsets.UTF_8)
        return file
    }

    private fun buildPredictions(
        timeSteps: Int,
        numClasses: Int,
        entries: List<Pair<Int, Float>>
    ): FloatArray {
        val preds = FloatArray(timeSteps * numClasses)
        entries.forEachIndexed { t, (index, score) ->
            preds[t * numClasses + index] = score
        }
        return preds
    }

    @Test
    fun `CTC-01 collapses repeated indices and ignores blanks`() {
        val decoder = CtcLabelDecoder(createDictFile(listOf("a", "b", "c")))
        val numClasses = 5
        val preds = buildPredictions(
            timeSteps = 7,
            numClasses = numClasses,
            entries = listOf(
                1 to 0.9f, // a
                1 to 0.8f, // a (collapsed)
                0 to 0.99f, // blank
                2 to 0.8f, // b
                2 to 0.7f, // b (collapsed)
                0 to 0.95f, // blank
                3 to 0.7f  // c
            )
        )

        val (text, confidence) = decoder.decode(preds, timeSteps = 7, numClasses = numClasses)

        assertEquals("abc", text)
        assertEquals(0.8f, confidence, 0.0001f)
    }

    @Test
    fun `CTC-02 preserves identical characters separated by blank`() {
        val decoder = CtcLabelDecoder(createDictFile(listOf("h", "e", "l", "o")))
        val numClasses = 6
        val preds = buildPredictions(
            timeSteps = 8,
            numClasses = numClasses,
            entries = listOf(
                1 to 0.9f,  // h
                1 to 0.85f, // h (collapsed)
                0 to 0.99f, // blank
                2 to 0.8f,  // e
                3 to 0.9f,  // l
                0 to 0.99f, // blank separating double l
                3 to 0.95f, // l
                4 to 0.85f  // o
            )
        )

        val (text, _) = decoder.decode(preds, timeSteps = 8, numClasses = numClasses)

        assertEquals("hello", text)
    }

    @Test
    fun `CTC-03 calculates average confidence over accepted tokens only`() {
        val decoder = CtcLabelDecoder(createDictFile(listOf("x", "y", "z")))
        val numClasses = 5
        val preds = buildPredictions(
            timeSteps = 6,
            numClasses = numClasses,
            entries = listOf(
                0 to 0.99f, // blank (ignored)
                1 to 0.9f,  // x
                1 to 0.1f,  // x (collapsed)
                2 to 0.8f,  // y
                0 to 0.99f, // blank (ignored)
                3 to 0.7f   // z
            )
        )

        val (text, confidence) = decoder.decode(preds, timeSteps = 6, numClasses = numClasses)

        assertEquals("xyz", text)
        assertEquals((0.9f + 0.8f + 0.7f) / 3f, confidence, 0.0001f)
    }

    @Test
    fun `CTC-04 returns empty string and zero confidence when all frames are blanks`() {
        val decoder = CtcLabelDecoder(createDictFile(listOf("a", "b")))
        val numClasses = 4
        val preds = buildPredictions(
            timeSteps = 4,
            numClasses = numClasses,
            entries = listOf(0 to 1f, 0 to 1f, 0 to 1f, 0 to 1f)
        )

        val (text, confidence) = decoder.decode(preds, timeSteps = 4, numClasses = numClasses)

        assertEquals("", text)
        assertEquals(0f, confidence, 0.0001f)
    }

    @Test
    fun `CTC-05 handles zero timeSteps or zero numClasses safely`() {
        val decoder = CtcLabelDecoder(createDictFile(listOf("a")))

        assertEquals("" to 0f, decoder.decode(FloatArray(0), timeSteps = 0, numClasses = 3))
        assertEquals("" to 0f, decoder.decode(FloatArray(0), timeSteps = 3, numClasses = 0))
    }

    @Test
    fun `CTC-06 ignores out-of-range class indices without throwing`() {
        val decoder = CtcLabelDecoder(createDictFile(listOf("a")))
        // characterList has [blank, "a", " "] -> size 3; index 3 is out of bounds
        val numClasses = 5
        val preds = buildPredictions(
            timeSteps = 3,
            numClasses = numClasses,
            entries = listOf(
                1 to 0.8f, // a
                4 to 0.99f, // out of bounds -> ignored
                1 to 0.6f  // a (different from lastIndex=4, so emitted again)
            )
        )

        val (text, confidence) = decoder.decode(preds, timeSteps = 3, numClasses = numClasses)

        assertEquals("aa", text)
        assertEquals(0.7f, confidence, 0.0001f)
    }

    @Test
    fun `CTC-07 decodes appended trailing space token`() {
        val dictLines = listOf("h", "i")
        val decoder = CtcLabelDecoder(createDictFile(dictLines))
        val spaceIndex = dictLines.size + 1 // 0=blank, 1="h", 2="i", 3=" "
        val numClasses = 4
        val preds = buildPredictions(
            timeSteps = 5,
            numClasses = numClasses,
            entries = listOf(
                1 to 0.9f,
                2 to 0.9f,
                spaceIndex to 0.9f,
                1 to 0.9f,
                2 to 0.9f
            )
        )

        val (text, _) = decoder.decode(preds, timeSteps = 5, numClasses = numClasses)

        assertEquals("hi hi", text)
    }

    @Test
    fun `CTC-08 decodes unicode characters with CRLF line endings`() {
        val dictFile = createDictFile(
            lines = emptyList(),
            rawContent = "é\r\nñ\r\n你\r\nनम\r\nж"
        )
        val decoder = CtcLabelDecoder(dictFile)
        val numClasses = 7
        val preds = buildPredictions(
            timeSteps = 5,
            numClasses = numClasses,
            entries = listOf(
                1 to 0.9f,
                2 to 0.9f,
                3 to 0.9f,
                4 to 0.9f,
                5 to 0.9f
            )
        )

        val (text, confidence) = decoder.decode(preds, timeSteps = 5, numClasses = numClasses)

        assertEquals("éñ你नमж", text)
        assertEquals(0.9f, confidence, 0.0001f)
    }

    @Test
    fun `CTC-09 handles empty dictionary file cleanly`() {
        val decoder = CtcLabelDecoder(createDictFile(emptyList(), rawContent = ""))
        // characterList = ["blank", " "]
        val preds = buildPredictions(
            timeSteps = 2,
            numClasses = 2,
            entries = listOf(0 to 0.9f, 1 to 0.8f)
        )

        val (text, confidence) = decoder.decode(preds, timeSteps = 2, numClasses = 2)

        assertEquals(" ", text)
        assertEquals(0.8f, confidence, 0.0001f)
    }

    @Test
    fun `CTC-10 picks argmax even when scores are negative logits`() {
        val decoder = CtcLabelDecoder(createDictFile(listOf("a", "b")))
        val numClasses = 4
        val preds = floatArrayOf(
            -5f, -1f, -3f, -4f, // max is index 1 (-1f)
            -2f, -2f, -2f, -2f  // tie -> keeps first index 0 (blank)
        )

        val (text, confidence) = decoder.decode(preds, timeSteps = 2, numClasses = numClasses)

        assertEquals("a", text)
        assertEquals(-1f, confidence, 0.0001f)
    }
}
