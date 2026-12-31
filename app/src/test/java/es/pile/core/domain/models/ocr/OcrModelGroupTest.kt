package es.pile.core.domain.models.ocr

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class OcrModelGroupTest {

    private lateinit var originalLocale: Locale

    @Before
    fun setup() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.ENGLISH)
    }

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
    }

    @Test
    fun `UI-06 getDisplayName puts device languages first and capitalizes entries`() {
        val group = OcrModelGroup(
            id = "latin",
            languageCodes = listOf("fr", "es", "de"),
            sizeInMb = 11f
        )

        val displayName = group.getDisplayName(deviceLanguageCodes = listOf("es"))
        val parts = displayName.split(", ")

        assertEquals(3, parts.size)
        assertEquals("Spanish", parts[0])
        assertEquals(listOf("French", "German"), parts.drop(1))
        assertTrue(parts.all { it.first().isUpperCase() })
    }

    @Test
    fun `UI-06 getDisplayName sorts alphabetically when no device language matches`() {
        val group = OcrModelGroup(
            id = "latin",
            languageCodes = listOf("pt", "ca", "it"),
            sizeInMb = 11f
        )

        assertEquals("Catalan, Italian, Portuguese", group.getDisplayName(emptyList()))
    }
}
