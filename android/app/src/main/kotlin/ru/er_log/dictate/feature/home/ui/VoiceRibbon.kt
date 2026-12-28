package ru.er_log.dictate.feature.home.ui

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.*

/** Same layered ribbon, gradient, phase and attack/release envelope as ui/src/app.js. */
@Composable
internal fun VoiceRibbon(level: StateFlow<Float>, live: Boolean, busy: Boolean, modifier: Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mesh = remember { Ribbon() }
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(lifecycle, live, busy) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = 0L
            val animate = ValueAnimator.areAnimatorsEnabled()
            do {
                withFrameMillis { now ->
                    if (last == 0L || now > last) {
                        val dt = ((now - last) / 1000.0).coerceIn(0.0, 0.1)
                        last = now
                        val target = if (live) level.value.toDouble() else 0.0
                        mesh.energy += (target - mesh.energy) *
                            (1 - exp(-dt / if (target > mesh.energy) 0.038 else 0.34))
                        if (animate) mesh.phase += dt * (if (busy) 1.8 else 0.62 + 1.55 * mesh.energy)
                        frame++
                    }
                }
                if (animate && !live && !busy) kotlinx.coroutines.delay(24L)
                else if (live || busy && animate) kotlinx.coroutines.delay(1L)
            } while (animate || live)
        }
    }
    val gradient = remember { Brush.horizontalGradient(listOf(Color(0x3360D7CD), Color(0xFF63DFDE),
        Color(0xFFA0FFCD), Color(0xFF54E2B9), Color(0x3340C0BD))) }
    Canvas(modifier) {
        if (frame == 0) return@Canvas
        val thin = Stroke(0.82.dp.toPx(), cap = StrokeCap.Round)
        val thick = Stroke(1.45.dp.toPx(), cap = StrokeCap.Round)
        for (i in 0..32) {
            val layer = i / 32.0
            val opacity = 0.085 + mesh.energy * 0.16 + 0.64 * abs(2 * layer - 1).pow(5)
            drawPath(mesh.path(layer, size.width, size.height), gradient, opacity.toFloat(),
                style = if (i == 0 || i == 32) thick else thin)
        }
    }
}

private class Ribbon {
    private val curve = Path()
    private val envelope = DoubleArray(181) { sin(PI * it / 180).pow(1.6) }
    var phase = 0.0
    var energy = 0.0

    fun path(layer: Double, width: Float, height: Float): Path {
        curve.reset()
        val f = layer + (layer - 0.5) * energy * 0.28
        for (i in envelope.indices) {
            val x = i / 180.0
            val v = sin(x * 13 + 1.8 + 1.85 * f + phase * 0.82) * 0.58 +
                sin(x * 24 - 2.8 * f - phase * 0.76) * 0.38 + sin(x * 39 + phase * 0.5 + 3 * f) * 0.14
            val ripple = sin(x * 19 - 3 * f + phase * 0.55) * 0.1
            val offset = (0.055 + 0.42 * energy) * (envelope[i] * v + ripple)
            val delta = if (abs(offset) <= 0.38) offset
                else sign(offset) * (0.38 + 0.09 * tanh((abs(offset) - 0.38) / 0.09))
            val y = height * (0.52 + delta).toFloat()
            if (i == 0) curve.moveTo(0f, y) else curve.lineTo(width * x.toFloat(), y)
        }
        return curve
    }
}
