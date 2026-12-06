// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.makeforge.clapi.core.model.AuthType
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

@Composable
internal fun AuthInheritPanel(
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
) {
    val resolved = state.resolveInheritedAuth(tab)
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(ClapiColors.SurfaceContainer)
            .border(1.dp, ClapiColors.Border, RoundedCornerShape(6.dp))
            .padding(12.dp)
            .testTag("auth-inherit-panel"),
    ) {
        val isCollectionSource = state.collections.any { it.name == resolved?.folderName && it.isCollection }
        val sourceLabel = if (isCollectionSource) "collection" else "folder"
        if (resolved == null || resolved.authType == AuthType.NONE) {
            Text(
                text = if (resolved?.folderName?.isNotBlank() == true) "Inheriting from $sourceLabel '${resolved.folderName}'" else "Inheriting from $sourceLabel",
                style = MaterialTheme.typography.titleSmall,
                color = ClapiColors.Primary,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${sourceLabel.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }} has no authentication configured",
                style = MaterialTheme.typography.bodySmall,
                color = ClapiColors.OnSurfaceDim,
            )
        } else {
            Text(
                text = "Inheriting from $sourceLabel '${resolved.folderName}' (${resolved.authType.name.replace('_', ' ')})",
                style = MaterialTheme.typography.titleSmall,
                color = ClapiColors.Primary,
                fontWeight = FontWeight.SemiBold,
            )
            when (resolved.authType) {
                AuthType.BASIC -> {
                    Text("Username: ${resolved.username ?: ""}", style = MaterialTheme.typography.bodySmall, color = ClapiColors.OnSurface)
                    Text("Password: ••••••••", style = MaterialTheme.typography.bodySmall, color = ClapiColors.OnSurface)
                }
                AuthType.BEARER, AuthType.JWT -> {
                    Text("Token: ${resolved.token ?: ""}", style = MaterialTheme.typography.bodySmall, color = ClapiColors.OnSurface)
                }
                AuthType.API_KEY -> {
                    Text("Key: ${resolved.apiKey ?: ""}", style = MaterialTheme.typography.bodySmall, color = ClapiColors.OnSurface)
                    Text("Value: ${resolved.apiValue ?: ""}", style = MaterialTheme.typography.bodySmall, color = ClapiColors.OnSurface)
                    Text("Placement: ${resolved.apiPlacement ?: "header"}", style = MaterialTheme.typography.bodySmall, color = ClapiColors.OnSurface)
                }
                AuthType.OAUTH2 -> {
                    Text("Flow: ${resolved.oauth2Flow.value}", style = MaterialTheme.typography.bodySmall, color = ClapiColors.OnSurface)
                    if (!resolved.oauth2AccessTokenUrl.isNullOrBlank()) {
                        Text("Token URL: ${resolved.oauth2AccessTokenUrl}", style = MaterialTheme.typography.bodySmall, color = ClapiColors.OnSurface)
                    }
                    if (!resolved.oauth2ClientId.isNullOrBlank()) {
                        Text("Client ID: ${resolved.oauth2ClientId}", style = MaterialTheme.typography.bodySmall, color = ClapiColors.OnSurface)
                    }
                }
                else -> Unit
            }
        }
    }
}
