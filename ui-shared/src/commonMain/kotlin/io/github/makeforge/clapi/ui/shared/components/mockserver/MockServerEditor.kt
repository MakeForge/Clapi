package io.github.makeforge.clapi.ui.shared.components.mockserver

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.core.model.mockserver.MockServerLifecycleStatus
import io.github.makeforge.clapi.core.model.mockserver.MockValidationIssue
import io.github.makeforge.clapi.core.model.mockserver.MockValidationSeverity
import io.github.makeforge.clapi.core.storage.mockserver.MockServerSchemaValidator
import io.github.makeforge.clapi.core.storage.mockserver.MockServerSerializer
import io.github.makeforge.clapi.editor.core.EditorDocument
import io.github.makeforge.clapi.editor.core.FoldRegion
import io.github.makeforge.clapi.editor.core.FoldingStyle
import io.github.makeforge.clapi.editor.core.InlineEditorError
import io.github.makeforge.clapi.editor.core.LanguageMode
import io.github.makeforge.clapi.editor.core.LanguageModeProvider
import io.github.makeforge.clapi.editor.core.Token
import io.github.makeforge.clapi.editor.core.YamlMode
import io.github.makeforge.clapi.editor.ui.EditorViewModel
import io.github.makeforge.clapi.editor.ui.SyntaxHighlighterRegistry
import io.github.makeforge.clapi.ui.shared.components.CodeEditor
import io.github.makeforge.clapi.ui.shared.components.HorizontalSplitPane
import io.github.makeforge.clapi.ui.shared.components.IconButtonWithTooltip
import io.github.makeforge.clapi.ui.shared.components.SyntaxLanguage
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_check_circle
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_content_copy
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_error_outline
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_help_outline
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_play_arrow
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_save
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_stop
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_storage
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_warning
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.persistence.WorkspaceRepository
import io.github.makeforge.clapi.ui.shared.platform.DocsLinks
import io.github.makeforge.clapi.ui.shared.platform.copyToClipboard
import io.github.makeforge.clapi.ui.shared.platform.ioDispatcher
import io.github.makeforge.clapi.ui.shared.platform.openUrlInBrowser
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import org.jetbrains.compose.resources.painterResource

/**
 * Custom [LanguageModeProvider] delegating syntax highlighting and folding to [YamlMode]
 * while providing live YAML + JSON Schema (`clapiMock: "1.0.0"`) gutter diagnostics natively
 * inside Clapi's [CodeEditor].
 */
private class MockServerYamlLanguageProvider(
    private val validator: MockServerSchemaValidator,
) : LanguageModeProvider {
    override val mode: LanguageMode = LanguageMode.YAML
    override val displayName: String = YamlMode.displayName
    override val fileExtensions: List<String> = YamlMode.fileExtensions
    override val mimeTypes: List<String> = YamlMode.mimeTypes
    override val foldingStyle: FoldingStyle = YamlMode.foldingStyle

    override fun tokenizeLine(line: String, lineNumber: Int, state: Any?): Pair<List<Token>, Any?> =
        YamlMode.tokenizeLine(line, lineNumber, state)

    override fun foldingRegions(document: EditorDocument): List<FoldRegion> =
        YamlMode.foldingRegions(document)

    override fun validate(text: String): List<InlineEditorError> {
        if (text.isBlank()) return emptyList()
        val parsed = MockServerSerializer.parseAndValidate(text, validator)
        return parsed.issues.map { issue ->
            InlineEditorError(
                line = (issue.line ?: 1).coerceAtLeast(1),
                col = (issue.column ?: 1).coerceAtLeast(1),
                message = if (issue.path.isNotBlank() && issue.path != "$") "${issue.path}: ${issue.message}" else issue.message,
            )
        }
    }
}

/**
 * Minimal YAML-first Mock Server editor screen paired with a live HTTP Traffic Log panel.
 * Supports live schema validation with inline gutter diagnostics, Start/Stop/hot-reload,
 * non-loopback host warning banner, non-destructive MCP/Git external update sync, and Docs links.
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun MockServerEditor(
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
) {
    val mockId = tab.mockServerId ?: return
    val scope = rememberCoroutineScope()
    val records by state.mockServerManager.records.collectAsState()
    val runtimeStates by state.mockServerManager.runtimeStates.collectAsState()
    val trafficEntries by state.mockServerManager.getTrafficBuffer(mockId).entries.collectAsState()

    val record = remember(records, mockId) { records.firstOrNull { it.id == mockId } }
    val runtime = runtimeStates[mockId]
    val isRunning = runtime?.isRunning == true

    // Initialize draft on first composition if empty
    LaunchedEffect(mockId, record?.id) {
        if (record != null) {
            tab.mockServerProtocol = record.protocol
            if (tab.mockServerYamlDraft.isEmpty() && !tab.isDirty) {
                tab.mockServerYamlDraft = record.rawYaml
                tab.mockServerRevisionSynced = record.revision
                tab.name = record.displayName
            }
        }
    }

    // External update synchronization (MCP or Git Pull)
    var hasExternalConflict by remember(mockId) { mutableStateOf(false) }
    LaunchedEffect(record?.revision) {
        val rec = record ?: return@LaunchedEffect
        tab.mockServerProtocol = rec.protocol
        if (rec.revision > tab.mockServerRevisionSynced) {
            if (!tab.isDirty) {
                tab.mockServerYamlDraft = rec.rawYaml
                tab.mockServerRevisionSynced = rec.revision
                tab.name = rec.displayName
                hasExternalConflict = false
            } else if (rec.rawYaml != tab.mockServerYamlDraft) {
                hasExternalConflict = true
            } else {
                tab.mockServerRevisionSynced = rec.revision
                tab.isDirty = false
                hasExternalConflict = false
            }
        }
    }

    // Live debounced validation (~250ms) for toolbar pill & diagnostics bar
    var liveIssues by remember(mockId) { mutableStateOf<List<MockValidationIssue>>(emptyList()) }
    var configuredHost by remember(mockId) { mutableStateOf(record?.document?.server?.host ?: "127.0.0.1") }
    var detectedProtocol by remember(mockId) { mutableStateOf(record?.protocol ?: tab.mockServerProtocol) }

    LaunchedEffect(tab.mockServerYamlDraft) {
        delay(250L)
        val draft = tab.mockServerYamlDraft
        val parsed = withContext(Dispatchers.Default) {
            state.mockServerManager.validateYaml(draft)
        }
        liveIssues = parsed.issues
        parsed.document?.server?.host?.let { configuredHost = it }
        parsed.document?.protocol?.let {
            detectedProtocol = it
            tab.mockServerProtocol = it
        }
    }

    val errorIssues = remember(liveIssues) { liveIssues.filter { it.severity == MockValidationSeverity.ERROR } }
    val isValid = errorIssues.isEmpty()
    val isNonLoopbackHost = remember(configuredHost) {
        val h = configuredHost.trim().lowercase()
        h.isNotEmpty() && h != "127.0.0.1" && h != "localhost" && h != "::1"
    }

    // Dedicated EditorViewModel with YAML syntax highlighting + live schema diagnostics in gutter
    val editorViewModel = remember(mockId) {
        if (!SyntaxHighlighterRegistry.hasHighlighter(LanguageMode.YAML)) {
            SyntaxHighlighterRegistry.registerBuiltinHighlighters()
        }
        EditorViewModel(
            initialText = tab.mockServerYamlDraft.ifEmpty { record?.rawYaml.orEmpty() },
            languageMode = LanguageMode.YAML,
            languageProvider = MockServerYamlLanguageProvider(state.mockServerManager.validator),
        )
    }
    DisposableEffect(editorViewModel) {
        onDispose { editorViewModel.dispose() }
    }

    val applyAndSave: () -> Unit = {
        val draft = tab.mockServerYamlDraft
        scope.launch(ioDispatcher) {
            val result = state.mockServerManager.updateYaml(
                idOrName = mockId,
                rawYaml = draft,
                persistEvenIfInvalid = true,
            )
            withContext(Dispatchers.Main) {
                tab.mockServerRevisionSynced = result.record.revision
                tab.mockServerProtocol = result.record.protocol
                detectedProtocol = result.record.protocol
                tab.name = result.record.displayName
                tab.isDirty = false
                hasExternalConflict = false
                liveIssues = result.issues
                if (result.valid) {
                    val reloadMsg = if (result.hotReloaded) " (live hot-reloaded)" else ""
                    state.log("Saved mock server '${result.record.displayName}'$reloadMsg", LogLevel.SUCCESS)
                } else {
                    state.log(
                        "Saved draft with ${result.issues.size} validation error(s); running server keeps last valid config",
                        LogLevel.WARNING,
                    )
                }
                WorkspaceRepository.saveAsync(state, ioDispatcher)
            }
        }
    }

    DisposableEffect(tab, applyAndSave) {
        tab.mockServerSaveAction = applyAndSave
        onDispose {
            if (tab.mockServerSaveAction === applyAndSave) {
                tab.mockServerSaveAction = null
            }
        }
    }

    var splitFraction by remember(mockId) { mutableFloatStateOf(0.62f) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ClapiColors.Background)
            .testTag("mock-server-editor-$mockId"),
    ) {
        // ── Primary Toolbar ────────────────────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(ClapiColors.Surface)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val (protocolLabel, protocolColor) = when (detectedProtocol) {
                MockProtocol.HTTP -> "HTTP MOCK" to ClapiColors.BadgeHttp
                MockProtocol.GRAPHQL -> "GRAPHQL MOCK" to ClapiColors.MethodGraphQl
                MockProtocol.GRPC -> "GRPC MOCK" to ClapiColors.BadgeGrpc
            }
            Text(
                text = protocolLabel,
                color = protocolColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = CodeFontFamily,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(protocolColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("mock-editor-protocol-badge"),
            )

            Text(
                text = record?.displayName ?: tab.name,
                style = MaterialTheme.typography.titleSmall,
                color = ClapiColors.OnSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("mock-editor-title"),
            )

            // Start / Stop button
            Button(
                onClick = {
                    scope.launch(ioDispatcher) {
                        // Apply latest draft before starting if dirty and valid
                        if (!isRunning && tab.isDirty) {
                            val pre = state.mockServerManager.updateYaml(mockId, tab.mockServerYamlDraft, persistEvenIfInvalid = true)
                            withContext(Dispatchers.Main) {
                                tab.mockServerRevisionSynced = pre.record.revision
                                tab.name = pre.record.displayName
                                tab.isDirty = false
                            }
                        }
                        val rt = if (isRunning) {
                            state.mockServerManager.stop(mockId)
                        } else {
                            state.mockServerManager.start(mockId)
                        }
                        withContext(Dispatchers.Main) {
                            if (rt.status == MockServerLifecycleStatus.RUNNING) {
                                state.log("Mock server started at ${rt.endpointUrl}", LogLevel.SUCCESS)
                            } else if (rt.status == MockServerLifecycleStatus.ERROR) {
                                state.log("Mock server error: ${rt.lastError}", LogLevel.ERROR)
                            } else {
                                state.log("Mock server stopped", LogLevel.INFO)
                            }
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRunning) ClapiColors.Error else ClapiColors.StatusSuccess,
                    contentColor = ClapiColors.OnPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .height(28.dp)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .testTag("mock-editor-start-stop-button"),
            ) {
                Icon(
                    painter = painterResource(if (isRunning) Res.drawable.ic_stop else Res.drawable.ic_play_arrow),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (isRunning) Strings.mockStop else Strings.mockStart,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            // Endpoint URL pill + Copy button when running
            val endpointUrl = runtime?.endpointUrl
            if (isRunning && !endpointUrl.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(ClapiColors.SurfaceContainer)
                        .border(1.dp, ClapiColors.StatusSuccess.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("mock-editor-endpoint-url"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = endpointUrl,
                        color = ClapiColors.StatusSuccess,
                        fontSize = 11.sp,
                        fontFamily = CodeFontFamily,
                        maxLines = 1,
                    )
                    IconButtonWithTooltip(
                        onClick = {
                            copyToClipboard(endpointUrl)
                            state.log("Copied mock endpoint URL: $endpointUrl", LogLevel.INFO)
                        },
                        tooltip = Strings.mockCopyUrl,
                        modifier = Modifier.size(18.dp).testTag("mock-editor-copy-url-button"),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_content_copy),
                            contentDescription = Strings.mockCopyUrl,
                            tint = ClapiColors.OnSurfaceVariant,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            // Validation pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(
                        if (isValid) ClapiColors.StatusSuccess.copy(alpha = 0.14f)
                        else ClapiColors.Error.copy(alpha = 0.14f)
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("mock-editor-validation-pill"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    painter = painterResource(if (isValid) Res.drawable.ic_check_circle else Res.drawable.ic_error_outline),
                    contentDescription = null,
                    tint = if (isValid) ClapiColors.StatusSuccess else ClapiColors.Error,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = if (isValid) Strings.t("mock_valid") else "${errorIssues.size} ${Strings.t("mock_invalid")}",
                    color = if (isValid) ClapiColors.StatusSuccess else ClapiColors.Error,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            // Apply & Save button
            OutlinedButton(
                onClick = applyAndSave,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .height(28.dp)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .testTag("mock-editor-save-button"),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_save),
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text(Strings.mockApplySave, fontSize = 11.sp)
            }

            // Storage / Git button
            IconButtonWithTooltip(
                onClick = { state.showMockServerStorageDialogForId = mockId },
                tooltip = Strings.mockStorageTitle,
                modifier = Modifier.size(28.dp).testTag("mock-editor-storage-button"),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_storage),
                    contentDescription = Strings.mockStorageTitle,
                    tint = ClapiColors.OnSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }

            // Protocol-specific Docs button
            val (docsUrl, docsTooltip) = when (detectedProtocol) {
                MockProtocol.HTTP -> DocsLinks.mockServersHttp to Strings.t("mock_yaml_reference_tooltip")
                MockProtocol.GRAPHQL -> DocsLinks.mockServersGraphql to Strings.t("mock_graphql_docs_tooltip")
                MockProtocol.GRPC -> DocsLinks.mockServersGrpc to Strings.t("mock_grpc_docs_tooltip")
            }
            IconButtonWithTooltip(
                onClick = { openUrlInBrowser(docsUrl) },
                tooltip = docsTooltip,
                modifier = Modifier.size(28.dp).testTag("mock-editor-docs-button"),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_help_outline),
                    contentDescription = docsTooltip,
                    tint = ClapiColors.OnSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        HorizontalDivider(color = ClapiColors.Border)

        // ── Conditional Banners ────────────────────────────────────────────
        if (isNonLoopbackHost) {
            BannerRow(
                background = ClapiColors.StatusWarning.copy(alpha = 0.14f),
                textColor = ClapiColors.StatusWarning,
                iconRes = Res.drawable.ic_warning,
                message = Strings.t("mock_non_loopback_warning").replace("{host}", configuredHost),
                modifier = Modifier.testTag("mock-editor-non-loopback-warning"),
            )
        }

        if (!runtime?.lastError.isNullOrBlank()) {
            BannerRow(
                background = ClapiColors.Error.copy(alpha = 0.14f),
                textColor = ClapiColors.Error,
                iconRes = Res.drawable.ic_error_outline,
                message = runtime?.lastError.orEmpty(),
                modifier = Modifier.testTag("mock-editor-runtime-error"),
            )
        }

        if (isRunning && (!isValid || runtime?.hasUnappliedInvalidEdits == true)) {
            BannerRow(
                background = ClapiColors.StatusWarning.copy(alpha = 0.12f),
                textColor = ClapiColors.StatusWarning,
                iconRes = Res.drawable.ic_warning,
                message = Strings.t("mock_unapplied_edits"),
                modifier = Modifier.testTag("mock-editor-unapplied-warning"),
            )
        }

        if (hasExternalConflict && record != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(ClapiColors.StatusInfo.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("mock-editor-external-update-banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = Strings.t("mock_external_update_banner"),
                    fontSize = 12.sp,
                    color = ClapiColors.OnSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = Strings.t("mock_reload_latest"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = ClapiColors.Primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(ClapiColors.Primary.copy(alpha = 0.14f))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable {
                            tab.mockServerYamlDraft = record.rawYaml
                            tab.mockServerRevisionSynced = record.revision
                            tab.name = record.displayName
                            tab.isDirty = false
                            hasExternalConflict = false
                        }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("mock-editor-reload-latest-button"),
                )
                Text(
                    text = Strings.t("mock_keep_draft"),
                    fontSize = 11.sp,
                    color = ClapiColors.OnSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable {
                            tab.mockServerRevisionSynced = record.revision
                            hasExternalConflict = false
                        }
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("mock-editor-keep-draft-button"),
                )
            }
            HorizontalDivider(color = ClapiColors.Border)
        }

        // ── Main Split Pane: YAML Editor (left) + Live Traffic Log (right) ─
        HorizontalSplitPane(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            splitFraction = splitFraction,
            onSplitChanged = { splitFraction = it },
            first = {
                Column(modifier = Modifier.fillMaxSize()) {
                    CodeEditor(
                        text = tab.mockServerYamlDraft,
                        onTextChange = { updated ->
                            tab.mockServerYamlDraft = updated
                            tab.isDirty = updated != record?.rawYaml
                        },
                        language = SyntaxLanguage.YAML,
                        showToolbar = true,
                        enableFormat = false,
                        showCursorPosition = true,
                        testTagPrefix = "mock-yaml-editor",
                        externalViewModel = editorViewModel,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                    if (errorIssues.isNotEmpty()) {
                        HorizontalDivider(color = ClapiColors.Error.copy(alpha = 0.4f))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(ClapiColors.Error.copy(alpha = 0.08f))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("mock-editor-diagnostics-panel"),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            errorIssues.take(4).forEach { issue ->
                                val loc = if (issue.line != null) "Line ${issue.line}: " else ""
                                Text(
                                    text = "$loc${issue.path} — ${issue.message}",
                                    fontSize = 11.sp,
                                    fontFamily = CodeFontFamily,
                                    color = ClapiColors.Error,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            },
            second = {
                MockTrafficPanel(
                    entries = trafficEntries,
                    onClear = { state.mockServerManager.clearTraffic(mockId) },
                )
            },
        )
    }
}

@Composable
private fun BannerRow(
    background: androidx.compose.ui.graphics.Color,
    textColor: androidx.compose.ui.graphics.Color,
    iconRes: org.jetbrains.compose.resources.DrawableResource,
    message: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(background)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = textColor,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = message,
                fontSize = 12.sp,
                color = textColor,
                modifier = Modifier.weight(1f),
            )
        }
        HorizontalDivider(color = ClapiColors.Border)
    }
}
