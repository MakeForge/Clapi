// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.core.network.oauth2.KtorOAuth2TokenClient
import io.github.makeforge.clapi.core.network.oauth2.OAuth2TokenClient
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.PlatformColumnVerticalScrollbar
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.AuthState
import io.github.makeforge.clapi.ui.shared.state.tab.HasAuth
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

/**
 * Editor panel for request/folder/collection authentication bound directly to [AuthState].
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
    val coroutineScope = rememberCoroutineScope()
    val hasFolderAncestor = !tab.isCollectionTab &&
        (tab.folderPath.isNotEmpty() || tab.collectionId != null || state.getAncestorFolders(tab).isNotEmpty())
    val selectableAuthTypes = AuthType.entries.filterNot {
        !hasFolderAncestor && it == AuthType.INHERIT
    }

    val scrollState = rememberScrollState()

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(end = 16.dp, start = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Auth-type selector
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                selectableAuthTypes.forEach { at ->
                    val selected = at == auth.authType
                    Text(
                        text = at.name.replace('_', ' '),
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (selected) ClapiColors.SelectedItem else Color.Transparent)
                            .handPointerHover()
                            .clickable {
                                if (at != auth.authType) {
                                    auth.authType = at
                                    onDirty()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("auth-chip-${at.name.lowercase()}"),
                    )
                }
            }

            // Type-specific fields
            when (auth.authType) {
                AuthType.NONE -> {
                    Text(Strings.t("no_authentication"), color = ClapiColors.OnSurfaceDim, style = MaterialTheme.typography.bodySmall)
                }
                AuthType.BASIC -> {
                    LabeledTextField(Strings.t("username"), auth.username, state = state, tab = tab) { auth.username = it; onDirty() }
                    PasswordLabeledTextField(Strings.t("password"), auth.password, state = state, testTag = "auth-password-field") { auth.password = it; onDirty() }
                }
                AuthType.BEARER, AuthType.JWT -> {
                    LabeledTextField(Strings.t("token"), auth.token, state = state, tab = tab) { auth.token = it; onDirty() }
                }
                AuthType.API_KEY -> {
                    LabeledTextField(Strings.t("key_upper"), auth.apiKey, state = state, tab = tab) { auth.apiKey = it; onDirty() }
                    LabeledTextField(Strings.value, auth.apiValue, state = state, tab = tab) { auth.apiValue = it; onDirty() }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(Strings.t("auth_add_to"), style = MaterialTheme.typography.labelSmall, color = ClapiColors.OnSurfaceVariant)
                        listOf("header" to Strings.t("auth_placement_header"), "query" to Strings.t("auth_placement_query")).forEach { (placement, label) ->
                            val selected = auth.apiPlacement == placement
                            Text(
                                label,
                                color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (selected) ClapiColors.SelectedItem else Color.Transparent)
                                    .handPointerHover()
                                    .clickable { auth.apiPlacement = placement; onDirty() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .testTag("api-key-placement-$placement"),
                            )
                        }
                    }
                }
                AuthType.OAUTH2 -> {
                    OAuth2EditorSection(
                        auth = auth,
                        tab = tab,
                        state = state,
                        tokenClient = tokenClient,
                        scope = coroutineScope,
                        onDirty = onDirty,
                    )
                }
                AuthType.INHERIT -> {
                    AuthInheritPanel(tab = tab, state = state)
                }
            }
        }
        PlatformColumnVerticalScrollbar(
            scrollState = scrollState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            testTag = "auth-editor-scrollbar",
        )
    }
}

/**
 * Convenience overload that extracts [AuthState] from a [RequestTabState] whose payload implements [HasAuth].
 */
@Composable
fun AuthEditor(
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
    tokenClient: OAuth2TokenClient = remember { KtorOAuth2TokenClient() },
    onDirty: () -> Unit,
) {
    val auth = (tab.payload as? HasAuth)?.auth ?: return
    AuthEditor(
        auth = auth,
        tab = tab,
        state = state,
        modifier = modifier,
        tokenClient = tokenClient,
        onDirty = onDirty,
    )
}
