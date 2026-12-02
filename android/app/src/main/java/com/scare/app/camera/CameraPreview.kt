package com.scare.app.camera

import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.scare.app.data.settings.AndroidWorkoutPreferences
import com.scare.app.pose.PoseFrame
import com.scare.app.pose.PoseInputToken
import com.scare.app.pose.PoseLandmarkerHelper
import com.scare.app.ui.theme.*
import java.util.concurrent.Executors
import kotlin.math.roundToInt

@Composable
fun CameraPreview(onPoseFrame: (PoseFrame) -> Unit = {}, modifier: Modifier = Modifier,
    workoutInputProvider: (Long) -> PoseInputToken? = { null },
    onSourcedPoseFrame: ((PoseFrame, PoseInputToken?) -> Unit)? = null) {
    val context = LocalContext.current
    val settings = remember(context) { AndroidWorkoutPreferences.get(context) }
    val preferences by settings.state.collectAsState()
    val owner = LocalLifecycleOwner.current
    key(preferences.frontCamera, owner) {
        CameraSession(preferences.frontCamera, { settings.update { it.copy(frontCamera = !it.frontCamera) } },
            onPoseFrame, modifier, workoutInputProvider, onSourcedPoseFrame)
    }
}

@Composable
private fun CameraSession(front: Boolean, switchCamera: () -> Unit,
    onPoseFrame: (PoseFrame) -> Unit, modifier: Modifier,
    workoutInputProvider: (Long) -> PoseInputToken?, onSourcedPoseFrame: ((PoseFrame, PoseInputToken?) -> Unit)?) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val interruption = LocalCameraInterruption.current
    val toolbar = LocalCameraToolbar.current
    val currentFrame by rememberUpdatedState(onPoseFrame)
    val currentSource by rememberUpdatedState(onSourcedPoseFrame)
    val currentInput by rememberUpdatedState(workoutInputProvider)
    val main = remember { Handler(Looper.getMainLooper()) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val lifetime = remember { CameraEffectLifecycle() }
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val overlay = remember { PoseOverlaySmoother() }
    var frame by remember { mutableStateOf<PoseFrame?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var adjustments by remember { mutableStateOf(false) }
    val suspended by rememberUpdatedState(adjustments)
    LaunchedEffect(adjustments) {
        if (adjustments) {
            overlay.reset()
            frame = null
        }
    }
    val overlayTimestamp = frame?.timestampMs
    LaunchedEffect(overlayTimestamp) {
        if (overlayTimestamp != null) {
            kotlinx.coroutines.delay(PoseOverlaySmoother.MAX_GAP_MS)
            if (frame?.timestampMs == overlayTimestamp) {
                overlay.reset()
                frame = null
            }
        }
    }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var exposure by remember { mutableIntStateOf(0) }
    var minExposure by remember { mutableIntStateOf(0) }
    var maxExposure by remember { mutableIntStateOf(0) }
    var zoomRevision by remember { mutableLongStateOf(0L) }
    var exposureRevision by remember { mutableLongStateOf(0L) }
    var zoomError by remember { mutableStateOf(false) }
    val activeCamera = camera
    DisposableEffect(activeCamera, owner) {
        val zoomState = activeCamera?.cameraInfo?.zoomState
        val observer = androidx.lifecycle.Observer<androidx.camera.core.ZoomState> {
            minZoom = it.minZoomRatio
            maxZoom = it.maxZoomRatio
            zoom = it.zoomRatio
        }
        zoomState?.observe(owner, observer)
        onDispose { zoomState?.removeObserver(observer) }
    }
    fun changeZoom(requested: Float) {
        val control = camera?.cameraControl ?: return
        val revision = ++zoomRevision
        zoomError = false
        val request = control.setZoomRatio(requested.coerceIn(minZoom, maxZoom))
        request.addListener({ lifetime.runIfActive {
            if (revision == zoomRevision) zoomError = runCatching { request.get() }.isFailure
        } }, ContextCompat.getMainExecutor(context))
    }
    val toolbarActions = remember(lifetime, front, interruption, switchCamera) {
        CameraToolbarActions(front, false,
            switchCamera = { lifetime.runIfActive { interruption(); switchCamera() } },
            adjust = { lifetime.runIfActive { if (camera != null) { interruption(); adjustments = true } } })
    }.copy(canAdjust = camera != null)
    SideEffect { toolbar?.publish(lifetime, toolbarActions) }
    DisposableEffect(toolbar, lifetime) { onDispose { toolbar?.clear(lifetime) } }
    val helper = remember {
        PoseLandmarkerHelper(context, object : PoseLandmarkerHelper.Listener {
            override fun onResults(value: PoseFrame) {
                main.post { lifetime.runIfActive {
                    if (!suspended) frame = overlay.update(value)
                    currentFrame(value)
                } }
            }
            override fun onError(message: String) {
                main.post { lifetime.runIfActive {
                    overlay.reset()
                    frame = null
                    problem = "자세 인식을 시작하지 못했어요. 카메라를 다시 선택해 주세요."
                } }
            }
        }, workoutInputProvider = { timestamp -> if (suspended) null else currentInput(timestamp) },
            onSourcedResult = { value, token ->
                main.post { lifetime.runIfActive { if (!suspended) currentSource?.invoke(value, token) } }
            })
    }
    DisposableEffect(owner) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        var preview: Preview? = null
        var analysis: ImageAnalysis? = null
        future.addListener({ lifetime.runIfActive {
            try {
                val ready = future.get()
                provider = ready
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                if (!ready.hasCamera(selector)) {
                    problem = "이 기기에서 선택한 카메라를 사용할 수 없어요. 반대 카메라를 선택해 주세요."
                } else {
                    val rotation = view.display?.rotation ?: Surface.ROTATION_0
                    preview = Preview.Builder().setTargetRotation(rotation).build().also { it.surfaceProvider = view.surfaceProvider }
                    analysis = ImageAnalysis.Builder().setTargetRotation(rotation)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build().also {
                            it.setAnalyzer(executor, FrameAnalyzer(helper))
                        }
                    val bound = ready.bindToLifecycle(owner, selector, preview, analysis)
                    camera = bound
                    val light = bound.cameraInfo.exposureState
                    if (light.isExposureCompensationSupported) {
                        minExposure = light.exposureCompensationRange.lower
                        maxExposure = light.exposureCompensationRange.upper
                        exposure = light.exposureCompensationIndex
                    }
                    problem = null
                }
            } catch (_: Exception) {
                problem = "카메라 연결을 확인해 주세요. 다른 앱에서 사용 중이면 닫고 다시 시도해 주세요."
            }
        } }, ContextCompat.getMainExecutor(context))
        onDispose { lifetime.dispose {
            analysis?.clearAnalyzer()
            val owned = listOfNotNull(preview, analysis)
            if (owned.isNotEmpty()) provider?.unbind(*owned.toTypedArray())
            main.removeCallbacksAndMessages(null)
            // Close the native landmarker after any analyzer call already on this executor.
            executor.execute {
                try {
                    helper.close()
                } catch (error: RuntimeException) {
                    android.util.Log.w("CameraPreview", "Could not close pose analysis", error)
                }
            }
            executor.shutdown()
        } }
    }
    Box(modifier) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
        PoseOverlay(frame, Modifier.fillMaxSize(), mirrored = front)
        if (toolbar == null) CameraToolbar(toolbarActions,
            Modifier.align(Alignment.TopStart).padding(6.dp).fillMaxWidth())
        problem?.let { Text(it, Modifier.align(Alignment.Center).padding(16.dp), color = ScareText) }
    }
    if (adjustments) AlertDialog(onDismissRequest = { interruption(); adjustments = false },
        title = { Text("카메라 조절") }, text = {
            Column {
                Text("확대·축소 · " + String.format(java.util.Locale.ROOT, "%.2f배", zoom))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    OutlinedButton({ changeZoom(zoom - 0.1f) }, enabled = zoom > minZoom) { Text("−") }
                    if (minZoom < 1f) {
                        TextButton({ changeZoom(minZoom) }, enabled = zoom > minZoom) { Text("최대 화각") }
                    }
                    OutlinedButton({ changeZoom(zoom + 0.1f) }, enabled = zoom < maxZoom) { Text("+") }
                }
                if (maxZoom > minZoom) {
                    Slider(zoom.coerceIn(minZoom, maxZoom), ::changeZoom, valueRange = minZoom..maxZoom,
                        modifier = Modifier.testTag("camera_zoom"))
                }
                if (minZoom >= 1f) {
                    Text(if (front) "전면 카메라는 1배 아래를 지원하지 않아요. 후면 카메라를 확인해 주세요."
                        else "이 후면 카메라에서 사용할 수 있는 최소 배율은 1배예요.")
                }
                if (zoomError) Text("확대·축소를 적용하지 못했어요.", color = ScareError)
                Text("밝기 보정: $exposure")
                Slider(exposure.toFloat(), { value ->
                    exposure = value.roundToInt().coerceIn(minExposure, maxExposure)
                    val revision = ++exposureRevision
                    camera?.cameraControl?.setExposureCompensationIndex(exposure)?.let { request ->
                        request.addListener({ lifetime.runIfActive {
                            if (revision == exposureRevision) runCatching { request.get() }
                                .onFailure { problem = "밝기 보정을 적용하지 못했어요." }
                        } }, ContextCompat.getMainExecutor(context))
                    }
                }, enabled = maxExposure > minExposure,
                    valueRange = if (maxExposure > minExposure) minExposure.toFloat()..maxExposure.toFloat() else -1f..1f,
                    steps = (maxExposure - minExposure - 1).coerceAtLeast(0), modifier = Modifier.testTag("camera_exposure"))
                if (maxExposure <= minExposure) Text("이 카메라는 밝기 보정을 지원하지 않아요.")
                Text("몸 전체와 운동에 필요한 관절이 보이도록 위치와 거리를 맞춰 주세요.")
            }
        }, confirmButton = { TextButton({ interruption(); adjustments = false }) { Text("완료") } })
}
