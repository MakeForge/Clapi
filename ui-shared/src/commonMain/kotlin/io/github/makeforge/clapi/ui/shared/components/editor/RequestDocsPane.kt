package io.github.makeforge.clapi.ui.shared.components.editor

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.components.CodeEditor
import io.github.makeforge.clapi.ui.shared.components.SyntaxLanguage
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.serialization.ExperimentalSerializationApi

/**
 * Unified Markdown documentation editor reused across GraphQL, WebSocket, and RabbitMQ requests.
 */
@OptIn(ExperimentalSerializationApi::class)
@Composable
fun RequestDocsPane(
    docs: String,
    onDocsChange: (String) -> Unit,
    placeholder: String,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize().padding(8.dp)) {
        Text(
            text = Strings.t("request_documentation_markdown"),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = ClapiColors.OnSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .border(1.dp, ClapiColors.Border, RoundedCornerShape(4.dp)),
        ) {
            CodeEditor(
                text = docs,
                onTextChange = onDocsChange,
                language = SyntaxLanguage.PLAIN,
                modifier = Modifier.fillMaxSize(),
                placeholder = placeholder,
                testTagPrefix = testTagPrefix,
            )
        }
    }
}
