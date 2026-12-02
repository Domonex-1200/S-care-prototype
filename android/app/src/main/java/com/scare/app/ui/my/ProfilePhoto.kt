package com.scare.app.ui.my

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.scare.app.R
import com.scare.app.data.profile.ProfilePhotoRepository
import com.scare.app.data.profile.ProfilePhotoTooLarge
import com.scare.app.ui.theme.ScareCaption
import com.scare.app.ui.theme.ScareError
import com.scare.app.ui.theme.ScareHeadingLarge
import com.scare.app.ui.theme.ScareSurfaceRaised
import com.scare.app.ui.theme.ScareTextMuted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val LocalProfilePhoto = staticCompositionLocalOf<ImageBitmap?> { null }
private val LocalProfilePhotoControls = staticCompositionLocalOf<ProfilePhotoControls?> { null }

private data class ProfilePhotoControls(
    val busy: Boolean,
    val error: Int?,
    val retry: (() -> Unit)?,
    val pick: () -> Unit,
    val remove: () -> Unit,
)

@Composable
internal fun AccountProfilePhoto(repository: ProfilePhotoRepository?, accountScope: String?, content: @Composable () -> Unit) {
    if (accountScope == null || repository == null) {
        content()
        return
    }
    key(repository, accountScope) {
        val resolver = LocalContext.current.contentResolver
        val scope = rememberCoroutineScope()
        var image by remember { mutableStateOf<ImageBitmap?>(null) }
        var busy by remember { mutableStateOf(true) }
        var error by remember { mutableStateOf<Int?>(null) }
        var loadFailed by remember { mutableStateOf(false) }

        suspend fun updatePhoto(loading: Boolean = false, operation: suspend () -> ImageBitmap?) {
            error = null
            loadFailed = false
            try {
                image = operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ProfilePhotoTooLarge) {
                error = R.string.my_profile_photo_too_large
            } catch (_: Exception) {
                error = if (loading) R.string.my_profile_photo_load_error else R.string.my_profile_photo_error
                loadFailed = loading
            } finally {
                busy = false
            }
        }

        suspend fun loadPhoto() = updatePhoto(loading = true) { repository.load(accountScope)?.asImageBitmap() }

        LaunchedEffect(repository) { loadPhoto() }
        val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
            if (uri != null) {
                busy = true
                scope.launch { updatePhoto { repository.save(accountScope, resolver, uri).asImageBitmap() } }
            }
        }
        val controls = ProfilePhotoControls(
            busy = busy,
            error = error,
            retry = if (loadFailed) ({
                busy = true
                scope.launch { loadPhoto() }
            }) else null,
            pick = {
                try {
                    picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                } catch (_: ActivityNotFoundException) {
                    error = R.string.my_profile_photo_error
                }
            },
            remove = {
                busy = true
                scope.launch {
                    updatePhoto {
                        repository.remove(accountScope)
                        null
                    }
                }
            },
        )
        CompositionLocalProvider(LocalProfilePhoto provides image, LocalProfilePhotoControls provides controls, content = content)
    }
}

@Composable
internal fun ProfilePhotoImage(image: ImageBitmap, modifier: Modifier = Modifier, description: String? = null) {
    Image(image, contentDescription = description, modifier = modifier.clip(CircleShape), contentScale = ContentScale.Crop)
}

@Composable
internal fun ProfilePhotoEditor(identity: @Composable () -> Unit) {
    val controls = LocalProfilePhotoControls.current
    val image = LocalProfilePhoto.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (controls != null) {
            Box(Modifier.size(60.dp).background(ScareSurfaceRaised, CircleShape), contentAlignment = Alignment.Center) {
                if (image == null) {
                    Text("◯", color = ScareTextMuted, style = ScareHeadingLarge)
                } else {
                    ProfilePhotoImage(image, Modifier.matchParentSize(), stringResource(R.string.my_profile_photo))
                }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) { identity() }
    }
    if (controls == null) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = controls.pick, enabled = !controls.busy) {
            Text(stringResource(if (image == null) R.string.my_profile_photo_add else R.string.my_profile_photo_change))
        }
        if (image != null) {
            TextButton(onClick = controls.remove, enabled = !controls.busy) {
                Text(stringResource(R.string.my_profile_photo_remove))
            }
        }
    }
    Text(stringResource(R.string.my_profile_photo_limit), color = ScareTextMuted, style = ScareCaption)
    controls.error?.let { Text(stringResource(it), color = ScareError, style = ScareCaption) }
    controls.retry?.let { TextButton(onClick = it) { Text(stringResource(R.string.my_profile_photo_retry)) } }
}
