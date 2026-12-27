package es.pile.core.di

import app.cash.sqldelight.ColumnAdapter
import es.pile.core.domain.models.DocumentDetail
import es.pile.core.domain.models.ImageCropData
import io.github.aakira.napier.Napier
import kotlinx.serialization.json.Json

/**
 * SQLDelight column adapters that persist lists and crop data as JSON strings.
 *
 * Decoding is defensive: if a stored value is corrupted (e.g. an empty string
 * left behind by an interrupted write or import), the adapter logs the failure
 * and returns a safe fallback instead of crashing the app on every launch.
 * The corrupted row is repaired naturally the next time the entity is saved,
 * since encoding always produces a valid JSON payload.
 */

/** Adapter for JSON string arrays (image ids, pile ids, organization ids). */
internal class StringListAdapter : ColumnAdapter<List<String>, String> {
    override fun decode(databaseValue: String): List<String> {
        return try {
            Json.decodeFromString(databaseValue)
        } catch (e: Exception) {
            Napier.w("StringListAdapter: failed to decode corrupted value, returning empty list", e)
            emptyList()
        }
    }

    override fun encode(value: List<String>): String {
        return Json.encodeToString(value)
    }
}

/** Adapter for JSON arrays of [DocumentDetail]. */
internal class DocumentDetailListAdapter : ColumnAdapter<List<DocumentDetail>, String> {
    override fun decode(databaseValue: String): List<DocumentDetail> {
        return try {
            Json.decodeFromString(databaseValue)
        } catch (e: Exception) {
            Napier.w("DocumentDetailListAdapter: failed to decode corrupted details, returning empty list", e)
            emptyList()
        }
    }

    override fun encode(value: List<DocumentDetail>): String {
        return Json.encodeToString(value)
    }
}

/** Adapter for a single JSON [ImageCropData] object. */
internal class ImageCropDataAdapter : ColumnAdapter<ImageCropData, String> {
    override fun decode(databaseValue: String): ImageCropData {
        return try {
            Json.decodeFromString(databaseValue)
        } catch (e: Exception) {
            Napier.w("ImageCropDataAdapter: failed to decode corrupted crop, returning default crop", e)
            ImageCropData(x = 0, y = 0, width = 0, height = 0)
        }
    }

    override fun encode(value: ImageCropData): String {
        return Json.encodeToString(value)
    }
}