// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.makeforge.clapi.core.network.oauth2.KtorOAuth2TokenClient
import io.github.makeforge.clapi.core.network.oauth2.OAuth2TokenClient
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.AuthState
import kotlinx.coroutines.CoroutineScope

/**
 * Forwarding adapters for the modularized Auth editor under `components/auth/`.
 */
@Composable
fun AuthEditor(
    auth: AuthState,
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
    tokenClient: OAuth2TokenClient = remember { KtorOAuth2TokenClient() },
    onDirty: () -> Unit,
) {
    io.github.makeforge.clapi.ui.shared.components.auth.AuthEditor(
        auth = auth,
        tab = tab,
        state = state,
        modifier = modifier,
        tokenClient = tokenClient,
        onDirty = onDirty,
    )
}

@Composable
fun AuthEditor(
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
    onDirty: () -> Unit,
) {
    io.github.makeforge.clapi.ui.shared.components.auth.AuthEditor(
        tab = tab,
        state = state,
        modifier = modifier,
        onDirty = onDirty,
    )
}

@Composable
fun AuthEditor(
    tab: RequestTabState,
    state: AppState,
    tokenClient: OAuth2TokenClient,
    modifier: Modifier = Modifier,
    onDirty: () -> Unit,
) {
    io.github.makeforge.clapi.ui.shared.components.auth.AuthEditor(
        tab = tab,
        state = state,
        modifier = modifier,
        tokenClient = tokenClient,
        onDirty = onDirty,
    )
}

@Composable
fun CopyableTokenField(
    label: String,
    token: String,
    testTag: String,
    copyTestTag: String,
    modifier: Modifier = Modifier,
) {
    io.github.makeforge.clapi.ui.shared.components.auth.CopyableTokenField(
        label = label,
        token = token,
        testTag = testTag,
        copyTestTag = copyTestTag,
        modifier = modifier,
    )
}

fun fetchOAuth2TokensForTab(
    scope: CoroutineScope,
    tab: RequestTabState,
    state: AppState,
    client: OAuth2TokenClient,
    onComplete: (() -> Unit)? = null,
) {
    io.github.makeforge.clapi.ui.shared.components.auth.fetchOAuth2TokensForTab(
        scope = scope,
        tab = tab,
        state = state,
        client = client,
        onComplete = onComplete,
    )
}

@Composable
fun LabeledTextField(
    label: String,
    value: String,
    state: AppState,
    tab: RequestTabState? = state.activeTab,
    testTag: String? = null,
    onValueChange: (String) -> Unit,
) {
    io.github.makeforge.clapi.ui.shared.components.auth.LabeledTextField(
        label = label,
        value = value,
        state = state,
        tab = tab,
        testTag = testTag,
        onValueChange = onValueChange,
    )
}

@Composable
fun PasswordLabeledTextField(
    label: String,
    value: String,
    state: AppState,
    testTag: String = "auth-password-field",
    onValueChange: (String) -> Unit,
) {
    io.github.makeforge.clapi.ui.shared.components.auth.PasswordLabeledTextField(
        label = label,
        value = value,
        state = state,
        testTag = testTag,
        onValueChange = onValueChange,
    )
}
