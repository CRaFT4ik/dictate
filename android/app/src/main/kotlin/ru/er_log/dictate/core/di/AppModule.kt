package ru.er_log.dictate.core.di

import org.koin.dsl.module
import org.koin.android.ext.koin.androidContext
import ru.er_log.dictate.core.updates.Updates
import ru.er_log.dictate.core.updates.UpdateInstaller
import ru.er_log.dictate.core.accessibility.accessibilityModule
import ru.er_log.dictate.core.audio.audioModule
import ru.er_log.dictate.core.db.dbModule
import ru.er_log.dictate.core.prefs.prefsModule
import ru.er_log.dictate.core.transcribe.transcribeModule
import ru.er_log.dictate.feature.permissions.data.permissionsModule
import ru.er_log.dictate.feature.settings.settingsModule
import ru.er_log.dictate.feature.stats.data.statsModule

val appModule = module {
    single { UpdateInstaller(androidContext()) }
    single { Updates(androidContext(), get()) }
    includes(
        audioModule,
        dbModule,
        prefsModule,
        accessibilityModule,
        transcribeModule,
        statsModule,
        permissionsModule,
        settingsModule,
    )
}
