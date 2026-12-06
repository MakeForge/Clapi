package io.github.makeforge.clapi.ui.shared.state

import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.mockserver.MockProtocol
import io.github.makeforge.clapi.editor.core.LanguageMode
import io.github.makeforge.clapi.ui.shared.state.tab.AuthState
import io.github.makeforge.clapi.ui.shared.state.tab.CollectionTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.FolderTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.GraphQlTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.GrpcTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.HasAuth
import io.github.makeforge.clapi.ui.shared.state.tab.HasHeaders
import io.github.makeforge.clapi.ui.shared.state.tab.HasMessageVariants
import io.github.makeforge.clapi.ui.shared.state.tab.HasParams
import io.github.makeforge.clapi.ui.shared.state.tab.HasResponse
import io.github.makeforge.clapi.ui.shared.state.tab.HasScripts
import io.github.makeforge.clapi.ui.shared.state.tab.HasUrl
import io.github.makeforge.clapi.ui.shared.state.tab.HasVariables
import io.github.makeforge.clapi.ui.shared.state.tab.HistorySnapshotTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.HttpBodyState
import io.github.makeforge.clapi.ui.shared.state.tab.HttpTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.McpTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.MessageVariantsState
import io.github.makeforge.clapi.ui.shared.state.tab.MockServerTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.RabbitMqTabPayload
import io.github.makeforge.clapi.ui.shared.state.tab.WebSocketTabPayload
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TabPayloadIsolationAndDirtyTest {

    @Test
    fun allTenTabArchetypesAllocateExclusivePayloadAndExpectedCapabilities() {
        val http = RequestTabState.http()
        assertIs<HttpTabPayload>(http.payload)
        assertTrue(http.payload is HasUrl && http.payload is HasHeaders && http.payload is HasParams && http.payload is HasAuth && http.payload is HasScripts && http.payload is HasResponse)
        assertFalse(http.payload is HasMessageVariants)
        assertNull(http.rabbitMqPayload)
        assertNull(http.webSocketPayload)

        val grpc = RequestTabState.grpc()
        assertIs<GrpcTabPayload>(grpc.payload)
        assertTrue(grpc.payload is HasUrl && grpc.payload is HasAuth && grpc.payload is HasScripts && grpc.payload is HasResponse)
        assertFalse(grpc.payload is HasHeaders)

        val gql = RequestTabState.graphQl()
        assertIs<GraphQlTabPayload>(gql.payload)
        assertTrue(gql.payload is HasUrl && gql.payload is HasHeaders && gql.payload is HasParams && gql.payload is HasAuth && gql.payload is HasScripts && gql.payload is HasResponse)
        assertEquals("https://", gql.graphQlPayload!!.url)

        val ws = RequestTabState.webSocket()
        assertIs<WebSocketTabPayload>(ws.payload)
        assertTrue(ws.payload is HasUrl && ws.payload is HasHeaders && ws.payload is HasVariables && ws.payload is HasAuth && ws.payload is HasScripts && ws.payload is HasMessageVariants)
        assertEquals("ws://", ws.webSocketPayload!!.url)

        val rmq = RequestTabState.rabbitMq()
        assertIs<RabbitMqTabPayload>(rmq.payload)
        assertTrue(rmq.payload is HasUrl && rmq.payload is HasHeaders && rmq.payload is HasAuth && rmq.payload is HasScripts && rmq.payload is HasMessageVariants)
        assertNull(rmq.webSocketPayload)

        val mcp = RequestTabState.mcp()
        assertIs<McpTabPayload>(mcp.payload)
        assertTrue(mcp.payload is HasUrl && mcp.payload is HasParams && mcp.payload is HasAuth && mcp.payload is HasResponse)
        assertFalse(mcp.payload is HasHeaders)

        val folder = RequestTabState.folder()
        assertIs<FolderTabPayload>(folder.payload)
        assertEquals(FolderEditorTab.VARIABLES, folder.folderPayload!!.selectedTab)
        assertTrue(folder.payload is HasVariables && folder.payload is HasHeaders && folder.payload is HasAuth && folder.payload is HasScripts)

        val collection = RequestTabState.collection(summary = "Docs", version = "2.0")
        assertIs<CollectionTabPayload>(collection.payload)
        assertEquals("Docs", collection.collectionPayload!!.summary)
        assertEquals("2.0", collection.collectionPayload!!.version)

        val mock = RequestTabState.mockServer(mockServerId = "mock-1", protocol = MockProtocol.GRPC)
        assertIs<MockServerTabPayload>(mock.payload)
        assertTrue(mock.isMockServerTab)
        assertNull(mock.authOrNull)

        val history = RequestTabState.historySnapshot(executionId = "exec-1")
        assertIs<HistorySnapshotTabPayload>(history.payload)
        assertTrue(history.isHistorySnapshotTab)
        assertNull(history.authOrNull)
    }

    @Test
    fun messageVariantsStateEnforcesVariantCrudAndClampingRules() {
        val state = MessageVariantsState(outgoingPayload = "initial", messageFormat = MessagePayloadFormat.JSON)
        assertEquals("initial", state.effectivePayload)
        assertEquals(MessagePayloadFormat.JSON, state.effectiveFormat)

        // First add captures existing outgoing payload into Default variant
        state.addDefaultOrNextVariant()
        assertEquals(1, state.variants.size)
        assertEquals("Default", state.variants[0].title)
        assertEquals("initial", state.effectivePayload)

        // Cannot delete when only 1 variant exists
        assertFalse(state.deleteVariant(0))
        assertEquals(1, state.variants.size)

        // Add second variant and switch
        state.addDefaultOrNextVariant()
        assertEquals(2, state.variants.size)
        assertEquals(1, state.activeVariantIndex)
        assertEquals("Variant 2", state.variants[1].title)

        // Rename trims whitespace and rejects blanks
        assertFalse(state.renameVariant(1, "   "))
        assertTrue(state.renameVariant(1, "  Order Created  "))
        assertEquals("Order Created", state.variants[1].title)

        // Delete active last variant clamps activeVariantIndex back to 0 and keeps selected=true
        assertTrue(state.deleteVariant(1))
        assertEquals(1, state.variants.size)
        assertEquals(0, state.activeVariantIndex)
        assertTrue(state.variants[0].selected)
    }

    @Test
    fun rabbitMqAndWebSocketMaintainIndependentMessageVariants() {
        val rmq = RequestTabState.rabbitMq(name = "AMQP")
        val ws = RequestTabState.webSocket(name = "WS")
        rmq.rabbitMqPayload!!.messageVariants.effectivePayload = """{"event":"order"}"""
        rmq.rabbitMqPayload!!.messageVariants.effectiveFormat = MessagePayloadFormat.JSON
        rmq.markDirty()

        assertEquals("""{"event":"order"}""", rmq.rabbitMqPayload!!.messageVariants.effectivePayload)
        assertEquals("", ws.webSocketPayload!!.messageVariants.effectivePayload)
        assertTrue(rmq.isDirty)
        assertFalse(ws.isDirty)
    }

    @Test
    fun authStateAndHttpBodyStateTrackDirtyAndDisposeCleanly() {
        val auth = AuthState()
        val snap0 = auth.dirtySnapshot()
        auth.authType = AuthType.BEARER
        auth.token = "tok-123"
        assertTrue(auth.dirtySnapshot() != snap0)

        val body = HttpBodyState()
        val vm = body.getOrCreateBodyViewModel(BodyType.JSON, "{}", LanguageMode.JSON, allowJson5 = true)
        assertNotNull(vm)
        body.dispose()
    }

    @Test
    fun renameReanchoringPreservesDirtyStateAcrossPayloadTypes() {
        val rmq = RequestTabState.rabbitMq(name = "OldName")
        rmq.markSaved()
        assertFalse(rmq.isDirty)

        rmq.rabbitMqPayload!!.routingKey = "orders.v2"
        rmq.markDirty()
        assertTrue(rmq.isDirty)

        rmq.name = "NewName"
        rmq.reanchorSavedSnapshotAfterRename("OldName")
        assertTrue(rmq.isDirty, "Dirty tab must remain dirty after rename")

        rmq.rabbitMqPayload!!.routingKey = ""
        rmq.markDirty()
        assertFalse(rmq.isDirty, "Reverting edit after rename must return to clean state")
    }
}
