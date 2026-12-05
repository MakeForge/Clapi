// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.ExecutionHistoryIndexEntry
import io.github.makeforge.clapi.core.model.ExecutionHistoryPayload
import io.github.makeforge.clapi.core.model.HistoryExecutionSource
import io.github.makeforge.clapi.core.model.HistoryKeyValue
import io.github.makeforge.clapi.core.model.HistoryOutcome
import io.github.makeforge.clapi.core.model.HistoryRequestSnapshot
import io.github.makeforge.clapi.core.model.HistoryResponseSnapshot
import io.github.makeforge.clapi.core.model.HttpMethodType
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.ResponseMetrics
import io.github.makeforge.clapi.ui.shared.MainScreen
import io.github.makeforge.clapi.ui.shared.components.dialogs.settings.DataSettings
import io.github.makeforge.clapi.ui.shared.platform.currentTimeMillis
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.CollectionNode
import io.github.makeforge.clapi.ui.shared.theme.ClapiTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExecutionHistoryUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun seedSavedRequestWithTwoRuns(state: AppState): Pair<String, Pair<String, String>> {
        val col = state.createNewCollection("Users API")
        val reqId = "req-users-1"
        col.children.add(
            CollectionNode(
                id = reqId,
                requestRef = "ref-users-1",
                name = "List Users",
                isFolder = false,
                method = HttpMethodType.GET,
                url = "https://api.example.com/users",
                kind = RequestKind.HTTP,
            ),
        )
        state.notifyCollectionsChanged()
        state.openRequest(reqId, "List Users", HttpMethodType.GET, "https://api.example.com/users")

        val now = currentTimeMillis()
        val exec1 = "exec-run-1"
        val exec2 = "exec-run-2"
        runBlocking {
            state.recordExecutionHistory(
                ExecutionHistoryIndexEntry(
                    executionId = exec1,
                    originRequestId = reqId,
                    isAdHoc = false,
                    collectionId = col.id,
                    collectionName = col.name,
                    slashPath = "Users API/List Users",
                    source = HistoryExecutionSource.UI,
                    kind = RequestKind.HTTP,
                    method = HttpMethodType.GET,
                    name = "List Users",
                    sanitizedUrl = "https://api.example.com/users?v=1",
                    executedAtEpochMs = now - 60_000L,
                    statusCode = 200,
                    statusText = "OK",
                    outcome = HistoryOutcome.SUCCESS,
                    durationMs = 45L,
                    responseSizeBytes = 25L,
                    contentType = "application/json",
                    hasPayload = true,
                ),
                ExecutionHistoryPayload(
                    executionId = exec1,
                    request = HistoryRequestSnapshot(
                        url = "https://api.example.com/users?v=1",
                        rawUrlTemplate = "https://api.example.com/users?v=1",
                        method = HttpMethodType.GET,
                        headers = listOf(HistoryKeyValue("Authorization", "Bearer ********", secret = true)),
                        authType = AuthType.BEARER,
                        authSummary = "Bearer (masked)",
                        bodyType = BodyType.NONE,
                    ),
                    response = HistoryResponseSnapshot(
                        statusCode = 200,
                        statusText = "OK",
                        contentType = "application/json",
                        bodyText = """{"users":["Alice"]}""",
                        bodyOriginalBytes = 19L,
                        metrics = ResponseMetrics(200, 45L, 19L),
                    ),
                ),
            )
            state.recordExecutionHistory(
                ExecutionHistoryIndexEntry(
                    executionId = exec2,
                    originRequestId = reqId,
                    isAdHoc = false,
                    collectionId = col.id,
                    collectionName = col.name,
                    slashPath = "Users API/List Users",
                    source = HistoryExecutionSource.MCP,
                    kind = RequestKind.HTTP,
                    method = HttpMethodType.GET,
                    name = "List Users",
                    sanitizedUrl = "https://api.example.com/users?v=2",
                    executedAtEpochMs = now - 10_000L,
                    statusCode = 500,
                    statusText = "Internal Server Error",
                    outcome = HistoryOutcome.SERVER_ERROR,
                    durationMs = 112L,
                    responseSizeBytes = 22L,
                    contentType = "application/json",
                    hasPayload = true,
                ),
                ExecutionHistoryPayload(
                    executionId = exec2,
                    request = HistoryRequestSnapshot(
                        url = "https://api.example.com/users?v=2",
                        rawUrlTemplate = "https://api.example.com/users?v=2",
                        method = HttpMethodType.GET,
                        bodyType = BodyType.NONE,
                    ),
                    response = HistoryResponseSnapshot(
                        statusCode = 500,
                        statusText = "Internal Server Error",
                        contentType = "application/json",
                        bodyText = """{"error":"server fail"}""",
                        bodyOriginalBytes = 23L,
                        metrics = ResponseMetrics(500, 112L, 23L),
                    ),
                ),
            )
        }
        return reqId to (exec1 to exec2)
    }

    @Test
    fun responseHistoryDropdownOpensDetachedSnapshotTabWithoutOverwritingDirtyLiveEdits() {
        val state = AppState(openDefaultTab = false)
        val (reqId, execIds) = seedSavedRequestWithTwoRuns(state)
        val (exec1, exec2) = execIds

        // Mutate live tab URL without saving
        val liveTab = state.openTabs.first { it.id == reqId }
        liveTab.url = "https://api.example.com/users?draft=unsaved"
        liveTab.markDirty()

        composeRule.setContent {
            ClapiTheme {
                MainScreen(state = state)
            }
        }
        composeRule.waitForIdle()

        // Response history icon button exists right next to the overflow ("...") button
        composeRule.onNodeWithTag("response-history-button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Both runs appear in dropdown newest-first
        composeRule.onNodeWithTag("response-history-menu").assertIsDisplayed()
        composeRule.onNodeWithTag("response-history-item-$exec2").assertIsDisplayed()
        composeRule.onNodeWithTag("response-history-item-$exec1").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Detached read-only History Snapshot tab opened
        composeRule.onNodeWithTag("history-snapshot-view").assertIsDisplayed()
        composeRule.onNodeWithTag("history-snapshot-banner").assertIsDisplayed()
        composeRule.onNodeWithTag("tab-history-$exec1").assertIsDisplayed()

        // Live tab's unsaved draft is completely untouched
        assertEquals("https://api.example.com/users?draft=unsaved", liveTab.url)
        assertTrue(liveTab.isDirty)

        // Clicking same execution again deduplicates (focuses existing snapshot tab)
        val tabCountBefore = state.openTabs.size
        state.openHistoryExecution(exec1)
        composeRule.waitForIdle()
        assertEquals(tabCountBefore, state.openTabs.size)

        // Triggering Restore on a dirty live tab asks for confirmation first
        composeRule.onNodeWithTag("history-snapshot-restore").performClick()
        composeRule.waitForIdle()
        assertTrue(state.dialogs.alerts.isNotEmpty(), "Expected dirty-restore confirmation dialog")
        assertEquals("https://api.example.com/users?draft=unsaved", liveTab.url)
    }

    @Test
    fun sidebarHistoryGroupsChronologicallyAndFiltersByOutcome() {
        val state = AppState(openDefaultTab = false)
        val (_, execIds) = seedSavedRequestWithTwoRuns(state)
        val (exec1, exec2) = execIds
        state.historyExpanded = true

        composeRule.setContent {
            ClapiTheme {
                MainScreen(state = state)
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("history-date-group-today").assertIsDisplayed()
        composeRule.onNodeWithTag("history-row-$exec1").assertIsDisplayed()
        composeRule.onNodeWithTag("history-row-$exec2").assertIsDisplayed()

        // Filter to Errors only -> keeps 500 run, hides 200 run
        composeRule.onNodeWithTag("history-filter-errors").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("history-row-$exec2").assertIsDisplayed()
        composeRule.onNodeWithTag("history-row-$exec1").assertDoesNotExist()
    }

    @Test
    fun dataSettingsDisplaysHistoryRetentionBoundsAndFootprint() {
        val state = AppState(openDefaultTab = false)
        seedSavedRequestWithTwoRuns(state)

        composeRule.setContent {
            ClapiTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    DataSettings(state = state)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("history-footprint-summary").assertIsDisplayed()
        composeRule.onNodeWithTag("setting-history-capture-bodies").assertIsDisplayed()
        composeRule.onNodeWithTag("setting-history-max-global").assertIsDisplayed()
        composeRule.onNodeWithTag("setting-history-max-per-request").assertIsDisplayed()
        composeRule.onNodeWithTag("setting-history-max-body-kb").assertIsDisplayed()
        composeRule.onNodeWithTag("setting-history-max-memory-mb").assertIsDisplayed()
        composeRule.onNodeWithTag("setting-history-max-disk-mb").assertIsDisplayed()

        // Toggling capture response bodies updates AppSettings immediately
        assertTrue(state.settings.historyCaptureResponseBodies)
        composeRule.onNodeWithTag("setting-history-capture-bodies").performClick()
        composeRule.waitForIdle()
        assertFalse(state.settings.historyCaptureResponseBodies)
    }
}
