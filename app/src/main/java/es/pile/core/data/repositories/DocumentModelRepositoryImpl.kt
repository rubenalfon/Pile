package es.pile.core.data.repositories

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import es.pile.DatabaseQueries
import es.pile.DocumentModel
import es.pile.core.domain.models.DeletedEntityType
import es.pile.core.domain.models.DocumentDetail
import es.pile.core.domain.models.DocumentStatus
import es.pile.core.domain.repositories.DeletedEntityRepository
import es.pile.core.domain.repositories.DocumentModelRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

class DocumentModelRepositoryImpl(
    private val databaseQueries: DatabaseQueries,
    private val deletedEntityRepository: DeletedEntityRepository,
    private val ioDispatcher: CoroutineDispatcher
) : DocumentModelRepository {
    override val documentModels: Flow<List<DocumentModel>> =
        databaseQueries.selectAllDocumentModels().asFlow().mapToList(ioDispatcher)

    override suspend fun getAllDocumentModels(): List<DocumentModel> = withContext(ioDispatcher) {
        databaseQueries.selectAllDocumentModels().executeAsList()
    }

    override fun getDocumentModelById(id: String): Flow<DocumentModel?> =
        databaseQueries.selectDocumentModelById(id).asFlow().mapToOneOrNull(ioDispatcher)


    override fun getDocumentModelsByPileId(pileId: String): Flow<List<DocumentModel>> =
        databaseQueries.selectDocumentModelsByPileId(pileId).asFlow()
            .mapToList(ioDispatcher)


    override fun getDocumentModelsByStatus(documentStatus: DocumentStatus): Flow<List<DocumentModel>> =
        databaseQueries.selectDocumentModelsByStatus(documentStatus).asFlow()
            .mapToList(ioDispatcher)


    override suspend fun insertDocumentModel(documentModel: DocumentModel) {
        withContext(ioDispatcher) {
            deletedEntityRepository.removeDeletedEntity(documentModel.id)
            databaseQueries.insertDocumentModel(
                id = documentModel.id,
                title = documentModel.title,
                imageIds = documentModel.imageIds,
                creationDateTime = documentModel.creationDateTime,
                recordModificationDateTime = documentModel.recordModificationDateTime,
                pagesModificationDateTime = documentModel.pagesModificationDateTime,
                documentStatus = documentModel.documentStatus,
                documentPileIds = documentModel.documentPileIds,
                documentDetails = documentModel.documentDetails,
                documentNote = documentModel.documentNote,
                ocrText = documentModel.ocrText,
                documentOrganizationIds = documentModel.documentOrganizationIds,
                isIncomingPdf = documentModel.isIncomingPdf
            )
        }
    }

    override suspend fun updateDocumentModel(documentModel: DocumentModel) {
        withContext(ioDispatcher) {
            databaseQueries.updateFullDocumentModel(
                title = documentModel.title,
                imageIds = documentModel.imageIds,
                recordModificationDateTime = documentModel.recordModificationDateTime,
                pagesModificationDateTime = documentModel.pagesModificationDateTime,
                documentStatus = documentModel.documentStatus,
                documentPileIds = documentModel.documentPileIds,
                documentDetails = documentModel.documentDetails,
                documentNote = documentModel.documentNote,
                ocrText = documentModel.ocrText,
                documentOrganizationIds = documentModel.documentOrganizationIds,
                isIncomingPdf = documentModel.isIncomingPdf,
                id = documentModel.id
            )
        }
    }

    override suspend fun updateTitle(id: String, title: String) {
        withContext(ioDispatcher) {
            databaseQueries.updateDocumentTitle(
                title = title,
                recordModificationDateTime = LocalDateTime.now(),
                id = id
            )
        }
    }

    override suspend fun updateNote(id: String, note: String) {
        withContext(ioDispatcher) {
            databaseQueries.updateDocumentNote(
                documentNote = note,
                recordModificationDateTime = LocalDateTime.now(),
                id = id
            )
        }
    }

    override suspend fun updateDetails(id: String, details: List<DocumentDetail>) {
        withContext(ioDispatcher) {
            databaseQueries.updateDocumentDetails(
                documentDetails = details,
                recordModificationDateTime = LocalDateTime.now(),
                id = id
            )
        }
    }

    override suspend fun updatePileIds(id: String, pileIds: List<String>) {
        withContext(ioDispatcher) {
            databaseQueries.updateDocumentPileIds(
                documentPileIds = pileIds,
                recordModificationDateTime = LocalDateTime.now(),
                id = id
            )
        }
    }

    override suspend fun updateOcrText(id: String, ocrText: String) {
        withContext(ioDispatcher) {
            databaseQueries.updateDocumentOcrText(ocrText = ocrText, id = id)
        }
    }

    override suspend fun deleteDocumentModel(id: String) {
        withContext(ioDispatcher) {
            val existingDoc = databaseQueries.selectDocumentModelById(id).executeAsOneOrNull()
            existingDoc?.imageIds?.forEach { imageId ->
                deletedEntityRepository.insertDeletedEntity(imageId, DeletedEntityType.IMAGE)
            }
            deletedEntityRepository.insertDeletedEntity(id, DeletedEntityType.DOCUMENT)
            databaseQueries.removeDocumentModel(id)
        }
    }
}