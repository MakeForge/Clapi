package io.github.makeforge.clapi.ui.desktop

import io.github.makeforge.clapi.ui.desktop.logging.GlobalCrashHandler
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GlobalCrashRestartTest {

    @After
    fun tearDown() {
        GlobalCrashHandler.captureLaunchArgs(emptyArray())
    }

    @Test
    fun packagedLinuxDeb_withNoArguments_usesNativeLauncherNotMissingRuntimeJava() {
        val command = GlobalCrashHandler.resolveRestartCommand(
            jpackageAppPath = "/opt/clapi/bin/Clapi",
            processCommand = "/opt/clapi/bin/Clapi",
            processArguments = emptyList(),
            launchArgs = emptyList(),
            javaHome = "/opt/clapi/lib/runtime",
            classPath = "/opt/clapi/lib/app/pathing-classpath.jar",
            sunJavaCommand = "io.github.makeforge.clapi.ui.desktop.MainKt",
            osName = "Linux",
            fileExists = { it == "/opt/clapi/bin/Clapi" },
        )

        assertEquals(listOf("/opt/clapi/bin/Clapi"), command)
    }

    @Test
    fun packagedNativeLauncher_withoutJpackagePropertyAndNoArgs_usesProcessCommand() {
        val command = GlobalCrashHandler.resolveRestartCommand(
            jpackageAppPath = null,
            processCommand = "/opt/clapi/bin/Clapi",
            processArguments = emptyList(),
            launchArgs = emptyList(),
            javaHome = "/opt/clapi/lib/runtime",
            classPath = "/opt/clapi/lib/app/pathing-classpath.jar",
            sunJavaCommand = "io.github.makeforge.clapi.ui.desktop.MainKt",
            osName = "Linux",
            fileExists = { it == "/opt/clapi/bin/Clapi" },
        )

        assertEquals(listOf("/opt/clapi/bin/Clapi"), command)
    }

    @Test
    fun packagedWindowsLauncher_whenProcessArgumentsUnavailable_preservesCapturedLaunchArgs() {
        GlobalCrashHandler.captureLaunchArgs(arrayOf("--dir", "C:\\Users\\Dev\\My Workspace"))

        val command = GlobalCrashHandler.resolveRestartCommand(
            jpackageAppPath = "C:\\Users\\Dev\\AppData\\Local\\Clapi\\Clapi.exe",
            processCommand = "C:\\Users\\Dev\\AppData\\Local\\Clapi\\Clapi.exe",
            processArguments = null,
            javaHome = "C:\\Users\\Dev\\AppData\\Local\\Clapi\\runtime",
            sunJavaCommand = "io.github.makeforge.clapi.ui.desktop.MainKt --dir C:\\Users\\Dev\\My Workspace",
            osName = "Windows 11",
            fileExists = { it == "C:\\Users\\Dev\\AppData\\Local\\Clapi\\Clapi.exe" },
        )

        assertEquals(
            listOf("C:\\Users\\Dev\\AppData\\Local\\Clapi\\Clapi.exe", "--dir", "C:\\Users\\Dev\\My Workspace"),
            command,
        )
    }

    @Test
    fun packagedMacOsAppBundle_withNoArguments_usesBundleExecutable() {
        val command = GlobalCrashHandler.resolveRestartCommand(
            jpackageAppPath = "/Applications/Clapi.app/Contents/MacOS/Clapi",
            processCommand = "/Applications/Clapi.app/Contents/MacOS/Clapi",
            processArguments = emptyList(),
            launchArgs = emptyList(),
            javaHome = "/Applications/Clapi.app/Contents/runtime/Contents/Home",
            osName = "Mac OS X",
            fileExists = { it == "/Applications/Clapi.app/Contents/MacOS/Clapi" },
        )

        assertEquals(listOf("/Applications/Clapi.app/Contents/MacOS/Clapi"), command)
    }

    @Test
    fun directJavaInvocation_withProcessHandleArguments_reusesExactCommandAndArgs() {
        val command = GlobalCrashHandler.resolveRestartCommand(
            jpackageAppPath = null,
            processCommand = "/usr/lib/jvm/java-25/bin/java",
            processArguments = listOf("-Xmx2g", "-Xss1m", "-jar", "/home/user/Clapi-1.0.2.jar", "--dir", "/tmp/data"),
            launchArgs = listOf("--dir", "/tmp/data"),
            javaHome = "/usr/lib/jvm/java-25",
            osName = "Linux",
            fileExists = { it == "/usr/lib/jvm/java-25/bin/java" },
        )

        assertEquals(
            listOf("/usr/lib/jvm/java-25/bin/java", "-Xmx2g", "-Xss1m", "-jar", "/home/user/Clapi-1.0.2.jar", "--dir", "/tmp/data"),
            command,
        )
    }

    @Test
    fun fatJarFallback_withSpacesInPath_preservesJarPathAndJvmFlags() {
        val command = GlobalCrashHandler.resolveRestartCommand(
            jpackageAppPath = null,
            processCommand = "C:\\Program Files\\Java\\jdk-25\\bin\\java.exe",
            processArguments = null,
            launchArgs = listOf("--dir", "C:\\My Data"),
            javaHome = "C:\\Program Files\\Java\\jdk-25",
            jvmInputArguments = listOf("-Xmx2g", "-Xss1m", "-agentlib:jdwp=transport=dt_socket,server=y"),
            classPath = "C:\\My Apps\\Clapi-1.0.2.jar",
            sunJavaCommand = "C:\\My Apps\\Clapi-1.0.2.jar --dir C:\\My Data",
            osName = "Windows 11",
            fileExists = { it == "C:\\Program Files\\Java\\jdk-25\\bin\\java.exe" },
        )

        assertEquals(
            listOf(
                "C:\\Program Files\\Java\\jdk-25\\bin\\java.exe",
                "-Xmx2g",
                "-Xss1m",
                "-jar",
                "C:\\My Apps\\Clapi-1.0.2.jar",
                "--dir",
                "C:\\My Data",
            ),
            command,
        )
    }

    @Test
    fun classpathFallback_preservesJvmPropertiesAndMainClass() {
        val command = GlobalCrashHandler.resolveRestartCommand(
            jpackageAppPath = null,
            processCommand = "/usr/lib/jvm/jdk-25/bin/java",
            processArguments = emptyList(),
            launchArgs = emptyList(),
            javaHome = "/usr/lib/jvm/jdk-25",
            jvmInputArguments = listOf("-Dclapi.dev=true", "-Xss1m"),
            classPath = "/build/classes:/build/libs/app.jar",
            sunJavaCommand = "io.github.makeforge.clapi.ui.desktop.MainKt",
            osName = "Linux",
            fileExists = { it == "/usr/lib/jvm/jdk-25/bin/java" },
        )

        assertEquals(
            listOf(
                "/usr/lib/jvm/jdk-25/bin/java",
                "-Dclapi.dev=true",
                "-Xss1m",
                "-cp",
                "/build/classes:/build/libs/app.jar",
                "io.github.makeforge.clapi.ui.desktop.MainKt",
            ),
            command,
        )
    }

    @Test
    fun missingExecutableEverywhere_returnsNullInsteadOfInvalidJavaPath() {
        val command = GlobalCrashHandler.resolveRestartCommand(
            jpackageAppPath = "/opt/clapi/bin/Clapi",
            processCommand = "/opt/clapi/bin/Clapi",
            processArguments = emptyList(),
            launchArgs = emptyList(),
            javaHome = "/opt/clapi/lib/runtime",
            classPath = "/opt/clapi/lib/app/pathing-classpath.jar",
            sunJavaCommand = "io.github.makeforge.clapi.ui.desktop.MainKt",
            osName = "Linux",
            fileExists = { false },
        )

        assertNull(command)
    }

    @Test
    fun isJavaExecutable_distinguishesJvmBinariesFromNativeLaunchers() {
        assertTrue(GlobalCrashHandler.isJavaExecutable("/usr/bin/java"))
        assertTrue(GlobalCrashHandler.isJavaExecutable("C:\\Program Files\\Java\\bin\\java.exe"))
        assertTrue(GlobalCrashHandler.isJavaExecutable("C:\\Program Files\\Java\\bin\\javaw.exe"))
        assertFalse(GlobalCrashHandler.isJavaExecutable("/opt/clapi/bin/Clapi"))
        assertFalse(GlobalCrashHandler.isJavaExecutable("/Applications/Clapi.app/Contents/MacOS/Clapi"))
        assertFalse(GlobalCrashHandler.isJavaExecutable("C:\\Users\\dev\\AppData\\Local\\Clapi\\Clapi.exe"))
    }
}
