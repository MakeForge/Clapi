package io.github.makeforge.clapi.ui.shared.components.requestbar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.components.CopyFormatOption
import io.github.makeforge.clapi.ui.shared.components.DenseDropdownMenuItem
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_content_copy
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import org.jetbrains.compose.resources.painterResource

@Composable
fun CopyFormatButton(
    isLoading: Boolean,
    copyFormats: List<CopyFormatOption>,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (isHovered) ClapiColors.SurfaceHigh else ClapiColors.SurfaceContainer)
                .hoverable(interactionSource)
                .handPointerHover(!isLoading)
                .clickable(enabled = !isLoading) {
                    if (copyFormats.size == 1 && copyFormats.first().available) copyFormats.first().action()
                    else expanded = true
                }
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .testTag("copy-curl-button"),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_content_copy),
                contentDescription = Strings.t("copy_as"),
                tint = ClapiColors.OnSurface,
                modifier = Modifier.size(15.dp),
            )
        }

        if (copyFormats.isNotEmpty()) {
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                copyFormats.forEach { format ->
                    DenseDropdownMenuItem(
                        modifier = Modifier.testTag("copy-format-${format.label.lowercase()}"),
                        text = {
                            Column {
                                Text(format.label, fontSize = 13.sp)
                                format.reason?.let { Text(it, fontSize = 11.sp, color = ClapiColors.OnSurfaceDim) }
                            }
                        },
                        enabled = format.available,
                        onClick = { format.action(); expanded = false },
                    )
                }
            }
        }
    }
}
