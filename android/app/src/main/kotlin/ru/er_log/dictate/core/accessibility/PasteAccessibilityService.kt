package ru.er_log.dictate.core.accessibility

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo as Node
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.concurrent.atomic.AtomicReference

// Identity changes on each focus transition, including a return to the same field.
// Never retain a node, its contents, or the user's selection while watching focus.
internal class InputTarget(val window: Int, val node: Int) {
    fun matches(candidate: Node) = window == candidate.windowId && node == candidate.hashCode()
}

class PasteAccessibilityService : AccessibilityService() {
    companion object {
        internal val connected = MutableStateFlow(false)
        internal val holder = AtomicReference<PasteAccessibilityService?>()
        private val focused = MutableStateFlow<InputTarget?>(null)
        internal val target = focused.asStateFlow()
    }

    private val changes = Channel<Unit>(Channel.CONFLATED)
    private var watcher: Job? = null

    override fun onServiceConnected() {
        holder.set(this)
        connected.value = true
        watcher?.cancel()
        watcher = CoroutineScope(Dispatchers.Main.immediate).launch {
            // Only inspect focus while a floating window is subscribed.
            focused.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { watching ->
                if (!watching) {
                    focused.value = null
                    return@collectLatest
                }
                while (isActive) {
                    val previous = focused.value
                    val next = withContext(Dispatchers.IO) {
                        focusedInput()?.let { node ->
                            previous?.takeIf { it.matches(node) } ?: InputTarget(node.windowId, node.hashCode())
                        }
                    }
                    if (holder.get() !== this@PasteAccessibilityService) return@collectLatest
                    focused.value = next
                    // Some editors clear focus without sending a matching focus event.
                    // Recheck only while visible, and coalesce bursts of layout events.
                    if (next == null) changes.receive()
                    else withTimeoutOrNull(400) { changes.receive() }
                    delay(60)
                }
            }
        }
    }

    internal fun focusedInput(): Node? {
        if (!getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null
        return try {
            findFocus(Node.FOCUS_INPUT)?.takeIf { node ->
                node.isFocused && node.isVisibleToUser && node.isEnabled && !node.isPassword &&
                    (node.isEditable || node.actionList.any { it.id == Node.ACTION_SET_TEXT })
            }
        } catch (_: IllegalStateException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (focused.subscriptionCount.value > 0) changes.trySend(Unit)
    }

    private fun disconnect() {
        watcher?.cancel()
        watcher = null
        if (holder.compareAndSet(this, null)) {
            connected.value = false
            focused.value = null
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    override fun onInterrupt() = Unit
}
