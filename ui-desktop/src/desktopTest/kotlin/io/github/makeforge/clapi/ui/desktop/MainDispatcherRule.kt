// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * Sets `Dispatchers.Main` for desktop Compose UI tests using standard `kotlinx-coroutines-test`
 * so editor background tasks (e.g. `IdleLexer`) do not fall back to Nucleus's
 * `TaoMainDispatcher` fallback thread, whose `Snapshot.sendApplyNotifications()` calls can race
 * with `SkikoComposeUiTest`'s `SnapshotStateObserver`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(Dispatchers.Default.limitedParallelism(1))
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
