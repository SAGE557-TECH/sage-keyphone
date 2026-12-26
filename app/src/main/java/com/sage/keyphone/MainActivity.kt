package com.sage.keyphone

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.sage.keyphone.logic.PhoneViewModel
import com.sage.keyphone.ui.PhoneScreen
import com.sage.keyphone.ui.onboarding.FullScreenPermissionGuide
import com.sage.keyphone.ui.theme.RetroPhoneTheme
import com.sage.keyphone.util.CrashLogger
import com.sage.keyphone.util.PermissionManager
import com.sage.keyphone.util.SystemIntents
import com.sage.keyphone.util.TTSManager

/**
 * 唯一 Activity。竖屏锁定在 Manifest 里声明，界面全由 Compose 绘制。
 * 权限申请与系统文件选择器必须挂在 Activity 的生命周期上，所以由这里注册，
 * 再把入口以 lambda 交给界面。
 *
 * 首次启动（或恢复出厂设置之后）先渲染全屏触控引导，
 * 引导走完才渲染按键机界面；两者互斥，不会同时出现键盘。
 */
class MainActivity : ComponentActivity() {

    private val viewModel: PhoneViewModel by viewModels()

    // ---------------------------------------------------------------- 物理绿/红键
    private val mainHandler = Handler(Looper.getMainLooper())
    private var redLongPressFired = false
    private val redLongPress = Runnable {
        redLongPressFired = true
        finish()
    }

    /**
     * 物理拨号键 / 挂断键：绿键统一交给 ViewModel 的全局逻辑；
     * 红键短按 = onRedKey（编辑态返回、其它界面回主页），长按 = 退出应用。
     * 引导阶段（全屏触控）不接管物理键，避免干扰引导流程。
     */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (onboardingDone) {
            when (keyCode) {
                KeyEvent.KEYCODE_CALL -> {
                    viewModel.onGreenKey()
                    return true
                }
                KeyEvent.KEYCODE_ENDCALL -> {
                    if (event?.repeatCount == 0) {
                        redLongPressFired = false
                        mainHandler.postDelayed(redLongPress, RED_LONG_PRESS_MS)
                    }
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (onboardingDone && keyCode == KeyEvent.KEYCODE_ENDCALL) {
            mainHandler.removeCallbacks(redLongPress)
            if (!redLongPressFired) viewModel.onRedKey()
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    // ---------------------------------------------------------------- 引导状态
    // 引导进度放这里而不是 Composable 内部：权限结果回调与 onResume 都发生在 Activity 侧，
    // 状态放在同一处，这些回调才能直接推进步骤。

    /** 引导是否已完成；false 时渲染全屏引导，true 时渲染按键机 */
    private var onboardingDone by mutableStateOf(false)

    private var guideStep by mutableStateOf(PermissionManager.Step.WELCOME)

    /** 引导页上的提示文字（权限被拒等） */
    private var guideNotice by mutableStateOf("")

    /**
     * 引导最后一页的「语音播报」开关。
     * 与设置页共用同一个偏好键（PermissionManager.KEY_TTS_ENABLED），
     * 这样在引导里打开之后，进到界面立刻就是开的，不用再去设置里点一次。
     */
    private var ttsOn by mutableStateOf(false)

    /** 引导页语音开关：落盘 + 当场初始化 / 释放引擎，与设置页行为一致 */
    private fun onToggleTts() {
        val next = !ttsOn
        ttsOn = next
        PermissionManager.setTtsEnabled(this, next)
        TTSManager.setEnabled(this, next)
        if (next) TTSManager.speak("语音播报已开启")
    }

    /** 引导页「一键允许」：申请全部运行时权限，结果回来后无论允许与否都进入下一步 */
    private val guidePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.any { !it }) {
                guideNotice = "部分权限未允许，可在系统设置里补开"
            }
            advanceGuide()
        }

    private val contactsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onContactsPermissionResult(granted)
        }

    /** 只给「直接拨号」开关用；关闭时永远不会走到这里 */
    private val callPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onCallPermissionResult(granted)
        }

    /**
     * 媒体界面里临时发现没权限时的申请入口（引导阶段走的是 guidePermissionLauncher）。
     * 三个权限一次申请，任一允许都算给了——Android 13 起允许用户只开图片或只开音乐。
     */
    private val mediaPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            viewModel.onMediaPermissionResult(result.values.any { it })
        }

    /** 录音是单个权限，和媒体那组分开申请：用户可能只想给麦克风不想给相册 */
    private val recordPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onRecordPermissionResult(granted)
        }

    /**
     * 通知权限：只影响通知栏能不能显示音乐控制，拒绝也照常后台播放，
     * 所以给它单独一路，不塞进首次引导。
     */
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onNotificationPermissionResult(granted)
        }

    /** 读短信权限：短信箱只读，不涉及发送 */
    private val smsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onSmsPermissionResult(granted)
        }

    /**
     * 系统文件选择器在 v1.2.0 已随「设置-文件管理」一起退场：
     * 现在是真的文件管理器，直接浏览目录，不再需要把文件「导入」成一行名字。
     */

    /** CameraX 需要 CAMERA 运行时权限；相机页发现没给时由这里申请 */
    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            viewModel.onCameraPermissionResult(granted)
        }

    /** 壁纸选择器：GetContent 拿到 Uri 交给 ViewModel 持久化，不复制文件 */
    private val wallpaperPickerLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            viewModel.onWallpaperPicked(uri)
        }

    /** 数据备份导出（v1.3.8）：系统文件保存框选位置，文件名由 ViewModel 侧场景给出建议名 */
    private val backupExportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
            viewModel.onBackupExportFile(uri)
        }

    /** 数据备份导入（v1.3.8）：任意文件都能选进来，格式由 BackupCodec 校验 */
    private val backupImportLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            viewModel.onBackupImportFile(uri)
        }

    /**
     * 按手机密度渲染（v1.3.0）。
     *
     * 问题：屏幕宽度一旦跨过 600dp（`sw600dp`），系统就按平板处理。平板每寸的 dp 更多，
     * 同样写 `lcdSp(12f)` 的字在物理尺寸上会明显偏小——在 600×1066dp 的设备上，
     * 整个界面像被「缩小」了一样，按键机该有的大字完全没有。
     *
     * 做法：把密度整体放大，让可用宽度回到手机范围（约 [PHONE_WIDTH_DP] dp），
     * 于是所有 dp/dp 字号按手机的比例渲染，平板上看起来就是一台放大的按键机。
     * 窄屏设备（普通手机）不做任何调整，行为与之前完全一致。
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(phoneScaledContext(newBase))
    }

    private fun phoneScaledContext(base: Context): Context {
        val config = Configuration(base.resources.configuration)
        val widthDp = config.screenWidthDp
        if (widthDp < TABLET_WIDTH_DP) return base
        // 按比例放大密度：600dp 宽 → 400dp，元素整体放大 1.5 倍
        val factor = widthDp.toFloat() / PHONE_WIDTH_DP
        config.densityDpi = (config.densityDpi * factor).toInt()
        return base.createConfigurationContext(config)
    }

    /**
     * v1.3.4：动态注册的 INSTALL_SHORTCUT 接收器。
     * Manifest 里的静态 receiver 在 Android 8+ 收不到隐式广播——OPPO 上其他第三方桌面能收到
     * 「微信 → 添加到桌面」，靠的就是运行时注册（动态 receiver 不受该限制）。
     */
    /** v1.3.4：作为默认桌面监听 pinned 快捷方式变化（微信「添加到桌面」走 requestPinShortcut） */
    private val shortcutCallback = object : android.content.pm.LauncherApps.Callback() {
        // 真机实测：部分 ROM（微信反复刷新动态快捷方式时）会以 ~170ms 的周期不停回调
        // onShortcutsChanged，且每次给的都是**同一份完整列表**。回调里若直接同步，
        // 就变成 getShortcuts → 系统再回调 → 再 getShortcuts 的自激循环：主线程被打断、
        // 桌面图标退化成文字占位、启动变慢。用内容签名 + 节流挡掉无效回调。
        private var lastSignature: String? = null

        override fun onPackageRemoved(packageName: String, user: android.os.UserHandle) {}
        override fun onPackageAdded(packageName: String, user: android.os.UserHandle) {}
        override fun onPackageChanged(packageName: String, user: android.os.UserHandle) {}
        override fun onPackagesAvailable(names: Array<String>, user: android.os.UserHandle, replacing: Boolean) {}
        override fun onPackagesUnavailable(names: Array<String>, user: android.os.UserHandle, replacing: Boolean) {}
        override fun onShortcutsChanged(
            packageName: String,
            shortcuts: MutableList<android.content.pm.ShortcutInfo>,
            user: android.os.UserHandle
        ) {
            val signature = packageName + "|" + shortcuts.joinToString(",") {
                it.id + ":" + it.isPinned
            }
            // 内容完全没变就没有任何状态需要同步；回前台的 onHostResume 另有兜底同步
            if (signature == lastSignature) return
            lastSignature = signature

            // v1.4.1：回调常驻（onCreate/onDestroy），后台也能收到微信「添加到桌面」。
            // 这里不做黑名单解除：shortcuts 是该包的**完整列表**而不是变化差量，无条件 unignore
            // 会把用户删掉的所有格子一起复活。"新出现的 pin" 由 ShortcutKit.syncPinned 用
            // seen 集合判定，"用户明确点添加" 由确认页 accept 传 forceKeys 判定。
            runCatching {
                val pinned = shortcuts.filter { it.isPinned }
                android.util.Log.d(
                    "SageShortcut",
                    "onShortcutsChanged pkg=$packageName pinned=${pinned.joinToString { it.id.takeLast(6) }}"
                )
            }
            viewModel.syncAndReloadDesktop()
        }
    }

    private val dynamicShortcutReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
            if (intent.action != com.sage.keyphone.util.ShortcutKit.ACTION_INSTALL_SHORTCUT) return
            com.sage.keyphone.util.ShortcutKit.handleInstall(context, intent)
            viewModel.onDesktopStoreChanged()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 尽早装：越早装到，越能抓到启动阶段的崩溃
        CrashLogger.install(this)
        // 调试后门：debug 下用广播直达任意界面（release 里 BuildConfig.DEBUG=false，不会生效）
        if (com.sage.keyphone.BuildConfig.DEBUG) {
            com.sage.keyphone.util.DebugBridge.navigate = { viewModel.debugNavigate(it) }
            com.sage.keyphone.util.DebugBridge.resetOnboarding = { viewModel.debugResetOnboarding() }
        }
        // B2：回调改在 onCreate 注册一次、onDestroy 注销（成对，不再每回前台重复注册）；
        // 常驻注册才能在应用处于后台时也收到微信的快捷方式变化（重加已删的联系人快捷方式）
        runCatching {
            getSystemService(android.content.pm.LauncherApps::class.java)?.registerCallback(
                shortcutCallback,
                android.os.Handler(android.os.Looper.getMainLooper())
            )
        }
        // v1.3.4：动态注册 INSTALL_SHORTCUT 接收（补 Manifest 静态注册在 8+ 收不到隐式广播的缺口）
        val installFilter = android.content.IntentFilter(
            com.sage.keyphone.util.ShortcutKit.ACTION_INSTALL_SHORTCUT
        )
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(dynamicShortcutReceiver, installFilter, android.content.Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(dynamicShortcutReceiver, installFilter)
        }
        applyImmersiveMode()
        // 每次启动都读一次：全新安装为 false，恢复出厂设置之后也会回到 false
        onboardingDone = PermissionManager.isOnboardingCompleted(this)
        // 引导页的语音开关要和上次的选择保持一致，否则看着是关的、其实引擎已经开着
        ttsOn = PermissionManager.isTtsEnabled(this)
        // 引导还没走完就被系统重建（改字体大小、切深色模式、进程被回收）时接着上一步走，
        // 否则老人会被打回第一步重来一遍
        restoreGuideState(savedInstanceState)
        setContent {
            RetroPhoneTheme {
                if (onboardingDone) {
                    PhoneScreen(
                        viewModel = viewModel,
                        requestContactsPermission = {
                            contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS)
                        },
                        requestCallPermission = {
                            callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
                        },
                        requestMediaPermission = {
                            mediaPermissionLauncher.launch(PermissionManager.mediaPermissions())
                        },
                        requestRecordPermission = {
                            recordPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        requestSmsPermission = {
                            smsPermissionLauncher.launch(Manifest.permission.READ_SMS)
                        },
                        requestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(
                                    Manifest.permission.POST_NOTIFICATIONS
                                )
                            }
                        },
                        requestCameraPermission = {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        openWallpaperPicker = { wallpaperPickerLauncher.launch("image/*") },
                        openBackupExport = {
                            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US)
                                .format(java.util.Date())
                            backupExportLauncher.launch("sage-backup-$stamp.json")
                        },
                        openBackupImport = {
                            backupImportLauncher.launch(arrayOf("*/*"))
                        }
                    )
                } else {
                    FullScreenPermissionGuide(
                        step = guideStep,
                        notice = guideNotice,
                        onPrimaryClick = ::onGuidePrimaryClick,
                        onBack = ::stepBackGuide,
                        // 引导最后一页的可选入口：无障碍只能去系统设置里勾，这里只负责跳过去
                        onOpenAccessibilitySettings = {
                            SystemIntents.openAccessibilitySettings(this)
                        },
                        ttsEnabled = ttsOn,
                        onToggleTts = ::onToggleTts
                    )
                }
            }
        }
    }

    /**
     * 无边到边 + 系统状态栏常显（v1.2.1）。
     *
     * v1.2.0 里要删的是 App 自己画的那条模拟状态栏（时间/信号/电量），结果把真实的系统状态栏
     * 也一起 hide 了，顶部彻底空白，老人反而看不到时间、电量和漏接来电。现在系统栏照常显示，
     * 只把内容铺到栏后面（setDecorFitsSystemWindows(false)），屏内用 safeDrawingPadding 避让。
     *
     * 机身与引导页都是深色底（#17191C / #0B0D0F），所以状态栏用深色底 + 白色图标，
     * 栏和机身连成一片，看起来就是按键机的额头与下巴，不会多出一条白条。
     */
    private fun applyImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            show(WindowInsetsCompat.Type.systemBars())
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    override fun onStop() {
        super.onStop()
        // 切到后台时把正在进行的录音收尾，否则系统静音麦克风，录出来是一段空白
        viewModel.onHostStop()
    }

    override fun onPause() {
        super.onPause()
        // v1.4.1：快速通话拉起微信后本页会进入后台——这个信号给无障碍服务当作
        // 「微信已经被打开」的最快证据（部分 ROM 不让无障碍读微信窗口/收事件）
        com.sage.keyphone.util.WxCall.noteHostPause()
        // 快捷键回调不再在 onPause 注销：改在 onCreate / onDestroy 成对注册（B2 的原意是避免
        // 每次 onResume 叠一份；挪到 onCreate 既不成倍又能在后台收到快捷方式变化）
    }

    override fun onResume() {
        super.onResume()
        // 用户可能刚从系统设置页返回，此时权限状态已变化，需要重新核对
        viewModel.onHostResume()
        // 从最近任务、其它应用回到本应用时，系统栏可能被别的页面改过深浅色，再对齐一次
        applyImmersiveMode()
    }

    override fun onDestroy() {
        runCatching {
            getSystemService(android.content.pm.LauncherApps::class.java)?.unregisterCallback(shortcutCallback)
        }
        runCatching { unregisterReceiver(dynamicShortcutReceiver) }
        // 语音引擎是系统服务，Activity 没了还留着会一直占着音频焦点
        TTSManager.shutdown()
        super.onDestroy()
    }

    /** 引导页大按钮：欢迎/政策/特色只是推进，权限页申请权限，完成页收尾 */
    private fun onGuidePrimaryClick() {
        when (guideStep) {
            PermissionManager.Step.PERMISSIONS -> {
                guideNotice = ""
                guidePermissionLauncher.launch(PermissionManager.allRuntimePermissions())
            }
            PermissionManager.Step.FINISH -> {
                PermissionManager.setOnboardingCompleted(this, true)
                onboardingDone = true
                // 引导期间用户可能已经给了权限，回到前台再核对一次，通讯录不会停在未授权
                viewModel.onHostResume()
            }
            else -> advanceGuide()
        }
    }

    /** 进入下一步，并把上一步留下的提示清掉 */
    private fun advanceGuide() {
        guideStep = PermissionManager.next(guideStep)
        guideNotice = ""
    }

    /**
     * 系统返回键：退一步而不是退出应用。
     * 第一步没有上一步，这里什么都不做——引导没走完就退出，下次还是从头开始，
     * 对老人来说等于白走一遍。
     */
    private fun stepBackGuide() {
        val previous = PermissionManager.previous(guideStep) ?: return
        guideStep = previous
        guideNotice = ""
    }

    /** 重建时把引导进度接回来；正常首次启动 savedInstanceState 为 null */
    private fun restoreGuideState(savedInstanceState: Bundle?) {
        if (savedInstanceState == null || onboardingDone) return
        val saved = savedInstanceState.getString(STATE_GUIDE_STEP)
        guideStep = PermissionManager.Step.values()
            .firstOrNull { it.name == saved }
            ?: PermissionManager.Step.WELCOME
        guideNotice = savedInstanceState.getString(STATE_GUIDE_NOTICE).orEmpty()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // 只存引导进度；是否已完成的标记在 SharedPreferences 里，由 PermissionManager 负责
        outState.putString(STATE_GUIDE_STEP, guideStep.name)
        outState.putString(STATE_GUIDE_NOTICE, guideNotice)
    }

    private companion object {
        const val RED_LONG_PRESS_MS = 800L
        const val STATE_GUIDE_STEP = "guide_step"
        const val STATE_GUIDE_NOTICE = "guide_notice"

        /** 高于这个宽度就按「宽屏设备」处理，需要把密度放大回手机比例 */
        const val TABLET_WIDTH_DP = 480
        /** 放大后希望得到的可用宽度（普通手机的竖屏宽度都在 360~430dp） */
        const val PHONE_WIDTH_DP = 400f
    }
}
