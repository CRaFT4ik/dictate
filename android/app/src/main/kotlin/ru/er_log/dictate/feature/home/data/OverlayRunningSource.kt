package ru.er_log.dictate.feature.home.data

import kotlinx.coroutines.flow.Flow
import ru.er_log.dictate.core.overlay.FloatingButtonService

public interface OverlayRunningSource {
    val isRunning: Flow<Boolean>
}

public class OverlayRunningSourceImpl : OverlayRunningSource {
    override val isRunning = FloatingButtonService.isRunning
}
