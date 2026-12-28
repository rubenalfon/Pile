package es.pile.core.di

import es.pile.core.domain.models.ImageCropData
import es.pile.core.domain.models.StringDetail
import org.junit.Test
import kotlin.test.assertEquals

/**
 * Unit tests for the defensive JSON [app.cash.sqldelight.ColumnAdapter]s.
 *
 * Regression coverage for the crash loop reported when a document ends up with
 * an empty (or otherwise corrupted) JSON field: decoding such values must never
 * throw, it must return a safe fallback, and re-encoding the fallback must
 * produce a valid payload that repairs the stored row on the next save.
 */
class ColumnAdaptersTest {

    private val stringListAdapter = StringListAdapter()
    private val documentDetailListAdapter = DocumentDetailListAdapter()
    private val imageCropDataAdapter = ImageCropDataAdapter()

    // region StringListAdapter

    @Test
    fun `string list survives encode-decode round trip`() {
        val original = listOf("img-1", "img-2", "img-3")
        assertEquals(original, stringListAdapter.decode(stringListAdapter.encode(original)))
    }

    @Test
    fun `string list adapter decodes valid json array`() {
        assertEquals(listOf("a", "b"), stringListAdapter.decode("""["a","b"]"""))
    }

    @Test
    fun `string list adapter falls back to empty list on empty string`() {
        assertEquals(emptyList(), stringListAdapter.decode(""))
    }

    @Test
    fun `string list adapter falls back to empty list on malformed json`() {
        assertEquals(emptyList(), stringListAdapter.decode("""["unclosed"""))
        assertEquals(emptyList(), stringListAdapter.decode("not json at all"))
        assertEquals(emptyList(), stringListAdapter.decode("{"))
    }

    @Test
    fun `string list adapter falls back to empty list on wrong shape json`() {
        // Valid JSON, but not an array of strings.
        assertEquals(emptyList(), stringListAdapter.decode("""{"a":1}"""))
        assertEquals(emptyList(), stringListAdapter.decode("42"))
    }

    @Test
    fun `re-encoding the string list fallback repairs the stored value`() {
        assertEquals("[]", stringListAdapter.encode(stringListAdapter.decode("")))
    }

    // endregion

    // region DocumentDetailListAdapter

    @Test
    fun `document details survive encode-decode round trip`() {
        val original = listOf(
            StringDetail(id = "d1", name = "Color", value = "Red"),
            StringDetail(id = "d2", name = "Size", value = "10")
        )
        assertEquals(
            original,
            documentDetailListAdapter.decode(documentDetailListAdapter.encode(original))
        )
    }

    @Test
    fun `document details adapter decodes valid json array`() {
        val decoded = documentDetailListAdapter.decode(
            """[{"type":"es.pile.core.domain.models.StringDetail","id":"d1","name":"Color","value":"Red"}]"""
        )
        assertEquals(listOf(StringDetail(id = "d1", name = "Color", value = "Red")), decoded)
    }

    @Test
    fun `document details adapter decodes empty json array`() {
        assertEquals(emptyList(), documentDetailListAdapter.decode("[]"))
    }

    @Test
    fun `document details adapter falls back to empty list on empty string`() {
        // The exact corruption from the issue: an empty documentDetails field
        // crashed the app on every cold start.
        assertEquals(emptyList(), documentDetailListAdapter.decode(""))
    }

    @Test
    fun `document details adapter falls back to empty list on malformed json`() {
        assertEquals(
            emptyList(),
            documentDetailListAdapter.decode("""[{"type":"es.pile.core.domain.models.StringDetail","id":""")
        )
        assertEquals(emptyList(), documentDetailListAdapter.decode("garbage"))
    }

    @Test
    fun `document details adapter falls back to empty list on wrong shape json`() {
        // Valid JSON, but not an array of details.
        assertEquals(emptyList(), documentDetailListAdapter.decode("""{"id":"d1"}"""))
        assertEquals(emptyList(), documentDetailListAdapter.decode("true"))
    }

    @Test
    fun `re-encoding the details fallback repairs the stored value`() {
        assertEquals("[]", documentDetailListAdapter.encode(documentDetailListAdapter.decode("")))
    }

    // endregion

    // region ImageCropDataAdapter

    @Test
    fun `crop data survives encode-decode round trip`() {
        val original = ImageCropData(x = 12, y = 34, width = 56, height = 78)
        assertEquals(original, imageCropDataAdapter.decode(imageCropDataAdapter.encode(original)))
    }

    @Test
    fun `crop data adapter decodes valid json object`() {
        assertEquals(
            ImageCropData(x = 1, y = 2, width = 3, height = 4),
            imageCropDataAdapter.decode("""{"x":1,"y":2,"width":3,"height":4}""")
        )
    }

    @Test
    fun `crop data adapter falls back to zero crop on empty string`() {
        assertEquals(ImageCropData(x = 0, y = 0, width = 0, height = 0), imageCropDataAdapter.decode(""))
    }

    @Test
    fun `crop data adapter falls back to zero crop on malformed json`() {
        assertEquals(ImageCropData(x = 0, y = 0, width = 0, height = 0), imageCropDataAdapter.decode("{\"x\":"))
        assertEquals(ImageCropData(x = 0, y = 0, width = 0, height = 0), imageCropDataAdapter.decode("nope"))
    }

    @Test
    fun `crop data adapter falls back to zero crop on wrong shape json`() {
        // Valid JSON, but missing required fields or the wrong shape.
        assertEquals(
            ImageCropData(x = 0, y = 0, width = 0, height = 0),
            imageCropDataAdapter.decode("""{"x":1,"y":2}""")
        )
        assertEquals(
            ImageCropData(x = 0, y = 0, width = 0, height = 0),
            imageCropDataAdapter.decode("""[1,2,3,4]""")
        )
    }

    @Test
    fun `re-encoding the crop fallback repairs the stored value`() {
        assertEquals(
            """{"x":0,"y":0,"width":0,"height":0}""",
            imageCropDataAdapter.encode(imageCropDataAdapter.decode(""))
        )
    }

    // endregion
}