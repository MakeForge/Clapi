package io.github.makeforge.clapi.ui.desktop.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import io.github.makeforge.clapi.ui.shared.components.FolderEditor
import io.github.makeforge.clapi.ui.shared.components.GraphQLRequestEditor
import io.github.makeforge.clapi.ui.shared.components.GrpcRequestEditor
import io.github.makeforge.clapi.ui.shared.components.RabbitMqRequestEditor
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabBar
import io.github.makeforge.clapi.ui.shared.components.editor.EditorSubTabItem
import io.github.makeforge.clapi.ui.shared.components.editor.RenameVariantDialog
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.RabbitMqEditorTab
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class SharedEditorComponentsUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rabbitMqHeadersPropsTabRendersSafelyWithManyHeadersAndScrollbars() {
        val state = AppState()
        val tab = RequestTabState.rabbitMq(name = "Headers Stress")
        val payload = tab.rabbitMqPayload!!
        payload.selectedTab = RabbitMqEditorTab.HEADERS
        repeat(20) { idx ->
            payload.headers.add(MutableKeyValue(key = "x-header-$idx", value = "val-$idx"))
        }

        composeRule.setContent {
            ClapiTheme {
                RabbitMqRequestEditor(
                    tab = tab,
                    state = state,
                    onSave = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rabbitmq-headers-props-tab", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("rabbitmq-properties-scrollbar", useUnmergedTree = true).assertExists()
    }

    @Test
    fun rabbitMqAmqpAndSettingsTabsExposeDesktopScrollbars() {
        val state = AppState()
        val tab = RequestTabState.rabbitMq(name = "Scrollbars Check")
        val payload = tab.rabbitMqPayload!!
        payload.selectedTab = RabbitMqEditorTab.AMQP

        composeRule.setContent {
            ClapiTheme {
                RabbitMqRequestEditor(
                    tab = tab,
                    state = state,
                    onSave = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rabbitmq-amqp-scrollbar", useUnmergedTree = true).assertExists()

        composeRule.runOnUiThread {
            payload.selectedTab = RabbitMqEditorTab.SETTINGS
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rabbitmq-settings-scrollbar", useUnmergedTree = true).assertExists()
    }

    @Test
    fun rabbitMqMessageTabUsesRabbitMqPrefixWithoutWebSocketTagLeakage() {
        val state = AppState()
        val tab = RequestTabState.rabbitMq(name = "Tag Isolation")
        val payload = tab.rabbitMqPayload!!
        payload.selectedTab = RabbitMqEditorTab.MESSAGE

        composeRule.setContent {
            ClapiTheme {
                RabbitMqRequestEditor(
                    tab = tab,
                    state = state,
                    onSave = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rabbitmq-add-variant", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("rabbitmq-message-editor", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("rabbitmq-message-editor-input", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("websocket-add-variant", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("websocket-message-editor", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("websocket-message-editor-input", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun folderEditorOpensCleanlyOnDefaultVariablesTabWithoutRenderLoop() {
        val state = AppState()
        val tab = RequestTabState.folder(name = "Users Folder")

        composeRule.setContent {
            ClapiTheme {
                FolderEditor(
                    tab = tab,
                    state = state,
                    onSave = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("folder-editor", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("folder-editor-title", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun editorSubTabBarHandlesOverflowScrollingAndSelection() {
        var selected = "tab-0"
        val items = (0 until 12).map { idx ->
            EditorSubTabItem(
                id = "tab-$idx",
                label = "Section Tab $idx",
                badgeCount = if (idx == 2) 5 else 0,
                testTag = "overflow-tab-$idx",
            )
        }

        composeRule.setContent {
            ClapiTheme {
                Box(modifier = Modifier.width(320.dp)) {
                    EditorSubTabBar(
                        tabs = items,
                        selectedTab = selected,
                        onTabSelected = { selected = it },
                    )
                }
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("overflow-tab-0", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("overflow-tab-1", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals("tab-1", selected)
    }

    @Test
    fun requestUrlFieldResolvedPreviewPopupWorksAcrossGraphQlAndGrpc() {
        val state = AppState().apply {
            globalVariables.add(MutableKeyValue(key = "apiHost", value = "api.clapi.test"))
        }
        val gqlTab = RequestTabState.graphQl(
            name = "GQL Preview",
            url = "https://{{apiHost}}/graphql",
        )

        composeRule.setContent {
            ClapiTheme {
                GraphQLRequestEditor(
                    tab = gqlTab,
                    state = state,
                    onSend = {},
                    onSave = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("preview-resolved-url-btn", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("preview-resolved-url-popup", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("resolved-url-text", useUnmergedTree = true)
            .assertTextContains("https://api.clapi.test/graphql")
    }

    @Test
    fun requestUrlFieldResolvedPreviewPopupWorksInGrpcEditor() {
        val state = AppState().apply {
            globalVariables.add(MutableKeyValue(key = "grpcHost", value = "grpc.clapi.test:50051"))
        }
        val grpcTab = RequestTabState.grpc(
            name = "gRPC Preview",
            url = "grpc://{{grpcHost}}",
        )

        composeRule.setContent {
            ClapiTheme {
                GrpcRequestEditor(
                    tab = grpcTab,
                    state = state,
                    onSend = {},
                    onSave = {},
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("preview-resolved-url-btn", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("preview-resolved-url-popup", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("resolved-url-text", useUnmergedTree = true)
            .assertTextContains("grpc://grpc.clapi.test:50051")
    }

    @Test
    fun renameVariantDialogSupportsEscapeAndSaveHotkeys() {
        var dismissed = false
        var confirmed = false

        composeRule.setContent {
            ClapiTheme {
                RenameVariantDialog(
                    title = "Rename Variant",
                    value = "Orders Payload",
                    onValueChange = {},
                    onDismiss = { dismissed = true },
                    onConfirm = { confirmed = true },
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("rename-variant-dialog-input", useUnmergedTree = true)
            .performKeyInput {
                withKeyDown(Key.CtrlLeft) {
                    pressKey(Key.S)
                }
            }
        composeRule.waitForIdle()
        assertTrue("Ctrl+S should confirm RenameVariantDialog", confirmed)

        composeRule.onNodeWithTag("rename-variant-dialog-input", useUnmergedTree = true)
            .performKeyInput {
                pressKey(Key.Escape)
            }
        composeRule.waitForIdle()
        assertTrue("Escape should dismiss RenameVariantDialog", dismissed)
    }
}
