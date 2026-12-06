package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.makeforge.clapi.ui.shared.components.rabbitmq.RabbitMqRequestEditor as DelegateRabbitMqRequestEditor
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState

@Composable
fun RabbitMqRequestEditor(
    tab: RequestTabState,
    state: AppState,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DelegateRabbitMqRequestEditor(
        tab = tab,
        state = state,
        onSave = onSave,
        modifier = modifier,
    )
}
