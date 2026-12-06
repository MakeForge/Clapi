// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import io.github.makeforge.clapi.ui.shared.MainScreen
import io.github.makeforge.clapi.ui.shared.components.TitleBarBrandContent
import io.github.makeforge.clapi.ui.shared.state.AppState
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ToolbarTooltipUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun settings_tooltip_is_visible_on_hover() {
        composeRule.setContent { MainScreen(AppState()) }
        composeRule.waitForIdle()

        composeRule
            .onNodeWithTag("settings-button", useUnmergedTree = true)
            .performMouseInput { moveTo(Offset(10f, 10f)) }

        // The tooltip has a 200 ms debounce delay before becoming visible.
        // Advancing the test clock past that threshold lets the LaunchedEffect fire.
        composeRule.mainClock.advanceTimeBy(250L)
        composeRule.waitForIdle()

        composeRule
            .onNodeWithTag("toolbar-tooltip-settings", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun settings_click_works_while_hovered() {
        composeRule.setContent { MainScreen(AppState()) }
        composeRule.waitForIdle()

        val settingsNode = composeRule.onNodeWithTag("settings-button", useUnmergedTree = true)
        settingsNode.performMouseInput { moveTo(Offset(10f, 10f)) }
        composeRule.waitForIdle()

        settingsNode.performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings-dialog", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun global_variables_click_works_while_hovered() {
        composeRule.setContent { MainScreen(AppState()) }
        composeRule.waitForIdle()

        val globalNode = composeRule.onNodeWithTag("global-variables-button", useUnmergedTree = true)
        globalNode.performMouseInput { moveTo(Offset(10f, 10f)) }
        composeRule.waitForIdle()

        globalNode.performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("global-variables-dialog", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun toggle_sidebar_tooltip_is_visible_on_hover() {
        composeRule.setContent { TitleBarBrandContent(AppState()) }
        composeRule.waitForIdle()

        composeRule
            .onNodeWithTag("toolbar-toggle-sidebar-button", useUnmergedTree = true)
            .performMouseInput { moveTo(Offset(10f, 10f)) }

        composeRule.mainClock.advanceTimeBy(250L)
        composeRule.waitForIdle()

        composeRule
            .onNodeWithTag("toolbar-tooltip-toggle-sidebar", useUnmergedTree = true)
            .assertIsDisplayed()
    }

    @Test
    fun mcp_server_button_is_left_of_settings_toggles_server_and_opens_settings() {
        val state = AppState().apply {
            settings.mcpServerPort = 0
            settings.mcpServerEnabled = false
        }
        try {
            composeRule.setContent { MainScreen(state) }
            composeRule.waitForIdle()

            val helpBtn = composeRule.onNodeWithTag("help-about-button", useUnmergedTree = true)
            val mcpBtn = composeRule.onNodeWithTag("mcp-server-toolbar-button", useUnmergedTree = true)
            val settingsBtn = composeRule.onNodeWithTag("settings-button", useUnmergedTree = true)
            helpBtn.assertIsDisplayed()
            mcpBtn.assertIsDisplayed()
            settingsBtn.assertIsDisplayed()
            assertTrue(
                helpBtn.getUnclippedBoundsInRoot().right <= mcpBtn.getUnclippedBoundsInRoot().left + androidx.compose.ui.unit.Dp(4f),
                "Expected MCP Server button to be positioned to the right of Help button",
            )
            assertTrue(
                mcpBtn.getUnclippedBoundsInRoot().right <= settingsBtn.getUnclippedBoundsInRoot().left + androidx.compose.ui.unit.Dp(4f),
                "Expected MCP Server button to be positioned to the left of Settings button",
            )

            // Stopped state shows red dot
            composeRule.onNodeWithTag("mcp-server-status-dot-stopped", useUnmergedTree = true).assertExists()

            // Click opens menu and enables MCP server -> green dot
            mcpBtn.performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("mcp-server-menu-toggle", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            assertTrue(state.embeddedMcpServerController.isRunning)
            composeRule.onNodeWithTag("mcp-server-status-dot-running", useUnmergedTree = true).assertExists()

            // Click again disables MCP server -> red dot
            mcpBtn.performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("mcp-server-menu-toggle", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            assertFalse(state.embeddedMcpServerController.isRunning)
            composeRule.onNodeWithTag("mcp-server-status-dot-stopped", useUnmergedTree = true).assertExists()

            // Click MCP Server Settings opens SettingsDialog directly on MCP Server section
            mcpBtn.performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("mcp-server-menu-settings", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("settings-dialog", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("mcp-server-enable-toggle", useUnmergedTree = true).assertIsDisplayed()
        } finally {
            state.embeddedMcpServerController.stop()
        }
    }
}
