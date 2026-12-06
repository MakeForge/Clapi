package io.github.makeforge.clapi.ui.shared.persistence

import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.opencollection.AmqpAckMode
import io.github.makeforge.clapi.core.model.opencollection.AmqpMessageProperties
import io.github.makeforge.clapi.core.model.opencollection.OAuth2Flow
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqConnectionConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqExchangeConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqExchangeType
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqOperationMode
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqQueueConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqReplyStrategy
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqRequestSettings
import io.github.makeforge.clapi.ui.shared.platform.PlatformStorage
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.MessagePayloadFormat
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.RabbitMqEditorTab
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.MessageVariantEntry
import io.github.makeforge.clapi.ui.shared.state.tab.RabbitMqTabPayload
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TabsRepositoryRabbitMqTest {

    @Test
    fun rabbitMqDirtyTrackingDetectsEveryAmqpFieldAndRevertsCleanly() {
        val tab = RequestTabState.rabbitMq(name = "Orders Pub")
        val payload = assertNotNull(tab.rabbitMqPayload)
        tab.markSaved()
        assertFalse(tab.isDirty)

        // Mode
        payload.switchMode(RabbitMqOperationMode.RPC)
        tab.markDirty()
        assertTrue(tab.isDirty, "Changing mode must mark dirty")
        payload.switchMode(RabbitMqOperationMode.PUBLISH)
        tab.markDirty()
        assertFalse(tab.isDirty, "Reverting mode must clear dirty")

        // Connection
        payload.connection = payload.connection.copy(host = "broker.internal", port = 5671, vhost = "/prod", useTls = true)
        tab.markDirty()
        assertTrue(tab.isDirty, "Changing connection must mark dirty")
        tab.markSaved()
        assertFalse(tab.isDirty)

        // Exchange
        payload.exchange = payload.exchange.copy(name = "orders.events", type = RabbitMqExchangeType.FANOUT, durable = false)
        tab.markDirty()
        assertTrue(tab.isDirty, "Changing exchange must mark dirty")
        tab.markSaved()

        // Queue
        payload.queue = payload.queue.copy(name = "orders.q", exclusive = true, autoDelete = true)
        tab.markDirty()
        assertTrue(tab.isDirty, "Changing queue must mark dirty")
        tab.markSaved()

        // Routing key & reply queue
        payload.routingKey = "order.created"
        tab.markDirty()
        assertTrue(tab.isDirty, "Changing routingKey must mark dirty")
        tab.markSaved()

        payload.replyQueue = "orders.replies"
        tab.markDirty()
        assertTrue(tab.isDirty, "Changing replyQueue must mark dirty")
        tab.markSaved()

        // AMQP properties
        payload.properties = payload.properties.copy(contentType = "application/json", deliveryMode = 2, correlationId = "corr-1")
        tab.markDirty()
        assertTrue(tab.isDirty, "Changing AMQP properties must mark dirty")
        tab.markSaved()

        // Settings
        payload.settings = payload.settings.copy(prefetchCount = 25, ackMode = AmqpAckMode.MANUAL, publisherConfirms = false)
        tab.markDirty()
        assertTrue(tab.isDirty, "Changing RabbitMQ settings must mark dirty")
        tab.markSaved()

        // Docs
        payload.docs = "# RabbitMQ Docs"
        tab.markDirty()
        assertTrue(tab.isDirty, "Changing docs must mark dirty")
        tab.markSaved()

        // Large payload (> 100 KB) still tracks RabbitMQ metadata in lightweight snapshot
        payload.messageVariants.outgoingPayload = "x".repeat(120_000)
        tab.markDirty()
        assertTrue(tab.isDirty, "Large payload edit must mark dirty")
        tab.markSaved()
        assertFalse(tab.isDirty)
        payload.routingKey = "order.updated"
        tab.markDirty()
        assertTrue(tab.isDirty, "Metadata edit on large RabbitMQ tab must mark dirty")
    }

    @Test
    fun nonHttpTabsHaveZeroDefaultHttpSystemHeaders() {
        val rabbit = RequestTabState.rabbitMq()
        val mcp = RequestTabState.mcp()
        val grpc = RequestTabState.grpc()
        val gql = RequestTabState.graphQl()
        val ws = RequestTabState.webSocket()
        val folder = RequestTabState.folder()
        val coll = RequestTabState.collection()

        listOf(rabbit, mcp, grpc, gql, ws, folder, coll).forEach { tab ->
            tab.syncSystemHeaders()
            assertTrue(
                tab.headers.isEmpty(),
                "Expected 0 default HTTP system headers for ${tab.payload.snapshotTag}, got ${tab.headers.map { it.key }}",
            )
        }

        val http = RequestTabState.http()
        assertEquals(3, http.headers.size, "HTTP tab should have 3 default system headers")
    }

    @Test
    fun subscribeModeTransitionsHiddenTabsToAmqp() {
        val tab = RequestTabState.rabbitMq()
        val payload = assertNotNull(tab.rabbitMqPayload)
        payload.selectedTab = RabbitMqEditorTab.MESSAGE
        payload.switchMode(RabbitMqOperationMode.SUBSCRIBE)
        assertEquals(RabbitMqEditorTab.AMQP, payload.selectedTab)

        payload.switchMode(RabbitMqOperationMode.PUBLISH)
        payload.selectedTab = RabbitMqEditorTab.HEADERS
        payload.switchMode(RabbitMqOperationMode.SUBSCRIBE)
        assertEquals(RabbitMqEditorTab.AMQP, payload.selectedTab)
    }

    @Test
    fun tabsRepositoryRoundTripsRabbitMqAndOAuth2Config() {
        val state = AppState().apply { openTabs.clear() }
        val tab = RequestTabState.rabbitMq(id = "rmq-1", name = "Orders RPC", url = "amqps://mq.example.com:5671/prod")
        val p = assertNotNull(tab.rabbitMqPayload)
        p.switchMode(RabbitMqOperationMode.RPC)
        p.connection = RabbitMqConnectionConfig(host = "mq.example.com", port = 5671, vhost = "/prod", useTls = true)
        p.exchange = RabbitMqExchangeConfig(name = "orders.ex", type = RabbitMqExchangeType.DIRECT, durable = true, autoDelete = true)
        p.queue = RabbitMqQueueConfig(name = "orders.q", durable = true, exclusive = false, autoDelete = true)
        p.routingKey = "orders.rpc"
        p.replyQueue = "orders.replies"
        p.properties = AmqpMessageProperties(contentType = "application/json", deliveryMode = 2, correlationId = "c-1", appId = "clapi")
        p.settings = RabbitMqRequestSettings(
            connectionTimeoutMs = 5000L,
            heartbeatSeconds = 15,
            publisherConfirms = false,
            mandatory = true,
            declareTopology = false,
            ackMode = AmqpAckMode.MANUAL,
            prefetchCount = 10,
            rpcTimeoutMs = 9000L,
            replyStrategy = RabbitMqReplyStrategy.NAMED_QUEUE,
            useTlsClientCert = true,
        )
        p.docs = "RPC contract docs"
        p.headers.add(MutableKeyValue(key = "x-trace", value = "abc"))
        p.messageVariants.variants.add(
            MessageVariantEntry(title = "OrderV1", selected = true, format = MessagePayloadFormat.JSON, data = """{"id":1}"""),
        )
        p.messageVariants.selectVariant(0)
        p.auth.authType = AuthType.OAUTH2
        p.auth.oauth2Flow = OAuth2Flow.RESOURCE_OWNER_PASSWORD_CREDENTIALS
        p.auth.oauth2ClientId = "clapi-client"
        p.auth.oauth2AccessTokenUrl = "https://auth.example.com/token"
        tab.markSaved()

        state.openTabs.add(tab)
        state.activeTabIndex = 0
        assertTrue(TabsRepository.save(state))

        val restored = AppState().apply { openTabs.clear() }
        TabsRepository.load(restored)
        assertEquals(1, restored.openTabs.size)
        val loadedTab = restored.openTabs.first()
        val loaded = assertNotNull(loadedTab.rabbitMqPayload)
        assertFalse(loadedTab.isDirty, "Saved RabbitMQ tab should reload clean")
        assertEquals(RabbitMqOperationMode.RPC, loaded.mode)
        assertEquals("mq.example.com", loaded.connection.host)
        assertEquals(5671, loaded.connection.port)
        assertEquals("/prod", loaded.connection.vhost)
        assertTrue(loaded.connection.useTls)
        assertEquals("orders.ex", loaded.exchange.name)
        assertEquals(RabbitMqExchangeType.DIRECT, loaded.exchange.type)
        assertEquals("orders.q", loaded.queue.name)
        assertEquals("orders.rpc", loaded.routingKey)
        assertEquals("orders.replies", loaded.replyQueue)
        assertEquals("application/json", loaded.properties.contentType)
        assertEquals(2, loaded.properties.deliveryMode)
        assertEquals(AmqpAckMode.MANUAL, loaded.settings.ackMode)
        assertEquals(RabbitMqReplyStrategy.NAMED_QUEUE, loaded.settings.replyStrategy)
        assertTrue(loaded.settings.useTlsClientCert)
        assertEquals("RPC contract docs", loaded.docs)
        assertEquals(1, loaded.headers.size)
        assertEquals("x-trace", loaded.headers.first().key)
        assertEquals(1, loaded.messageVariants.variants.size)
        assertEquals("""{"id":1}""", loaded.messageVariants.effectivePayload)
        assertEquals(AuthType.OAUTH2, loaded.auth.authType)
        assertEquals(OAuth2Flow.RESOURCE_OWNER_PASSWORD_CREDENTIALS, loaded.auth.oauth2Flow)
        assertEquals("clapi-client", loaded.auth.oauth2ClientId)
    }

    @Test
    fun legacyFormat2CleanTabReanchorsWithoutFalseDirtyState() {
        val legacyJson = """
            {
              "activeIndex": 0,
              "tabs": [
                {
                  "id": "legacy-http-1",
                  "name": "Legacy GET",
                  "kind": "HTTP",
                  "method": "GET",
                  "url": "https://api.example.com/users",
                  "bodyType": "NONE",
                  "lastRawSubtype": "JSON",
                  "authType": "NONE",
                  "snapshotFormat": 2,
                  "savedSnapshot": "legacy-format-2-string",
                  "isDirty": false,
                  "params": [],
                  "headers": []
                }
              ]
            }
        """.trimIndent()
        PlatformStorage.putString("clapi.tabs", legacyJson)

        val restored = AppState().apply { openTabs.clear() }
        TabsRepository.load(restored)
        assertEquals(1, restored.openTabs.size)
        assertEquals(RequestKind.HTTP, restored.openTabs.first().kind)
        assertFalse(restored.openTabs.first().isDirty, "Clean format-2 tab must reanchor cleanly without false dirty flag")
    }
}
