package com.jsos.design.phone.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jsos.design.phone.JsosPhoneTheme
import com.jsos.design.phone.components.HudLinkCard
import com.jsos.design.phone.components.StatusTone
import com.jsos.design.phone.components.ToggleCard
import com.jsos.design.phone.sample.Samples
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h1400dp-mdpi")
class PhoneLargeTextTest {
    @get:Rule val compose = createComposeRule()

    private fun checkWidths(labels: List<String>, content: @androidx.compose.runtime.Composable () -> Unit) {
        val width = mutableIntStateOf(320)
        val scale = mutableFloatStateOf(1.5f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, scale.floatValue)) {
                JsosPhoneTheme { Box(Modifier.width(width.intValue.dp).padding(horizontal = 16.dp)) { content() } }
            }
        }
        val errors = mutableListOf<String>()
        for (dp in listOf(320,360)) for (factor in listOf(1.5f,2f)) {
            compose.runOnIdle { width.intValue = dp; scale.floatValue = factor }
            labels.forEach { label ->
                val measured = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText(label, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(measured) }
                val result = measured.single()
                val cuts = (1 until result.lineCount).map { result.getLineStart(it) }.filter { pos ->
                    pos in 1 until label.length && label[pos - 1].isLetterOrDigit() && label[pos].isLetterOrDigit()
                }
                val canFit = result.multiParagraph.maxIntrinsicWidth <= dp - 64
                if (cuts.isNotEmpty() || result.size.width == 0 || (canFit && result.lineCount > 1)) {
                    errors += "$dp dp ×$factor: $label (width=${result.size.width}, lines=${result.lineCount}, cuts=$cuts)"
                }
            }
        }
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }

    @Test fun savedRokidKeyActionsKeepWholeWordsAtLargeFontSizes() {
        checkWidths(listOf("Show","Save keys","Cancel")) {
            HudLinkCard(Samples.hudForm.copy(credentialsSaved = true, editingKeys = true, keysRevealed = false))
        }
    }

    @Test fun voiceHeaderKeepsWholeStatusWordsAtLargeFontSizes() {
        checkWidths(listOf("Brillentaste","ONLINE · HI ROKID")) {
            ToggleCard("Brillentaste","ONLINE · HI ROKID",StatusTone.Ok,actions = {})
        }
    }
}

