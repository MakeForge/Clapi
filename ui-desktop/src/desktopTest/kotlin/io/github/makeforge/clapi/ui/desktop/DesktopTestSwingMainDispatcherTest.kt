// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.desktop

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import javax.swing.SwingUtilities
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopTestSwingMainDispatcherTest {

    @Test
    fun dispatchersMainRunsOnAwtEventDispatchThreadAndNotNucleusFallback() = runBlocking {
        val (isEdt, threadName) = withContext(Dispatchers.Main) {
            delay(5)
            SwingUtilities.isEventDispatchThread() to Thread.currentThread().name
        }
        assertTrue(isEdt, "Expected Dispatchers.Main to execute on AWT EDT in desktopTest, got thread '$threadName'")
        assertFalse(
            threadName.contains("Nucleus-Tao-Main-Fallback"),
            "Dispatchers.Main must not fall back to Nucleus-Tao-Main-Fallback in desktopTest (got '$threadName')",
        )
    }
}
