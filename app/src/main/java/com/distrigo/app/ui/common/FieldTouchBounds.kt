package com.distrigo.app.ui.common

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Keeps a text field's touches inside the field, so a tap anywhere on it opens it. Every `OutlinedTextField` and
 * `BasicTextField` in the app carries it in its `modifier`; a new one should too.
 *
 * Why: from Android 14, Compose Foundation 1.7.5 gives every enabled text field a zone for stylus handwriting that
 * reaches 40 dp above and below it and 10 dp to each side (`StylusHandwritingElementWithNegativePadding`). The zone is
 * laid out like anything else, so it catches a finger's tap too, and then does nothing with it. The field drawn later
 * is hit first, so the zone of each field blocked the lower part of the field above it, or the end of the one before it
 * in a row. On Connexion, the e-mail field only opened from its label (2026-11-29). A layer clipped to the field leaves
 * the zone nothing outside the field. A stylus still writes inside it.
 *
 * [above] leaves room for a Material `OutlinedTextField`'s floating label, which sits half above the field's box: Material
 * keeps half its own 16 sp line for it, and the app's label lines are taller (1.4 em, 1.5 em in Arabic). A field that
 * draws nothing above itself passes `0.dp`.
 *
 * Checked with real taps (`adb shell input tap`, 2026-11-29, Android 37 emulator) on Connexion, the e-mail field tapped at
 * eight heights while the password field held the focus. Without it, every tap less than 40 dp above the password field
 * (6 of 8) left the focus there; with it, all 8 opened the e-mail field. Compose's own test taps don't show the problem,
 * so after a Compose upgrade, repeat that check before removing this. `FieldTouchBoundsTest` checks that labels still draw
 * whole.
 */
fun Modifier.fieldTouchBounds(above: Dp = FloatingLabelRoom): Modifier {
    val outline = if (above == 0.dp) RectangleShape else RaisedTop(above)
    return graphicsLayer {
        clip = true
        shape = outline
    }
}

/** More than a floating label overflows by, even with a large font, and less than the gap between two fields. */
private val FloatingLabelRoom = 8.dp

/** The field's own rectangle, its top raised by [above]. */
private data class RaisedTop(val above: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rectangle(Rect(0f, -with(density) { above.toPx() }, size.width, size.height))
}
