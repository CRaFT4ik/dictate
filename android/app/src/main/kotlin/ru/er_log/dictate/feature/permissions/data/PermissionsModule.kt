package ru.er_log.dictate.feature.permissions.data

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module
import org.koin.core.module.dsl.viewModel
import ru.er_log.dictate.feature.permissions.ui.PermissionsViewModel
import ru.er_log.dictate.feature.permissions.domain.PermissionsRepository

public val permissionsModule = module {
    viewModel { PermissionsViewModel(get()) }
    single<PermissionsRepository> { PermissionsRepositoryImpl(androidContext()) }
}
