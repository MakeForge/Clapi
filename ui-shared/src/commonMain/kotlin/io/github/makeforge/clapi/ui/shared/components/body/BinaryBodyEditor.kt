// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.body

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.platform.pickBinaryFileForRequest
import io.github.makeforge.clapi.ui.shared.state.tab.HttpBodyState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

private const val BINARY_ATTACHMENT_PREFIX = "clapi-binary:"

@Composable
internal fun BinaryBodyEditor(
    body: HttpBodyState,
    onDirty: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val attachedName = attachedBinaryFileName(body.bodyContent)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = Strings.t("body_attach_file"),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = ClapiColors.Primary,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(ClapiColors.SelectedItem)
                .handPointerHover()
                .clickable {
                    pickBinaryFileForRequest { file ->
                        body.bodyContent = encodeBinaryAttachment(file.name, file.base64Content)
                        onDirty()
                    }
                }
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
        Text(
            text = attachedName?.let { Strings.t("body_attached_prefix") + " $it" } ?: Strings.t("body_no_file_attached"),
            color = ClapiColors.OnSurfaceDim,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun encodeBinaryAttachment(fileName: String, base64Content: String): String =
    "$BINARY_ATTACHMENT_PREFIX$fileName\n$base64Content"

private fun attachedBinaryFileName(content: String): String? {
    if (!content.startsWith(BINARY_ATTACHMENT_PREFIX)) return null
    val firstNewLine = content.indexOf('\n')
    if (firstNewLine <= BINARY_ATTACHMENT_PREFIX.length) return null
    return content.substring(BINARY_ATTACHMENT_PREFIX.length, firstNewLine)
}
