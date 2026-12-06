// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.opencollection.OAuth2CredentialsPlacement
import io.github.makeforge.clapi.core.model.opencollection.OAuth2Flow
import io.github.makeforge.clapi.core.network.VariableResolver
import io.github.makeforge.clapi.core.network.oauth2.OAuth2TokenClient
import io.github.makeforge.clapi.core.network.oauth2.OAuth2TokenResponse
import io.github.makeforge.clapi.core.network.oauth2.OAuth2TokenState
import io.github.makeforge.clapi.ui.shared.components.executor.resolveExternalSecretsForTab
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_content_copy
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.copyToClipboard
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.LogLevel
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.AuthState
import io.github.makeforge.clapi.ui.shared.state.tab.HasAuth
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import io.github.makeforge.clapi.ui.shared.theme.CodeFontFamily
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun OAuth2EditorSection(
    auth: AuthState,
    tab: RequestTabState,
    state: AppState,
    tokenClient: OAuth2TokenClient,
    scope: CoroutineScope,
    modifier: Modifier = Modifier,
    onDirty: () -> Unit,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Flow Selector
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(Strings.t("oauth2_grant_type"), style = MaterialTheme.typography.labelSmall, color = ClapiColors.OnSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    OAuth2Flow.CLIENT_CREDENTIALS to Strings.t("oauth2_client_credentials"),
                    OAuth2Flow.RESOURCE_OWNER_PASSWORD_CREDENTIALS to Strings.t("oauth2_password"),
                ).forEach { (flow, label) ->
                    val selected = auth.oauth2Flow == flow
                    Text(
                        text = label,
                        color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (selected) ClapiColors.SelectedItem else Color.Transparent)
                            .handPointerHover()
                            .clickable {
                                if (auth.oauth2Flow != flow) {
                                    auth.oauth2Flow = flow
                                    onDirty()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("oauth2-flow-${flow.value}"),
                    )
                }
            }
        }

        // Access Token URL
        LabeledTextField(
            label = Strings.t("oauth2_access_token_url"),
            value = auth.oauth2AccessTokenUrl,
            state = state,
            tab = tab,
            testTag = "oauth2-access-token-url",
        ) {
            auth.oauth2AccessTokenUrl = it
            onDirty()
        }

        // Scope
        LabeledTextField(
            label = Strings.t("oauth2_scope"),
            value = auth.oauth2Scope,
            state = state,
            tab = tab,
            testTag = "oauth2-scope",
        ) {
            auth.oauth2Scope = it
            onDirty()
        }

        // Client ID
        LabeledTextField(
            label = Strings.t("oauth2_client_id"),
            value = auth.oauth2ClientId,
            state = state,
            tab = tab,
            testTag = "oauth2-client-id",
        ) {
            auth.oauth2ClientId = it
            onDirty()
        }

        // Client Secret
        PasswordLabeledTextField(
            label = Strings.t("oauth2_client_secret"),
            value = auth.oauth2ClientSecret,
            state = state,
            testTag = "oauth2-client-secret-field",
        ) {
            auth.oauth2ClientSecret = it
            onDirty()
        }

        // Credentials Placement
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.t("oauth2_credentials_placement"), style = MaterialTheme.typography.labelSmall, color = ClapiColors.OnSurfaceVariant)
            listOf(
                OAuth2CredentialsPlacement.BASIC_AUTH_HEADER to Strings.t("oauth2_basic_auth_header"),
                OAuth2CredentialsPlacement.BODY to Strings.t("oauth2_request_body"),
            ).forEach { (placement, label) ->
                val selected = auth.oauth2CredentialsPlacement == placement
                Text(
                    text = label,
                    color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                    fontSize = 12.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (selected) ClapiColors.SelectedItem else Color.Transparent)
                        .handPointerHover()
                        .clickable {
                            if (auth.oauth2CredentialsPlacement != placement) {
                                auth.oauth2CredentialsPlacement = placement
                                onDirty()
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("oauth2-placement-${placement.value}"),
                )
            }
        }

        // Resource Owner fields (Password flow only)
        if (auth.oauth2Flow == OAuth2Flow.RESOURCE_OWNER_PASSWORD_CREDENTIALS) {
            LabeledTextField(
                label = Strings.t("oauth2_username"),
                value = auth.oauth2Username,
                state = state,
                tab = tab,
                testTag = "oauth2-username",
            ) {
                auth.oauth2Username = it
                onDirty()
            }
            PasswordLabeledTextField(
                label = Strings.t("oauth2_password_field"),
                value = auth.oauth2Password,
                state = state,
                testTag = "oauth2-password-field",
            ) {
                auth.oauth2Password = it
                onDirty()
            }
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), color = ClapiColors.Border)

        // Token Inspection & Testing Section
        OAuth2TokenInspectionSection(
            auth = auth,
            tab = tab,
            state = state,
            tokenClient = tokenClient,
            scope = scope,
        )
    }
}

@Composable
private fun OAuth2TokenInspectionSection(
    auth: AuthState,
    tab: RequestTabState,
    state: AppState,
    tokenClient: OAuth2TokenClient,
    scope: CoroutineScope,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = {
                    fetchOAuth2TokensForAuth(
                        scope = scope,
                        auth = auth,
                        tab = tab,
                        state = state,
                        client = tokenClient,
                    )
                },
                enabled = !auth.oauth2IsFetching,
                colors = ButtonDefaults.buttonColors(containerColor = ClapiColors.Primary),
                modifier = Modifier.handPointerHover().testTag("auth-oauth2-fetch-tokens-button"),
            ) {
                if (auth.oauth2IsFetching) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = ClapiColors.OnPrimary,
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = " " + Strings.t("oauth2_fetching_tokens"),
                        fontSize = 12.sp,
                        color = ClapiColors.OnPrimary,
                    )
                } else {
                    Text(
                        text = Strings.t("oauth2_fetch_tokens"),
                        fontSize = 12.sp,
                        color = ClapiColors.OnPrimary,
                    )
                }
            }

            // Expiration status
            if (auth.oauth2AccessToken.isNotBlank()) {
                val tokenState = OAuth2TokenState(
                    accessToken = auth.oauth2AccessToken,
                    expiresAtEpochMs = auth.oauth2ExpiresAtEpochMs,
                )
                val isValid = tokenState.isValid()
                val statusText = if (isValid) Strings.t("oauth2_token_status_active") else Strings.t("oauth2_token_status_expired")
                val statusColor = if (isValid) ClapiColors.StatusSuccess else ClapiColors.StatusClientError
                Text(
                    text = "● $statusText",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    modifier = Modifier.testTag("auth-oauth2-status"),
                )
            } else {
                Text(
                    text = Strings.t("oauth2_token_status_none"),
                    fontSize = 12.sp,
                    color = ClapiColors.OnSurfaceDim,
                    modifier = Modifier.testTag("auth-oauth2-status"),
                )
            }
        }

        // Error message if fetch failed
        if (auth.oauth2FetchError != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(ClapiColors.Error.copy(alpha = 0.15f))
                    .border(1.dp, ClapiColors.Error.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                    .padding(8.dp)
                    .testTag("auth-oauth2-error-banner"),
            ) {
                SelectionContainer {
                    Text(
                        text = auth.oauth2FetchError ?: "",
                        color = ClapiColors.Error,
                        fontSize = 12.sp,
                    )
                }
            }
        }

        // Copyable Access Token
        if (auth.oauth2AccessToken.isNotBlank()) {
            CopyableTokenField(
                label = Strings.t("oauth2_access_token"),
                token = auth.oauth2AccessToken,
                testTag = "auth-oauth2-access-token",
                copyTestTag = "auth-oauth2-copy-access-token",
            )
        }

        // Copyable Refresh Token
        if (auth.oauth2RefreshToken.isNotBlank()) {
            CopyableTokenField(
                label = Strings.t("oauth2_refresh_token"),
                token = auth.oauth2RefreshToken,
                testTag = "auth-oauth2-refresh-token",
                copyTestTag = "auth-oauth2-copy-refresh-token",
            )
        }

        // Copyable ID Token
        if (auth.oauth2IdToken.isNotBlank()) {
            CopyableTokenField(
                label = Strings.t("oauth2_id_token"),
                token = auth.oauth2IdToken,
                testTag = "auth-oauth2-id-token",
                copyTestTag = "auth-oauth2-copy-id-token",
            )
        }
    }
}

@Composable
fun CopyableTokenField(
    label: String,
    token: String,
    testTag: String,
    copyTestTag: String,
    modifier: Modifier = Modifier,
) {
    var copied by remember { mutableStateOf(false) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = ClapiColors.OnSurfaceVariant)
            if (copied) {
                Text(
                    text = Strings.t("oauth2_token_copied"),
                    fontSize = 11.sp,
                    color = ClapiColors.StatusSuccess,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .background(ClapiColors.SurfaceContainer)
                .border(1.dp, ClapiColors.Border, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = token,
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                textStyle = TextStyle(color = ClapiColors.OnSurface, fontSize = 12.sp, fontFamily = CodeFontFamily),
                cursorBrush = SolidColor(ClapiColors.Primary),
                modifier = Modifier
                    .weight(1f)
                    .testTag(testTag),
            )
            IconButton(
                onClick = {
                    if (token.isNotBlank()) {
                        copyToClipboard(token)
                        copied = true
                    }
                },
                modifier = Modifier.size(32.dp).handPointerHover().testTag(copyTestTag),
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_content_copy),
                    contentDescription = "Copy token",
                    tint = ClapiColors.OnSurfaceDim,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

fun fetchOAuth2TokensForTab(
    scope: CoroutineScope,
    tab: RequestTabState,
    state: AppState,
    client: OAuth2TokenClient,
    onComplete: (() -> Unit)? = null,
) {
    val auth = (tab.payload as? HasAuth)?.auth ?: return
    fetchOAuth2TokensForAuth(scope, auth, tab, state, client, onComplete)
}

fun fetchOAuth2TokensForAuth(
    scope: CoroutineScope,
    auth: AuthState,
    tab: RequestTabState,
    state: AppState,
    client: OAuth2TokenClient,
    onComplete: (() -> Unit)? = null,
) {
    if (auth.oauth2IsFetching) return
    auth.oauth2IsFetching = true
    auth.oauth2FetchError = null

    scope.launch {
        try {
            val textsToScan = listOf(
                auth.oauth2ClientId,
                auth.oauth2ClientSecret,
                auth.oauth2Username,
                auth.oauth2Password,
                auth.oauth2AccessTokenUrl,
                auth.oauth2RefreshTokenUrl,
                auth.oauth2Scope,
            )
            val resolvedSecrets = resolveExternalSecretsForTab(state, tab, textsToScan) ?: emptyMap()
            val variableLayers = if (resolvedSecrets.isNotEmpty()) {
                listOf(resolvedSecrets) + state.activeVariableLayers(tab)
            } else {
                state.activeVariableLayers(tab)
            }

            val resolvedTokenUrl = VariableResolver.resolve(auth.oauth2AccessTokenUrl, variableLayers)
            val resolvedClientId = VariableResolver.resolve(auth.oauth2ClientId, variableLayers)
            val resolvedClientSecret = VariableResolver.resolve(auth.oauth2ClientSecret, variableLayers)
            val resolvedScope = VariableResolver.resolve(auth.oauth2Scope, variableLayers).ifBlank { null }

            val result: Result<OAuth2TokenResponse> = when (auth.oauth2Flow) {
                OAuth2Flow.CLIENT_CREDENTIALS -> {
                    client.fetchClientCredentialsToken(
                        tokenUrl = resolvedTokenUrl,
                        clientId = resolvedClientId,
                        clientSecret = resolvedClientSecret,
                        placement = auth.oauth2CredentialsPlacement,
                        scope = resolvedScope,
                    )
                }
                OAuth2Flow.RESOURCE_OWNER_PASSWORD_CREDENTIALS -> {
                    val resolvedUsername = VariableResolver.resolve(auth.oauth2Username, variableLayers)
                    val resolvedPassword = VariableResolver.resolve(auth.oauth2Password, variableLayers)
                    client.fetchPasswordToken(
                        tokenUrl = resolvedTokenUrl,
                        clientId = resolvedClientId,
                        clientSecret = resolvedClientSecret,
                        placement = auth.oauth2CredentialsPlacement,
                        username = resolvedUsername,
                        password = resolvedPassword,
                        scope = resolvedScope,
                    )
                }
                else -> {
                    Result.failure(IllegalArgumentException("Unsupported OAuth2 flow: ${auth.oauth2Flow.value}"))
                }
            }

            result.fold(
                onSuccess = { resp ->
                    auth.oauth2AccessToken = resp.accessToken
                    auth.oauth2RefreshToken = resp.refreshToken.orEmpty()
                    auth.oauth2IdToken = resp.idToken.orEmpty()
                    val tokenState = OAuth2TokenState.fromResponse(resp)
                    auth.oauth2ExpiresAtEpochMs = tokenState.expiresAtEpochMs
                    auth.oauth2FetchError = null
                    state.log("OAuth2 tokens fetched successfully for '${tab.name}'")
                },
                onFailure = { err ->
                    val msg = err.message ?: "Failed to fetch OAuth2 tokens"
                    auth.oauth2FetchError = msg
                    state.log("OAuth2 token fetch failed: $msg", LogLevel.ERROR)
                }
            )
        } catch (t: Throwable) {
            val msg = t.message ?: "Unexpected error fetching OAuth2 tokens"
            auth.oauth2FetchError = msg
            state.log("OAuth2 token fetch exception: $msg", LogLevel.ERROR)
        } finally {
            auth.oauth2IsFetching = false
            onComplete?.invoke()
        }
    }
}
