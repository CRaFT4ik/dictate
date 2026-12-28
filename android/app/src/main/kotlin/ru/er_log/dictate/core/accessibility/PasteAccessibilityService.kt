package ru.er_log.dictate.core.accessibility

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.accessibility.AccessibilityNodeInfo as Node
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.concurrent.atomic.AtomicReference
import ru.er_log.dictate.core.overlay.FloatingButtonService

// Identity changes on each focus transition, including a return to the same field.
// Never retain a node, its contents, or the user's selection while watching focus.
internal class InputTarget(val window: Int, val node: Int) {
    fun matches(candidate: Node) = window == candidate.windowId && node == candidate.hashCode()
}

internal data class Editor(val target: InputTarget, val keyboardVisible: Boolean)

class PasteAccessibilityService : AccessibilityService() {
    companion object {
        internal val connected = MutableStateFlow(false)
        internal val holder = AtomicReference<PasteAccessibilityService?>()
        private val focused = MutableStateFlow<Editor?>(null)
        internal val editor = focused.asStateFlow()
        internal val target get() = focused.value?.target
    }

    private val changes = Channel<Unit>(Channel.CONFLATED)
    private var watcher: Job? = null

    override fun onServiceConnected() {
        holder.set(this)
        connected.value = true
        watcher?.cancel()
        watcher = CoroutineScope(Dispatchers.Main.immediate).launch {
            // Restore the bound window when Android reconnects Accessibility
            // after process death, even if the settings activity is not open.
            FloatingButtonService.onResume(this@PasteAccessibilityService)
            // Only inspect focus while a floating window is subscribed.
            focused.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { watching ->
                if (!watching) {
                    focused.value = null
                    return@collectLatest
                }
                while (isActive) {
                    val previous = target
                    val next = withContext(Dispatchers.IO) {
                        stableInput(previous)?.let { node ->
                            val field = previous?.takeIf { it.matches(node) }
                                ?: InputTarget(node.windowId, node.hashCode())
                            Editor(field, keyboardVisible())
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

    // The overlay is not focusable. Check the system IME window, not the
    // overlay's insets or the input connection, which survives pressing Back.
    @Suppress("DEPRECATION")
    private fun keyboardVisible(): Boolean = try {
        val snapshot = windows
        try {
            snapshot.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
        } finally {
            if (android.os.Build.VERSION.SDK_INT < 33) snapshot.forEach { it.recycle() }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: IllegalStateException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun unlocked() = getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun Node.acceptsText() = isFocused && isVisibleToUser && isEnabled && !isPassword &&
        (isEditable || actionList.any { it.id == Node.ACTION_SET_TEXT })

    // Insertion always checks the live editor without waiting for a focus recovery.
    internal fun focusedInput(): Node? = try {
        if (unlocked()) findFocus(Node.FOCUS_INPUT)?.takeIf { it.acceptsText() } else null
    } catch (_: IllegalStateException) {
        null
    } catch (_: SecurityException) {
        null
    }

    // An IME editing a selection can briefly invalidate the accessibility snapshot.
    // Retry only an absent node in the same window, never a known ineligible field.
    private suspend fun stableInput(previous: InputTarget?): Node? {
        try {
            for (attempt in 0..3) {
                if (!unlocked()) return null
                val node = findFocus(Node.FOCUS_INPUT)
                if (node != null) return node.takeIf { it.acceptsText() }
                if (previous == null || attempt == 3 || rootInActiveWindow?.windowId != previous.window) return null
                delay(60)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IllegalStateException) {
            return null
        } catch (_: SecurityException) {
            return null
        }
        return null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (focused.subscriptionCount.value == 0) return
        // Cursor motion in the current editor is not a focus transition. The periodic
        // check still covers editors that omit focus events.
        if (event != null && event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED &&
            !event.isPassword && event.windowId == target?.window) return
        changes.trySend(Unit)
    }

    private fun disconnect() {
        watcher?.cancel()
        watcher = null
        if (holder.compareAndSet(this, null)) {
            FloatingButtonService.detach(this)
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
