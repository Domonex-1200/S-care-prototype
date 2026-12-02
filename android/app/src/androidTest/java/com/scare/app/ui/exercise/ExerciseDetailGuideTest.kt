package com.scare.app.ui.exercise

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import com.scare.app.R
import com.scare.app.analysis.common.ExerciseType
import com.scare.app.presentation.navigation.*
import com.scare.app.ui.theme.ScareTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ExerciseDetailGuideTest {
    @get:Rule val compose=createComposeRule()
    private val resources=InstrumentationRegistry.getInstrumentation().targetContext.resources
    private val steps=mapOf(
        ExerciseType.SQUAT to listOf(R.string.exercise_squat_step_one,R.string.exercise_squat_step_two,R.string.exercise_squat_step_three),
        ExerciseType.LUNGE to listOf(R.string.exercise_lunge_step_one,R.string.exercise_lunge_step_two,R.string.exercise_lunge_step_three),
        ExerciseType.PUSH_UP to listOf(R.string.exercise_pushup_step_one,R.string.exercise_pushup_step_two,R.string.exercise_pushup_step_three),
        ExerciseType.PLANK to listOf(R.string.exercise_plank_step_one,R.string.exercise_plank_step_two,R.string.exercise_plank_step_three))
    private val cautions=mapOf(ExerciseType.LUNGE to R.string.exercise_lunge_caution,
        ExerciseType.PUSH_UP to R.string.exercise_pushup_caution,ExerciseType.PLANK to R.string.exercise_plank_caution)
    private fun assertGuide(type:ExerciseType){
        steps.getValue(type).forEachIndexed{i,id->
            compose.onNodeWithTag("exercise_guide_step_${i+1}").performScrollTo().assertIsDisplayed().assertTextEquals(resources.getString(id))
        }
        steps.filterKeys{it!=type}.values.flatten().forEach{
            compose.onNodeWithText(resources.getString(it)).assertDoesNotExist()
        }
        listOf(R.string.exercise_detail_safety_body, exerciseCameraViewsResource(type), exerciseCameraGuideResource(type)).forEach{
            compose.onAllNodesWithText(resources.getString(it)).assertCountEquals(1)
            compose.onNodeWithText(resources.getString(it)).performScrollTo().assertIsDisplayed()
        }
        cautions.forEach{(exercise,id)->
            val node=compose.onNodeWithText(resources.getString(id))
            if(exercise==type)node.performScrollTo().assertIsDisplayed() else node.assertDoesNotExist()
        }
    }
    private fun show(type:ExerciseType){compose.setContent{ScareTheme{ExerciseDetailScreen(type,{},{})}};assertGuide(type)}
    @Test fun squatRetainsExistingThreeStepsAndSharedNotices(){show(ExerciseType.SQUAT)}
    @Test fun lungeShowsOnlyLungeStepsAndCaution(){show(ExerciseType.LUNGE)}
    @Test fun pushUpShowsOnlyPushUpStepsAndCaution(){show(ExerciseType.PUSH_UP)}
    @Test fun plankShowsOnlyPlankStepsAndCaution(){show(ExerciseType.PLANK)}
    private fun noTextOverflow(node:SemanticsNodeInteraction){
        val layouts=mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(layouts)}
        assertTrue(layouts.isNotEmpty());assertTrue(layouts.none{it.hasVisualOverflow})
    }
    @Test fun allGuidesScrollWithoutClippedTextOrOverlappingFooterOnSmallLargeFontScreen(){
        val type=mutableStateOf(ExerciseType.SQUAT);var backs=0;var continues=0
        compose.setContent{ScareTheme{
            val density=LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density,2f)){
                ExerciseDetailScreen(type.value,{backs++},{continues++},Modifier.width(320.dp).height(500.dp))
            }
        }}
        ExerciseType.entries.forEach{exercise->
            compose.runOnIdle{type.value=exercise}
            assertGuide(exercise)
            repeat(3){i->noTextOverflow(compose.onNodeWithTag("exercise_guide_step_${i+1}").performScrollTo())}
            cautions[exercise]?.let{noTextOverflow(compose.onNodeWithText(resources.getString(it)).performScrollTo())}
            val camera=compose.onNodeWithText(resources.getString(exerciseCameraViewsResource(exercise)))
                .performScrollTo().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val cta=compose.onNodeWithTag("exercise_detail_continue").assertIsDisplayed().assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
            assertTrue(camera.bottom<=cta.top)
            compose.onNodeWithTag("exercise_detail_continue").performClick()
            compose.onNodeWithTag("exercise_page_back").performScrollTo().assertIsDisplayed().performClick()
        }
        compose.runOnIdle{assertEquals(4,backs);assertEquals(4,continues)}
    }
    @Test fun actualDetailCallbacksKeepPreparationTargetsAndBackNavigationForAllExercises(){
        val navigation=ExerciseNavigationViewModel();navigation.openExerciseSelection()
        compose.setContent{ScareTheme{ExerciseApp(navigation,
            factoryProvider={error("Guide must not create an exercise owner")},
            cameraContent={_,_,_->error("Guide must not create a camera")})}}
        try{
            ExerciseType.entries.forEach{type->
                compose.runOnIdle{assertTrue(navigation.selectExercise(type))}
                compose.onNodeWithTag("exercise_detail_continue").performClick()
                compose.runOnIdle{
                    assertEquals(if(type==ExerciseType.PLANK)ExerciseDestination.PLANK_SETUP else ExerciseDestination.GOAL_SETUP,navigation.destination)
                    assertNull(navigation.sessionEntry)
                    assertTrue(navigation.backBeforeSession())
                }
                compose.onNodeWithTag("exercise_page_back").performScrollTo().performClick()
                compose.runOnIdle{assertEquals(ExerciseDestination.SELECTION,navigation.destination);assertNull(navigation.selectedExerciseType)}
            }
        }finally{compose.runOnIdle{ViewModelStore().also{it.put("nav",navigation);it.clear()}}}
    }
}
