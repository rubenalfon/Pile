package es.pile.features.ocr.data.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Picture
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.pile.core.domain.models.ocr.OcrModelFiles
import es.pile.core.domain.models.ocr.OcrModelGroup
import es.pile.core.domain.models.ocr.OcrModelGroupState
import es.pile.core.domain.repositories.OcrModelRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnnxOcrEngineInstrumentedTest {

    private val fakeRepository = object : OcrModelRepository {
        override val ocrModelGroupsState: Flow<List<OcrModelGroupState>> = flowOf(emptyList())
        override val activeModelGroupIds: Flow<Set<String>> = flowOf(emptySet())
        override fun getSupportedModelGroups(): List<OcrModelGroup> = emptyList()
        override suspend fun getModelFiles(modelGroupId: String): OcrModelFiles? = null
        override suspend fun toggleModelGroupSelection(modelGroupId: String) = Unit
        override suspend fun downloadModel(modelGroupId: String) = Unit
        override suspend fun deleteModel(modelGroupId: String) = Unit
    }

    @Test
    fun ocr09_emptyModelSetNeverRecyclesCallerBitmap() = runBlocking {
        val engine = OnnxOcrEngine(fakeRepository)
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(Color.WHITE)

        val result = engine.runOcr(bitmap, emptySet())

        assertTrue(result.fullText.isEmpty())
        assertTrue(result.blocks.isEmpty())
        assertFalse(bitmap.isRecycled)
        bitmap.recycle()
    }

    @Test
    fun ocr08_hardwareBitmapWithEmptyModelSetDoesNotCrashOrRecycle() = runBlocking {
        val engine = OnnxOcrEngine(fakeRepository)
        val picture = Picture()
        val c = picture.beginRecording(32, 32)
        c.drawColor(Color.WHITE)
        picture.endRecording()
        val hwBitmap = Bitmap.createBitmap(picture)

        val result = engine.runOcr(hwBitmap, emptySet())

        assertTrue(result.blocks.isEmpty())
        assertFalse(hwBitmap.isRecycled)
        hwBitmap.recycle()
    }
}
