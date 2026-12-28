package es.pile.features.documentDetail.domain.useCases

import es.pile.DocumentModel
import es.pile.core.domain.models.DocumentStatusConstants
import es.pile.core.domain.repositories.DocumentModelRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.LocalDateTime

class ManageDocumentPileUseCaseTest {

    private val documentModelRepository: DocumentModelRepository = mockk()
    @OptIn(ExperimentalCoroutinesApi::class)
    private val testDispatcher = UnconfinedTestDispatcher()
    private val manageDocumentPileUseCase = ManageDocumentPileUseCase(
        testDispatcher,
        documentModelRepository
    )

    private fun createDocument(pileIds: List<String>, date: LocalDateTime) = DocumentModel(
        id = "doc1",
        title = "Title",
        imageIds = emptyList(),
        creationDateTime = date,
        recordModificationDateTime = date,
        pagesModificationDateTime = date,
        documentStatus = DocumentStatusConstants.SAVED,
        documentPileIds = pileIds,
        documentDetails = emptyList(),
        documentNote = "",
        ocrText = "",
        documentOrganizationIds = emptyList(),
        isIncomingPdf = false
    )

    @Test
    fun `invoke should add pileId if not present`() = runTest {
        // Given
        val oldDate = LocalDateTime.now().minusDays(2)
        val doc = createDocument(pileIds = listOf("p1"), date = oldDate)
        coEvery { documentModelRepository.updatePileIds(any(), any()) } returns Unit

        // When
        manageDocumentPileUseCase(doc, "p2")

        // Then
        coVerify {
            documentModelRepository.updatePileIds(
                id = "doc1",
                pileIds = listOf("p1", "p2")
            )
        }
    }

    @Test
    fun `invoke should remove pileId if present`() = runTest {
        // Given
        val oldDate = LocalDateTime.now().minusDays(2)
        val doc = createDocument(pileIds = listOf("p1", "p2"), date = oldDate)
        coEvery { documentModelRepository.updatePileIds(any(), any()) } returns Unit

        // When
        manageDocumentPileUseCase(doc, "p1")

        // Then
        coVerify {
            documentModelRepository.updatePileIds(
                id = "doc1",
                pileIds = listOf("p2")
            )
        }
    }
}
