package ru.er_log.dictate.core.transcribe

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import ru.er_log.dictate.core.models.ModelStore

public val transcribeModule = module {
    single { ModelStore(androidContext()) }
    single { DictationSession(androidContext(), get(), get(), get(), get(), get(), get(), get()) }
    single<DictateRepository> { DictateRepositoryImpl(get()) }
}
