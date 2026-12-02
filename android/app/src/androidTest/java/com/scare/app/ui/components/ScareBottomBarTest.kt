package com.scare.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.ui.my.LocalProfilePhoto
import com.scare.app.ui.theme.ScareTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ScareBottomBarTest {
    @get:Rule val compose = createComposeRule()
    private val labels = listOf("홈", "운동", "기록", "AI 코치", "마이")
    private val tabs = ScareBottomTab.entries.filter { it != ScareBottomTab.Management }
    private val tabRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    @Test fun myTabShowsOnlyTheCurrentProfilePhotoAndKeepsItsLabel() {
        val picture = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).asImageBitmap()
        val photo = mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(picture)
        val icon = compose.onNodeWithTag("my_tab_profile_photo", useUnmergedTree = true)
        compose.setContent {
            ScareTheme {
                CompositionLocalProvider(LocalProfilePhoto provides photo.value) {
                    ScareBottomBar(ScareBottomTab.Home, {}, enabledTabs = setOf(ScareBottomTab.My))
                }
            }
        }
        icon.assertIsDisplayed()
        compose.onNodeWithText("마이").assertIsDisplayed().assertIsEnabled()
        compose.runOnIdle { photo.value = null }
        icon.assertDoesNotExist()
        compose.onNodeWithText("마이").assertIsDisplayed().assertIsEnabled()
    }

    @Test fun fiveTabsHaveFinalOrderAndOnlyImplementedTabsEmitOneCallbackPerClick() {
        val calls = mutableListOf<ScareBottomTab>()
        compose.setContent { ScareTheme {
            ScareBottomBar(ScareBottomTab.Home, { calls.add(it) },
                enabledTabs = setOf(ScareBottomTab.Home, ScareBottomTab.Exercise, ScareBottomTab.My),
                windowInsets = WindowInsets(0, 0, 0, 0))
        } }
        compose.onAllNodes(tabRole).assertCountEquals(5)
        val bounds = labels.map { compose.onNodeWithText(it).assertIsDisplayed().assert(tabRole).fetchSemanticsNode().boundsInRoot }
        bounds.zipWithNext().forEach { (left, right) -> assertTrue(left.right <= right.left + 1f) }
        listOf("기록", "AI 코치").forEach {
            compose.onNodeWithText(it).assertIsNotEnabled().performTouchInput { click() }
        }
        listOf("홈", "운동", "마이").forEachIndexed { index, label ->
            compose.onNodeWithText(label).assertIsEnabled().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
            compose.runOnIdle { assertEquals(index + 1, calls.size) }
        }
        compose.runOnIdle { assertEquals(listOf(ScareBottomTab.Home, ScareBottomTab.Exercise, ScareBottomTab.My), calls) }
    }
    @Test fun everyVisualSelectionIncludingFutureTabsHasExactlyOneSelectedTab() {
        val selected = mutableStateOf(ScareBottomTab.Home)
        compose.setContent { ScareTheme {
            ScareBottomBar(selected.value, { selected.value = it }, enabledTabs = tabs.toSet(), windowInsets = WindowInsets(0, 0, 0, 0))
        } }
        tabs.forEachIndexed { index, tab ->
            compose.onNodeWithText(labels[index]).performClick().assertIsSelected()
            compose.onAllNodes(isSelected()).assertCountEquals(1)
            compose.runOnIdle { assertEquals(tab, selected.value) }
        }
    }
    @Test fun allFiveTabsAreDisabledWithoutAnEnabledContract() {
        var calls = 0
        compose.setContent { ScareTheme { ScareBottomBar(null, { calls++ }) } }
        labels.forEach { compose.onNodeWithText(it).assertIsNotEnabled().performTouchInput { click() } }
        compose.runOnIdle { assertEquals(0, calls) }
    }
    @Test fun fiveTabsAt320DpAndDoubleFontStayInsideBarWithEqualTouchAreasAndUnclippedAiLabel() {
        compose.setContent { ScareTheme {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                ScareBottomBar(ScareBottomTab.My, {}, Modifier.width(320.dp).testTag("five_tab_bar"),
                    enabledTabs = setOf(ScareBottomTab.Home, ScareBottomTab.Exercise, ScareBottomTab.My),
                    windowInsets = WindowInsets(0, 0, 0, 0))
            }
        } }
        val bar = compose.onNodeWithTag("five_tab_bar").fetchSemanticsNode().boundsInRoot
        val nodes = labels.map { compose.onNodeWithText(it).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot }
        nodes.forEach {
            assertTrue(it.left >= bar.left - 1f && it.right <= bar.right + 1f)
            assertEquals(nodes.first().height, it.height, 1f)
        }
        compose.onNodeWithText("마이").assertIsSelected()
        compose.onNodeWithText("AI 코치").assertIsNotEnabled()
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("AI 코치", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.isNotEmpty()); assertFalse(layouts.single().hasVisualOverflow)
        val aiLayout = layouts.single()
        val aiLines = (0 until aiLayout.lineCount).map {
            aiLayout.layoutInput.text.text.substring(aiLayout.getLineStart(it), aiLayout.getLineEnd(it)).trim()
        }
        assertFalse("Keep the Korean word intact at large font: $aiLines", aiLines.any { it == "치" || it == "AI 코" })
        val bitmap = compose.onNodeWithTag("five_tab_bar").captureToImage().asAndroidBitmap()
        File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "five-tabs-large-font.png")
            .outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }
}
