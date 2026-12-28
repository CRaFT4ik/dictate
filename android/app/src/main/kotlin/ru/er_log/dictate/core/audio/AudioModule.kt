package ru.er_log.dictate.core.audio

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

public val audioModule = module {
    factory { AudioCapture(androidContext()) }
}
