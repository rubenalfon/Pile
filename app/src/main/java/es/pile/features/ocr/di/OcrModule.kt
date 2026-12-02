package es.pile.features.ocr.di

import es.pile.features.ocr.data.engine.OnnxOcrEngine
import es.pile.features.ocr.data.workers.OcrWorker
import es.pile.features.ocr.domain.usecases.UpdateDocumentOcrTextUseCase
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.core.module.dsl.factoryOf
import org.koin.dsl.module

val ocrModule = module {
    single { OnnxOcrEngine(get()) }

    workerOf(::OcrWorker)

    factoryOf(::UpdateDocumentOcrTextUseCase)
}
