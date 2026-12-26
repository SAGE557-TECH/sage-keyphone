package com.sage.keyphone.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.scale
import com.sage.keyphone.ui.theme.SageMiuixTheme
import top.yukonga.miuix.kmp.basic.Switch
// v1.4.0：屏内文字改用 MIUIx 的 Text（接口与本项目 Mono 一致，颜色/字号仍由调用方给）
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sage.keyphone.ui.theme.lcdSp
import com.sage.keyphone.logic.PermissionState
import com.sage.keyphone.logic.Screen
import com.sage.keyphone.logic.UiState
import com.sage.keyphone.ui.theme.LocalUiScale
import com.sage.keyphone.ui.theme.PhoneBody
import com.sage.keyphone.ui.theme.ScreenBezel
import com.sage.keyphone.ui.more.MoreAppsScreen
import com.sage.keyphone.logic.APP_VIEW_ALL
import com.sage.keyphone.logic.APP_VIEW_PINNED
import com.sage.keyphone.logic.AppInfo
import com.sage.keyphone.logic.MENU_ITEMS
import com.sage.keyphone.ui.theme.ScreenDim
import com.sage.keyphone.ui.theme.ScreenInk
import com.sage.keyphone.ui.theme.ScreenLight
import com.sage.keyphone.ui.games.GamesMenuScreen
import com.sage.keyphone.ui.games.SnakeScreen
import com.sage.keyphone.ui.games.TetrisScreen
import com.sage.keyphone.ui.media.CameraScreen
import com.sage.keyphone.ui.media.GalleryListScreen
import com.sage.keyphone.ui.media.GalleryViewScreen
import com.sage.keyphone.ui.media.MediaMenuScreen
import com.sage.keyphone.ui.media.MusicListScreen
import com.sage.keyphone.ui.media.MusicPlayerScreen
import com.sage.keyphone.ui.media.RecorderListScreen
import com.sage.keyphone.ui.media.RecorderScreen
import com.sage.keyphone.ui.media.VideoListScreen
import com.sage.keyphone.ui.media.VideoPlayerScreen
import com.sage.keyphone.ui.tools.CalculatorScreen
import com.sage.keyphone.ui.tools.CalendarScreen
import com.sage.keyphone.ui.tools.DesktopPickScreen
import com.sage.keyphone.ui.tools.AppShortcutScreen
import com.sage.keyphone.ui.tools.DesktopScreen
import com.sage.keyphone.ui.tools.DesktopActionsScreen
import com.sage.keyphone.ui.tools.NoteEditScreen
import com.sage.keyphone.ui.about.AboutScreen
import com.sage.keyphone.ui.settings.AccessibilitySettingsScreen
import com.sage.keyphone.ui.settings.BackupScreen
import com.sage.keyphone.ui.settings.WxCallSettingsScreen
import com.sage.keyphone.ui.settings.BatterySettingsScreen
import com.sage.keyphone.ui.settings.ChangelogScreen
import com.sage.keyphone.ui.settings.DisplaySettingsScreen
import com.sage.keyphone.ui.settings.NetworkSettingsScreen
import com.sage.keyphone.ui.settings.ProfileSettingsScreen
import com.sage.keyphone.ui.settings.QuickContactPickScreen
import com.sage.keyphone.ui.settings.QuickContactsScreen
import com.sage.keyphone.ui.settings.SettingsMenuScreen
import com.sage.keyphone.ui.settings.SoundSettingsScreen
import com.sage.keyphone.ui.settings.TtsSettingsScreen
import com.sage.keyphone.ui.file.FileManagerScreen
import com.sage.keyphone.ui.messages.SmsDetailScreen
import com.sage.keyphone.ui.messages.SmsListScreen
import com.sage.keyphone.ui.search.SearchEnginesScreen
import com.sage.keyphone.ui.search.SearchScreen
import com.sage.keyphone.ui.tv.TvScreen
import com.sage.keyphone.ui.shortcuts.ControlCenterScreen
import com.sage.keyphone.ui.storage.StorageScreen
import com.sage.keyphone.ui.tools.NoteListScreen
import com.sage.keyphone.ui.tools.StopwatchScreen
import com.sage.keyphone.ui.tools.ToolsMenuScreen
import com.sage.keyphone.ui.tools.UnitConverterScreen
import com.sage.keyphone.ui.tools.WorldClockScreen
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** 待机时钟刷新间隔，分钟级显示用 5 秒足够 */
private const val CLOCK_REFRESH_MS = 5_000L

/**
 * 屏幕区：机身外壳 + 液晶屏。
 * 屏内从上到下固定为：状态栏 / 内容区 / 提示行 / 软键栏，内容区高度自适应。
 */
@Composable
fun DisplayPanel(
    ui: UiState,
    modifier: Modifier = Modifier,
    /** 视频放完时通知 ViewModel 把播放状态置为暂停；界面不直接改状态 */
    onVideoEnded: () -> Unit = {},
    /** 视频播放位置上报：左右键跳转要基于真实位置 */
    onVideoProgress: (Long, Long) -> Unit = { _, _ -> },
    /** 跳转执行完毕，清掉请求，避免重组时重复 seek */
    onVideoSeekApplied: () -> Unit = {},
    /** 相机权限申请 */
    onCameraPermission: () -> Unit = {},
    /** 照片/视频已保存 */
    onCameraMediaSaved: (Boolean) -> Unit = { _ -> },
    onCameraError: (String) -> Unit = { _ -> },
    onCameraRecording: (Boolean) -> Unit = { _ -> },
    /** 看图页屏内返回按钮 */
    onGalleryBack: () -> Unit = {},
    /** 看图页点图片 / 按确认键：交给系统图库看大图 */
    onGalleryOpenExternal: () -> Unit = {},
    /** 屏内输入框的写回通道（系统键盘 / 硬件键盘走这里） */
    text: TextActions = TextActions(),
    /** 桌面长按应用图标：交给 ViewModel 拉该应用的快捷方式（v1.3.4） */
    onDesktopLongPress: (String) -> Unit = {}
) {
    val clock = rememberClock()
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(PhoneBody)
            // 8 + 内边距 10 = 18dp（边框画在 padding 内侧，不额外占位），与键盘 SideInset 对齐
            .padding(horizontal = 8.dp, vertical = 10.dp)
    ) {
        // v1.4.0：显示区统一套 MIUIx 主题（颜色映射到液晶屏配色），
        // 屏内的 Switch / TextField / Button 等 MIUIx 组件与原有 Mono 配色一致
        SageMiuixTheme {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(18.dp))
                .background(ScreenLight)
                .border(3.dp, ScreenBezel, RoundedCornerShape(18.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            // v1.2.0：内建状态栏整条删除。系统状态栏已由 MainActivity 全屏隐藏，
            // 这里不再画第二遍时间/信号/电量，屏幕顶部那两行高度全部还给内容区
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 2.dp, bottom = 2.dp)
            ) {
                ScreenContent(
                    ui, clock, onVideoEnded, onVideoProgress, onVideoSeekApplied,
                    onCameraPermission, onCameraMediaSaved, onCameraError, onCameraRecording,
                    onGalleryBack, onGalleryOpenExternal, text, onDesktopLongPress
                )
            }
            HintLine(ui.hint)
            HairLine()
            SoftKeyBar(ui.leftSoftLabel, ui.centerSoftLabel, ui.rightSoftLabel)
        }
        }
    }
}

// ------------------------------------------------------------------ 内容区

@Composable
private fun ScreenContent(
    ui: UiState,
    clock: ClockInfo,
    onVideoEnded: () -> Unit,
    onVideoProgress: (Long, Long) -> Unit,
    onVideoSeekApplied: () -> Unit,
    onCameraPermission: () -> Unit,
    onCameraMediaSaved: (Boolean) -> Unit,
    onCameraError: (String) -> Unit,
    onCameraRecording: (Boolean) -> Unit,
    onGalleryBack: () -> Unit,
    onGalleryOpenExternal: () -> Unit,
    text: TextActions,
    onDesktopLongPress: (String) -> Unit
) {
    when (ui.screen) {
        Screen.STANDBY -> StandbyContent(clock, ui)
        Screen.MENU -> MenuContent(ui)
        // v1.4.0：搜索 Lite（"浏览器"）——选引擎 + 输入关键词 + 跳系统浏览器
        Screen.SEARCH -> SearchScreen(ui, text.onSearchQuery)
        Screen.SEARCH_ENGINES -> SearchEnginesScreen(ui)
        // v1.4.1：看电视选台
        Screen.TV -> TvScreen(ui)
        Screen.DIAL -> DialContent(ui.dialNumber)
        Screen.SMS_LIST -> SmsListScreen(ui)
        Screen.SMS_DETAIL -> SmsDetailScreen(ui)
        Screen.MESSAGE_COMPOSER -> MessageComposerContent(ui, text)
        Screen.CONTACTS -> ContactsContent(ui, text)
        Screen.CONTACT_DETAIL -> ContactDetailContent(ui)
        Screen.CONTACT_EDIT -> ContactEditContent(ui, text)
        Screen.APP_LIST -> AppListContent(ui)
        Screen.APP_MORE -> MoreAppsScreen(ui)
        Screen.CALL_LOG -> CallLogContent(ui)
        Screen.SETTINGS -> SettingsMenuScreen(ui)
        Screen.SETTINGS_QUICK -> QuickContactsScreen(ui)
        Screen.DESKTOP -> DesktopScreen(ui, onDesktopLongPress)
        Screen.DESKTOP_ACTIONS -> DesktopActionsScreen(ui)
        Screen.DESKTOP_PICK -> DesktopPickScreen(ui)
        Screen.APP_SHORTCUTS -> AppShortcutScreen(ui)
        Screen.SETTINGS_QUICK_PICK -> QuickContactPickScreen(ui)
        Screen.TOOLS -> ToolsMenuScreen(ui)
        Screen.CALCULATOR -> CalculatorScreen(ui)
        Screen.CALENDAR -> CalendarScreen(ui)
        Screen.NOTE_LIST -> NoteListScreen(ui)
        Screen.NOTE_EDIT -> NoteEditScreen(ui)
        Screen.STOPWATCH -> StopwatchScreen(ui)
        Screen.WORLD_CLOCK -> WorldClockScreen(ui)
        Screen.UNIT_CONVERTER -> UnitConverterScreen(ui)
        Screen.SETTINGS_SOUND -> SoundSettingsScreen(ui)
        Screen.SETTINGS_PROFILE -> ProfileSettingsScreen(ui)
        Screen.SETTINGS_DISPLAY -> DisplaySettingsScreen(ui)
        Screen.SETTINGS_NETWORK -> NetworkSettingsScreen(ui)
        Screen.SETTINGS_BATTERY -> BatterySettingsScreen(ui)
        // v1.2.0：语音播报总开关；存储与关于已从主菜单下沉到设置分类里
        Screen.SETTINGS_TTS -> TtsSettingsScreen(ui)
        Screen.SETTINGS_ACCESSIBILITY -> AccessibilitySettingsScreen(ui)
        Screen.SETTINGS_BACKUP -> BackupScreen(ui)
        // v1.4.1：快速通话后台设置（开关 / 等待档位 / 校准 / 电池白名单 / 后台运行）
        Screen.SETTINGS_WX_CALL -> WxCallSettingsScreen(ui)
        Screen.SETTINGS_CHANGELOG -> ChangelogScreen(ui)
        Screen.FILE_MANAGER -> FileManagerScreen(ui)
        Screen.STORAGE -> StorageScreen(ui)
        Screen.ABOUT -> AboutScreen(ui)
        Screen.GAMES -> GamesMenuScreen(ui)
        Screen.SNAKE -> SnakeScreen(ui)
        Screen.TETRIS -> TetrisScreen(ui)
        Screen.MEDIA -> MediaMenuScreen(ui)
        Screen.MUSIC_LIST -> MusicListScreen(ui)
        Screen.MUSIC_PLAYER -> MusicPlayerScreen(ui)
        Screen.RECORDER -> RecorderScreen(ui)
        Screen.RECORDER_LIST -> RecorderListScreen(ui)
        Screen.VIDEO_LIST -> VideoListScreen(ui)
        Screen.VIDEO_PLAYER -> VideoPlayerScreen(
            ui = ui,
            onEnded = onVideoEnded,
            onSeekApplied = onVideoSeekApplied,
            onProgress = onVideoProgress
        )
        Screen.GALLERY_LIST -> GalleryListScreen(ui)
        Screen.GALLERY_VIEW -> GalleryViewScreen(
            ui = ui,
            onBack = onGalleryBack,
            onOpenExternal = onGalleryOpenExternal
        )
        Screen.CAMERA -> CameraScreen(
            ui,
            onPermissionTick = onCameraPermission,
            onPhotoSaved = { onCameraMediaSaved(ui.cameraVideoMode) },
            onRecordingChanged = onCameraRecording,
            onError = onCameraError
        )
        Screen.CONTROL_CENTER -> ControlCenterScreen(ui)
    }
}

@Composable
private fun StandbyContent(clock: ClockInfo, ui: UiState) {
    // 壁纸「铺满」屏幕（Crop）：宁可裁掉一点边缘，也不要在左右/上下留黑边。
    // 并且**不再盖半透明遮罩**——遮罩会把整张图压暗，看起来像隔了层灰玻璃。
    val context = androidx.compose.ui.platform.LocalContext.current
    val darkImage = remember(ui.wallpaperUri) { mutableStateOf(true) }
    // 壁纸显示开关关闭时按「无壁纸」处理，已选的图不删
    val hasWallpaper = ui.wallpaperUri.isNotEmpty() && ui.wallpaperEnabled
    // 三种情况分开：没壁纸（浅色屏底 → 墨色）、浅色壁纸（黑字）、深色壁纸（白字）。
    // 之前没壁纸时也写白字，在浅色屏底上几乎看不见，这是「半黑半白」的另一个来源。
    val textColor = when {
        !hasWallpaper -> ScreenInk
        !darkImage.value -> Color.Black
        else -> Color.White
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasWallpaper) Color.Black else Color.Transparent)
    ) {
        if (hasWallpaper) {
            coil.compose.AsyncImage(
                // allowHardware(false) 是必须的：Coil 默认给 HARDWARE 位图，
                // 而 HARDWARE 位图既不支持 getPixels()、也不能被软件 Canvas 缩放，
                // 采样一开始就抛异常——异常发生在 onSuccess 回调里，直接闪退。
                model = coil.request.ImageRequest.Builder(context)
                    .data(ui.wallpaperUri)
                    .allowHardware(false)
                    .build(),
                contentDescription = null,
                // 用户反馈壁纸四周露底（显示面积小一圈）。图本身可能带边框/留白，
                // Crop 只能铺满、不能裁边；再放大 12% 让溢出的边被屏幕圆角裁掉
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.12f
                        scaleY = 1.12f
                    },
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                onSuccess = { state ->
                    // 采样失败不影响显示：拿不到亮度就按深色壁纸处理（白字），绝不抛
                    val luminance = state.result.drawable?.averageLuminanceOrNull()
                    if (luminance != null) darkImage.value = luminance < 0.58
                }
            )
        }

        // 时间与确认条同在一个 Column 里：时间占满剩余高度、自然居中，
        // 确认条被推到底部——不会盖住日期，也不会跑到左上角
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Mono(clock.time, lcdSp(46f), textColor, FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                Mono("${clock.monthDay}  ${clock.weekday}", lcdSp(13f), textColor)
                // 唯一的动态状态是未读通知条数，没有通知时整块不占高度。
                // 颜色必须和上面两行完全一致，不能再单独调透明度
                if (ui.notifications.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Mono("${ui.notifications.size} 条通知", lcdSp(9.5f), textColor)
                }
            }

            // 常用联系人确认条：待机按了 1~9 里已绑定的数字后浮出来，
            // 只显示这一个人（用户要求「点一下就知道是谁」），绿键才真正拨出，避免误触
            ui.quickConfirmContact?.let { quick ->
                Column(
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .background(Color.Black.copy(alpha = 0.82f), RoundedCornerShape(9.dp))
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Mono(
                        text = "${quick.slot}  ${quick.name}",
                        size = lcdSp(15f),
                        color = Color.White,
                        weight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(2.dp))
                    Mono(quick.number, lcdSp(11.5f), Color.White)
                    Spacer(Modifier.height(3.dp))
                    Mono(
                        "绿键拨打 · 红键取消",
                        lcdSp(8.5f),
                        Color.White.copy(alpha = 0.75f)
                    )
                }
            }
        }
    }
}

/**
 * 估算壁纸平均亮度，用于决定主页文字用纯白还是纯黑。
 *
 * 缩到 16×16 采样，既快又不会被局部高光带偏。**任何一步出问题都返回 null**，
 * 由调用方退回默认白字——壁纸只是装饰，绝不能因为它把应用弄崩。
 *
 * 特别注意 HARDWARE 配置的位图（Coil 在 Android 8+ 默认就是这么给的）：
 * 既不能 `getPixels`，也不能被软件 `Canvas` 缩放，必须先拷成软件位图。
 */
private fun android.graphics.drawable.Drawable.averageLuminanceOrNull(): Double? = runCatching {
    val bitmap = (this as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return@runCatching null
    if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return@runCatching null

    val soft = if (bitmap.config == android.graphics.Bitmap.Config.HARDWARE) {
        bitmap.copy(android.graphics.Bitmap.Config.ARGB_8888, false) ?: return@runCatching null
    } else {
        bitmap
    }
    val side = 16
    val small = android.graphics.Bitmap.createScaledBitmap(soft, side, side, true)
    val pixels = IntArray(side * side)
    small.getPixels(pixels, 0, side, 0, 0, side, side)
    if (small !== soft) small.recycle()
    if (soft !== bitmap) soft.recycle()

    var sum = 0.0
    for (p in pixels) {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        sum += 0.299 * r + 0.587 * g + 0.114 * b
    }
    sum / pixels.size / 255.0
}.getOrNull()

@Composable
private fun MenuContent(ui: UiState) {
    // v1.2.0：主菜单支持两种视图，左软键切换。
    // 网格给「一眼看到全部九项」的人，列表给「字要大、只上下翻」的人，同一份数据两套排版。
    if (ui.menuGridView) MenuGridContent(ui.menuIndex) else MenuListContent(ui.menuIndex)
}

@Composable
private fun MenuListContent(menuIndex: Int) {
    Column(Modifier.fillMaxSize()) {
        Mono("主菜单", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(4.dp))
        EvenList(
            itemCount = MENU_ITEMS.size,
            selectedIndex = menuIndex,
            modifier = Modifier.weight(1f)
        ) { index, slot ->
            ListRow(
                title = MENU_ITEMS[index],
                subtitle = null,
                selected = index == menuIndex,
                modifier = slot
            )
        }
    }
}

/**
 * 大图标视图（v1.2.0，1×1）。
 *
 * 一屏只放一项：整块反色 + 64dp 图标 + 大字菜单名。按键机屏幕小、老人视力有限，
 * 与其把九项挤成九宫格让人眯着眼找，不如一次给一项，按一下就换下一项。
 * 九项的顺序与列表模式完全一致，切视图不会打乱肌肉记忆。
 */
@Composable
private fun MenuGridContent(menuIndex: Int) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("大图标", lcdSp(10f), ScreenDim)
            Spacer(Modifier.weight(1f))
            Mono("${menuIndex + 1}/${MENU_ITEMS.size}", lcdSp(9f), ScreenDim)
        }
        Spacer(Modifier.height(2.dp))
        val touch = LocalDisplayTouch.current
        MenuHeroCell(
            index = menuIndex,
            onTap = { touch.onRowTap(menuIndex) },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        )
    }
}

/** 一屏一项的那一格：反色底 + 大图标 + 大字，按下 OK 就是进入 */
@Composable
private fun MenuHeroCell(index: Int, onTap: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ScreenInk)
            .pointerInput(index) { detectTapGestures(onTap = { onTap?.invoke() }) }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = menuIcon(index),
            contentDescription = null,
            tint = ScreenLight,
            modifier = Modifier.size(64.dp)
        )
        Spacer(Modifier.height(8.dp))
        Mono(
            text = MENU_ITEMS[index],
            size = lcdSp(24f),
            color = ScreenLight,
            weight = FontWeight.Bold,
            align = TextAlign.Center
        )
        Spacer(Modifier.height(2.dp))
        Mono(
            text = "OK 打开 · 方向键换一项",
            size = lcdSp(9f),
            color = ScreenLight.copy(alpha = 0.7f),
            align = TextAlign.Center
        )
    }
}

private fun menuIcon(index: Int) = when (index) {
    0 -> Icons.Default.Email
    1 -> Icons.Default.Person
    2 -> Icons.Default.Call
    3 -> Icons.Default.Build
    4 -> Icons.Default.Star
    5 -> Icons.Default.PlayArrow
    6 -> Icons.Default.Settings
    7 -> Icons.Default.List
    8 -> Icons.Default.Menu       // 我的应用
    9 -> Icons.Default.Search     // 搜索（v1.4.0）
    10 -> Icons.Default.PlayArrow // 看电视（v1.4.1）
    else -> Icons.Default.Add     // 更多应用（v1.4.1 起下标 11）
}

@Composable
private fun DialContent(number: String) {
    // 号码变长时逐级缩小字号，避免单行溢出被截断
    val size = when {
        number.length > 14 -> lcdSp(16f)
        number.length > 10 -> lcdSp(20f)
        else -> lcdSp(26f)
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (number.isEmpty()) {
            Mono("输入号码", lcdSp(20f), ScreenDim)
        } else {
            Mono(number, size, ScreenInk, FontWeight.Bold)
        }
    }
}

/**
 * 信息编辑界面：顶部左侧显示正在拼的拼音，右侧是输入模式与字数；
 * 候选栏在标题下方占一行，正文自动换行并跟随输入滚到底部。
 *
 * v1.1.0：收件人与正文都是真实的 `BasicTextField`（见 [LcdInput]）。
 * 屏幕上仍然只有 T9 键盘可用，但输入框本身是标准的——点一下就能调出系统键盘，
 * 接上硬件键盘也能直接打字，拼音缓冲与正文不会再出现「看着在输入却不收字」。
 */
@Composable
private fun MessageComposerContent(ui: UiState, text: TextActions) {
    val scroll = rememberScrollState()
    LaunchedEffect(ui.messageText) {
        // 等一帧让新的文本参与布局，maxValue 才是最新值
        withFrameNanos { }
        scroll.animateScrollTo(scroll.maxValue)
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("信息", lcdSp(11f), ScreenDim)
            if (ui.pinyinDigits.isNotEmpty()) {
                Spacer(Modifier.width(6.dp))
                // 拼音缓冲比字数更重要，放左边最高优先级的位置
                Mono(ui.pinyinTitle, lcdSp(11f), ScreenInk, FontWeight.Bold)
            }
            Spacer(Modifier.weight(1f))
            Mono(ui.inputModeLabel, lcdSp(10f), ScreenDim)
            Spacer(Modifier.width(6.dp))
            Mono("${ui.messageText.length}字", lcdSp(10f), ScreenDim)
        }
        // 收件人栏：焦点在这里时高亮，输入的是纯号码；长按 OK 切到正文
        Spacer(Modifier.height(3.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Mono("收件人", lcdSp(10f), if (ui.smsRecipientFocused) ScreenInk else ScreenDim)
            Spacer(Modifier.width(6.dp))
            LcdInput(
                value = ui.smsRecipient,
                onValueChange = text.onSmsRecipient,
                placeholder = "输入号码",
                fontSize = lcdSp(11f),
                active = ui.smsRecipientFocused,
                bold = ui.smsRecipientFocused,
                keyboardType = KeyboardType.Phone,
                modifier = Modifier.weight(1f)
            )
        }
        if (ui.dialMatchedName.isNotEmpty()) {
            Mono("联系人：${ui.dialMatchedName}", lcdSp(9f), ScreenDim)
        }
        Spacer(Modifier.height(2.dp))
        HairLine()
        PinyinBar(ui)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(scroll)
                .padding(top = 4.dp)
        ) {
            LcdInput(
                value = ui.messageText,
                onValueChange = text.onDraft,
                placeholder = "输入内容",
                fontSize = lcdSp(12f),
                active = !ui.smsRecipientFocused,
                singleLine = false
            )
        }
    }
}

@Composable
private fun ContactsContent(ui: UiState, text: TextActions) {
    val visible = ui.visibleContacts
    when {
        ui.permission == PermissionState.DENIED -> MessageBlock(
            title = "需要通讯录权限",
            detail = "授权后才能列出本机联系人"
        )
        ui.contactsLoading -> MessageBlock(title = "读取中", detail = "正在查询本机联系人")
        ui.contacts.isEmpty() && !ui.contactMenuOpen ->
            MessageBlock(title = "暂无联系人", detail = "左软键「选项」可添加联系人")
        else -> Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 搜索框：T9 数字与系统键盘打进来的文字共用同一个查询串，
                // 右边只报命中条数，不再把条件重复写两遍
                Mono("搜", lcdSp(9f), ScreenDim)
                Spacer(Modifier.width(3.dp))
                LcdInput(
                    value = ui.contactQuery,
                    onValueChange = text.onContactQuery,
                    placeholder = "姓名或数字",
                    fontSize = lcdSp(10f),
                    // 进通讯录不抢焦点：这里主要靠上下键翻列表，点一下搜索框才进输入态
                    active = false,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(4.dp))
                Mono("${visible.size} 条", lcdSp(9f), ScreenDim)
            }
            Spacer(Modifier.height(2.dp))
            if (ui.contactMenuOpen) {
                // 选项菜单：上下键选择、OK 确认、右软键收起
                val options = listOf("添加联系人", "编辑联系人", "删除联系人")
                LcdList(
                    itemCount = options.size,
                    selectedIndex = ui.contactMenuIndex,
                    modifier = Modifier.weight(1f)
                ) { index ->
                    ListRow(
                        title = options[index],
                        subtitle = "",
                        selected = index == ui.contactMenuIndex
                    )
                }
            } else if (visible.isEmpty()) {
                MessageBlock(title = "无匹配联系人", detail = "没有匹配的姓名")
            } else {
                LcdList(
                    itemCount = visible.size,
                    selectedIndex = ui.contactIndex,
                    modifier = Modifier.weight(1f)
                ) { index ->
                    val contact = visible[index]
                    ListRow(
                        title = contact.name,
                        subtitle = contact.number,
                        selected = index == ui.contactIndex
                    )
                }
            }
        }
    }
}

@Composable
private fun ContactDetailContent(ui: UiState) {
    val contact = ui.selectedContact
    if (contact == null) {
        MessageBlock(title = "联系人已失效", detail = "列表已刷新，请重新选择")
        return
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center
    ) {
        Mono("姓名", lcdSp(9f), ScreenDim)
        Mono(contact.name, lcdSp(18f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Mono("号码", lcdSp(9f), ScreenDim)
        Mono(contact.number, lcdSp(15f), ScreenInk)
    }
}

/**
 * 联系人编辑：姓名与号码都是真实输入框（[LcdInput]），`OK/上下` 切换字段时焦点跟着走。
 * 姓名仍可用 T9 拼音打（2–9 攒音、1 选字），号码栏用数字键或系统键盘都行。
 */
@Composable
private fun ContactEditContent(ui: UiState, text: TextActions) {
    Column(Modifier.fillMaxSize()) {
        Mono(if (ui.editingContactId == 0L) "新增联系人" else "编辑联系人", lcdSp(11f), ScreenDim)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mono("姓名", lcdSp(10f), if (ui.editingContactField == 0) ScreenInk else ScreenDim)
            Spacer(Modifier.width(6.dp))
            // 只显示已经定下来的字；拼音缓冲单独一行，不要和姓名拼在一起（看起来像乱码）
            LcdInput(
                value = ui.editingContactName,
                onValueChange = text.onEditingName,
                placeholder = "（按数字打拼音）",
                fontSize = lcdSp(13f),
                active = ui.editingContactField == 0,
                bold = ui.editingContactField == 0,
                modifier = Modifier.weight(1f)
            )
        }
        if (ui.editingContactField == 0 && ui.pinyinDigits.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Mono("拼音 ${ui.pinyinTitle}  按 1 选字", lcdSp(9f), ScreenDim)
        }
        if (ui.editingContactField == 0 && ui.candidates.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Mono(
                ui.candidates.mapIndexed { i, c ->
                    if (i == ui.candidateCursor) "[$c]" else c
                }.joinToString(" "),
                lcdSp(10f), ScreenInk
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mono("号码", lcdSp(10f), if (ui.editingContactField == 1) ScreenInk else ScreenDim)
            Spacer(Modifier.width(6.dp))
            LcdInput(
                value = ui.editingContactNumber,
                onValueChange = text.onEditingNumber,
                placeholder = "（按数字输入）",
                fontSize = lcdSp(13f),
                active = ui.editingContactField == 1,
                bold = ui.editingContactField == 1,
                keyboardType = KeyboardType.Phone,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        Mono("OK/上下 切换 · 左保存 · 右退格 · 红键退出", lcdSp(8f), ScreenDim)
    }
}

/**
 * 我的应用（v1.3.1）。
 *
 * 两种视图，**左右方向键切换**：
 * - 常用页（默认）：2 列 × 3 行格子，最多 6 个置顶应用，一屏放满不滚动。
 *   老人常用的就那几个，打开就能按，不用在几十项里翻。
 * - 全部页：原来的列表形态，可滚动，数字键搜索。
 *
 * 上下键在两页里都是**流式走**（1→2→3…），不为「2 列」单独设计横向移动——
 * 按键机用户对「一列列往下」没有直觉，流式更省心；分两列是为了格子够宽、字够大。
 */
@Composable
private fun AppListContent(ui: UiState) {
    val visible = ui.visibleAppList
    Column(Modifier.fillMaxSize()) {
        AppListTabs(ui)
        Spacer(Modifier.height(3.dp))
        when {
            ui.appListLoading -> MessageBlock(title = "读取中", detail = "正在扫描已安装的应用")
            ui.appView == APP_VIEW_PINNED -> PinGrid(ui)
            visible.isEmpty() -> MessageBlock(title = "没有应用", detail = "按数字键搜索应用名称")
            else -> LcdList(
                itemCount = visible.size,
                selectedIndex = ui.appIndex,
                modifier = Modifier.weight(1f)
            ) { index ->
                val app = visible[index]
                ListRow(
                    title = app.label,
                    subtitle = app.packageName,
                    selected = index == ui.appIndex
                )
            }
        }
        if (ui.appView == APP_VIEW_ALL && ui.appQuery.isEmpty()) {
            Mono("按选项键可把常用应用置顶 · 左右键切回常用", lcdSp(8.5f), ScreenDim)
        }
    }
}

/** 顶部页签：当前页实心加粗，另一页压暗；中间的 ←→ 提示这里可以切 */
@Composable
private fun AppListTabs(ui: UiState) {
    val pinned = ui.pinnedAppList.size
    val all = ui.visibleAppList.size
    val onPinned = ui.appView == APP_VIEW_PINNED
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Mono(
            text = "常用 $pinned",
            size = lcdSp(10f),
            color = if (onPinned) ScreenInk else ScreenDim.copy(alpha = 0.65f),
            weight = if (onPinned) FontWeight.Bold else FontWeight.Normal
        )
        Spacer(Modifier.weight(1f))
        // 切换提示：常用页「到顶再按▲」，全部页「◀ 回常用」
        Mono(if (onPinned) "▲顶切换" else "◀回常用", lcdSp(8f), ScreenDim.copy(alpha = 0.7f))
        Spacer(Modifier.weight(1f))
        Mono(
            text = if (ui.appQuery.isEmpty()) "全部 $all" else "搜 ${ui.appQuery}  $all",
            size = lcdSp(10f),
            color = if (onPinned) ScreenDim.copy(alpha = 0.65f) else ScreenInk,
            weight = if (onPinned) FontWeight.Normal else FontWeight.Bold
        )
    }
}

/** 常用页：2 列格子，按实际数量均分整屏高度 */
@Composable
private fun PinGrid(ui: UiState) {
    val items = ui.pinnedAppList
    if (items.isEmpty()) {
        MessageBlock(title = "还没有常用应用", detail = "在全部页选中应用，按左软键「置顶」")
        return
    }
    // v1.3.3：3 列 × 3 行（最多 9 个）。行数**固定 3 行**：
    // 按实际数量算的话，置顶只有 3 个时那一行会占满整屏，格子被拉成长条
    val rows = 3
    Column(Modifier.fillMaxSize()) {
        for (r in 0 until rows) {
            Row(Modifier.fillMaxWidth().weight(1f)) {
                for (c in 0 until 3) {
                    val index = r * 3 + c
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(3.dp)
                    ) {
                        if (index < items.size) {
                            val touch = LocalDisplayTouch.current
                            PinCell(
                                items[index],
                                selected = index == ui.pinIndex,
                                onTap = { touch.onRowTap(index) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinCell(app: AppInfo, selected: Boolean, onTap: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(app.packageName) { detectTapGestures(onTap = { onTap?.invoke() }) }
            .background(if (selected) ScreenInk else Color.Transparent, RoundedCornerShape(7.dp))
            .border(
                1.dp,
                if (selected) ScreenInk else ScreenInk.copy(alpha = 0.22f),
                RoundedCornerShape(7.dp)
            )
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AppIcon(app.packageName, app.label, 34.dp)
        Spacer(Modifier.height(6.dp))
        ScrollingText(
            text = app.label,
            size = lcdSp(11f),
            color = if (selected) ScreenLight else ScreenInk,
            weight = FontWeight.Bold
        )
    }
}

/**
 * 应用图标：子线程取 `Drawable` 再画成位图，避免在 Compose 绘制路径里读 PackageManager
 * （那是 Binder 调用，几十个应用逐个读会掉帧）。取不到就退回「首字」占位，不留空白。
 */
@Composable
internal fun AppIcon(packageName: String, label: String, size: Dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val icon by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        null,
        packageName
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val w = drawable.intrinsicWidth.coerceIn(1, 192)
                val h = drawable.intrinsicHeight.coerceIn(1, 192)
                val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                drawable.setBounds(0, 0, w, h)
                drawable.draw(android.graphics.Canvas(bitmap))
                bitmap.asImageBitmap()
            }.getOrNull()
        }
    }
    val image = icon
    if (image != null) {
        androidx.compose.foundation.Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier.size(size)
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .background(ScreenDim.copy(alpha = 0.18f), RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            Mono(label.take(1), lcdSp(11f), ScreenDim, FontWeight.Bold)
        }
    }
}

@Composable
private fun CallLogContent(ui: UiState) {
    if (ui.callLogs.isEmpty()) {
        MessageBlock(title = "暂无通话记录", detail = "拨号后会记录在这里")
        return
    }
    Column(Modifier.fillMaxSize()) {
        Mono("通话记录", lcdSp(10f), ScreenDim)
        Spacer(Modifier.height(2.dp))
        LcdList(
            itemCount = ui.callLogs.size,
            selectedIndex = ui.callLogIndex,
            modifier = Modifier.weight(1f)
        ) { index ->
            val record = ui.callLogs[index]
            ListRow(
                title = record.number,
                subtitle = "${formatCallTime(record.timestamp)} ${record.type}",
                selected = index == ui.callLogIndex
            )
        }
    }
}

internal fun onOff(value: Boolean): String = if (value) "开" else "关"

/**
 * 可滚动列表：交给 LazyColumn 按真实可用高度排布，选中项一旦移出视口就滚回来。
 * 之前按「一屏几行」估算窗口，屏幕一矮末项就会被画到容器外裁掉，这里彻底不依赖估算。
 */
@Composable
internal fun LcdList(
    itemCount: Int,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    item: @Composable (Int) -> Unit
) {
    val state = rememberLazyListState()
    LaunchedEffect(selectedIndex, itemCount) {
        if (itemCount == 0) return@LaunchedEffect
        val target = selectedIndex.coerceIn(0, itemCount - 1)
        val visible = state.layoutInfo.visibleItemsInfo
        if (visible.isEmpty()) {
            // 首帧还没测量完，先定位到选中项附近，避免它停在视口之外
            state.scrollToItem((target - 1).coerceAtLeast(0))
            return@LaunchedEffect
        }
        if (target < visible.first().index || target > visible.last().index) {
            state.animateScrollToItem(target)
        }
    }
    // clipToBounds 必须有：大字模式下列表经常要滚动，半行内容会滚到列表区域之上，
    // 不裁剪就会画到上面的标题/路径行上去（看起来像文字重叠）
    val touch = LocalDisplayTouch.current
    Box(modifier.clipToBounds()) {
        LazyColumn(modifier = Modifier.fillMaxSize(), state = state) {
            items(count = itemCount) { index ->
                // v1.4.0 触摸：点中某一项 = 把光标移到该项并按确认（走和实体键同一个 ViewModel 入口）
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(index, itemCount) {
                            detectTapGestures(onTap = { touch.onRowTap(index) })
                        }
                ) { item(index) }
            }
        }
        // 条目超出可视区时，在右缘画一条细指示条：
        // 半行显示是列表滚动的正常表现，有了指示条用户才知道下面还有内容
        Canvas(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(2.dp)
        ) {
            val total = itemCount
            val visible = state.layoutInfo.visibleItemsInfo
            if (visible.size in 1 until total) {
                val barRatio = visible.size / total.toFloat()
                val barHeight = size.height * barRatio
                val scrollRange = (total - visible.size).coerceAtLeast(1)
                val scrollRatio = (visible.first().index / scrollRange.toFloat()).coerceIn(0f, 1f)
                drawRect(
                    color = ScreenInk.copy(alpha = 0.35f),
                    topLeft = Offset(0f, (size.height - barHeight) * scrollRatio),
                    size = Size(size.width, barHeight)
                )
            }
        }
    }
}

/**
 * 索引型菜单容器。行高恒定为「标题字号 × 行高系数 + 内边距」，内容垂直居中，永不压缩。
 * 视口装得下就均分空白铺满一屏，装不下就整体滚动并让选中项始终可见。
 * 这样无论屏幕多矮、字号多大，都不会出现文字被压扁或最后一项只露半截。
 */
@Composable
internal fun EvenList(
    itemCount: Int,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    item: @Composable (Int, Modifier) -> Unit
) {
    if (itemCount <= 0) return
    val lcdScale = LocalUiScale.current.lcd
    val touch = LocalDisplayTouch.current
    val rowHeight = (12f * lcdScale * 2.1f + 2f).dp
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    BoxWithConstraints(modifier) {
        if (rowHeight * itemCount <= maxHeight) {
            // 行高最多放宽到基准的 1.25 倍，剩下的空间上下均分留白。
            // 之前用 SpaceEvenly 均分，两项菜单被拉到屏幕两端，中间空出一大片；
            // 放宽太多又会让选中条变成厚厚的色块，这个倍数刚好是普通列表的观感。
            val slotHeight = minOf(maxHeight / itemCount, rowHeight * 1.25f)
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center
            ) {
                repeat(itemCount) { index ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(index, itemCount) {
                                detectTapGestures(onTap = { touch.onRowTap(index) })
                            }
                            .height(slotHeight),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        item(index, Modifier.fillMaxSize())
                    }
                }
            }
        } else {
            LaunchedEffect(selectedIndex, itemCount) {
                // 等一帧让滚动容器测量出 maxValue，否则首次滚动无效
                withFrameNanos { }
                val rowPx = with(density) { rowHeight.toPx() }.toInt()
                scroll.animateScrollTo((selectedIndex * rowPx).coerceIn(0, scroll.maxValue))
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
            ) {
                repeat(itemCount) { index ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(index, itemCount) {
                                detectTapGestures(onTap = { touch.onRowTap(index) })
                            }
                            .height(rowHeight),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        item(index, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

/** 动作按钮行：视觉上与开关行区分，选中时反色 */
@Composable
internal fun ActionRow(
    label: String,
    focused: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(label) { detectTapGestures(onTap = { onClick?.invoke() }) }
            .padding(vertical = 3.dp)
            .background(if (focused) ScreenInk else Color.Transparent, RoundedCornerShape(4.dp))
            .border(1.dp, ScreenInk, RoundedCornerShape(4.dp))
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Mono(
            text = label,
            lcdSp(11f),
            if (focused) ScreenLight else ScreenInk,
            FontWeight.Bold
        )
    }
}

@Composable
internal fun ListRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (selected) ScreenInk else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Mono(
            text = if (selected) ">" else " ",
            lcdSp(10f),
            if (selected) ScreenLight else ScreenDim
        )
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            // 标题一律交给 ScrollingText：超长时自动滚，不超长就是普通单行，调用方无需关心
            ScrollingText(
                text = title,
                size = lcdSp(12f),
                color = if (selected) ScreenLight else ScreenInk,
                weight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
            if (subtitle != null) {
                Mono(
                    text = subtitle,
                    lcdSp(9f),
                    if (selected) ScreenLight else ScreenDim
                )
            }
        }
    }
}

/**
 * 单行紧凑行：标题在左、取值在右。
 * 按键机的设置界面就是这个排法——一屏能放 6~8 项，比两行式省一半高度。
 *
 * [dense] 再压一号字，给「一屏必须放下九行」的控制中心用；
 * 字号来自同一个换算函数，跟着用户的缩放档位走，不是写死的绝对大小。
 */
@Composable
internal fun ValueRow(
    title: String,
    value: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    dense: Boolean = false,
    /** 非 null 时右侧显示 MIUIx Switch（替代文字值）：触摸开关与按 OK 走同一个动作 */
    toggle: Boolean? = null,
    onToggle: (() -> Unit)? = null,
    /** Switch 是否可用（例如省电模式下振动被锁） */
    toggleEnabled: Boolean = true
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (selected) ScreenInk else Color.Transparent)
            .padding(horizontal = 6.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Mono(
            text = if (selected) ">" else " ",
            lcdSp(if (dense) 9f else 10f),
            if (selected) ScreenLight else ScreenDim
        )
        Spacer(Modifier.width(4.dp))
        Mono(
            text = title,
            lcdSp(if (dense) 10.5f else 12f),
            when {
                selected -> ScreenLight
                muted -> ScreenDim
                else -> ScreenInk
            },
            if (selected) FontWeight.Bold else FontWeight.Normal
        )
        Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(4.dp))
        if (toggle != null) {
            // Switch 自身消耗点击（onCheckedChange → 同一个开关动作），
            // 行级点击由 EvenList 的 pointerInput 转发，二选一不会重复触发
            // 选中行是深色底（ScreenInk），Switch 的轨道/指针也是深色系，直接画会看不见；
            // 选中时给它垫一层浅色胶囊底，两种状态都清楚
            Box(
                modifier = Modifier
                    .then(
                        if (selected) {
                            Modifier
                                .background(ScreenLight, RoundedCornerShape(50))
                                .padding(horizontal = 4.dp, vertical = 3.dp)
                        } else {
                            Modifier
                        }
                    )
                    .scale(0.78f)
            ) {
                Switch(
                    checked = toggle,
                    onCheckedChange = if (toggleEnabled) {
                        { onToggle?.invoke() }
                    } else {
                        null
                    },
                    enabled = toggleEnabled
                )
            }
        } else {
            Mono(
                text = value,
                lcdSp(if (dense) 9.5f else 11f),
                if (selected) ScreenLight else ScreenDim
            )
        }
    }
}

/** 空态 / 错误态 / 加载态的统一排版：一句主文案 + 一句操作指引 */
@Composable
internal fun MessageBlock(title: String, detail: String) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Mono(title, lcdSp(13f), ScreenInk, FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Mono(detail, lcdSp(9f), ScreenDim)
    }
}

@Composable
private fun HintLine(hint: String?) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        contentAlignment = Alignment.Center
    ) {
        if (hint != null) {
            Box(
                modifier = Modifier
                    .background(ScreenInk.copy(alpha = 0.14f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Mono(hint, lcdSp(9f), ScreenInk)
            }
        }
    }
}

/**
 * 屏幕底部软键栏：等宽三栏。
 * 左、中、右分别对应键盘上的「选项」「OK」「返回」三个键，
 * 每一格文字都居中，宽度相同——按键机的软键提示本来就是按实体键位置排的。
 */
@Composable
private fun SoftKeyBar(left: String, center: String, right: String) {
    val touch = LocalDisplayTouch.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // v1.4.0 触摸：底部三个软键文字就是三颗实体软键的屏幕投影，点在字上等于按下对应软键
        SoftKeyLabel(left, Modifier.weight(1f)) { touch.onSoftLeft() }
        SoftKeyLabel(center, Modifier.weight(1f)) { touch.onConfirm() }
        SoftKeyLabel(right, Modifier.weight(1f)) { touch.onSoftRight() }
    }
}

/** 软键文字格：整格可点，纵向多留 4dp 命中区，老人手指更好按 */
@Composable
private fun SoftKeyLabel(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .pointerInput(text) { detectTapGestures(onTap = { onClick() }) }
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Mono(
            text = text,
            size = lcdSp(10.5f),
            color = ScreenInk,
            weight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth(),
            align = TextAlign.Center
        )
    }
}

@Composable
internal fun HairLine() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(ScreenInk.copy(alpha = 0.3f))
    )
}

/** 等宽字体的统一出口：液晶屏只用这一种字型，行高也统一 */
@Composable
internal fun Mono(
    text: String,
    size: TextUnit,
    color: Color,
    weight: FontWeight = FontWeight.Normal,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start,
    lineHeight: TextUnit = TextUnit.Unspecified
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = weight,
        fontFamily = FontFamily.Monospace,
        textAlign = align,
        lineHeight = lineHeight,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/** 多行正文：与 Mono 同字型，但允许换行、加大行距 */
@Composable
internal fun MonoBlock(text: String, size: TextUnit, color: Color) {
    Text(
        text = text,
        color = color,
        fontSize = size,
        lineHeight = size * 1.4f,
        fontFamily = FontFamily.Monospace
    )
}

// ------------------------------------------------------------------ 时间

private data class ClockInfo(
    val time: String,
    val monthDay: String,
    val weekday: String
)

private val timeFormat = SimpleDateFormat("HH:mm", Locale.CHINA)
/** 状态栏上栏左边：日期 */
private val stampDateFormat = SimpleDateFormat("yyyy年M月d日", Locale.CHINA)
/** 状态栏上栏右边：时间，用户要求精确到秒 */
private val stampTimeFormat = SimpleDateFormat("HH:mm:ss", Locale.CHINA)
private val dateFormat = SimpleDateFormat("M月d日", Locale.CHINA)
private val weekdays = arrayOf("星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六")
private val callTimeFormat = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)

private fun formatCallTime(timestamp: Long): String = callTimeFormat.format(Date(timestamp))

/** 5 秒刷新一次即可满足分钟级显示，同时不会让待机界面持续唤醒重绘 */
@Composable
private fun rememberClock(): ClockInfo {
    var clock by remember { mutableStateOf(readClock()) }
    LaunchedEffect(Unit) {
        while (true) {
            clock = readClock()
            delay(CLOCK_REFRESH_MS)
        }
    }
    return clock
}

private fun readClock(): ClockInfo {
    val now = Date()
    val calendar = Calendar.getInstance()
    calendar.time = now
    return ClockInfo(
        time = timeFormat.format(now),
        monthDay = dateFormat.format(now),
        weekday = weekdays[calendar.get(Calendar.DAY_OF_WEEK) - 1]
    )
}
