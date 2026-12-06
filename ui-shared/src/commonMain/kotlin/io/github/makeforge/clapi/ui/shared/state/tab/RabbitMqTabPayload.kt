package io.github.makeforge.clapi.ui.shared.state.tab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.makeforge.clapi.core.model.RabbitMqConnectionStatus
import io.github.makeforge.clapi.core.model.RabbitMqDeliveryMessage
import io.github.makeforge.clapi.core.model.RabbitMqPublishResult
import io.github.makeforge.clapi.core.model.RabbitMqRpcResult
import io.github.makeforge.clapi.core.model.RequestKind
import io.github.makeforge.clapi.core.model.opencollection.AmqpMessageProperties
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqConnectionConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqExchangeConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqOperationMode
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqQueueConfig
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqRequestSettings
import io.github.makeforge.clapi.core.network.rabbitmq.RabbitMqSubscriptionSession
import io.github.makeforge.clapi.ui.shared.state.MutableKeyValue
import io.github.makeforge.clapi.ui.shared.state.RabbitMqEditorTab
import io.github.makeforge.clapi.ui.shared.state.TestResultEntry

/**
 * Ephemeral live runtime state for an open RabbitMQ tab (excluded from dirty tracking).
 */
class RabbitMqRuntimeState {
    var connectionStatus by mutableStateOf(RabbitMqConnectionStatus.DISCONNECTED)
    var error by mutableStateOf<String?>(null)
    val messages = mutableStateListOf<RabbitMqDeliveryMessage>()
    var timelineFilter by mutableStateOf("")
    var lastPublishResult by mutableStateOf<RabbitMqPublishResult?>(null)
    var lastRpcResult by mutableStateOf<RabbitMqRpcResult?>(null)
    var isExecuting by mutableStateOf(false)
    var activeSession: RabbitMqSubscriptionSession? = null
    val testResults = mutableStateListOf<TestResultEntry>()
}

/**
 * Exclusive per-tab state for RabbitMQ / AMQP requests (`RequestKind.RABBITMQ`).
 * Starts with zero default HTTP system headers, tracks EVERY AMQP configuration field in
 * [dirtySnapshot], and uses protocol-agnostic [MessageVariantsState] instead of WebSocket fields.
 */
class RabbitMqTabPayload(
    url: String = "",
) : TabPayload, HasUrl, HasHeaders, HasAuth, HasScripts, HasMessageVariants {

    override val snapshotTag: String = "RABBITMQ"
    override val requestKind: RequestKind = RequestKind.RABBITMQ

    override var url by mutableStateOf(url)
    override val urlUndoStack: ArrayDeque<String> = ArrayDeque(32)

    var selectedTab by mutableStateOf(RabbitMqEditorTab.MESSAGE)
    private var _mode by mutableStateOf(RabbitMqOperationMode.PUBLISH)
    var mode: RabbitMqOperationMode
        get() = _mode
        set(newMode) {
            _mode = newMode
            if (newMode == RabbitMqOperationMode.SUBSCRIBE &&
                (selectedTab == RabbitMqEditorTab.MESSAGE || selectedTab == RabbitMqEditorTab.HEADERS)
            ) {
                selectedTab = RabbitMqEditorTab.AMQP
            }
        }
    var connection by mutableStateOf(RabbitMqConnectionConfig())
    var exchange by mutableStateOf(RabbitMqExchangeConfig())
    var queue by mutableStateOf(RabbitMqQueueConfig())
    var routingKey by mutableStateOf("")
    var replyQueue by mutableStateOf("")
    var properties by mutableStateOf(AmqpMessageProperties())
    var settings by mutableStateOf(RabbitMqRequestSettings())
    var docs by mutableStateOf("")

    override val headers = mutableStateListOf<MutableKeyValue>()
    override val auth = AuthState()
    override val scripts = ScriptsState()
    override val messageVariants = MessageVariantsState()

    val runtime = RabbitMqRuntimeState()

    /**
     * Switches RabbitMQ operation mode and ensures Subscribe mode never stays on
     * hidden Message or Headers & Props tabs.
     */
    fun switchMode(newMode: RabbitMqOperationMode) {
        mode = newMode
    }

    override fun estimatedPayloadBytes(): Int =
        messageVariants.estimatedBytes() + docs.length + scripts.estimatedBytes()

    override fun dirtySnapshot(lightweight: Boolean): String = listOf(
        url,
        mode.value,
        "${connection.host}|${connection.port}|${connection.vhost}|${connection.useTls}",
        "${exchange.name}|${exchange.type.value}|${exchange.durable}|${exchange.autoDelete}",
        "${queue.name}|${queue.durable}|${queue.exclusive}|${queue.autoDelete}",
        routingKey,
        replyQueue,
        listOf(
            properties.contentType.orEmpty(),
            properties.contentEncoding.orEmpty(),
            properties.deliveryMode?.toString().orEmpty(),
            properties.priority?.toString().orEmpty(),
            properties.correlationId.orEmpty(),
            properties.replyTo.orEmpty(),
            properties.expiration.orEmpty(),
            properties.messageId.orEmpty(),
            properties.type.orEmpty(),
            properties.appId.orEmpty(),
        ).joinToString("|"),
        listOf(
            settings.connectionTimeoutMs.toString(),
            settings.heartbeatSeconds.toString(),
            settings.publisherConfirms.toString(),
            settings.mandatory.toString(),
            settings.declareTopology.toString(),
            settings.ackMode.value,
            settings.prefetchCount.toString(),
            settings.rpcTimeoutMs.toString(),
            settings.replyStrategy.value,
            settings.useTlsClientCert.toString(),
        ).joinToString("|"),
        fingerprintText(docs, lightweight),
        messageVariants.dirtySnapshot(lightweight),
        snapshotHeaders(headers),
        auth.dirtySnapshot(),
        scripts.dirtySnapshot(lightweight),
    ).joinToString("#")

    override fun dispose() {
        runtime.activeSession = null
        runtime.connectionStatus = RabbitMqConnectionStatus.DISCONNECTED
        runtime.isExecuting = false
    }
}
