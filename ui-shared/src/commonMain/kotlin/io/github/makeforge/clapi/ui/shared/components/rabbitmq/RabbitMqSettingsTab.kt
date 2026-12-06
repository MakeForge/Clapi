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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.opencollection.AmqpAckMode
import io.github.makeforge.clapi.core.model.opencollection.RabbitMqOperationMode
import io.github.makeforge.clapi.ui.shared.components.editor.CompactDropdownField
import io.github.makeforge.clapi.ui.shared.components.editor.LabeledCheckbox
import io.github.makeforge.clapi.ui.shared.components.editor.LabeledCodeField
import io.github.makeforge.clapi.ui.shared.platform.PlatformColumnVerticalScrollbar
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

@Composable
fun RabbitMqSettingsTab(
    tab: RequestTabState,
    modifier: Modifier = Modifier,
) {
    val rmq = tab.rabbitMqPayload ?: return
    val s = rmq.settings
    val scrollState = rememberScrollState()

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Connection & Reliability", color = ClapiColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                LabeledCodeField(
                    label = "Connection Timeout (ms)",
                    value = s.connectionTimeoutMs.toString(),
                    placeholder = "10000",
                    onValueChange = { raw ->
                        raw.toLongOrNull()?.let {
                            rmq.settings = s.copy(connectionTimeoutMs = it)
                            tab.markDirty()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                LabeledCodeField(
                    label = "Heartbeat (seconds)",
                    value = s.heartbeatSeconds.toString(),
                    placeholder = "30",
                    onValueChange = { raw ->
                        raw.toIntOrNull()?.let {
                            rmq.settings = s.copy(heartbeatSeconds = it)
                            tab.markDirty()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            if (rmq.mode == RabbitMqOperationMode.PUBLISH) {
                LabeledCheckbox(
                    label = "Enable Publisher Confirms",
                    checked = s.publisherConfirms,
                    onCheckedChange = { rmq.settings = s.copy(publisherConfirms = it); tab.markDirty() },
                )
                LabeledCheckbox(
                    label = "Mandatory Delivery (capture unroutable returns)",
                    checked = s.mandatory,
                    onCheckedChange = { rmq.settings = s.copy(mandatory = it); tab.markDirty() },
                )
            }
            LabeledCheckbox(
                label = "Auto-Declare Exchange / Queue / Binding",
                checked = s.declareTopology,
                onCheckedChange = { rmq.settings = s.copy(declareTopology = it); tab.markDirty() },
            )
            LabeledCheckbox(
                label = "Use TLS Client Certificate (EXTERNAL SASL)",
                checked = s.useTlsClientCert,
                onCheckedChange = { rmq.settings = s.copy(useTlsClientCert = it); tab.markDirty() },
            )

            if (rmq.mode == RabbitMqOperationMode.SUBSCRIBE) {
                HorizontalDivider(color = ClapiColors.Border)
                Text("Subscribe Settings", color = ClapiColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompactDropdownField(
                        label = "Ack Mode",
                        selectedLabel = s.ackMode.value,
                        options = AmqpAckMode.entries,
                        optionLabel = { it.value },
                        onSelect = { mode ->
                            rmq.settings = s.copy(ackMode = mode)
                            tab.markDirty()
                        },
                    )
                    LabeledCodeField(
                        label = "Prefetch Count",
                        value = s.prefetchCount.toString(),
                        placeholder = "50",
                        onValueChange = { raw ->
                            raw.toIntOrNull()?.let {
                                rmq.settings = s.copy(prefetchCount = it)
                                tab.markDirty()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (rmq.mode == RabbitMqOperationMode.RPC) {
                HorizontalDivider(color = ClapiColors.Border)
                Text("RPC Settings", color = ClapiColors.OnSurface, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                LabeledCodeField(
                    label = "RPC Timeout (ms)",
                    value = s.rpcTimeoutMs.toString(),
                    placeholder = "15000",
                    onValueChange = { raw ->
                        raw.toLongOrNull()?.let {
                            rmq.settings = s.copy(rpcTimeoutMs = it)
                            tab.markDirty()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        PlatformColumnVerticalScrollbar(
            scrollState = scrollState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            testTag = "rabbitmq-settings-scrollbar",
        )
    }
}
