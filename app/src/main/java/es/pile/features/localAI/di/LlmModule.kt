package es.pile.features.localAI.di

import es.pile.core.data.repositories.LlmModelRepositoryImpl
import es.pile.core.domain.repositories.LlmModelRepository
import es.pile.features.localAI.data.engine.LiteRTLlmEngine
import es.pile.features.localAI.data.workers.LlmExtractionWorker
import es.pile.features.localAI.domain.engine.LlmEngineProvider
import es.pile.features.localAI.domain.usecases.ExtractDocumentDetailsUseCase
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.dsl.worker
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val llmModule = module {
    single<LlmModelRepository> { 
        LlmModelRepositoryImpl(
            appContext = androidContext(),
            settingsRepository = get(),
            fileDownloader = get(),
            ioDispatcher = get(),
            downloadCoordinator = get(),
            externalScope = get()
        ) 
    }
    singleOf(::LiteRTLlmEngine) { bind<LlmEngineProvider>() }

    factoryOf(::ExtractDocumentDetailsUseCase)

    worker {
        LlmExtractionWorker(
            context = androidContext(),
            workerParams = get(),
            extractDocumentDetailsUseCase = get()
        )
    }
}
