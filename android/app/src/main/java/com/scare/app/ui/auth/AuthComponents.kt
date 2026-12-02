package com.scare.app.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.scare.app.R
import com.scare.app.ui.theme.*

/** One stable form tree preserves focus as IME insets change. Tall content scrolls with its actions. */
@Composable
internal fun AuthFormLayout(modifier: Modifier, footer: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier, color = ScareBackground) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 22.dp, vertical = 20.dp)) {
            // The minimum viewport height fills spare space without capping the form's natural height.
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight)) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(15.dp), content = content)
                Spacer(Modifier.height(15.dp))
                Spacer(Modifier.weight(1f))
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(15.dp)) { footer() }
            }
        }
    }
}

@Composable
internal fun AuthTextField(label: String, placeholder: String, value: String, onValueChange: (String) -> Unit,
    tag: String, password: Boolean = false, visible: Boolean = false,
    onVisibilityChange: () -> Unit = {}, last: Boolean = false,
    focusRequester: FocusRequester? = null, nextFocus: FocusRequester? = null,
    keyboardType: KeyboardType = when {
        password && visible -> KeyboardType.Ascii
        password -> KeyboardType.Password
        else -> KeyboardType.Email
    }, enabled: Boolean = true) {
    val focus = LocalFocusManager.current
    val toggleLabel = stringResource(if (visible) R.string.auth_hide_password else R.string.auth_show_password)
    Column(Modifier.fillMaxWidth().padding(bottom = 7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, color = ScareText, style = ScareBody.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium))
        BasicTextField(value = value, onValueChange = onValueChange, singleLine = true, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(tag)
                .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                .semantics { contentDescription = label },
            textStyle = ScareBody.copy(color = ScareText, fontSize = 13.sp), cursorBrush = SolidColor(ScarePrimary),
            visualTransformation = if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType,
                autoCorrectEnabled = false, imeAction = if (last) ImeAction.Done else ImeAction.Next,
                hintLocales = if (password) androidx.compose.ui.text.intl.LocaleList("en-US") else null),
            keyboardActions = KeyboardActions(onNext = { if (nextFocus != null) nextFocus.requestFocus() else focus.moveFocus(FocusDirection.Next) },
                onDone = { focus.clearFocus() }),
            decorationBox = { inner ->
                Surface(color = ScareSurface, shape = RoundedCornerShape(ScareRadius.Control)) {
                    Row(Modifier.padding(start = 16.dp, end = if (password) 4.dp else 16.dp).heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                            if (value.isEmpty()) Text(placeholder, color = ScareTextMuted, style = ScareBody.copy(fontSize = 13.sp))
                            inner()
                        }
                        if (password) TextButton(onClick = onVisibilityChange, enabled = enabled,
                            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("${tag}_visibility").semantics { contentDescription = toggleLabel }) {
                            Text(stringResource(if (visible) R.string.auth_hide else R.string.auth_show),
                                color = ScarePrimary, style = ScareCaption)
                        }
                    }
                }
            })
    }
}

@Composable
internal fun AuthNotice(title: String, body: String) {
    Surface(Modifier.fillMaxWidth(), color = ScareSurfaceRaised, shape = RoundedCornerShape(ScareRadius.Control)) {
        Column(Modifier.heightIn(min = 66.dp).padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, color = ScarePrimary, style = ScareCaption.copy(fontWeight = FontWeight.Bold))
            Text(body, color = ScareTextMuted, style = ScareCaption.copy(fontSize = 11.sp))
        }
    }
}

@Composable
internal fun AuthLink(text: String, tag: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) {
            Text(text, color = ScarePrimary, style = ScareCaption)
        }
    }
}
