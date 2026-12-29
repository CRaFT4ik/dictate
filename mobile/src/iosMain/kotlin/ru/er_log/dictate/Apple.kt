@file:OptIn(kotlinx.cinterop.BetaInteropApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package ru.er_log.dictate

import androidx.compose.ui.window.ComposeUIViewController
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import platform.UIKit.UIViewController
import platform.darwin.DISPATCH_QUEUE_PRIORITY_HIGH
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue

// The keyboard is waiting for this result even when the host app is in
// the background. Keep inference off the UI queue at user-initiated QoS.
private object SpeechDispatcher : CoroutineDispatcher() {
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_HIGH.toLong(), 0u)) {
            kotlinx.cinterop.autoreleasepool { block.run() }
        }
    }
}

fun makeClient(platform: MobilePlatform): MobileClient =
    MobileClient(platform, ::loadAppleEngine, worker = SpeechDispatcher)
fun screen(client: MobileClient): UIViewController = ComposeUIViewController { MobileApp(client) }
