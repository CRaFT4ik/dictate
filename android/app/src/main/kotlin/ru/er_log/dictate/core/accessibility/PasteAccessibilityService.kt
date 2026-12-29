package ru.er_log.dictate.core.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.text.InputType
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import android.view.accessibility.AccessibilityNodeInfo as Node
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.util.concurrent.atomic.AtomicReference
import ru.er_log.dictate.core.overlay.FloatingButtonService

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
    @Volatile private var session: InputSession? = null
    @Volatile private var sensitive = false

    @RequiresApi(33)
    override fun onCreateInputMethod(): InputMethod = object : InputMethod(this) {
        override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
            super.onStartInput(attribute, restarting)
            val owner = attribute.packageName
            val previous = session
            sensitive = passwordType(attribute.inputType)
            session = when {
                sensitive || owner.isNullOrEmpty() || attribute.inputType == InputType.TYPE_NULL -> null
                restarting && previous?.owner == owner && previous.fieldId == attribute.fieldId -> previous
                else -> InputSession(owner, attribute.fieldId)
            }
            changes.trySend(Unit)
        }

        override fun onFinishInput() {
            super.onFinishInput()
            session = null
            sensitive = false
            changes.trySend(Unit)
        }
    }

    override fun onServiceConnected() {
        holder.set(this)
        connected.value = true
        watcher?.cancel()
        watcher = CoroutineScope(Dispatchers.Main.immediate).launch {
            FloatingButtonService.onResume(this@PasteAccessibilityService)
            focused.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { watching ->
                if (!watching) {
                    focused.value = null
                    return@collectLatest
                }
                var retry = 0
                while (isActive) {
                    val previous = target
                    val input = session
                    val next = withContext(Dispatchers.IO) { readEditor(input, previous) }
                    if (holder.get() !== this@PasteAccessibilityService) return@collectLatest
                    if (session !== input) continue
                    focused.value = next
                    // A focus event can precede the new accessibility tree, with
                    // no subsequent IME event when using a physical keyboard.
                    // Retry briefly, then sleep until a relevant event if idle.
                    val timeout = when {
                        retry == 0 -> 80L
                        next?.target == null && retry == 1 -> 120L
                        next?.target == null && retry == 2 -> 240L
                        next?.target != null || next?.keyboardVisible == true -> 1200L
                        else -> null
                    }
                    val changed = if (timeout == null) {
                        changes.receive()
                        true
                    } else withTimeoutOrNull(timeout) { changes.receive() } != null
                    if (changed) {
                        retry = 0
                        delay(40)
                    } else if (retry < 3) retry++
                }
            }
        }
    }

    private fun unlocked() = getSystemService(PowerManager::class.java).isInteractive &&
        !getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun Node.isSensitiveField() = isPassword || passwordType(inputType)

    private fun Node.acceptsText() = isFocused && isVisibleToUser && isEnabled && !isSensitiveField() &&
        (isEditable || actionList.any { it.id == Node.ACTION_SET_TEXT })

    // Some Compose hosts expose focus only through their virtual child tree.
    private fun inputNode(): Node? {
        val direct = findFocus(Node.FOCUS_INPUT)
        if (direct != null && (direct.isSensitiveField() || direct.acceptsText())) return direct
        return rootInActiveWindow?.findFocus(Node.FOCUS_INPUT) ?: direct
    }

    private inline fun <T> query(block: () -> T?): T? = try {
        if (sensitive || !unlocked()) null else block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IllegalStateException) {
        null
    } catch (_: SecurityException) {
        null
    }

    @Suppress("DEPRECATION")
    private fun readEditor(input: InputSession?, previous: InputTarget?): Editor? = query {
        val snapshot = windows
        try {
            val keyboard = snapshot.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            val node = inputNode()
            if (node != null && (node.isSensitiveField() || !node.isEnabled)) return@query null
            val field = node?.takeIf { it.acceptsText() }
            val candidate = if (field != null) {
                val sameApp = input?.takeIf { it.owner == field.packageName?.toString() }
                InputTarget(field.windowId, field.hashCode(), sameApp)
            } else {
                // A virtual editor may have a live IME connection but no
                // editable accessibility node. Require its own focused window.
                val app = snapshot.firstOrNull {
                    it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION
                }
                // During IME transitions findFocus may briefly return nothing
                // even though the same application window still has focus.
                // Keep only visual continuity. Never reuse the previous target.
                if (input == null || app == null) {
                    val unresolved = node == null || !node.isVisibleToUser
                    return@query if (keyboard || (app != null && unresolved)) Editor(null, keyboard) else null
                }
                if (app.root?.packageName?.toString() != input.owner) return@query null
                InputTarget(app.id, null, input)
            }
            val stable = previous?.takeIf { it.sameEditor(candidate) } ?: candidate
            Editor(stable, keyboard)
        } finally {
            if (Build.VERSION.SDK_INT < 33) snapshot.forEach { it.recycle() }
        }
    }

    internal fun focusedInput(): Node? = query { inputNode()?.takeIf { it.acceptsText() } }

    internal fun stillFocused(expected: InputTarget): Boolean {
        if (target !== expected || expected.session == null || expected.session !== session) return false
        return readEditor(session, expected)?.target === expected && session === expected.session
    }

    internal fun sameSession(expected: InputTarget): Boolean =
        target === expected && session === expected.session && !sensitive && unlocked()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // The XML subscription excludes content and selection events.
        if (focused.subscriptionCount.value > 0) changes.trySend(Unit)
    }

    private fun disconnect() {
        watcher?.cancel()
        watcher = null
        session = null
        sensitive = false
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
