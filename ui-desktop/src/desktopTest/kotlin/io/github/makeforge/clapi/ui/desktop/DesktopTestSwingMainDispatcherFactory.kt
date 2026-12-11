// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.desktop

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.internal.MainDispatcherFactory
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.coroutines.CoroutineContext

/**
 * Test-only [MainDispatcherFactory] for `:ui-desktop:desktopTest`.
 *
 * `nucleus.window-runtime` registers `TaoMainDispatcherFactory` with `loadPriority = 100`,
 * overriding `kotlinx-coroutines-swing` (`0`). Because `nucleusApplication` is not started
 * during JUnit / `SkikoComposeUiTest` runs, `TaoMainDispatcher` falls back to its
 * `Nucleus-Tao-Main-Fallback` thread and invokes `Snapshot.sendApplyNotifications()` off the
 * AWT EDT (`AWT-EventQueue-0`), racing with `SkikoComposeUiTest`'s `SnapshotStateObserver`.
 *
 * Using `loadPriority = 1_000` beats `TaoMainDispatcherFactory` (`100`) while staying below
 * `TestMainDispatcherFactory` (`Int.MAX_VALUE - 1`), so `Dispatchers.setMain(...)` continues
 * to work and default `Dispatchers.Main` executes on the AWT EDT matching `SkikoComposeUiTest`.
 */
@OptIn(InternalCoroutinesApi::class)
class DesktopTestSwingMainDispatcherFactory : MainDispatcherFactory {
    override val loadPriority: Int = 1_000

    override fun createDispatcher(allFactories: List<MainDispatcherFactory>): MainCoroutineDispatcher =
        DesktopTestSwingMainDispatcher

    override fun hintOnError(): String = "Desktop test AWT EDT Main dispatcher failed to initialize."
}

@OptIn(InternalCoroutinesApi::class, ExperimentalCoroutinesApi::class)
private sealed class BaseDesktopTestSwingDispatcher : MainCoroutineDispatcher(), Delay {
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        SwingUtilities.invokeLater(block)
    }

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val future = delayScheduler.schedule(
            {
                SwingUtilities.invokeLater {
                    with(continuation) { resumeUndispatched(Unit) }
                }
            },
            timeMillis.coerceAtLeast(0L),
            TimeUnit.MILLISECONDS,
        )
        continuation.invokeOnCancellation { future.cancel(false) }
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
        val future = delayScheduler.schedule(
            { SwingUtilities.invokeLater(block) },
            timeMillis.coerceAtLeast(0L),
            TimeUnit.MILLISECONDS,
        )
        return DisposableHandle { future.cancel(false) }
    }

    companion object {
        private val delayScheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "Clapi-DesktopTest-MainDelay").apply { isDaemon = true }
        }
    }
}

private object DesktopTestSwingMainDispatcher : BaseDesktopTestSwingDispatcher() {
    override val immediate: MainCoroutineDispatcher
        get() = ImmediateDesktopTestSwingMainDispatcher

    override fun toString(): String = "DesktopTestSwingMain"
}

private object ImmediateDesktopTestSwingMainDispatcher : BaseDesktopTestSwingDispatcher() {
    override val immediate: MainCoroutineDispatcher
        get() = this

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = !SwingUtilities.isEventDispatchThread()

    override fun toString(): String = "DesktopTestSwingMain.immediate"
}
