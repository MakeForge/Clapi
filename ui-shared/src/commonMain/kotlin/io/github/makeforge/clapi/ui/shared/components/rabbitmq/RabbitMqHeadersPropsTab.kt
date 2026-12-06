package io.github.makeforge.clapi.ui.shared.components.rabbitmq

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.components.KeyValueEditor
import io.github.makeforge.clapi.ui.shared.components.VerticalSplitPane
import io.github.makeforge.clapi.ui.shared.components.editor.LabeledCodeField
import io.github.makeforge.clapi.ui.shared.platform.PlatformColumnVerticalScrollbar
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

/**
 * AMQP Basic Properties + Custom AMQP Headers tab for RabbitMQ requests.
 * Uses [VerticalSplitPane] so the scrollable properties form and the LazyColumn-backed
 * [KeyValueEditor] each have bounded height constraints and independent desktop scrollbars.
 */
@Composable
fun RabbitMqHeadersPropsTab(
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
) {
    val rmq = tab.rabbitMqPayload ?: return
    val props = rmq.properties
    var splitFraction by remember(tab.id) { mutableFloatStateOf(0.55f) }

    VerticalSplitPane(
        splitFraction = splitFraction,
        onSplitChanged = { splitFraction = it },
        modifier = modifier.fillMaxSize().testTag("rabbitmq-headers-props-tab"),
        first = {
            val scrollState = rememberScrollState()
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "AMQP Basic Properties",
                        color = ClapiColors.OnSurface,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        LabeledCodeField(
                            label = "Content-Type",
                            value = props.contentType.orEmpty(),
                            placeholder = "application/json",
                            onValueChange = {
                                rmq.properties = props.copy(contentType = it.ifBlank { null })
                                tab.markDirty()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        LabeledCodeField(
                            label = "Delivery Mode (1=transient, 2=persistent)",
                            value = props.deliveryMode?.toString().orEmpty(),
                            placeholder = "2",
                            onValueChange = {
                                rmq.properties = props.copy(deliveryMode = it.toIntOrNull())
                                tab.markDirty()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        LabeledCodeField(
                            label = "Correlation ID",
                            value = props.correlationId.orEmpty(),
                            placeholder = "(auto-UUID for RPC)",
                            onValueChange = {
                                rmq.properties = props.copy(correlationId = it.ifBlank { null })
                                tab.markDirty()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        LabeledCodeField(
                            label = "Reply-To Override",
                            value = props.replyTo.orEmpty(),
                            placeholder = "amq.rabbitmq.reply-to",
                            onValueChange = {
                                rmq.properties = props.copy(replyTo = it.ifBlank { null })
                                tab.markDirty()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        LabeledCodeField(
                            label = "Message ID",
                            value = props.messageId.orEmpty(),
                            placeholder = "",
                            onValueChange = {
                                rmq.properties = props.copy(messageId = it.ifBlank { null })
                                tab.markDirty()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        LabeledCodeField(
                            label = "Expiration (ms)",
                            value = props.expiration.orEmpty(),
                            placeholder = "60000",
                            onValueChange = {
                                rmq.properties = props.copy(expiration = it.ifBlank { null })
                                tab.markDirty()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        LabeledCodeField(
                            label = "Type",
                            value = props.type.orEmpty(),
                            placeholder = "",
                            onValueChange = {
                                rmq.properties = props.copy(type = it.ifBlank { null })
                                tab.markDirty()
                            },
                            modifier = Modifier.weight(1f),
                        )
                        LabeledCodeField(
                            label = "App ID",
                            value = props.appId.orEmpty(),
                            placeholder = "clapi",
                            onValueChange = {
                                rmq.properties = props.copy(appId = it.ifBlank { null })
                                tab.markDirty()
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                PlatformColumnVerticalScrollbar(
                    scrollState = scrollState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                    testTag = "rabbitmq-properties-scrollbar",
                )
            }
        },
        second = {
            Column(modifier = Modifier.fillMaxSize().padding(top = 8.dp)) {
                Text(
                    "Custom AMQP Headers",
                    color = ClapiColors.OnSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
                KeyValueEditor(
                    entries = rmq.headers,
                    tag = "rabbitmq-headers",
                    state = state,
                    tab = tab,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onDirty = { tab.markDirty() },
                )
            }
        },
    )
}
