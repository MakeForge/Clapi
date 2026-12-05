package io.github.makeforge.clapi.ui.shared.components.dialogs.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.HistoryRetentionPolicy
import io.github.makeforge.clapi.core.model.HistoryStorageStats
import io.github.makeforge.clapi.core.model.opencollection.ExternalSecretType
import io.github.makeforge.clapi.ui.shared.components.history.formatHistoryBytes
import io.github.makeforge.clapi.core.network.keepassxc.DefaultKeePassXcClientManager
import io.github.makeforge.clapi.core.network.keepassxc.KeePassXcStatus
import io.github.makeforge.clapi.core.network.keepassxc.createKeePassXcClient
import io.github.makeforge.clapi.core.network.keeper.createKeeperClient
import io.github.makeforge.clapi.core.network.keeper.initializeAndBindKeeperStorage
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.components.IconButtonWithTooltip
import io.github.makeforge.clapi.ui.shared.generated.resources.*
import io.github.makeforge.clapi.ui.shared.i18n.AppLanguage
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.persistence.SettingsRepository
import io.github.makeforge.clapi.ui.shared.platform.*
import io.github.makeforge.clapi.ui.shared.state.*
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun ScriptingSettings(s: AppSettings) {
    SettingTextField(
        label = Strings.t("script_namespace_prefix"),
        value = s.scriptPrefix,
        onValueChange = { v ->
            val clean = v.trim().filter { it.isLetterOrDigit() || it == '_' }
            if (clean.isNotEmpty()) s.scriptPrefix = clean
        },
        placeholder = "clapi",
    )
    SettingsDivider()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    Strings.t("script_namespace_desc"),
                    color = ClapiColors.OnSurfaceVariant,
                    fontSize = 12.sp,
                )
                Text(
                    Strings.t("example_with_prefix") + " \"${s.scriptPrefix}\":",
                    color = ClapiColors.OnSurfaceDim,
                    fontSize = 12.sp,
                )
                Text(
                    "${s.scriptPrefix}.test(\"status\", () => {\n" +
                    "  ${s.scriptPrefix}.expect(${s.scriptPrefix}.response.code).to.equal(200)\n" +
                    "})",
                    color = ClapiColors.Primary,
                    fontSize = 11.sp,
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                )
                Text(
                    Strings.t("script_namespace_default_hint"),
                    color = ClapiColors.OnSurfaceDim,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
fun DataSettings(
    state: AppState,
    onOpenFile: ((String) -> Unit)? = null,
) {
    val s = state.settings
    val scope = rememberCoroutineScope()
    var historyStats by remember { mutableStateOf(HistoryStorageStats()) }
    LaunchedEffect(state.historyRevision, state.executionHistoryEntries.size) {
        historyStats = state.executionHistoryStore.stats()
    }

    fun applyPolicyUpdate() {
        SettingsRepository.save(s)
        scope.launch {
            state.executionHistoryStore.updatePolicy(s.toHistoryRetentionPolicy())
            state.refreshExecutionHistoryFromStore()
            historyStats = state.executionHistoryStore.stats()
        }
    }

    val clearHistoryDesc = Strings.t("clear_history_desc")
    val clearLabel = Strings.t("clear")
    val clearHistoryTitle = Strings.t("clear_history_title")
    val clearHistoryConfirmMessage = Strings.t("clear_history_confirm_message")
    val historyCleared = Strings.t("history_cleared")
    val clearConsoleLogs = Strings.t("clear_console_logs")
    val clearConsoleLogsDesc = Strings.t("clear_console_logs_desc")

    Text(
        text = Strings.t("history_settings_title"),
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = ClapiColors.OnSurface,
        modifier = Modifier.padding(bottom = 4.dp),
    )
    Text(
        text = Strings.t("history_footprint_summary")
            .replace("{count}", historyStats.entryCount.toString())
            .replace("{ram}", formatHistoryBytes(historyStats.estimatedMemoryBytes))
            .replace("{disk}", formatHistoryBytes(historyStats.diskBytes)),
        fontSize = 11.sp,
        fontFamily = CodeFontFamily,
        color = ClapiColors.OnSurfaceDim,
        modifier = Modifier.padding(bottom = 6.dp).testTag("history-footprint-summary"),
    )
    SettingToggle(
        label = Strings.t("history_capture_bodies"),
        description = Strings.t("history_capture_bodies_desc"),
        checked = s.historyCaptureResponseBodies,
        onCheckedChange = {
            s.historyCaptureResponseBodies = it
            applyPolicyUpdate()
        },
        tag = "setting-history-capture-bodies",
    )
    SettingNumberField(
        label = Strings.t("history_max_global_entries"),
        value = s.historyMaxGlobalEntries,
        minValue = HistoryRetentionPolicy.MIN_GLOBAL_ENTRIES,
        maxValue = HistoryRetentionPolicy.MAX_GLOBAL_ENTRIES,
        tag = "setting-history-max-global",
        onValueChange = {
            s.historyMaxGlobalEntries = it
            applyPolicyUpdate()
        },
    )
    SettingNumberField(
        label = Strings.t("history_max_per_request_entries"),
        value = s.historyMaxEntriesPerRequest,
        minValue = HistoryRetentionPolicy.MIN_ENTRIES_PER_REQUEST,
        maxValue = HistoryRetentionPolicy.MAX_ENTRIES_PER_REQUEST,
        tag = "setting-history-max-per-request",
        onValueChange = {
            s.historyMaxEntriesPerRequest = it
            applyPolicyUpdate()
        },
    )
    SettingNumberField(
        label = Strings.t("history_max_body_kb"),
        value = s.historyMaxBodyKb,
        minValue = HistoryRetentionPolicy.MIN_BODY_BYTES / 1024,
        maxValue = HistoryRetentionPolicy.MAX_BODY_BYTES / 1024,
        tag = "setting-history-max-body-kb",
        onValueChange = {
            s.historyMaxBodyKb = it
            applyPolicyUpdate()
        },
    )
    SettingNumberField(
        label = Strings.t("history_max_memory_mb"),
        value = s.historyMaxMemoryMb,
        minValue = (HistoryRetentionPolicy.MIN_MEMORY_BYTES / (1024L * 1024L)).toInt(),
        maxValue = (HistoryRetentionPolicy.MAX_MEMORY_BYTES / (1024L * 1024L)).toInt(),
        tag = "setting-history-max-memory-mb",
        onValueChange = {
            s.historyMaxMemoryMb = it
            applyPolicyUpdate()
        },
    )
    SettingNumberField(
        label = Strings.t("history_max_disk_mb"),
        value = s.historyMaxDiskMb,
        minValue = (HistoryRetentionPolicy.MIN_DISK_BYTES / (1024L * 1024L)).toInt(),
        maxValue = (HistoryRetentionPolicy.MAX_DISK_BYTES / (1024L * 1024L)).toInt(),
        tag = "setting-history-max-disk-mb",
        onValueChange = {
            s.historyMaxDiskMb = it
            applyPolicyUpdate()
        },
    )
    SettingsDivider()

    SettingAction(
        Strings.clearHistory,
        clearHistoryDesc,
        actionLabel = clearLabel,
        actionColor = ClapiColors.Error,
        tag = "clear-history",
    ) {
        state.showConfirm(
            title = clearHistoryTitle,
            message = clearHistoryConfirmMessage,
            action = {
                state.clearHistory()
                state.log(historyCleared, LogLevel.INFO)
                scope.launch { historyStats = state.executionHistoryStore.stats() }
            },
        )
    }
    SettingsDivider()
    SettingAction(
        clearConsoleLogs,
        clearConsoleLogsDesc,
        actionLabel = clearLabel,
        actionColor = ClapiColors.Error,
        tag = "clear-console",
    ) {
        state.consoleLogs.clear()
    }
    SettingsDivider()
    val logDir = System.getProperty("clapi.log.dir")
        ?: (System.getProperty("user.home") + "/.clapi/logs")
    val logFilePath = java.io.File(logDir, "clapi.log").absolutePath
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = Strings.appLogs,
                fontSize = 13.sp,
                color = ClapiColors.OnSurface,
            )
            SelectionContainer {
                Text(
                    text = logFilePath,
                    fontSize = 11.sp,
                    color = ClapiColors.OnSurfaceDim,
                    fontFamily = CodeFontFamily,
                    modifier = Modifier.testTag("app-logs-path"),
                )
            }
        }
        Box(
            modifier = Modifier
                .testTag("open-log-file-button")
                .clip(RoundedCornerShape(6.dp))
                .background(ClapiColors.Primary.copy(alpha = 0.12f))
                .border(1.dp, ClapiColors.Primary.copy(alpha = 0.3f), RoundedCornerShape(6.dp))
                .handPointerHover()
                .clickable {
                    val opener = onOpenFile ?: { path ->
                        val logFile = java.io.File(path)
                        runCatching {
                            if (!logFile.exists()) {
                                logFile.parentFile?.mkdirs()
                                logFile.createNewFile()
                            }
                        }
                        openFileInDefaultApp(logFile.absolutePath)
                    }
                    opener(logFilePath)
                }
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("open-log-file-action"),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_open_in_new),
                    contentDescription = null,
                    tint = ClapiColors.Primary,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = Strings.open,
                    color = ClapiColors.Primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}
