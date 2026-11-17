package com.scare.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.ui.theme.ScareBody
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScareDimensions
import com.scare.app.ui.theme.ScareDivider
import com.scare.app.ui.theme.ScareError
import com.scare.app.ui.theme.ScareHeadingMedium
import com.scare.app.ui.theme.ScarePrimary
import com.scare.app.ui.theme.ScareRadius
import com.scare.app.ui.theme.ScareSpacing
import com.scare.app.ui.theme.ScareSurface
import com.scare.app.ui.theme.ScareSurfaceRaised
import com.scare.app.ui.theme.ScareText
import com.scare.app.ui.theme.ScareTextMuted

/** Raw edit text and validation belong to the caller. No goal creation, parsing, or maximum here. */
@Composable
fun GoalStepper(label: String, value: String, unit: String, onValueChange: (String) -> Unit,
    onIncrement: () -> Unit, onDecrement: () -> Unit, modifier: Modifier = Modifier,
    decrementEnabled: Boolean = true, incrementEnabled: Boolean = true, enabled: Boolean = true,
    errorText: String? = null) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val hasError = errorText != null
    val decrementDescription = stringResource(R.string.scare_decrement, label)
    val incrementDescription = stringResource(R.string.scare_increment, label)
    Surface(modifier.heightIn(min = 130.dp), color = ScareSurface,
        border = if (hasError) BorderStroke(2.dp, ScareError) else null,
        shape = RoundedCornerShape(ScareRadius.Card)) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, color = if (enabled) ScareText else ScareTextMuted,
                style = ScareBody.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium))
            val field: @Composable (Modifier) -> Unit = { fieldModifier ->
                OutlinedTextField(value = value, onValueChange = onValueChange, enabled = enabled,
                    singleLine = true, isError = hasError,
                    modifier = fieldModifier.heightIn(min = ScareDimensions.ButtonMinHeight).semantics {
                        contentDescription = label
                        if (errorText != null) error(errorText)
                    },
                    textStyle = ScareHeadingMedium.copy(fontSize = 24.sp, lineHeight = 33.6.sp, textAlign = TextAlign.Center),
                    suffix = { Text(unit, color = if (enabled) ScareText else ScareTextMuted,
                        style = ScareHeadingMedium.copy(fontSize = 24.sp, lineHeight = 33.6.sp)) },
                    shape = RoundedCornerShape(8.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); focus.clearFocus() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = ScareText, unfocusedTextColor = ScareText, errorTextColor = ScareText,
                        disabledTextColor = ScareTextMuted, focusedBorderColor = ScarePrimary,
                        unfocusedBorderColor = ScareDivider, disabledBorderColor = ScareDivider,
                        errorBorderColor = ScareError, focusedContainerColor = ScareSurface,
                        unfocusedContainerColor = ScareSurface, errorContainerColor = ScareSurface,
                        disabledContainerColor = ScareSurface))
            }
            val minus: @Composable (Modifier) -> Unit = { controlModifier ->
                StepperControl("−", decrementDescription, enabled && decrementEnabled && !hasError, onDecrement, controlModifier)
            }
            val plus: @Composable (Modifier) -> Unit = { controlModifier ->
                StepperControl("+", incrementDescription, enabled && incrementEnabled && !hasError, onIncrement, controlModifier)
            }
            BoxWithConstraints {
                if (maxWidth < 280.dp || LocalDensity.current.fontScale > 1.3f) {
                    Column(verticalArrangement = Arrangement.spacedBy(ScareSpacing.Small)) {
                        field(Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(ScareSpacing.Small)) {
                            minus(Modifier.weight(1f)); plus(Modifier.weight(1f))
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        minus(Modifier.width(ScareDimensions.MinimumTouchTarget))
                        field(Modifier.weight(1f))
                        plus(Modifier.width(ScareDimensions.MinimumTouchTarget))
                    }
                }
            }
            if (errorText != null) Text(errorText, color = ScareError, style = ScareCaption)
        }
    }
}

@Composable
private fun StepperControl(text: String, description: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    IconButton(onClick = onClick, enabled = enabled,
        modifier = modifier.heightIn(min = ScareDimensions.MinimumTouchTarget)
            .background(ScareSurfaceRaised, RoundedCornerShape(12.dp)).semantics { contentDescription = description }) {
        Text(text, color = if (enabled) ScareText else ScareTextMuted,
            style = ScareHeadingMedium.copy(fontSize = 24.sp, lineHeight = 33.6.sp))
    }
}
