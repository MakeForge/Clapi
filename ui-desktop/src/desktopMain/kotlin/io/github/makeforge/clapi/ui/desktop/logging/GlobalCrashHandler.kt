package io.github.makeforge.clapi.ui.desktop.logging

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import io.github.makeforge.clapi.core.logging.AppLogging
import io.github.makeforge.clapi.ui.shared.components.CrashReportContent
import io.github.makeforge.clapi.ui.shared.i18n.AppLanguage
import io.github.makeforge.clapi.ui.shared.state.AppTheme
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.ClapiTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.awt.Window
import java.io.File
import java.lang.management.ManagementFactory
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * Global crash coordinator that catches, logs, and displays crash dialogs for unhandled exceptions.
 */
object GlobalCrashHandler {

    private val isDialogShowing = AtomicBoolean(false)
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    @Volatile
    private var crashListener: ((Throwable) -> Unit)? = null

    @Volatile
    private var capturedLaunchArgs: List<String> = emptyList()

    @Volatile
    var currentTheme: AppTheme = AppTheme.DARK

    @Volatile
    var currentLanguage: AppLanguage = AppLanguage.EN

    @Volatile
    var showDialogOnException: Boolean = true

    /**
     * Captures the original CLI arguments passed to `main(args)` so [restartApplication]
     * preserves them even when `ProcessHandle.info().arguments()` is unavailable or empty.
     */
    fun captureLaunchArgs(args: Array<String>) {
        capturedLaunchArgs = args.toList()
    }

    /**
     * Registers an optional listener to receive uncaught exceptions (e.g. for testing or diagnostics).
     */
    fun registerListener(listener: (Throwable) -> Unit) {
        crashListener = listener
    }

    /**
     * Unregisters the UI crash listener.
     */
    fun unregisterListener() {
        crashListener = null
    }

    /**
     * Handles an uncaught exception:
     * 1. Prints stack trace to standard error.
     * 2. Logs via [AppLogging] logger ("CrashHandler") to ensure persistence in log files.
     * 3. Dispatches the exception to the registered crash listener.
     * 4. Triggers the crash dialog callback if enabled.
     */
    fun handleException(throwable: Throwable, threadName: String? = null, window: Window? = null) {
        throwable.printStackTrace()
        runCatching {
            AppLogging.logger("CrashHandler").error(throwable) {
                if (threadName != null) {
                    "Uncaught fatal exception on thread '$threadName': ${throwable.message}"
                } else {
                    "Uncaught fatal exception in window: ${throwable.message}"
                }
            }
        }

        val listener = crashListener
        if (listener != null) {
            runCatching {
                listener(throwable)
            }.onFailure {
                mainScope.launch {
                    listener(throwable)
                }
            }
        }

        showCrashDialog(throwable, window)
    }

    internal fun isJavaExecutable(executablePath: String): Boolean {
        val fileName = executablePath
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .lowercase()
        return fileName == "java" || fileName == "java.exe" || fileName == "javaw" || fileName == "javaw.exe"
    }

    internal fun parseSunJavaCommand(
        rawSunCommand: String,
        launchArgs: List<String> = emptyList(),
    ): Pair<String, List<String>> {
        val trimmed = rawSunCommand.trim()
        if (trimmed.isEmpty()) return "" to emptyList()

        if (launchArgs.isNotEmpty()) {
            val argsSuffix = " " + launchArgs.joinToString(" ")
            if (trimmed.endsWith(argsSuffix)) {
                val target = trimmed.removeSuffix(argsSuffix).trim()
                if (target.isNotEmpty()) {
                    return target to launchArgs
                }
            }
        }

        if (trimmed.endsWith(".jar", ignoreCase = true)) {
            return trimmed to launchArgs
        }

        val jarSplitIndex = trimmed.lowercase().indexOf(".jar ")
        if (jarSplitIndex >= 0) {
            val jarPath = trimmed.substring(0, jarSplitIndex + 4).trim()
            val trailingArgs = trimmed.substring(jarSplitIndex + 5)
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }
            return jarPath to if (launchArgs.isNotEmpty()) launchArgs else trailingArgs
        }

        val parts = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
        val mainTarget = parts.firstOrNull().orEmpty()
        val parsedArgs = if (launchArgs.isNotEmpty()) launchArgs else parts.drop(1)
        return mainTarget to parsedArgs
    }

    /**
     * Resolves the command line needed to relaunch Clapi across packaged native installers
     * (Linux `.deb`/`.rpm`, macOS `.dmg`, Windows `.exe`), fat JARs, and Gradle/IDE runs.
     */
    internal fun resolveRestartCommand(
        jpackageAppPath: String? = System.getProperty("jpackage.app-path"),
        processCommand: String? = ProcessHandle.current().info().command().orElse(null),
        processArguments: List<String>? = ProcessHandle.current().info().arguments().orElse(null)?.toList(),
        launchArgs: List<String> = capturedLaunchArgs,
        javaHome: String? = System.getProperty("java.home"),
        jvmInputArguments: List<String> = runCatching {
            ManagementFactory.getRuntimeMXBean().inputArguments
        }.getOrDefault(emptyList()),
        classPath: String? = System.getProperty("java.class.path"),
        sunJavaCommand: String? = System.getProperty("sun.java.command"),
        osName: String = System.getProperty("os.name").orEmpty(),
        fileExists: (String) -> Boolean = { File(it).isFile },
    ): List<String>? {
        // 1. Packaged native launcher via jpackage (`jpackage.app-path`).
        //    Works even when launched with zero CLI arguments (normal desktop launch).
        val appPath = jpackageAppPath?.trim()?.takeIf { it.isNotEmpty() }
        if (appPath != null && fileExists(appPath)) {
            val appArgs = if (launchArgs.isNotEmpty()) launchArgs else processArguments.orEmpty()
            return listOf(appPath) + appArgs
        }

        // 2. Non-Java native executable from ProcessHandle (e.g., native launcher without jpackage.app-path).
        val cmd = processCommand?.trim()?.takeIf { it.isNotEmpty() }
        if (cmd != null && !isJavaExecutable(cmd) && fileExists(cmd)) {
            val appArgs = if (launchArgs.isNotEmpty()) launchArgs else processArguments.orEmpty()
            return listOf(cmd) + appArgs
        }

        // 3. Direct JVM invocation where ProcessHandle exposes the full command + arguments.
        if (cmd != null && !processArguments.isNullOrEmpty()) {
            return listOf(cmd) + processArguments
        }

        // 4. Fallback: reconstruct `java [jvmArgs] (-jar <jar> | -cp <cp> <mainClass>) [appArgs]`.
        val isWindows = osName.contains("win", ignoreCase = true)
        val javaExecutableName = if (isWindows) "java.exe" else "java"
        val javaBin = javaHome?.trim()?.takeIf { it.isNotEmpty() }?.let { home ->
            val sep = if (isWindows) "\\" else File.separator
            "$home${sep}bin${sep}$javaExecutableName"
        }?.takeIf(fileExists)
            ?: cmd?.takeIf(fileExists)
            ?: return null

        val rawSunCommand = sunJavaCommand?.trim().orEmpty()
        if (rawSunCommand.isEmpty()) return null

        val (mainTarget, fallbackAppArgs) = parseSunJavaCommand(rawSunCommand, launchArgs)
        if (mainTarget.isEmpty()) return null

        val filteredJvmArgs = jvmInputArguments.filterNot { arg ->
            arg.startsWith("-agentlib:") || arg.startsWith("-Xrunjdwp:")
        }

        return if (mainTarget.endsWith(".jar", ignoreCase = true)) {
            listOf(javaBin) + filteredJvmArgs + listOf("-jar", mainTarget) + fallbackAppArgs
        } else {
            val cp = classPath?.trim().orEmpty()
            if (cp.isEmpty()) return null
            listOf(javaBin) + filteredJvmArgs + listOf("-cp", cp, mainTarget) + fallbackAppArgs
        }
    }

    /**
     * Restarts the Clapi desktop application process and terminates the current JVM instance.
     */
    fun restartApplication() {
        try {
            val command = resolveRestartCommand()
            if (command != null) {
                runCatching {
                    AppLogging.logger("CrashHandler").info {
                        "Restarting Clapi using executable: ${command.first()}"
                    }
                }
                ProcessBuilder(command)
                    .inheritIO()
                    .start()
            } else {
                runCatching {
                    AppLogging.logger("CrashHandler").error {
                        "Unable to determine restart command for Clapi"
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            runCatching {
                AppLogging.logger("CrashHandler").error(e) {
                    "Failed to restart Clapi: ${e.message}"
                }
            }
        } finally {
            LogDirectoryConfigurator.shutdown()
            exitProcess(0)
        }
    }

    /**
     * Displays the crash dialog if not already handled by the in-window Compose listener.
     * On Tao, the active window's registered listener displays the in-composition [CrashReportDialog],
     * or if a fatal exception escapes the Tao loop, Nucleus shows its native fatal error dialog.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    fun showCrashDialog(throwable: Throwable, parentWindow: Window? = null) {
        if (!showDialogOnException) {
            return
        }
        // In-window CrashReportDialog is rendered via crashListener in Main.kt.
    }
}
