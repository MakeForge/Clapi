package io.github.makeforge.clapi.ui.shared.components.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.makeforge.clapi.ui.shared.components.handPointerHover
import io.github.makeforge.clapi.ui.shared.platform.PlatformHorizontalScrollbar
import io.github.makeforge.clapi.ui.shared.theme.ClapiColors
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/**
 * Descriptor for a single item rendered in [EditorSubTabBar].
 */
data class EditorSubTabItem<T>(
    val id: T,
    val label: String,
    val testTag: String,
    val icon: DrawableResource? = null,
    val badgeCount: Int? = null,
)

/**
 * Unified horizontal desktop sub-tab bar shared across HTTP, Folder, Collection,
 * gRPC, GraphQL, WebSocket, RabbitMQ, and MCP editors.
 *
 * Features standardized 36.dp height, mouse-wheel horizontal scrolling, desktop
 * [PlatformHorizontalScrollbar], auto-scroll into view on selection, hover states,
 * pointer hand cursor, optional icon, and optional item count badge.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun <T> EditorSubTabBar(
    tabs: List<EditorSubTabItem<T>>,
    selectedTab: T,
    onTabSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    barTestTag: String = "editor-tab-bar",
    rowTestTag: String = "editor-tab-row",
    scrollbarTestTag: String = "editor-tabs-scrollbar",
) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val tabBounds = remember { mutableStateMapOf<T, Pair<Int, Int>>() }

    LaunchedEffect(selectedTab) {
        val (tabLeft, tabWidth) = tabBounds[selectedTab] ?: return@LaunchedEffect
        val viewport = scrollState.viewportSize
        if (viewport > 0) {
            val tabRight = tabLeft + tabWidth
            when {
                tabLeft < scrollState.value -> scrollState.animateScrollTo(tabLeft)
                tabRight > scrollState.value + viewport -> scrollState.animateScrollTo(tabRight - viewport)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(ClapiColors.Surface)
            .testTag(barTestTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .onPointerEvent(PointerEventType.Scroll) { event ->
                    val delta = event.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
                    val horizontal = if (delta.x != 0f) delta.x else delta.y
                    if (horizontal != 0f && scrollState.maxValue > 0) {
                        scope.launch { scrollState.scrollBy(horizontal * 48f) }
                    }
                }
                .testTag(rowTestTag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { item ->
                val selected = item.id == selectedTab
                val interactionSource = remember(item.id) { MutableInteractionSource() }
                val isHovered by interactionSource.collectIsHoveredAsState()

                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .onGloballyPositioned { coords ->
                            tabBounds[item.id] = coords.positionInParent().x.toInt() to coords.size.width
                        }
                        .background(if (isHovered && !selected) ClapiColors.HoverOverlay else Color.Transparent)
                        .hoverable(interactionSource)
                        .handPointerHover()
                        .clickable { onTabSelected(item.id) }
                        .testTag(item.testTag),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 12.dp),
                    ) {
                        item.icon?.let { iconRes ->
                            Icon(
                                painter = painterResource(iconRes),
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                            )
                        }
                        Text(
                            text = item.label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceVariant,
                            maxLines = 1,
                        )
                        item.badgeCount?.takeIf { it > 0 }?.let { count ->
                            Text(
                                text = "($count)",
                                fontSize = 10.sp,
                                color = if (selected) ClapiColors.Primary else ClapiColors.OnSurfaceDim,
                                maxLines = 1,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .padding(horizontal = 2.dp),
                            )
                        }
                    }
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(ClapiColors.Primary),
                        )
                    }
                }
            }
        }

        PlatformHorizontalScrollbar(
            scrollState = scrollState,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            testTag = scrollbarTestTag,
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(1.dp)
                .background(ClapiColors.Border),
        )
    }
}
