package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.makeforge.clapi.ui.shared.components.graphql.GraphQLRequestEditor as DelegateGraphQLRequestEditor
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState

@Composable
fun GraphQLRequestEditor(
    tab: RequestTabState,
    state: AppState,
    onSend: () -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
    onCancel: () -> Unit = {},
) {
    DelegateGraphQLRequestEditor(
        tab = tab,
        state = state,
        onSend = onSend,
        onSave = onSave,
        modifier = modifier,
        onCancel = onCancel,
    )
}
