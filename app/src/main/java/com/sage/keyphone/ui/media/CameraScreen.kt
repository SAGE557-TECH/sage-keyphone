package com.sage.keyphone.ui.media

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import android.view.ViewGroup
import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileDescriptorOutputOptions
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.sage.keyphone.logic.PermissionState
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.Mono
import com.sage.keyphone.util.MediaSaver
import com.sage.keyphone.ui.theme.lcdSp
import kotlinx.coroutines.delay
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

private const val FLASH_MS = 130L
private const val TAG = "SAGE-Camera"

/**
 * CameraX 相机：真实取景预览 + 拍照 + 录像。
 *
 * 按键分工（与软键标签一致）：左软键切换拍照/录像，确认键拍照或开始/停止录像，
 * 右软键返回。所有动作由 ViewModel 的自增计数驱动，界面读到变化才执行一次，
 * 避免重组导致重复触发。
 */
@Composable
fun CameraScreen(
    ui: UiState,
    onPermissionTick: () -> Unit,
    onPhotoSaved: () -> Unit,
    onRecordingChanged: (Boolean) -> Unit,
    onError: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasPermission = ContextCompat.checkSelfPermission(
        context, Manifest.permission.CAMERA
    ) == PackageManager.PERMISSION_GRANTED

    var flash by remember { mutableStateOf(false) }
    // 拍照 / 录像的结果提示：黑底大字浮在预览中间，2 秒后消失。
    // 比屏幕底部那一行 22dp 的小字醒目得多，也带上了保存位置。
    var notice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(notice) {
        when {
            notice == null -> Unit
            // 拍照/录像是要等 CameraX 回调的，个别机型上回调可能不来。
            // 给 4 秒兜底，别让提示永远停在「正在拍照…」——那样用户只会以为卡死了。
            notice == "正在拍照…" -> {
                delay(4000)
                if (notice == "正在拍照…") notice = "拍照没有响应，请重试或重进相机"
            }
            else -> {
                delay(2200)
                notice = null
            }
        }
    }
    val executor = remember { Executors.newSingleThreadExecutor() }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            // 强制用 TextureView：PERFORMANCE 模式在多数机型走 SurfaceView，
            // 它独立于 Window 图层，会把 Compose 的提示文字与拍照白闪盖住——
            // 「点了拍照什么都没反应」就是这么来的。
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
    }

    // 相机各类实例放在一个可变壳里，绑定与触发动作都要用
    val camera = remember { CameraHolder() }

    // tick 是 ViewModel 里的全局累计计数，而 LaunchedEffect 在「进入界面」时也会执行一次。
    // 记下进入瞬间的基准，只有之后真正自增了才动作，避免刚进相机就自动拍照 / 录像 / 闪屏。
    val enterFlashTick = remember { ui.cameraFlashTick }
    val enterPhotoTick = remember { ui.cameraPhotoTick }
    val enterRecordStartTick = remember { ui.cameraRecordStartTick }
    val enterRecordStopTick = remember { ui.cameraRecordStopTick }

    DisposableEffect(Unit) {
        camera.active = true
        onDispose {
            // 离开相机界面必须解绑 CameraX：bindToLifecycle 绑的是 Activity 的生命周期，
            // 只要不 unbindAll，Composable 已经消失了摄像头还在一直采集（「相机一直看」）。
            camera.active = false
            runCatching { camera.recording?.stop() }
            camera.recording = null
            camera.imageCapture = null
            camera.videoCapture = null
            runCatching { camera.provider?.unbindAll() }
            camera.provider = null
            executor.shutdown()
        }
    }

    LaunchedEffect(ui.cameraFlashTick) {
        if (ui.cameraFlashTick == 0 || ui.cameraFlashTick == enterFlashTick) return@LaunchedEffect
        flash = true
        delay(FLASH_MS)
        flash = false
    }

    // 权限没给：提示去申请，不绑定相机
    LaunchedEffect(hasPermission) {
        if (!hasPermission) onPermissionTick()
    }

    // 绑定相机（权限到位且生命周期就绪时）
    LaunchedEffect(hasPermission, lifecycleOwner) {
        if (!hasPermission) return@LaunchedEffect
        bindCamera(
            context = context,
            previewView = previewView,
            lifecycleOwner = lifecycleOwner,
            holder = camera,
            onError = onError
        )
    }

    // 拍照
    LaunchedEffect(ui.cameraPhotoTick) {
        if (ui.cameraPhotoTick == 0 || ui.cameraPhotoTick == enterPhotoTick) return@LaunchedEffect
        val capture = camera.imageCapture
        if (capture == null) {
            // 之前这里是静默 return，用户按了没有任何反馈，会以为按键坏了
            notice = "相机还在启动\n请稍等一秒再按"
            return@LaunchedEffect
        }
        notice = "正在拍照…"
        takePhoto(
            context = context,
            imageCapture = capture,
            onSaved = {
                flash = true
                notice = "照片已保存\n相册 / Pictures/SAGE"
                onPhotoSaved()
            },
            onError = { message ->
                notice = message
                onError(message)
            }
        )
    }

    // 录像：开始 / 停止
    LaunchedEffect(ui.cameraRecordStartTick) {
        if (ui.cameraRecordStartTick == 0 || ui.cameraRecordStartTick == enterRecordStartTick) {
            return@LaunchedEffect
        }
        val video = camera.videoCapture
        if (video == null) {
            notice = "相机还在启动\n请稍等一秒再按"
            return@LaunchedEffect
        }
        startRecording(
            context = context,
            videoCapture = video,
            holder = camera,
            onRecordingChanged = { recording ->
                onRecordingChanged(recording)
                notice = if (recording) "开始录像\n再按一次结束并保存" else null
            },
            onSaved = {
                notice = "视频已保存\n相册 / Movies/SAGE"
                onPhotoSaved()
            },
            onError = { message ->
                notice = message
                onError(message)
            }
        )
    }
    LaunchedEffect(ui.cameraRecordStopTick) {
        if (ui.cameraRecordStopTick == 0 || ui.cameraRecordStopTick == enterRecordStopTick) return@LaunchedEffect
        camera.recording?.stop()
        camera.recording = null
        onRecordingChanged(false)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0B100E))) {
        if (hasPermission) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            // 取景框：四角括号 + 中心十字
            Canvas(Modifier.fillMaxSize()) {
                val frame = size.minDimension * 0.62f
                val left = (size.width - frame) / 2f
                val top = (size.height - frame) / 2f
                val corner = frame * 0.16f
                val stroke = size.minDimension * 0.012f
                val focus = Color.White.copy(alpha = 0.75f)
                drawLine(focus, Offset(left, top), Offset(left + corner, top), stroke)
                drawLine(focus, Offset(left, top), Offset(left, top + corner), stroke)
                drawLine(focus, Offset(left + frame, top), Offset(left + frame - corner, top), stroke)
                drawLine(focus, Offset(left + frame, top), Offset(left + frame, top + corner), stroke)
                drawLine(focus, Offset(left, top + frame), Offset(left + corner, top + frame), stroke)
                drawLine(focus, Offset(left, top + frame), Offset(left, top + frame - corner), stroke)
                drawLine(focus, Offset(left + frame, top + frame), Offset(left + frame - corner, top + frame), stroke)
                drawLine(focus, Offset(left + frame, top + frame), Offset(left + frame, top + frame - corner), stroke)
                val cx = size.width / 2f
                val cy = size.height / 2f
                drawLine(focus, Offset(cx - corner * 0.5f, cy), Offset(cx + corner * 0.5f, cy), stroke)
                drawLine(focus, Offset(cx, cy - corner * 0.5f), Offset(cx, cy + corner * 0.5f), stroke)
            }
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val title = when {
                !hasPermission -> "相机权限未开启"
                ui.cameraVideoMode && ui.cameraRecording -> "录像中…"
                ui.cameraVideoMode -> "相机  录像模式"
                else -> "相机  拍照模式"
            }
            Mono(
                title,
                lcdSp(10f),
                if (ui.cameraRecording) Color(0xFFFF5252) else Color.White.copy(alpha = 0.9f),
                if (ui.cameraRecording) FontWeight.Bold else FontWeight.Normal
            )
            if (ui.cameraMessage.isNotEmpty()) {
                Mono(ui.cameraMessage, lcdSp(8f), Color(0xFFFF8A65))
            }
        }

        // 结果提示：黑底大字浮在预览中央。之前只有屏幕底部一行 22dp 的小字，
        // 在黑色取景画面里几乎看不见，用户以为拍照没成功。
        notice?.let { message ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Mono(
                    text = message,
                    size = lcdSp(12f),
                    color = Color.White,
                    weight = FontWeight.Bold,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.80f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                )
            }
        }

        if (flash) {
            LaunchedEffect(Unit) { delay(FLASH_MS) }
            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.92f)))
        }
    }
}

/** 相机实例的可变容器：Composable 重组不能把它们重新创建 */
private class CameraHolder {
    var provider: ProcessCameraProvider? = null
    var imageCapture: ImageCapture? = null
    var videoCapture: VideoCapture<Recorder>? = null
    var recording: Recording? = null

    /** 界面是否还在；异步绑定回调回来时据此判断，避免离开后才绑上造成泄漏 */
    @Volatile
    var active: Boolean = true
}

@SuppressLint("MissingPermission")
private fun bindCamera(
    context: Context,
    previewView: PreviewView,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    holder: CameraHolder,
    onError: (String) -> Unit
) {
    val future = ProcessCameraProvider.getInstance(context)
    future.addListener({
        try {
            val provider = future.get()
            // 用户可能在异步初始化完成前就退出了相机页：不要再绑定，并清掉残留
            if (!holder.active) {
                provider.unbindAll()
                return@addListener
            }
            holder.provider = provider
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            val imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.HIGHEST))
                .build()
            val videoCapture = VideoCapture.withOutput(recorder)

            provider.unbindAll()
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                imageCapture,
                videoCapture
            )
            holder.imageCapture = imageCapture
            holder.videoCapture = videoCapture
        } catch (e: Exception) {
            Log.e(TAG, "bind camera failed", e)
            onError("相机启动失败：${e.message ?: "未知错误"}")
        }
    }, ContextCompat.getMainExecutor(context))
}

private fun takePhoto(
    context: Context,
    imageCapture: ImageCapture,
    onSaved: () -> Unit,
    onError: (String) -> Unit
) {
    val executor = Executors.newSingleThreadExecutor()
    val uri = MediaSaver.createImageUri(context)
    if (uri == null) {
        onError("无法创建照片文件")
        return
    }
    val stream = try {
        context.contentResolver.openOutputStream(uri)
    } catch (e: Exception) {
        null
    }
    if (stream == null) {
        MediaSaver.delete(context, uri)
        onError("无法写入照片文件")
        return
    }
    val output = ImageCapture.OutputFileOptions.Builder(stream).build()
    imageCapture.takePicture(output, executor, object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(result: ImageCapture.OutputFileResults) {
            MediaSaver.finishImage(context, uri)
            executor.shutdown()
            android.os.Handler(context.mainLooper).post { onSaved() }
        }

        override fun onError(error: ImageCaptureException) {
            MediaSaver.delete(context, uri)
            executor.shutdown()
            android.os.Handler(context.mainLooper).post { onError("拍照失败：${error.message}") }
        }
    })
}

@SuppressLint("MissingPermission")
private fun startRecording(
    context: Context,
    videoCapture: VideoCapture<Recorder>,
    holder: CameraHolder,
    onRecordingChanged: (Boolean) -> Unit,
    onSaved: () -> Unit,
    onError: (String) -> Unit
) {
    val uri = MediaSaver.createVideoUri(context)
    if (uri == null) {
        onError("无法创建视频文件")
        return
    }
    val pfd = try {
        context.contentResolver.openFileDescriptor(uri, "w")
    } catch (e: Exception) {
        null
    }
    if (pfd == null) {
        onError("无法打开视频文件")
        return
    }
    val output = FileDescriptorOutputOptions.Builder(pfd).build()
    val recording = videoCapture.output
        .prepareRecording(context, output)
        .start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is androidx.camera.video.VideoRecordEvent.Start -> onRecordingChanged(true)
                is androidx.camera.video.VideoRecordEvent.Finalize -> {
                    onRecordingChanged(false)
                    MediaSaver.finishVideo(context, uri)
                    if (event.hasError()) {
                        MediaSaver.delete(context, uri)
                        onError("录像失败：${event.cause?.message ?: "未知错误"}")
                    } else {
                        onSaved()
                    }
                    holder.recording = null
                }
            }
        }
    holder.recording = recording
}
