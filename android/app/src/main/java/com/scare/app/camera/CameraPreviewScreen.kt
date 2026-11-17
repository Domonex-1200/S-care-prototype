package com.scare.app.camera

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken

@Composable
fun CameraPreviewScreen(
    onPoseFrame: (PoseFrame) -> Unit = {},
    modifier: Modifier = Modifier,
    workoutInputProvider: (Long) -> PoseInputToken? = { null },
    onSourcedPoseFrame: ((PoseFrame, PoseInputToken?) -> Unit)? = null
) {
    val context = LocalContext.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            hasCameraPermission = isGranted
        }

    if (hasCameraPermission) {
        CameraPreview(
            onPoseFrame = onPoseFrame,
            modifier = modifier.fillMaxSize(),
            workoutInputProvider = workoutInputProvider,
            onSourcedPoseFrame = onSourcedPoseFrame
        )
    } else {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "카메라 미리보기를 사용하려면 권한이 필요합니다."
                )

                Button(
                    onClick = {
                        cameraPermissionLauncher.launch(
                            Manifest.permission.CAMERA
                        )
                    }
                ) {
                    Text("카메라 권한 허용")
                }
            }
        }
    }
}
