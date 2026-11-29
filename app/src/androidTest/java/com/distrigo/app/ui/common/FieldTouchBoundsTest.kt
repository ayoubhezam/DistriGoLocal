package com.distrigo.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.distrigo.app.ui.theme.DistriGoTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * [fieldTouchBounds] leaves a field's look alone: a floating label, which sits half above the field's box, is drawn
 * whole, in French and in Arabic (taller lines).
 *
 * The taps themselves are not tested here: Compose's test input does not reach the handwriting zone the way a finger
 * does, so a test tap opens the field with or without the fix. See [fieldTouchBounds] for the check with real taps.
 */
@RunWith(AndroidJUnit4::class)
class FieldTouchBoundsTest {

    @get:Rule val compose = createComposeRule()

    @Test
    fun a_floating_label_is_drawn_whole_in_french() = labelIsDrawnWhole(LayoutDirection.Ltr, "Adresse e-mail")

    @Test
    fun a_floating_label_is_drawn_whole_in_arabic() = labelIsDrawnWhole(LayoutDirection.Rtl, "البريد الإلكتروني")

    private fun labelIsDrawnWhole(direction: LayoutDirection, label: String) {
        compose.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                DistriGoTheme {
                    Column {
                        Labelled(PLAIN, label, Modifier)
                        Labelled(CLIPPED, label, Modifier.fieldTouchBounds())
                    }
                }
            }
        }
        val plain = compose.onNodeWithTag(PLAIN).captureToImage().asAndroidBitmap()
        val clipped = compose.onNodeWithTag(CLIPPED).captureToImage().asAndroidBitmap()
        assertTrue("the field draws differently with fieldTouchBounds", plain.sameAs(clipped))
    }

    /** A field with its label floating (it holds text), and room around it for whatever the label draws above it. */
    @Composable
    private fun Labelled(tag: String, label: String, touchBounds: Modifier) {
        Box(Modifier.testTag(tag).padding(16.dp)) {
            OutlinedTextField(value = "x", onValueChange = {}, label = { Text(label) }, modifier = Modifier.width(260.dp).then(touchBounds))
        }
    }

    private companion object {
        const val PLAIN = "plain"
        const val CLIPPED = "clipped"
    }
}
