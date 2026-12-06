package io.github.makeforge.clapi.ui.shared.components.sidebar

import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset

/**
 * Computes the [DpOffset] for a Material 3 [androidx.compose.material3.DropdownMenu] so its
 * top-left corner aligns with the mouse pointer position from a right-click [event].
 *
 * `DropdownMenu` anchors at `(anchor.left, anchor.bottom)`. Converting the pointer coordinates
 * from [sourceCoordinates] (where `.onPointerEvent` ran) into [anchorCoordinates] (the menu's
 * parent `Box`) and subtracting the anchor height places the menu directly under the cursor.
 */
internal fun computeContextMenuOffset(
    event: PointerEvent,
    sourceCoordinates: LayoutCoordinates?,
    anchorCoordinates: LayoutCoordinates?,
    density: Density,
): DpOffset {
    val localPos = event.changes.firstOrNull()?.position ?: return DpOffset.Zero
    val pointerInAnchor = if (
        sourceCoordinates != null &&
        anchorCoordinates != null &&
        sourceCoordinates.isAttached &&
        anchorCoordinates.isAttached
    ) {
        anchorCoordinates.localPositionOf(sourceCoordinates, localPos)
    } else {
        localPos
    }
    val anchorHeightPx = anchorCoordinates?.takeIf { it.isAttached }?.size?.height ?: 0
    return with(density) {
        DpOffset(
            x = pointerInAnchor.x.toDp(),
            y = (pointerInAnchor.y - anchorHeightPx).toDp(),
        )
    }
}
