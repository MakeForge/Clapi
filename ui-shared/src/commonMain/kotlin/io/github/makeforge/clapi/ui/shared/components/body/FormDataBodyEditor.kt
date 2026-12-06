// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.body

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.FormEntryType
import io.github.makeforge.clapi.ui.shared.components.DenseDropdownMenuItem
import io.github.makeforge.clapi.ui.shared.components.VariableAwareTextField
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.generated.resources.Res
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_add
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_close
import io.github.makeforge.clapi.ui.shared.generated.resources.ic_folder_open
import io.github.makeforge.clapi.ui.shared.platform.PlatformLazyVerticalScrollbar
import io.github.makeforge.clapi.ui.shared.platform.pickBinaryFileForRequest
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.MutableFormDataRow
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import org.jetbrains.compose.resources.painterResource

private val TOGGLE_WIDTH = 22.dp
private val TYPE_WIDTH   = 72.dp
private val REMOVE_WIDTH = 22.dp

@Composable
internal fun FormDataTableEditor(
    rows: List<MutableFormDataRow>,
    onAdd: () -> Unit,
    onRowChange: () -> Unit,
    onRemove: (MutableFormDataRow) -> Unit,
    modifier: Modifier = Modifier,
    state: AppState? = null,
    tab: RequestTabState? = null,
) {
    Column(modifier = modifier) {
        AddRowButton(
            onAdd = onAdd,
            modifier = Modifier
                .padding(bottom = 6.dp)
                .testTag("body-form-add-row"),
        )
        FormDataTableHeader(
            showTypeColumn = true,
            modifier = Modifier.testTag("body-form-table-header"),
        )
        val formListState = rememberLazyListState()
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = formListState,
                modifier = Modifier.fillMaxSize().padding(end = 12.dp).testTag("body-form-table-list"),
            ) {
                items(rows, key = { it.uid }) { row ->
                    FormDataRowItem(
                        row = row,
                        showTypeColumn = true,
                        onRowChange = onRowChange,
                        onRemove = { onRemove(row) },
                        state = state,
                        tab = tab,
                    )
                }
            }
            PlatformLazyVerticalScrollbar(
                listState = formListState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                testTag = "body-form-scrollbar",
            )
        }
    }
}

@Composable
internal fun UrlencodedTableEditor(
    rows: List<MutableFormDataRow>,
    onAdd: () -> Unit,
    onRowChange: () -> Unit,
    onRemove: (MutableFormDataRow) -> Unit,
    modifier: Modifier = Modifier,
    state: AppState? = null,
    tab: RequestTabState? = null,
) {
    Column(modifier = modifier) {
        AddRowButton(
            onAdd = onAdd,
            modifier = Modifier
                .padding(bottom = 6.dp)
                .testTag("body-urlencoded-add-row"),
        )
        FormDataTableHeader(
            showTypeColumn = false,
            modifier = Modifier.testTag("body-urlencoded-table-header"),
        )
        val urlencodedListState = rememberLazyListState()
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = urlencodedListState,
                modifier = Modifier.fillMaxSize().padding(end = 12.dp).testTag("body-urlencoded-table-list"),
            ) {
                items(rows, key = { it.uid }) { row ->
                    FormDataRowItem(
                        row = row,
                        showTypeColumn = false,
                        onRowChange = onRowChange,
                        onRemove = { onRemove(row) },
                        state = state,
                        tab = tab,
                    )
                }
            }
            PlatformLazyVerticalScrollbar(
                listState = urlencodedListState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
                testTag = "body-urlencoded-scrollbar",
            )
        }
    }
}

@Composable
private fun FormDataTableHeader(showTypeColumn: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(ClapiColors.Surface)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(TOGGLE_WIDTH))
        Text(
            text = "Key",
            fontSize = 10.sp,
            color = ClapiColors.OnSurfaceDim,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(2f),
        )
        if (showTypeColumn) {
            Text(
                text = "Type",
                fontSize = 10.sp,
                color = ClapiColors.OnSurfaceDim,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(TYPE_WIDTH),
            )
        }
        Text(
            text = "Value",
            fontSize = 10.sp,
            color = ClapiColors.OnSurfaceDim,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(2f),
        )
        Text(
            text = "Description",
            fontSize = 10.sp,
            color = ClapiColors.OnSurfaceDim,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1.5f),
        )
        Spacer(Modifier.width(REMOVE_WIDTH))
    }
}

@Composable
private fun FormDataRowItem(
    row: MutableFormDataRow,
    showTypeColumn: Boolean,
    onRowChange: () -> Unit,
    onRemove: () -> Unit,
    state: AppState? = null,
    tab: RequestTabState? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(modifier = Modifier.width(TOGGLE_WIDTH), contentAlignment = Alignment.Center) {
            Checkbox(
                checked = row.enabled,
                onCheckedChange = {
                    row.enabled = it
                    onRowChange()
                },
                modifier = Modifier
                    .size(16.dp)
                    .handPointerHover()
                    .testTag("body-table-enabled-${row.uid}"),
            )
        }

        FormCellTextField(
            value = row.key,
            onValueChange = { row.key = it; onRowChange() },
            placeholder = "key",
            modifier = Modifier.weight(2f),
            state = state,
            tab = tab,
        )

        if (showTypeColumn) {
            TypeDropdown(
                type = row.type,
                onTypeChange = { row.type = it; onRowChange() },
                modifier = Modifier.width(TYPE_WIDTH),
            )
        }

        if (showTypeColumn && row.type == FormEntryType.FILE) {
            FilePickerCell(
                fileName = row.value.ifBlank { null },
                onFilePicked = { name, b64 ->
                    row.value = name
                    row.bytesBase64 = b64
                    onRowChange()
                },
                modifier = Modifier.weight(2f),
            )
        } else {
            FormCellTextField(
                value = row.value,
                onValueChange = { row.value = it; onRowChange() },
                placeholder = "value",
                modifier = Modifier.weight(2f),
                state = state,
                tab = tab,
            )
        }

        FormCellTextField(
            value = row.description,
            onValueChange = { row.description = it; onRowChange() },
            placeholder = "description",
            modifier = Modifier.weight(1.5f),
            state = state,
            tab = tab,
        )

        Box(
            modifier = Modifier.width(REMOVE_WIDTH),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_close),
                contentDescription = "Remove row",
                tint = ClapiColors.OnSurfaceDim,
                modifier = Modifier
                    .size(14.dp)
                    .handPointerHover()
                    .clickable { onRemove() },
            )
        }
    }
}

@Composable
private fun FormCellTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    state: AppState? = null,
    tab: RequestTabState? = null,
) {
    if (state != null) {
        VariableAwareTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            textStyle = TextStyle(fontSize = 11.sp, color = ClapiColors.OnSurface),
            singleLine = true,
            state = state,
            tab = tab,
            modifier = modifier
                .clip(RoundedCornerShape(3.dp))
                .background(ClapiColors.SurfaceVariant)
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
    } else {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(fontSize = 11.sp, color = ClapiColors.OnSurface),
            modifier = modifier
                .clip(RoundedCornerShape(3.dp))
                .background(ClapiColors.SurfaceVariant)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(placeholder, fontSize = 11.sp, color = ClapiColors.OnSurfaceDim)
                }
                inner()
            },
        )
    }
}

@Composable
private fun TypeDropdown(
    type: FormEntryType,
    onTypeChange: (FormEntryType) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Text(
            text = type.name.lowercase(),
            fontSize = 11.sp,
            color = ClapiColors.OnSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(3.dp))
                .background(ClapiColors.SurfaceVariant)
                .handPointerHover()
                .clickable { expanded = true }
                .padding(horizontal = 6.dp, vertical = 4.dp),
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            FormEntryType.entries.forEach { t ->
                DenseDropdownMenuItem(
                    text = {
                        Text(
                            text = t.name.lowercase(),
                            fontSize = 11.sp,
                            color = if (t == type) ClapiColors.Primary else ClapiColors.OnSurface,
                        )
                    },
                    onClick = { onTypeChange(t); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun FilePickerCell(
    fileName: String?,
    onFilePicked: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(ClapiColors.SurfaceVariant)
            .handPointerHover()
            .clickable {
                pickBinaryFileForRequest { file ->
                    onFilePicked(file.name, file.base64Content)
                }
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_folder_open),
            contentDescription = "Pick file",
            tint = ClapiColors.OnSurfaceDim,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = fileName ?: "Choose file…",
            fontSize = 11.sp,
            color = if (fileName != null) ClapiColors.OnSurface else ClapiColors.OnSurfaceDim,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AddRowButton(onAdd: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(ClapiColors.Surface)
            .handPointerHover()
            .clickable { onAdd() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_add),
            contentDescription = "Add row",
            tint = ClapiColors.Primary,
            modifier = Modifier.size(14.dp),
        )
        Text(text = "Add row", fontSize = 11.sp, color = ClapiColors.Primary)
    }
}
