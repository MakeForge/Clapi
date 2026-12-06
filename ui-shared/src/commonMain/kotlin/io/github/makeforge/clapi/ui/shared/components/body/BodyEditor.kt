// Modified by MakeForge (2026)
package io.github.makeforge.clapi.ui.shared.components.body

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.core.model.BodyType
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.i18n.Strings
import io.github.makeforge.clapi.ui.shared.state.AppState
import io.github.makeforge.clapi.ui.shared.state.MutableFormDataRow
import io.github.makeforge.clapi.ui.shared.state.RequestTabState
import io.github.makeforge.clapi.ui.shared.state.tab.HttpBodyState
import io.github.makeforge.clapi.ui.shared.state.tab.HttpTabPayload
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors

/**
 * Returns true when [contentLength] exceeds the inline-validation threshold (20 MB).
 */
internal fun shouldPauseValidation(contentLength: Int): Boolean = contentLength > 20_000_000

internal enum class BodyCategory { NONE, RAW, FORM, URL_ENCODED, BINARY, GRAPHQL }

private fun BodyType.category(): BodyCategory = when (this) {
    BodyType.NONE                  -> BodyCategory.NONE
    BodyType.JSON,
    BodyType.XML,
    BodyType.HTML,
    BodyType.JAVASCRIPT,
    BodyType.RAW_TEXT              -> BodyCategory.RAW
    BodyType.FORM_DATA             -> BodyCategory.FORM
    BodyType.X_WWW_FORM_URLENCODED -> BodyCategory.URL_ENCODED
    BodyType.BINARY                -> BodyCategory.BINARY
    BodyType.GRAPHQL               -> BodyCategory.GRAPHQL
}

private val RAW_SUBTYPES = listOf(
    BodyType.JSON, BodyType.XML, BodyType.HTML, BodyType.JAVASCRIPT, BodyType.RAW_TEXT
)

private fun BodyType.rawLabel(): String = when (this) {
    BodyType.JSON       -> "JSON"
    BodyType.XML        -> "XML"
    BodyType.HTML       -> "HTML"
    BodyType.JAVASCRIPT -> "JS"
    BodyType.RAW_TEXT   -> "Text"
    else                -> name
}

internal val CATEGORY_CHIPS = listOf(
    BodyCategory.NONE,
    BodyCategory.RAW,
    BodyCategory.FORM,
    BodyCategory.URL_ENCODED,
    BodyCategory.BINARY,
)

private fun BodyCategory.defaultType(): BodyType = when (this) {
    BodyCategory.NONE        -> BodyType.NONE
    BodyCategory.RAW         -> BodyType.JSON
    BodyCategory.FORM        -> BodyType.FORM_DATA
    BodyCategory.URL_ENCODED -> BodyType.X_WWW_FORM_URLENCODED
    BodyCategory.BINARY      -> BodyType.BINARY
    BodyCategory.GRAPHQL     -> BodyType.GRAPHQL
}

private fun BodyCategory.chipLabel(activeType: BodyType, lastRawSubtype: BodyType): String = when (this) {
    BodyCategory.NONE        -> "None"
    BodyCategory.RAW         -> {
        val subtype = if (activeType.category() == BodyCategory.RAW) activeType else lastRawSubtype
        "Raw \u25B8 ${subtype.rawLabel()}"
    }
    BodyCategory.FORM        -> "Form"
    BodyCategory.URL_ENCODED -> "URL Encoded"
    BodyCategory.BINARY      -> "Binary"
    BodyCategory.GRAPHQL     -> "GraphQL"
}

/**
 * Editor panel for the HTTP request body bound directly to [HttpBodyState].
 */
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
    val activeCategory = body.bodyType.category()

    Column(modifier = modifier.fillMaxSize().padding(8.dp)) {
        // ── Category chip row ───────────────────────────────────
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CATEGORY_CHIPS.forEach { cat ->
                val selected = cat == activeCategory
                Text(
                    text = cat.chipLabel(body.bodyType, body.lastRawSubtype),
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (selected) ClapiColors.SelectedItem else Color.Transparent)
                        .handPointerHover()
                        .clickable {
                            if (!selected) {
                                body.bodyType = if (cat == BodyCategory.RAW) body.lastRawSubtype else cat.defaultType()
                                onBodyTypeChanged()
                                onDirty()
                            }
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        // ── Raw sub-type selector ───────────────────────────────
        if (activeCategory == BodyCategory.RAW) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RAW_SUBTYPES.forEach { subType ->
                    val subSelected = subType == body.bodyType
                    Text(
                        text = subType.rawLabel(),
                        fontSize = 10.sp,
                        fontWeight = if (subSelected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (subSelected) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (subSelected) ClapiColors.SelectedItem else Color.Transparent)
                            .border(
                                1.dp,
                                if (subSelected) ClapiColors.Primary.copy(alpha = 0.4f)
                                else ClapiColors.Border,
                                RoundedCornerShape(3.dp),
                            )
                            .handPointerHover()
                            .clickable {
                                if (!subSelected) {
                                    body.bodyType = subType
                                    body.lastRawSubtype = subType
                                    onBodyTypeChanged()
                                    onDirty()
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }

        // ── Content panels ──────────────────────────────────────
        when (activeCategory) {
            BodyCategory.NONE -> NoneBodyPanel()

            BodyCategory.FORM -> {
                FormDataTableEditor(
                    rows = body.formRows,
                    state = state,
                    tab = tab,
                    onAdd = { body.formRows.add(MutableFormDataRow()); onDirty() },
                    onRowChange = { onDirty() },
                    onRemove = { row -> body.formRows.remove(row); onDirty() },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            BodyCategory.URL_ENCODED -> {
                UrlencodedTableEditor(
                    rows = body.urlencodedRows,
                    state = state,
                    tab = tab,
                    onAdd = { body.urlencodedRows.add(MutableFormDataRow()); onDirty() },
                    onRowChange = { onDirty() },
                    onRemove = { row -> body.urlencodedRows.remove(row); onDirty() },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            BodyCategory.BINARY -> {
                BinaryBodyEditor(body = body, onDirty = onDirty, modifier = Modifier.fillMaxWidth())
            }

            else -> {
                RawBodyEditor(
                    body = body,
                    tab = tab,
                    state = state,
                    onDirty = onDirty,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * Convenience overload for HTTP [RequestTabState] tabs.
 */
@kotlinx.serialization.ExperimentalSerializationApi
@Composable
fun BodyEditor(
    tab: RequestTabState,
    state: AppState,
    modifier: Modifier = Modifier,
    onDirty: () -> Unit,
) {
    val http = tab.payload as? HttpTabPayload ?: return
    BodyEditor(
        body = http.body,
        tab = tab,
        state = state,
        modifier = modifier,
        onBodyTypeChanged = { http.syncSystemHeaders() },
        onDirty = onDirty,
    )
}

@Composable
private fun NoneBodyPanel() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = Strings.t("body_none_title"),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = ClapiColors.OnSurfaceDim,
            )
            Text(
                text = Strings.t("body_none_subtitle"),
                fontSize = 11.sp,
                color = ClapiColors.OnSurfaceDim.copy(alpha = 0.6f),
            )
        }
    }
}
