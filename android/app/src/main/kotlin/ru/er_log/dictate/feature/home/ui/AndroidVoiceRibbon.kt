package ru.er_log.dictate.feature.home.ui

import android.animation.ValueAnimator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun VoiceRibbon(level: StateFlow<Float>, live: Boolean, busy: Boolean, modifier: Modifier) =
    VoiceRibbon(level, live, busy, modifier, ValueAnimator.areAnimatorsEnabled())
