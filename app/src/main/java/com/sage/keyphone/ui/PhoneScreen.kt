package com.sage.keyphone.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sage.keyphone.logic.BRIGHTNESS_MAX
import com.sage.keyphone.logic.BRIGHTNESS_MIN
import com.sage.keyphone.logic.PermissionState
import com.sage.keyphone.logic.PhoneViewModel
import com.sage.keyphone.logic.Screen
import com.sage.keyphone.ui.theme.LocalUiScale
import com.sage.keyphone.ui.theme.PhoneBody
import com.sage.keyphone.util.SoundVibrate

/** 最暗档对应的遮罩不透明度：越接近 1 越黑 */
private const val DIM_MAX_ALPHA = 0.55f

/**
 * 整机布局：上方屏幕区 54%，下方键盘区 46%，屏幕区要多放一行内容。内容一多，45% 在矮屏上连 6 行都放不下，
 * 用 weight 分配而不是固定 dp，保证任何屏幕比例下都不变形、不溢出。
 */
@Composable
fun PhoneScreen(
    viewModel: PhoneViewModel,
    requestContactsPermission: () -> Unit,
    requestCallPermission: () -> Unit,
    requestMediaPermission: () -> Unit,
    requestRecordPermission: () -> Unit,
    requestNotificationPermission: () -> Unit,
    requestSmsPermission: () -> Unit,
    requestCameraPermission: () -> Unit,
    openWallpaperPicker: () -> Unit,
    openBackupExport: () -> Unit = {},
    openBackupImport: () -> Unit = {}
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as? Activity
    val sound = remember { SoundVibrate(context) }

    // 屏内输入框的写回通道：只暴露「改哪几个字段」，不把整个 ViewModel 递给界面层
    val textActions = remember(viewModel) {
        TextActions(
            onContactQuery = viewModel::onContactQueryChange,
            onEditingName = viewModel::onEditingNameChange,
            onEditingNumber = viewModel::onEditingNumberChange,
            onSmsRecipient = viewModel::onSmsRecipientChange,
            onDraft = viewModel::onDraftChange,
            onSearchQuery = viewModel::onSearchQueryChange
        )
    }

    // ToneGenerator 持有 native 资源，随界面销毁释放
    DisposableEffect(sound) {
        onDispose { sound.release() }
    }

    // 权限请求由 Activity 发起（必须注册在生命周期里），ViewModel 只负责计数触发
    LaunchedEffect(ui.permissionRequestTick) {
        if (ui.permissionRequestTick > 0 && ui.permission == PermissionState.NOT_REQUESTED) {
            requestContactsPermission()
        }
    }

    // CALL_PHONE 只在「直接拨号」开启且按下绿键时才申请，这里同样只做转发
    LaunchedEffect(ui.callPermissionTick) {
        if (ui.callPermissionTick > 0) requestCallPermission()
    }

    // 照片与媒体：图库/音乐/视频里发现没授权时由 ViewModel 计数触发
    LaunchedEffect(ui.mediaPermissionTick) {
        if (ui.mediaPermissionTick > 0) requestMediaPermission()
    }

    // 录音权限单独一路：给完就直接开始录，不需要用户再按一次
    LaunchedEffect(ui.recorderPermissionTick) {
        if (ui.recorderPermissionTick > 0) requestRecordPermission()
    }

    // 通知权限：音乐第一次播放时申请，用来在通知栏和锁屏上给出播放控制
    LaunchedEffect(ui.musicNotificationTick) {
        if (ui.musicNotificationTick > 0) requestNotificationPermission()
    }

    // 读短信权限：进短信箱时发现没授权，由 ViewModel 计数触发
    LaunchedEffect(ui.smsPermissionTick) {
        if (ui.smsPermissionTick > 0) requestSmsPermission()
    }

    // 试听铃声：音频资源在 SoundVibrate 里，ViewModel 只负责发信号
    LaunchedEffect(ui.ringtonePreviewTick) {
        if (ui.ringtonePreviewTick > 0) sound.previewRingtone(ui.ringtonePreviewIndex)
    }

    // 壁纸选择器必须挂在 Activity 的 ActivityResult 上，这里只转发调用
    LaunchedEffect(ui.wallpaperPickerTick) {
        if (ui.wallpaperPickerTick > 0) openWallpaperPicker()
    }

    // 数据备份（v1.3.8）：同样由 Activity 的 ActivityResult 拉起系统文件选择器
    LaunchedEffect(ui.backupExportTick) {
        if (ui.backupExportTick > 0) openBackupExport()
    }
    LaunchedEffect(ui.backupImportTick) {
        if (ui.backupImportTick > 0) openBackupImport()
    }


    // 系统返回键等同于红色挂断键短按：编辑态返回、其它界面回主页。
    // 待机时交还原生行为（退出应用）；按键机没有物理返回键，这里只兜底系统手势返回。
    BackHandler(enabled = ui.screen != Screen.STANDBY) { viewModel.onRedKey() }

    // 换界面时收起系统键盘：输入框已经不在组合里了，键盘却还盖在键盘区上，
    // 会挡住软键与数字键，看起来像「按键失灵」。输入框自己点开时才重新弹出。
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(ui.screen) { keyboard?.hide() }

    // v1.4.0：显示区触摸动作集合（点行 / 点软键）。与 ViewModel 的按键入口是同一组函数，
    // 触摸与实体键共用一条执行链；remember 住保证 pointerInput 捕获到的是同一个实例。
    val displayTouch = remember(viewModel) {
        DisplayTouch(
            onRowTap = viewModel::onDisplayRowTap,
            onSoftLeft = viewModel::onSoftLeft,
            onConfirm = viewModel::onConfirm,
            onSoftRight = viewModel::onSoftRight
        )
    }

    // 缩放档位从状态里取出后向下提供，屏内与键盘的字号工具函数据此换算
    CompositionLocalProvider(
        LocalUiScale provides ui.uiScale,
        LocalDisplayTouch provides displayTouch
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(PhoneBody)
                    // 系统状态栏/导航栏常显，内容要让出这两条；背景仍画满整屏，栏底下也是机身色
                    // v1.3.3：只避让状态栏/导航栏，**不避让输入法**。
                    // safeDrawing 包含 ime insets，键盘一弹内容就被整体顶上去；
                    // 配合 Manifest 的 adjustNothing，输入法改为叠加在界面之上。
                    .systemBarsPadding()
            ) {
                DisplayPanel(
                    ui = ui,
                    modifier = Modifier.weight(0.54f),
                    onVideoEnded = viewModel::onVideoEnded,
                    onVideoProgress = viewModel::onVideoProgress,
                    onVideoSeekApplied = viewModel::onVideoSeekApplied,
                    onCameraPermission = requestCameraPermission,
                    onCameraMediaSaved = viewModel::onCameraMediaSaved,
                    onCameraError = viewModel::onCameraError,
                    onCameraRecording = viewModel::onCameraRecordingChanged,
                    onGalleryBack = viewModel::onGalleryViewBack,
                    onGalleryOpenExternal = viewModel::onGalleryOpenExternal,
                    text = textActions,
                    onDesktopLongPress = viewModel::openAppShortcuts
                )
                KeypadPanel(
                    ui = ui,
                    viewModel = viewModel,
                    sound = sound,
                    onLongHangup = { activity?.finish() },
                    modifier = Modifier.weight(0.46f)
                )
            }
            // 亮度模拟：最顶层盖一层黑，不申请修改系统亮度权限。
            // 不加任何点击处理，所以不会拦截下面的按键事件。
            // 停在亮度调节页时遮罩减半，否则用户把亮度调到 1 档后自己也看不清屏幕。
            val baseAlpha = dimAlpha(ui.effectiveBrightness)
            val alpha = if (ui.screen == Screen.SETTINGS_DISPLAY) baseAlpha * 0.5f else baseAlpha
            if (alpha > 0f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = alpha))
                )
            }
        }
    }
}

/** 亮度档位换算遮罩不透明度：1 档最暗、5 档完全不遮 */
private fun dimAlpha(level: Int): Float {
    val clamped = level.coerceIn(BRIGHTNESS_MIN, BRIGHTNESS_MAX)
    val steps = (BRIGHTNESS_MAX - clamped).toFloat()
    return steps / (BRIGHTNESS_MAX - BRIGHTNESS_MIN) * DIM_MAX_ALPHA
}
