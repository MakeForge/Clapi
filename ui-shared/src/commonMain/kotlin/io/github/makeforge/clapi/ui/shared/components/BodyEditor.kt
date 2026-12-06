// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.HttpBodyState

/**
 * Forwarding adapters for the modularized HTTP Body editor under `components/body/`.
 */
internal typealias BodyCategory = io.github.makeforge.clapi.ui.shared.components.body.BodyCategory

internal val CATEGORY_CHIPS: List<BodyCategory>
    get() = io.github.makeforge.clapi.ui.shared.components.body.CATEGORY_CHIPS

internal fun shouldPauseValidation(contentLength: Int): Boolean =
    io.github.makeforge.clapi.ui.shared.components.body.shouldPauseValidation(contentLength)

@kotlinx.serialization.ExperimentalSerializationApi
@Composable
fun BodyEditor(
    body: HttpBodyState,
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
    onBodyTypeChanged: () -> Unit = {},
    onDirty: () -> Unit,
) {
    io.github.makeforge.clapi.ui.shared.components.body.BodyEditor(
        body = body,
        tab = tab,
        state = state,
        modifier = modifier,
        onBodyTypeChanged = onBodyTypeChanged,
        onDirty = onDirty,
    )
}

@kotlinx.serialization.ExperimentalSerializationApi
@Composable
fun BodyEditor(
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
    onDirty: () -> Unit,
) {
    io.github.makeforge.clapi.ui.shared.components.body.BodyEditor(
        tab = tab,
        state = state,
        modifier = modifier,
        onDirty = onDirty,
    )
}
