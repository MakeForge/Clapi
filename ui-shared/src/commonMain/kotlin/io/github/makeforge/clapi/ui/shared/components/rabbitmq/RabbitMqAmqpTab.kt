package io.github.makeforge.clapi.ui.shared.components.rabbitmq

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqExchangeType
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqOperationMode
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqReplyStrategy
import io.github.makeforge.clapi.ui.shared.components.editor.CompactDropdownField
import io.github.makeforge.clapi.ui.shared.components.editor.LabeledCheckbox
import io.github.makeforge.clapi.ui.shared.components.editor.LabeledCodeField
import io.github.makeforge.clapi.ui.shared.platform.PlatformColumnVerticalScrollbar
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

@Composable
fun RabbitMqAmqpTab(
    tab: RequestTabState,
    modifier: Modifier = Modifier,
) {
    val rmq = tab.rabbitMqPayload ?: return
    val scrollState = rememberScrollState()

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Broker Connection", color = ClapiColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                LabeledCodeField(
                    label = "Host",
                    value = rmq.connection.host,
                    onValueChange = {
                        rmq.connection = rmq.connection.copy(host = it)
                        tab.markDirty()
                    },
                    placeholder = "localhost",
                    modifier = Modifier.weight(1f),
                )
                LabeledCodeField(
                    label = "Port",
                    value = rmq.connection.port?.toString().orEmpty(),
                    onValueChange = { raw ->
                        rmq.connection = rmq.connection.copy(port = raw.filter { it.isDigit() }.toIntOrNull())
                        tab.markDirty()
                    },
                    placeholder = "5672",
                    modifier = Modifier.weight(0.45f),
                )
                LabeledCodeField(
                    label = "Virtual Host",
                    value = rmq.connection.vhost,
                    onValueChange = {
                        rmq.connection = rmq.connection.copy(vhost = it)
                        tab.markDirty()
                    },
                    placeholder = "/",
                    modifier = Modifier.weight(0.55f),
                )
                LabeledCheckbox(
                    label = "TLS (amqps)",
                    checked = rmq.connection.useTls,
                    onCheckedChange = {
                        rmq.connection = rmq.connection.copy(useTls = it)
                        tab.markDirty()
                    },
                )
            }

            Text("Exchange & Routing", color = ClapiColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                LabeledCodeField(
                    label = "Exchange Name (empty = default)",
                    value = rmq.exchange.name,
                    onValueChange = {
                        rmq.exchange = rmq.exchange.copy(name = it)
                        tab.markDirty()
                    },
                    placeholder = "orders.events",
                    modifier = Modifier.weight(1f),
                )
                CompactDropdownField(
                    label = "Exchange Type",
                    selectedLabel = rmq.exchange.type.value,
                    options = RabbitMqExchangeType.entries,
                    optionLabel = { it.value },
                    onSelect = { t ->
                        rmq.exchange = rmq.exchange.copy(type = t)
                        tab.markDirty()
                    },
                )
            }

            LabeledCodeField(
                label = if (rmq.mode == RabbitMqOperationMode.SUBSCRIBE) "Routing Key / Binding Pattern" else "Routing Key",
                value = rmq.routingKey,
                onValueChange = {
                    rmq.routingKey = it
                    tab.markDirty()
                },
                placeholder = if (rmq.mode == RabbitMqOperationMode.SUBSCRIBE) "order.#" else "order.created",
            )

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                LabeledCheckbox(
                    label = "Exchange Durable",
                    checked = rmq.exchange.durable,
                    onCheckedChange = {
                        rmq.exchange = rmq.exchange.copy(durable = it)
                        tab.markDirty()
                    },
                )
                LabeledCheckbox(
                    label = "Exchange Auto-Delete",
                    checked = rmq.exchange.autoDelete,
                    onCheckedChange = {
                        rmq.exchange = rmq.exchange.copy(autoDelete = it)
                        tab.markDirty()
                    },
                )
            }

            Text("Queue", color = ClapiColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            LabeledCodeField(
                label = "Queue Name (leave blank in Subscribe mode for exclusive auto-delete queue)",
                value = rmq.queue.name,
                onValueChange = {
                    rmq.queue = rmq.queue.copy(name = it)
                    tab.markDirty()
                },
                placeholder = "orders.queue",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                LabeledCheckbox(
                    label = "Queue Durable",
                    checked = rmq.queue.durable,
                    onCheckedChange = {
                        rmq.queue = rmq.queue.copy(durable = it)
                        tab.markDirty()
                    },
                )
                LabeledCheckbox(
                    label = "Exclusive",
                    checked = rmq.queue.exclusive,
                    onCheckedChange = {
                        rmq.queue = rmq.queue.copy(exclusive = it)
                        tab.markDirty()
                    },
                )
                LabeledCheckbox(
                    label = "Auto-Delete",
                    checked = rmq.queue.autoDelete,
                    onCheckedChange = {
                        rmq.queue = rmq.queue.copy(autoDelete = it)
                        tab.markDirty()
                    },
                )
            }

            if (rmq.mode == RabbitMqOperationMode.RPC) {
                Text("RPC Reply Configuration", color = ClapiColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CompactDropdownField(
                        label = "Reply Strategy",
                        selectedLabel = rmq.settings.replyStrategy.value,
                        options = RabbitMqReplyStrategy.entries,
                        optionLabel = { it.value },
                        onSelect = { strat ->
                            rmq.settings = rmq.settings.copy(replyStrategy = strat)
                            tab.markDirty()
                        },
                    )
                    if (rmq.settings.replyStrategy == RabbitMqReplyStrategy.NAMED_QUEUE) {
                        LabeledCodeField(
                            label = "Named Reply Queue",
                            value = rmq.replyQueue,
                            onValueChange = {
                                rmq.replyQueue = it
                                tab.markDirty()
                            },
                            placeholder = "orders.rpc.replies",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        PlatformColumnVerticalScrollbar(
            scrollState = scrollState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            testTag = "rabbitmq-amqp-scrollbar",
        )
    }
}
