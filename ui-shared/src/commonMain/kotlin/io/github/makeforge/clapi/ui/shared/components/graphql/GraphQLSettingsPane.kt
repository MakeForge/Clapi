package io.github.makeforge.clapi.ui.shared.components.graphql

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import io.github.makeforge.clapi.ui.shared.components.editor.LabeledCodeField
import io.github.makeforge.clapi.ui.shared.platform.PlatformColumnVerticalScrollbar
import io.github.makeforge.clapi.ui.shared.state.tab.GraphQlTabPayload
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

@Composable
fun GraphQLSettingsPane(
    gql: GraphQlTabPayload,
    markDirty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(start = 16.dp, top = 16.dp, bottom = 16.dp, end = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "GraphQL Execution Settings",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = ClapiColors.OnSurface,
            )

            LabeledCodeField(
                label = "Timeout (ms or 'inherit')",
                value = gql.timeout ?: "inherit",
                onValueChange = { gql.timeout = it; markDirty() },
                modifier = Modifier.fillMaxWidth(0.5f),
                fieldTestTag = "graphql-settings-timeout",
            )
            LabeledCodeField(
                label = "Encode URL ('inherit', 'true', 'false')",
                value = gql.encodeUrl ?: "inherit",
                onValueChange = { gql.encodeUrl = it; markDirty() },
                modifier = Modifier.fillMaxWidth(0.5f),
                fieldTestTag = "graphql-settings-encode-url",
            )
            LabeledCodeField(
                label = "Follow Redirects ('inherit', 'true', 'false')",
                value = gql.followRedirects ?: "inherit",
                onValueChange = { gql.followRedirects = it; markDirty() },
                modifier = Modifier.fillMaxWidth(0.5f),
                fieldTestTag = "graphql-settings-follow-redirects",
            )
            LabeledCodeField(
                label = "Forward Authorization Header on Redirect ('inherit', 'true', 'false')",
                value = gql.forwardAuthHeader ?: "inherit",
                onValueChange = { gql.forwardAuthHeader = it; markDirty() },
                modifier = Modifier.fillMaxWidth(0.5f),
                fieldTestTag = "graphql-settings-forward-auth",
            )
            LabeledCodeField(
                label = "Max Redirects (integer or 'inherit')",
                value = gql.maxRedirects ?: "inherit",
                onValueChange = { gql.maxRedirects = it; markDirty() },
                modifier = Modifier.fillMaxWidth(0.5f),
                fieldTestTag = "graphql-settings-max-redirects",
            )
        }
        PlatformColumnVerticalScrollbar(
            scrollState = scrollState,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            testTag = "graphql-settings-scrollbar",
        )
    }
}
