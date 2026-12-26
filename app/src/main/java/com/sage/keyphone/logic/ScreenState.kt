package com.sage.keyphone.logic

import android.graphics.Bitmap
import com.sage.keyphone.data.LocalContact
import com.sage.keyphone.ui.theme.UiScale
import com.sage.keyphone.util.DeviceInfo
import com.sage.keyphone.util.NetworkStatus
import com.sage.keyphone.util.StorageStatus

/**
 * 应用内可达的全部界面。单 Activity + 状态机，不引入导航框架。
 */
enum class Screen {
    STANDBY,
    /** 上方向键进入的控制中心（静音 / 亮度 / 手电筒） */
    CONTROL_CENTER,
    MENU,
    DIAL,
    /** 真实短信收件箱（只读） */
    SMS_LIST,
    SMS_DETAIL,
    /** 写短信（模拟发送，不发真实短信） */
    MESSAGE_COMPOSER,
    CONTACTS,
    CONTACT_DETAIL,
    /** 本地联系人编辑（新增 / 修改），由列表选项菜单进入 */
    CONTACT_EDIT,
    /** 已安装的第三方应用列表，T9 搜索 + 确认键启动 */
    APP_LIST,
    /** v1.3.0：主菜单「更多应用」——几个外部工具的入口，点开用浏览器访问 */
    APP_MORE,
    /** v1.3.2：常用联系人快捷键列表（1~9） */
    SETTINGS_QUICK,
    /** v1.3.2：给某个快捷键挑一个联系人 */
    SETTINGS_QUICK_PICK,
    /** v1.3.4：桌面（待机左软键）——3×3 九格快捷方式，默认全空 */
    DESKTOP,
    /** v1.3.4：给桌面某一格挑应用 */
    DESKTOP_PICK,
    /** v1.4.1：桌面左软键「操作」菜单（打开 / 视频通话 / 语音通话 / 删除 / 返回待机） */
    DESKTOP_ACTIONS,
    /** v1.3.4：长按桌面应用图标弹出的「应用快捷方式」列表（微信：扫一扫/收付款/二维码） */
    APP_SHORTCUTS,
    /** v1.4.0：SAGE 搜索 Lite（"浏览器"：选引擎 + 输关键词 + 跳系统浏览器搜索，不中转） */
    SEARCH,
    /** v1.4.0：搜索引擎选择列表（百度 / Bing / 搜狗 / 360 / 神马 / Google / DuckDuckGo） */
    SEARCH_ENGINES,
    /** v1.4.1：看电视——频道选台列表，确认后进全屏横屏直播页 */
    TV,
    CALL_LOG,
    SETTINGS,
    SETTINGS_SOUND,
    SETTINGS_PROFILE,
    SETTINGS_DISPLAY,
    SETTINGS_NETWORK,
    SETTINGS_BATTERY,
    /** v1.2.0：语音播报总开关（TTS） */
    SETTINGS_TTS,
    /** v1.1.0：无障碍服务（开启后主页红键可打开最近任务） */
    SETTINGS_ACCESSIBILITY,
    /** v1.1.0：更新日志，只读列表 */
    SETTINGS_CHANGELOG,
    /** v1.3.8：数据备份——导出 / 导入（联系人、笔记、通话、桌面、设置） */
    SETTINGS_BACKUP,
    /** v1.4.1：快速通话后台设置（开关 / 等待时间 / 校准 / 电池白名单 / 后台运行引导） */
    SETTINGS_WX_CALL,
    /** v1.2.0：真实文件浏览（从主菜单进入，原设置里的「文件管理」上移） */
    FILE_MANAGER,
    TOOLS,
    CALCULATOR,
    CALENDAR,
    NOTE_LIST,
    NOTE_EDIT,
    STOPWATCH,
    WORLD_CLOCK,
    UNIT_CONVERTER,
    STORAGE,
    ABOUT,
    GAMES,
    SNAKE,
    TETRIS,
    MEDIA,
    MUSIC_LIST,
    MUSIC_PLAYER,
    RECORDER,
    RECORDER_LIST,
    VIDEO_LIST,
    VIDEO_PLAYER,
    GALLERY_LIST,
    GALLERY_VIEW,
    CAMERA
}

/**
 * 权限三态。NOT_REQUESTED 与 DENIED 必须区分：
 * 前者在需要时自动弹系统授权框，后者直接给「去设置」或回退处理，避免反复骚扰用户。
 */
enum class PermissionState {
    NOT_REQUESTED,
    GRANTED,
    DENIED
}

/**
 * 情景模式。切换时按预设批量改开关，用户之后仍可单独调整，
 * 因此这里只描述预设值，不反向锁定其它设置项。
 * sound=false 的两种模式（会议、学习）还会顺手把系统铃声压静音，状态栏因此会多出「静音」。
 */
enum class SceneProfile(
    val label: String,
    val sound: Boolean,
    val vibrate: Boolean,
    val maxRing: Boolean
) {
    STANDARD("标准", sound = true, vibrate = true, maxRing = false),
    MEETING("会议", sound = false, vibrate = true, maxRing = false),
    OUTDOOR("户外", sound = true, vibrate = true, maxRing = true),
    STUDY("学习", sound = false, vibrate = false, maxRing = false)
}

/**
 * 联系人精简模型：列表与详情只需要姓名和号码，其余字段不查以降低开销。
 * searchDigits 是读取时算好的 T9 数字索引（全拼 + 首字母），按键过滤只做子串判断，
 * 避免每次重组都跑一遍汉字转拼音。
 */
data class ContactEntry(
    val name: String,
    val number: String,
    val searchDigits: String = ""
)

/**
 * 已安装的第三方应用（用于主菜单「我的应用」）。
 * searchDigits 由应用名按 T9 规则预生成，过滤时只做子串判断。
 */
data class AppInfo(
    val label: String,
    val packageName: String,
    val searchDigits: String = ""
)

/** 相册文件夹（MediaStore 的 BUCKET_DISPLAY_NAME 分组） */
data class GalleryFolder(
    val name: String,
    val count: Int,
    val cover: MediaItem
)

/** 短信会话：同一号码的短信归到一组，像聊天列表一样只占一行 */
data class SmsConversation(
    val address: String,
    val title: String,
    val latest: SmsEntry,
    val count: Int
)

/** 本机通话记录；类型文案固定为「已发起拨号」，不区分呼入呼出 */
data class CallRecord(
    val number: String,
    val timestamp: Long,
    val type: String
)

/** 记事本条目：内容与保存时间，时间戳同时充当删除时用的主键 */
data class Note(
    val content: String,
    val timestamp: Long
)

/**
 * 主菜单九项，顺序即上下键的选择顺序。
 * v1.2.0：「存储」「关于」下沉到设置里，主菜单这一格换成「文件管理」。
 */
val MENU_ITEMS: List<String> = listOf(
    "信息", "通讯录", "通话记录", "工具", "游戏", "多媒体", "设置", "文件管理", "我的应用",
    // v1.4.0：搜索（SAGE 搜索 Lite）插在「更多应用」前面
    "搜索",
    // v1.4.1：看电视（60 个央视/卫视频道，全屏横屏 WebView 直播）
    "看电视",
    "更多应用"
)

/** 项目地址：关于页「关于项目」与「分享应用」共用，改一处即可 */
const val PROJECT_GITHUB_URL: String = "https://github.com/SAGE557-TECH/sage-keyphone"
const val PROJECT_PAN_URL: String = "https://wwaxv.lanzouc.com/b01jtmoqpi"
const val PROJECT_PAN_PASSWORD: String = "1cfu"

/** 「我的应用」的两种视图：默认常用页（2×3 格子），左右键切到全部页（列表） */
const val APP_VIEW_PINNED: Int = 0
const val APP_VIEW_ALL: Int = 1

/** 「更多应用」在主菜单里的下标（v1.4.0 插入「搜索」后为 10，v1.4.1 再插入「看电视」后为 11） */
const val MENU_MORE_INDEX: Int = 11

/**
 * 「更多应用」里的一条外部工具。
 * 这些不是装在本机上的应用，而是我们自己维护的网页 / 网盘入口，
 * 按下去用浏览器打开——所以不叫「我的应用」，避免和已安装应用混淆。
 */
data class MoreApp(
    val name: String,
    val detail: String,
    val url: String,
    val iconRes: Int,
    /** 需要手动输入的提取码；空串表示没有 */
    val password: String = ""
)

val MORE_APPS: List<MoreApp> = listOf(
    MoreApp(
        name = "元匣工具箱",
        detail = "在线工具集",
        url = "https://yuanxiadev.github.io/yuanxia",
        iconRes = com.sage.keyphone.R.drawable.ic_more_yuanxia
    ),
    MoreApp(
        name = "SAGE 搜索",
        detail = "轻量搜索页",
        url = "https://sage557-tech.github.io/sage_search_html/",
        iconRes = com.sage.keyphone.R.drawable.ic_more_search
    ),
    MoreApp(
        name = "拼好块",
        detail = "网盘下载",
        url = "https://wwaxv.lanzouc.com/b01jtmoyde",
        iconRes = com.sage.keyphone.R.drawable.ic_more_block,
        password = "hqyu"
    )
)

/** 游戏子菜单两项 */
val GAME_ITEMS: List<String> = listOf("贪吃蛇", "俄罗斯方块")

/** 多媒体子菜单五项 */
val MEDIA_ITEMS: List<String> = listOf("音乐", "录音", "视频", "图库", "相机")

/**
 * 桌面「操作」菜单的一条（v1.4.1）。
 * 不做成枚举带固定文案：空位时「打开」要写「添加内容」、微信快捷方式时写「打开聊天」，
 * 文案由 [UiState.desktopActions] 按当前格子的内容现算。
 */
data class DesktopAction(val kind: Int, val label: String) {
    companion object {
        const val KIND_VIDEO = 0
        const val KIND_VOICE = 1
        const val KIND_OPEN = 2
    }
}

/**
 * 一条真实录音。文件落在应用自己的外部目录里，卸载应用才会消失，
 * 不需要任何存储权限；时长从文件本身读出，不靠文件名猜。
 */
data class RecordingClip(
    val path: String,
    val name: String,
    val durationMs: Long,
    val sizeBytes: Long
)

/** 播放进度轮询间隔：200ms 足够让进度条看起来是连续的，又不至于每帧都改状态 */
const val PLAYBACK_STEP_MS: Long = 200L

/** 看图界面解码目标边长（像素）：按键机屏幕最长边不到 1080，取 1080 已够清晰 */
const val IMAGE_MAX_PX: Int = 1080

/** 录音计时器与波形刷新的间隔 */
const val RECORDER_STEP_MS: Long = 100L

/** 波形采样点数，越多越细腻但每帧绘制开销也越大 */
const val WAVEFORM_BARS: Int = 26

/** 工具子菜单七项 */
val TOOL_ITEMS: List<String> = listOf(
    "计算器", "日历", "记事本", "秒表", "世界时间", "单位换算", "闹钟"
)

/**
 * 设置分类十项，进入后各自是独立界面。
 * v1.2.0：原主菜单的「存储」「关于」并入这里，另加「语音播报」总开关。
 */
val SETTING_CATEGORIES: List<String> = listOf(
    "声音与振动", "情景模式", "显示设置", "网络与连接", "电池与省电", "语音播报",
    "存储", "关于", "无障碍服务", "常用联系人",
    // v1.3.8：备份与恢复
    "数据备份",
    // v1.4.1：快速通话后台设置（开关 / 等待档位 / 校准 / 后台保活）
    "快速通话"
)

/**
 * 快速通话设置页六行（v1.4.1）：
 * 0 总开关、1 等待时间档位、2 校准状态（只读）、3 清除并重新校准、
 * 4 电池优化白名单、5 后台运行设置（应用详情：自启动 / 后台锁定）
 */
val WX_CALL_ROWS: List<String> = listOf(
    "快速通话", "等待时间", "校准状态", "重新校准", "电池优化", "后台运行设置"
)
const val WX_CALL_ROW_COUNT: Int = 6

/** 语音播报页两行：总开关（可切）、引擎状态（只读，念出来也没意义） */
val TTS_ROWS: List<String> = listOf("语音播报", "引擎状态")
const val TTS_ROW_COUNT: Int = 2

/** 无障碍页三行：状态（只读）、去开启、试一下 */
val ACCESSIBILITY_ROWS: List<String> = listOf("服务状态", "去系统设置开启", "试打开最近任务")

const val ACCESSIBILITY_ROW_COUNT: Int = 3

/** 存储页最后两行是可执行动作，光标落在其上时确认键生效 */
val STORAGE_ACTIONS: List<String> = listOf("清空通话记录", "清理媒体缓存")

/**
 * 控制中心九行，顺序即上下键的浏览顺序，也是真实手机下拉面板的顺序：
 * 飞行模式 → 情景模式 → 音量 → 亮度 → 音乐 → Wi-Fi → 蓝牙 → 数据 → 手电筒。
 * 情景模式、音量、亮度、音乐这四项本机就能改，按下去立刻变；
 * 飞行模式、Wi-Fi、蓝牙、移动数据属于只有系统能改的开关，只能把用户送到系统面板，
 * 但显示的仍是读到的真值，不画假开关。
 */
/**
 * 控制中心改成方格（v1.3.2）：4 列 × 2 行共 8 格。
 *
 * 移除了飞行模式、蓝牙、移动数据——这三个第三方应用根本改不了，按下去只会跳系统页，
 * 对老人就是「按一下就不知道跑哪去了」。空出来的位置给了字体大小和闹钟，
 * 是老人更可能真的会用的东西。
 */
val CONTROL_ROWS: List<String> = listOf(
    "情景模式", "音量", "亮度", "音乐",
    "WiFi", "手电筒", "字体", "闹钟"
)

/** 控制中心的格子总数，按键路由与界面渲染共用 */
const val CONTROL_ROW_COUNT: Int = 8

/**
 * 控制中心各行的下标。
 * 之前每处都写裸数字（index == 3 是手电筒），行序一改就会错位；这里集中定义，
 * 按键路由与界面文案都引用它，改顺序只需要动上面那个列表。
 */
object ControlRow {
    const val PROFILE = 0
    const val VOLUME = 1
    const val BRIGHTNESS = 2
    const val MUSIC = 3
    const val WIFI = 4
    const val TORCH = 5
    const val FONT = 6
    const val ALARM = 7

    /** 方格列数：上下键换行时按这个宽度换算下标 */
    const val COLUMNS = 4

    /** 这一格是不是「本机改不了、只能跳系统面板」的（现在只剩 WiFi） */
    fun isSystemOnly(index: Int): Boolean = index == WIFI
}

/** 铃声档位文案，左右键循环切换，确认键试听 */
val RINGTONE_NAMES: List<String> = listOf("清脆", "和弦", "悠长")

/** 亮屏时间档位：仅保存状态，不真实锁屏 */
val SCREEN_TIMEOUT_LABELS: List<String> = listOf("15秒", "30秒", "1分钟")

/** 存储页媒体分类，占用值按固定模拟数据展示，不扫描真实存储 */
val MEDIA_CATEGORIES: List<String> = listOf("音乐", "视频", "图片", "录音")

/**
 * 文件管理器里的一行：目录在前、文件在后，同一组内按名字排序。
 * 只存真正的 [java.io.File] 字段，不在 UI 层再 stat 一次磁盘。
 */
data class FileEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val sizeBytes: Long,
    val modifiedMs: Long
)

/** 文件管理左软键的选项菜单；顺序即上下键的浏览顺序 */
val FILE_MENU_ACTIONS: List<String> = listOf("删除", "新建文件夹", "复制", "剪切", "粘贴")

const val FILE_MENU_COUNT: Int = 5

/** 剪贴板动作：粘贴时决定是「留下一份」还是「搬过去」 */
const val FILE_CLIP_COPY: Int = 0
const val FILE_CLIP_CUT: Int = 1

/** 通话记录类型文案 */
const val CALL_TYPE_DIALED: String = "已发起拨号"

/** 通话记录最多保留条数 */
const val MAX_CALL_RECORDS: Int = 100

/** 通讯录搜索条件最长位数 */
const val MAX_CONTACT_QUERY: Int = 12

/** 联系人姓名最长字数：屏幕上两行内能显示完，也不会撑爆数据库字段 */
const val MAX_CONTACT_NAME: Int = 20

/** 拨号输入最长位数 */
const val MAX_DIAL_LENGTH: Int = 20

/** 记事本最多保留条数 */
const val MAX_NOTES: Int = 50

/** 笔记列表里首行预览截断长度 */
const val NOTE_PREVIEW_LENGTH: Int = 20

/** 亮度档位范围：1 最暗、5 最亮 */
const val BRIGHTNESS_MIN: Int = 1
const val BRIGHTNESS_MAX: Int = 5

/**
 * 音量档位：统一按 10 格算。
 * 系统音频流自己有 15 格、100 格等不同上限，直接显示「100/100」既看不懂也没法一格格调，
 * 这里把真实音量折成 10 格，按键每按一下正好一格。
 */
const val VOLUME_STEPS: Int = 5

/**
 * 各设置子页与存储页的行数。按键路由与界面渲染共用同一组常量，
 * 避免一边改了行数、另一边还按旧值循环，导致最后一项按不到。
 */
const val SOUND_ROW_COUNT: Int = 4
const val PROFILE_ROW_COUNT: Int = 4
const val DISPLAY_ROW_COUNT: Int = 7
const val NETWORK_ROW_COUNT: Int = 6
const val BATTERY_ROW_COUNT: Int = 2
const val STORAGE_ROW_COUNT: Int = 7
/**
 * 关于应用的行动点数量（v1.3.0 重写）：
 * 0-4 只读信息，5 更新日志，6 隐私政策，7 开源许可，8 崩溃日志，9 关于项目，
 * 10 分享应用，11 恢复出厂。
 */
const val ABOUT_ROW_COUNT: Int = 12

/** 关于页七行：前五项是只读信息，后两项是可执行动作 */
val ABOUT_ROWS: List<String> = listOf(
    "软件版本", "设备型号", "Android 版本", "处理器架构", "屏幕分辨率", "法律信息", "恢复出厂设置"
)

/** 三条预设闹钟，仅作演示 */
/**
 * 单一 UI 状态。所有界面、光标位置、输入内容、开关与计时数据都在这里，
 * 放在 ViewModel 里用 StateFlow 暴露，配置变化（旋转、深色切换）不丢。
 */
data class UiState(
    val screen: Screen = Screen.STANDBY,
    val dialNumber: String = "",
    val menuIndex: Int = 0,
    val contactIndex: Int = 0,
    val detailIndex: Int = 0,
    val callLogIndex: Int = 0,
    val settingsIndex: Int = 0,
    /**
     * 从设置返回时该回哪一屏。
     * 设置有两个入口（主菜单第七项、控制中心左软键），回去的路径不一样；
     * 记下入口比事后猜「大概是主菜单」可靠，也不会把用户扔到他没去过的界面。
     */
    val settingsReturn: Screen = Screen.MENU,
    val contacts: List<ContactEntry> = emptyList(),
    /** 系统联系人的单独一份（不含本地 Room 联系人）：重新合并时直接拿它，不从合并结果里倒推 */
    val systemContacts: List<ContactEntry> = emptyList(),
    /** 本地 Room 通讯录联系人，与系统联系人合并展示 */
    val localContacts: List<LocalContact> = emptyList(),
    /** 通讯录是从待机右软键进来的（返回该回待机） */
    val contactsFromStandby: Boolean = false,
    /** 通讯录选项菜单是否展开 */
    val contactMenuOpen: Boolean = false,
    /** 选项菜单当前高亮项：0 添加 1 编辑 2 删除 */
    val contactMenuIndex: Int = 0,
    val callLogs: List<CallRecord> = emptyList(),
    val permission: PermissionState = PermissionState.NOT_REQUESTED,
    val contactsLoading: Boolean = false,
    // ---- 短信收件箱 ----
    /** 读到的真实短信，最新在前 */
    val smsMessages: List<SmsEntry> = emptyList(),
    /** 列表光标 */
    val smsIndex: Int = 0,
    /** 详情页看的是哪一条；与列表同源，避免下标错位 */
    val smsDetailIndex: Int = 0,
    /** 读短信权限状态；未授予时列表页给出「允许」入口 */
    val smsPermission: PermissionState = PermissionState.NOT_REQUESTED,
    /** 需要 Activity 拉起读短信权限时自增 */
    val smsPermissionTick: Int = 0,

    /** 信息界面已输入的正文 */
    val messageText: String = "",
    /** 字母大小写：false 为 abc，true 为 ABC，信息与记事本共用 */
    val upperCase: Boolean = false,
    val soundEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    /** 直接拨号开关 */
    val directDial: Boolean = false,
    /** 界面缩放档位，屏幕区与键盘区字号都按它换算 */
    val uiScale: UiScale = UiScale.NORMAL,

    // ---- 设置：声音与铃声 ----
    val soundMenuIndex: Int = 0,
    /** 电话、短信铃声各自记住档位 */
    val ringtoneCall: Int = 0,
    val ringtoneSms: Int = 1,

    // ---- 设置：情景模式 ----
    val profile: SceneProfile = SceneProfile.STANDARD,
    val profileIndex: Int = 0,

    // ---- 设置：显示 ----
    /** 用户设定亮度 1..5；省电模式下实际取 1，用 effectiveBrightness 读 */
    val brightness: Int = BRIGHTNESS_MAX,
    val timeoutIndex: Int = 1,
    val displayIndex: Int = 0,
    /** 主页壁纸 Uri 字符串；空串表示用默认纯色背景 */
    val wallpaperUri: String = "",
    /** 主页是否显示壁纸（v1.3.3）：关闭后即使选过图也按无壁纸渲染 */
    val wallpaperEnabled: Boolean = true,
    /** 本机有没有可用的系统闹钟应用（控制中心闹钟格据此置灰） */
    val alarmAvailable: Boolean = true,
    /** 桌面九格（固定 9 个，空位 null） */
    val desktopSlots: List<com.sage.keyphone.util.DesktopSlot?> = List(9) { null },
    /** 桌面光标 0~8 */
    val desktopIndex: Int = 0,
    /** 正在给哪一格挑内容 */
    val desktopPickSlot: Int = 0,
    /** 挑内容列表的光标 */
    val desktopPickIndex: Int = 0,
    /** v1.4.1：系统已 pinned、桌面还没有的快捷方式，作为挑内容页的主动添加候选 */
    val desktopPinnedCandidates: List<com.sage.keyphone.util.DesktopSlot> = emptyList(),
    /** v1.4.1：桌面「操作」菜单光标 */
    val desktopActionIndex: Int = 0,
    /** 长按应用图标后的快捷方式菜单（v1.3.4） */
    val shortcutAppLabel: String = "",
    val appShortcuts: List<com.sage.keyphone.util.ShortcutKit.AppShortcut> = emptyList(),
    val appShortcutIndex: Int = 0,
    /** 布局锁定（v1.3.4）：锁上后我的应用不能置顶/取消、桌面不能删/加 */
    val appListLocked: Boolean = false,
    val desktopLocked: Boolean = false,
    /** 需要 Activity 拉起壁纸选择器（GetContent）时自增 */
    val wallpaperPickerTick: Int = 0,

    // ---- 设置：网络 ----
    /** 网络页只读系统状态，开关能力在系统设置里，因此这里不存模拟开关 */
    val networkIndex: Int = 0,

    // ---- 设置：电池 ----
    /** 系统真实电量，0~100；读不到时为 -1，界面显示「--」而不是编一个数字 */
    val batteryPercent: Int = -1,
    /** 是否正在充电：插着电时百分比旁边标出来，老人一看就知道要不要拔 */
    val batteryCharging: Boolean = false,
    val powerSaving: Boolean = false,
    val batteryIndex: Int = 0,

    // ---- 设置：语音播报（v1.2.0） ----
    /** TTS 总开关；关着时任何界面都不出声，也不初始化语音引擎 */
    val ttsEnabled: Boolean = false,
    /** 语音播报页光标：0 总开关、1 引擎状态（只读） */
    val ttsIndex: Int = 0,

    // ---- 文件管理（v1.2.0 从设置上移到主菜单） ----
    /** 当前目录绝对路径；进页面时定位到应用专属外部目录 */
    val filePath: String = "",
    /** 当前目录下的条目，目录在前 */
    val fileEntries: List<FileEntry> = emptyList(),
    val fileIndex: Int = 0,
    /** 左软键展开的选项菜单（删除/新建文件夹/复制/剪切/粘贴） */
    val fileMenuOpen: Boolean = false,
    val fileMenuIndex: Int = 0,
    /** 选项菜单里「删除」需要二次确认 */
    val fileDeleteArmed: Boolean = false,
    /** 已复制 / 已剪切、等待粘贴的源路径；空串表示剪贴板是空的 */
    val fileCopiedPath: String = "",
    /** 剪贴板动作：FILE_CLIP_COPY 粘贴是复制一份，FILE_CLIP_CUT 粘贴是搬过去 */
    val fileClipMode: Int = FILE_CLIP_COPY,
    /** 有没有「所有文件访问」；没有时只能浏览，删除/新建/复制都会失败，界面要提前说清 */
    val fileWritable: Boolean = true,

    // ---- 设置：无障碍服务（v1.1.0） ----
    /** 无障碍页光标 */
    val accessibilityIndex: Int = 0,
    /** 系统授权名单里有没有本服务；进页面与回到前台各刷新一次 */
    val accessibilityEnabled: Boolean = false,
    /** 服务是否真的被系统绑上：勾了但没连上时要给不同的话 */
    val accessibilityConnected: Boolean = false,

    // ---- 设置：更新日志（v1.1.0） ----
    /** 更新日志列表光标，上下键移动并自动滚到可见处 */
    val changelogIndex: Int = 0,

    // ---- 设置：数据备份（v1.3.8） ----
    /** 备份页光标：0 导出、1 导入 */
    val backupIndex: Int = 0,
    // ---- 设置：快速通话（v1.4.1） ----
    /** 快速通话设置页光标（0~5） */
    val wxCallIndex: Int = 0,
    /** 快速通话总开关：关掉后桌面「操作」不再显示视频/语音通话 */
    val wxCallEnabled: Boolean = true,
    /** 等待时间档位（见 WxCallSettings.DELAY_LABELS，默认 1 = 1 秒） */
    val wxCallDelayIndex: Int = 1,
    /** 本机 4 个校准点是否有效（签名一致） */
    val wxCallCalibrated: Boolean = false,
    /** 本应用是否已在系统电池优化白名单里 */
    val batteryOptimizationIgnored: Boolean = false,
    /** 选导出位置的信号：页面 LaunchedEffect 监听到后拉起 CreateDocument */
    val backupExportTick: Int = 0,
    /** 选导入文件的信号：页面 LaunchedEffect 监听到后拉起 OpenDocument */
    val backupImportTick: Int = 0,

    // ---- 看电视（v1.4.1，频道表来自 assets/tv_channels.json） ----
    /** 频道列表（首次进「看电视」时读入） */
    val tvChannels: List<com.sage.keyphone.util.TvChannel> = emptyList(),
    /** 选台光标 */
    val tvChannelIndex: Int = 0,

    // ---- 搜索（v1.4.0，SAGE 搜索 Lite） ----
    /** 搜索页光标行：0 引擎、1 关键词输入框、2 搜索按钮 */
    val searchRow: Int = 1,
    /** 搜索关键词 */
    val searchQuery: String = "",
    /** 当前搜索引擎 key（见 SEARCH_ENGINES） */
    val searchEngineKey: String = DEFAULT_SEARCH_ENGINE,
    /** 引擎选择页的光标 */
    val searchEngineIndex: Int = 0,

    // ---- 存储 ----
    val storageIndex: Int = 0,
    /** App 内模拟短信条数，用于存储页统计 */
    val sentMessageCount: Int = 0,
    /** SharedPreferences 目录的实际字节数，存储页用它展示"个人设置"占用 */
    val prefsBytes: Long = 0L,

    val callPermission: PermissionState = PermissionState.NOT_REQUESTED,
    /** 功能结果提示（不是按键回显），到时由 ViewModel 清空 */
    val hint: String? = null,
    val permissionRequestTick: Int = 0,
    val callPermissionTick: Int = 0,
    /** 需要 Activity 启动系统文件选择器时自增，界面侧监听后发起 */
    val filePickerTick: Int = 0,
    /** 需要界面层播放试听铃声时自增，值即铃声档位 */
    val ringtonePreviewTick: Int = 0,
    val ringtonePreviewIndex: Int = 0,

    // ---- 工具子菜单 ----
    val toolIndex: Int = 0,
    /** 计算器状态机快照，纯数据，旋转不丢 */
    val calculator: CalcState = CalcState(),
    /** 日历当前显示的年份与月份（月份 1..12） */
    val calendarYear: Int = 0,
    val calendarMonth: Int = 0,
    /** 日历是从待机左方向键进来的（返回该回待机，而不是工具菜单） */
    val calendarFromStandby: Boolean = false,
    val notes: List<Note> = emptyList(),
    val noteIndex: Int = 0,
    /** 记事本编辑区正文 */
    val noteDraft: String = "",
    /** 正在编辑的笔记时间戳；0 表示新建 */
    val noteEditingAt: Long = 0L,
    val stopwatchRunning: Boolean = false,
    /** 已累计的时长（暂停时结算） */
    val stopwatchBaseMs: Long = 0L,
    /** 本段计时的起点；运行时用它算差值 */
    val stopwatchStartedAt: Long = 0L,
    val worldIndex: Int = 0,
    val converterCategory: Int = 0,
    val converterPair: Int = 0,
    val converterInput: String = "",

    // ---- 游戏 ----
    val gameIndex: Int = 0,
    val snake: SnakeState = newSnake(),
    /** 确认键暂停/继续；与 gameOver 分开，结束态要显示得分 */
    val snakePaused: Boolean = false,
    /** 刚重开、还没第一次动起来。用来区分「待开始」与「玩到一半暂停」 */
    val snakeReady: Boolean = false,
    val tetris: TetrisState = newTetris(),

    // ---- 多媒体（图库/音乐/视频读系统媒体库，录音仍是界面模拟） ----
    val mediaIndex: Int = 0,
    /** 照片与媒体权限状态，进入三个媒体界面时刷新 */
    val mediaPermission: PermissionState = PermissionState.NOT_REQUESTED,
    /** 需要 Activity 拉起媒体权限申请时自增 */
    val mediaPermissionTick: Int = 0,

    // 音乐
    val musicTracks: List<MediaItem> = emptyList(),
    /** 音乐列表 T9 搜索条件（按数字过滤歌名拼音首字母或直接匹配） */
    val musicQuery: String = "",
    /** 列表里的光标；进列表时自动落在正在播放的那首上 */
    val songIndex: Int = 0,
    /**
     * 正在播放（或暂停在这一首）的下标。
     * 与 [songIndex] 分开：歌在后台放着，用户在列表里翻看别的歌，光标不该把播放位置带跑。
     */
    val musicIndex: Int = 0,
    val musicPlaying: Boolean = false,
    val musicProgressMs: Long = 0L,
    /** 当前这首的真实时长，来自 MediaPlayer；没有播放时为列表里的时长 */
    val musicDurationMs: Long = 0L,
    /** 需要 Activity 拉起通知权限申请时自增（只问一次） */
    val musicNotificationTick: Int = 0,

    // 视频
    val videos: List<MediaItem> = emptyList(),
    val videoIndex: Int = 0,
    val videoPlaying: Boolean = false,
    val videoDurationMs: Long = 0L,
    /** 播放位置：由播放界面每 300ms 上报，左右键的跳转以它为基准 */
    val videoPositionMs: Long = 0L,
    /** 待执行的跳转目标；界面 seek 完调用 onVideoSeekApplied 清空 */
    val videoSeekTarget: Long? = null,

    // 录音（真实麦克风，写 m4a 文件）
    /** 是否正在录；停止即落盘，没有「暂停中」这种中间态 */
    val recorderRunning: Boolean = false,
    val recorderMs: Long = 0L,
    /** 波形历史，最新在末尾；每格取自 MediaRecorder 的真实振幅 */
    val waveform: List<Float> = emptyList(),
    /** 录音权限状态；未授权时录音页给出「允许」入口 */
    val recorderPermission: PermissionState = PermissionState.NOT_REQUESTED,
    /** 需要 Activity 拉起录音权限申请时自增 */
    val recorderPermissionTick: Int = 0,
    /** 已保存的录音，新在前 */
    val recordings: List<RecordingClip> = emptyList(),
    val recordingIndex: Int = 0,
    /** 正在播放的录音下标，-1 表示没有播放 */
    val recordingPlaying: Int = -1,
    /** 删除确认：右软键按第一次置 true 并提示，3 秒内再按才真删 */
    val recordingDeleteArmed: Boolean = false,

    // 图库
    val galleryItems: List<MediaItem> = emptyList(),
    val galleryIndex: Int = 0,
    // ---- 相册文件夹 ----
    /** 按文件夹分组的相册；null 表示尚未加载 */
    val galleryFolders: List<GalleryFolder> = emptyList(),
    /** 当前选中的文件夹下标 */
    val galleryFolderIndex: Int = 0,
    /** 是否进入了某个文件夹看照片 */
    val galleryInFolder: Boolean = false,
    /** 当前这张图解码后的位图；切图时先清空，界面不会闪上一张 */
    val galleryImage: Bitmap? = null,
    val galleryLoading: Boolean = false,
    /** 拍照闪光由界面读这个计数触发一次白屏 */
    val cameraFlashTick: Int = 0,
    /** 需要 Activity 拉起系统相机时自增 */
    val cameraLaunchTick: Int = 0,
    // ---- CameraX ----
    /** 相机权限状态 */
    val cameraPermission: PermissionState = PermissionState.NOT_REQUESTED,
    /** 需要 Activity 拉起相机权限申请时自增 */
    val cameraPermissionTick: Int = 0,
    /** 相机模式：false 拍照、true 录像；左软键切换 */
    val cameraVideoMode: Boolean = false,
    /** 是否正在录像 */
    val cameraRecording: Boolean = false,
    /** 拍照动作计数：界面读到变化执行一次 takePicture */
    val cameraPhotoTick: Int = 0,
    /** 开始录像动作计数 */
    val cameraRecordStartTick: Int = 0,
    /** 停止录像动作计数 */
    val cameraRecordStopTick: Int = 0,
    /** 相机不可用时的说明（没有摄像头 / 权限被拒） */
    val cameraMessage: String = "",
    /** 系统相机回传的缩略图，最新在前；只存在内存里，退出应用即丢 */
    val cameraShots: List<Bitmap> = emptyList(),

    // ---- 通讯录 T9 搜索 ----
    /** 已输入的数字搜索条件，空串表示不过滤 */
    val contactQuery: String = "",

    // ---- 本地联系人编辑 ----
    /** 正在编辑的本地联系人 id；0 表示新增 */
    val editingContactId: Long = 0L,
    /** 编辑框里的姓名 */
    val editingContactName: String = "",
    /** 编辑框里的号码 */
    val editingContactNumber: String = "",
    /** 当前编辑的是姓名(0)还是号码(1)，上下键切换 */
    val editingContactField: Int = 0,

    // ---- 写短信：收件人 ----
    /** 短信收件人号码；写短信页顶部输入框 */
    val smsRecipient: String = "",
    /** 写短信时焦点是否在收件人栏（true）还是正文（false）；长按 OK 切换 */
    val smsRecipientFocused: Boolean = true,

    // ---- 拨号 / 写短信时的号码反查姓名 ----
    /** 当前输入号码匹配到的联系人姓名，空串表示没匹配到 */
    val dialMatchedName: String = "",

    // ---- 我的应用 ----
    val appList: List<AppInfo> = emptyList(),
    val appListLoading: Boolean = false,
    val appIndex: Int = 0,
    /** 「我的应用」是从待机右键直接进来的？返回时回待机，而不是绕回主菜单 */
    val appListFromStandby: Boolean = false,
    /** 「更多应用」光标 */
    val moreAppIndex: Int = 0,
    /** 「我的应用」当前视图：0 常用页（默认）、1 全部页 */
    val appView: Int = APP_VIEW_PINNED,
    /** 常用区置顶的包名，顺序即置顶顺序；加载时已过滤掉卸载的应用 */
    val pinnedPackages: List<String> = emptyList(),
    /** 常用页自己的光标：与全部页的 appIndex 分开记，切回来还停在原处 */
    val pinIndex: Int = 0,
    /** 常用联系人快捷键（1~9），按位序排列 */
    val quickContacts: List<com.sage.keyphone.util.QuickContact> = emptyList(),
    /** 待机上按了几号键、正在等绿键确认；0 表示没有待确认的 */
    val quickConfirmSlot: Int = 0,
    /** 常用联系人设置页的光标（0~8 对应 1~9） */
    val quickSettingIndex: Int = 0,
    /** 正在给哪个位挑人；0 表示不在挑选中 */
    val quickPickSlot: Int = 0,
    /** 挑选页的 T9 过滤条件 */
    val quickQuery: String = "",
    /** 应用列表 T9 搜索条件 */
    val appQuery: String = "",

    // ---- 系统通知（只用于待机页那一行「N 条通知」计数） ----
    /** 系统通知，最新在最前；来源是通知监听服务的单例仓库 */
    val notifications: List<RetroNotification> = emptyList(),
    /** 通知使用权是否已授予 */
    val notifEnabled: Boolean = false,
    /** 监听服务是否真的连上了：授权了但服务掉线时不能显示成「暂无通知」 */
    val notifConnected: Boolean = false,

    // ---- 控制中心（待机按 ↑） ----
    val controlIndex: Int = 0,
    val silentMode: Boolean = false,
    val torchOn: Boolean = false,
    /** 设备没有闪光灯时，手电筒一行显示「不支持」而不是给个按了没反应的开关 */
    val torchAvailable: Boolean = true,
    /** 媒体音量档位（0..VOLUME_STEPS），由 AudioManager 的真实值折算而来 */
    val volumeLevel: Int = 0,
    val volumeMax: Int = VOLUME_STEPS,
    /** 音乐流被静音（音量 0 或按下静音），与铃声静音是两回事 */
    val volumeMuted: Boolean = false,
    val wifiOn: Boolean = false,
    val bluetoothOn: Boolean = false,
    /** Android 12 起读蓝牙需要 BLUETOOTH_CONNECT，读不到时这一行写「需权限」 */
    val bluetoothReadable: Boolean = true,
    val mobileDataOn: Boolean = false,

    // ---- 常用应用（v1.2.0 起并入「我的应用」，此项只剩控制中心读取的飞行模式） ----
    /** 飞行模式：控制中心第一行显示「开 / 关」 */
    val airplaneMode: Boolean = false,

    // ---- 主菜单视图（v1.2.0） ----
    /** true 为大图标视图（1×1，一屏一项），false 为列表；左软键切换并持久化 */
    val menuGridView: Boolean = false,

    // ---- 输入法（信息与记事本共用一套） ----
    /** true 为 T9 拼音输入，false 为原来的字母多击；星号键循环切换 */
    val pinyinMode: Boolean = true,
    /** 已按下的数字，就是正在拼的拼音，如 6 4 表示 ni */
    val pinyinDigits: String = "",
    /** 当前数字串对应的候选字，拼音模式下一屏显示六个 */
    val candidates: List<String> = emptyList(),
    /** 候选光标，索引整个候选列表而不是当前页 */
    val candidateIndex: Int = 0,
    /** 命中的音节，只用于标题回显（64 → ni/mi） */
    val pinyinSyllables: List<String> = emptyList(),

    // ---- 真机信息 ----
    val deviceInfo: DeviceInfo = DeviceInfo(),
    val network: NetworkStatus = NetworkStatus(),
    val storage: StorageStatus = StorageStatus(),
    val aboutIndex: Int = 0,
    /** 法律信息用一个开关切到纯文本页，省掉一个 Screen */
    /**
     * 关于应用内的分区：0 主页、1 更新日志、2 隐私政策、3 开源许可。
     * 用分区而不是新增三个 Screen，是为了少三条状态机分支——这几页都只有「看一眼再退」。
     */
    val aboutSection: Int = 0,
    /** 已记录的崩溃条数，关于页用它决定显示「查看」还是「没有记录」 */
    val crashCount: Int = 0,
    /** 恢复出厂需要按两次，第一次只上膛 */
    val factoryArmed: Boolean = false
) {
    /** 信息与记事本共用一套输入法，正在编辑的正文按当前界面取 */
    val draftText: String
        get() = when (screen) {
            Screen.NOTE_EDIT -> noteDraft
            // v1.4.0：搜索框与信息/记事本共用同一套 T9 输入法
            Screen.SEARCH -> searchQuery
            else -> messageText
        }

    /** 当前选中的搜索引擎（未知 key 时回落到百度） */
    val currentSearchEngine: SearchEngine
        get() = searchEngineOf(searchEngineKey)

    /** 输入法当前模式，显示在标题栏右侧 */
    val inputModeLabel: String
        get() = if (pinyinMode) "拼音" else if (upperCase) "ABC" else "abc"

    /** 拼音缓冲的标题：数字串 + 命中的音节，如「64 ni/mi」 */
    val pinyinTitle: String
        get() = if (pinyinDigits.isEmpty()) {
            ""
        } else if (pinyinSyllables.isEmpty()) {
            pinyinDigits
        } else {
            pinyinDigits + " " + pinyinSyllables.joinToString("/")
        }

    /** 候选光标在第几页（每页六个） */
    val candidatePage: Int
        get() = candidateIndex / T9Pinyin.PAGE_SIZE

    /** 候选一共几页；没有候选时为 0 */
    val candidatePageCount: Int
        get() = (candidates.size + T9Pinyin.PAGE_SIZE - 1) / T9Pinyin.PAGE_SIZE

    /** 当前页要画的候选字 */
    val visibleCandidates: List<String>
        get() = candidates
            .drop(candidatePage * T9Pinyin.PAGE_SIZE)
            .take(T9Pinyin.PAGE_SIZE)

    /** 光标在当前页内的位置，界面据此画反色方块 */
    val candidateCursor: Int
        get() = candidateIndex % T9Pinyin.PAGE_SIZE

    /**
     * 详情页当前这一位。
     * 列表、详情页、拨号必须读同一个属性：之前详情页用过滤后的列表取下标、
     * 拨号却用全量 contacts 取同一个下标，一搜索就会拨给列表里的另一个人。
     */
    val selectedContact: ContactEntry?
        get() = visibleContacts.getOrNull(detailIndex)

    /**
     * 按当前搜索条件过滤后的联系人；cursor 与详情都基于这个列表。
     *
     * 两条命中路径：姓名原文包含（系统键盘直接打「张」）与 T9 索引/号码包含（按数字搜）。
     * v1.1.0 之前只有后者，搜索框换成真实输入框之后，手打汉字也必须能搜到人。
     */
    val visibleContacts: List<ContactEntry>
        get() = if (contactQuery.isEmpty()) {
            contacts
        } else {
            contacts.filter {
                it.name.contains(contactQuery, ignoreCase = true) ||
                    ContactFilter.matches(it.searchDigits, it.number, contactQuery)
            }
        }

    /**
     * 图库总张数 = 系统相册里的照片 + 本次运行里拍的。
     * 实拍排在后面：刚拍的那张在图库最末尾，不会把系统照片的序号整体推后。
     */
    val galleryCount: Int
        get() = galleryItems.size + cameraShots.size

    /** 按号码分组后的短信会话，每组最新的一条在前；会话之间按最新时间排序 */
    val smsConversations: List<SmsConversation>
        get() {
            val groups = LinkedHashMap<String, MutableList<SmsEntry>>()
            for (sms in smsMessages) {
                val key = sms.address.ifBlank { "未知号码" }
                groups.getOrPut(key) { ArrayList() }.add(sms)
            }
            return groups.map { (address, list) ->
                SmsConversation(
                    address = address,
                    title = list.first().displayName ?: address,
                    latest = list.first(),
                    count = list.size
                )
            }.sortedByDescending { it.latest.dateMs }
        }

    /** 当前选中的会话 */
    val selectedConversation: SmsConversation?
        get() = smsConversations.getOrNull(smsIndex)

    /**
     * 常用区要显示的应用：**严格按 pinnedPackages 的顺序**，不是按名字排。
     * 找不到的（已卸载但还没被清理）直接跳过，不留空位。
     */
    val pinnedAppList: List<AppInfo>
        get() = pinnedPackages.mapNotNull { pkg -> appList.firstOrNull { it.packageName == pkg } }

    /** 桌面挑内容页的候选：已安装应用（扫一扫/付款码已按用户要求移除）+ 系统已有但桌面没有的快捷方式 */
    val desktopPickCandidates: List<com.sage.keyphone.util.DesktopSlot>
        get() = appList.map {
            com.sage.keyphone.util.DesktopSlot(
                kind = com.sage.keyphone.util.DesktopSlot.KIND_APP,
                packageName = it.packageName,
                label = it.label
            )
        } + desktopPinnedCandidates

    /**
     * v1.4.1：桌面「操作」菜单的条目。
     * 微信联系人快捷方式（微信「添加到桌面」）给出「视频通话 / 语音通话 / 打开聊天」；
     * 其他格子只有「打开」；空位是「添加内容」。
     * 「删除」与「返回（待机）」不放列表里——它们是这个菜单页的左 / 右软键（见软键标签）。
     */
    val desktopActions: List<DesktopAction>
        get() {
            val slot = desktopSlots.getOrNull(desktopIndex)
                ?: return listOf(DesktopAction(DesktopAction.KIND_OPEN, "添加内容"))
            val isWechat = slot.kind == com.sage.keyphone.util.DesktopSlot.KIND_SHORTCUT &&
                slot.packageName == com.sage.keyphone.util.WxCall.WECHAT_PACKAGE
            return buildList {
                if (isWechat) {
                    // 总开关（设置 → 快速通话）关闭时只保留「打开聊天」
                    if (wxCallEnabled) {
                        add(DesktopAction(DesktopAction.KIND_VIDEO, "视频通话"))
                        add(DesktopAction(DesktopAction.KIND_VOICE, "语音通话"))
                    }
                    add(DesktopAction(DesktopAction.KIND_OPEN, "打开聊天"))
                } else {
                    add(DesktopAction(DesktopAction.KIND_OPEN, "打开"))
                }
            }
        }

    /** 待机确认条要显示的联系人；为空表示不显示 */
    val quickConfirmContact: com.sage.keyphone.util.QuickContact?
        get() = quickContacts.firstOrNull { it.slot == quickConfirmSlot }

    /** 挑选页里按 T9 过滤后的联系人 */
    val quickPickCandidates: List<ContactEntry>
        get() = if (quickQuery.isEmpty()) {
            contacts
        } else {
            contacts.filter {
                it.searchDigits.contains(quickQuery) || it.name.contains(quickQuery, ignoreCase = true)
            }
        }

    /** 当前光标所在的应用（常用页看置顶表，全部页看过滤结果） */
    val currentApp: AppInfo?
        get() = if (appView == APP_VIEW_PINNED) {
            pinnedAppList.getOrNull(pinIndex)
        } else {
            visibleAppList.getOrNull(appIndex)
        }

    /** 当前光标这个应用是否已置顶，供左软键标签使用 */
    val currentAppPinned: Boolean
        get() = currentApp?.packageName?.let { pinnedPackages.contains(it) } ?: false

    /** 按 T9 搜索条件过滤后的应用列表 */
    val visibleAppList: List<AppInfo>
        get() = if (appQuery.isEmpty()) {
            appList
        } else {
            appList.filter {
                it.searchDigits.contains(appQuery) || it.label.contains(appQuery, ignoreCase = true)
            }
        }

    /** 列表里选中的那条短信 */
    val selectedSms: SmsEntry?
        get() = smsMessages.getOrNull(smsIndex)

    /** 详情页正在看的那条短信 */
    val detailedSms: SmsEntry?
        get() = smsMessages.getOrNull(smsDetailIndex)

    /** 详情页当前会话的全部短信，按时间从旧到新排列（聊天顺序） */
    val detailThread: List<SmsEntry>
        get() {
            val sms = detailedSms ?: return emptyList()
            val key = sms.address.ifBlank { "未知号码" }
            return smsMessages.filter { it.address.ifBlank { "未知号码" } == key }
                .sortedBy { it.dateMs }
        }

    /** 音乐列表按 T9 数字过滤后的歌曲 */
    val visibleMusic: List<MediaItem>
        get() = if (musicQuery.isEmpty()) {
            musicTracks
        } else {
            musicTracks.filter {
                it.name.contains(musicQuery, ignoreCase = true) ||
                    ContactFilter.buildIndex(it.name).contains(musicQuery) ||
                    ContactFilter.digitsOf(it.name).contains(musicQuery)
            }
        }

    /**
     * 列表里选中的歌曲。
     * 必须读过滤后的列表：有搜索词时光标是「过滤结果里的第几行」，
     * 用全量列表取同一个下标会指到另一首歌。
     */
    val selectedSong: MediaItem?
        get() = visibleMusic.getOrNull(songIndex)

    /** 正在播放的那一首；控制中心与播放页都读它，与列表光标无关 */
    val playingSong: MediaItem?
        get() = musicTracks.getOrNull(musicIndex)

    /** 当前选中的视频 */
    val selectedVideo: MediaItem?
        get() = videos.getOrNull(videoIndex)

    /** 当前选中的系统照片；选中实拍或空列表时为 null */
    val selectedPhoto: MediaItem?
        get() = galleryItems.getOrNull(galleryIndex)

    /** 当前选中的是不是本次拍摄的那张 */
    val selectedShot: Bitmap?
        get() = cameraShots.getOrNull(galleryIndex - galleryItems.size)

    /** 省电模式会强制压到最暗档，界面与遮罩都要读这个值 */
    val effectiveBrightness: Int
        // v1.3.3：省电模式已改为跳系统，不再由本应用锁 1 档亮度
        get() = brightness

    /** 振动开关的实际状态：省电模式下强制关闭，设置项呈灰不可改 */
    val effectiveVibrate: Boolean
        get() = vibrateEnabled && !powerSaving

    /** 照片与媒体权限是否已给，三个媒体界面共用 */
    val mediaReady: Boolean
        get() = mediaPermission == PermissionState.GRANTED

    /** 录音权限（RECORD_AUDIO）与媒体权限是两件事，独立判断 */
    val recordReady: Boolean
        get() = recorderPermission == PermissionState.GRANTED

    /** 当前选中的录音；列表为空时为 null */
    val selectedRecording: RecordingClip?
        get() = recordings.getOrNull(recordingIndex)

    /**
     * 屏幕左下角软键文字。
     * 规则：同一屏三个软键不许做同一件事，动作重复的位置一律留空；
     * 空着不是漏画，是这一格真的没有独立动作（老式直板机的软键也常空一格）。
     */
    val leftSoftLabel: String
        get() = when (screen) {
            // v1.3.4：待机左软键从「后台」改成「桌面」（后台没多大用处）
            Screen.STANDBY -> "桌面"
            // 控制中心：左边这一格给设置，从面板一步就能去改铃声、亮度、字体
            Screen.CONTROL_CENTER -> "设置"
            // 主菜单左软键切换大图标 / 列表视图，这一格是本版新增的独立动作
            Screen.MENU -> if (menuGridView) "列表" else "大图标"
            // 列表类界面：中键就是「打开」，左键再写「选择」等于同一件事
            Screen.TOOLS, Screen.SETTINGS, Screen.GAMES, Screen.MEDIA,
            Screen.APP_MORE -> " "
            // 常用联系人设置页：左软键清掉当前位
            Screen.SETTINGS_QUICK -> "清除"
            // 「我的应用」左软键 = 置顶 / 取消置顶（一个动作，不做二级菜单）
            Screen.APP_LIST -> when {
                currentApp == null -> " "
                currentAppPinned -> "取消置顶"
                else -> "置顶"
            }
            Screen.DIAL -> "清空"
            // 短信：列表页左软键写新短信，详情页左软键回复这一条
            Screen.SMS_LIST -> "写短信"
            Screen.SMS_DETAIL -> "回复"
            // 短信的发送动作交给中键（OK 键更大更好按），左边不再重复
            Screen.MESSAGE_COMPOSER -> " "
            // 通讯录列表左软键 = 选项菜单（添加/编辑/删除）
            Screen.CONTACTS -> if (permission == PermissionState.DENIED) "去设置" else "选项"
            Screen.CONTACT_DETAIL -> "发短信"
            Screen.CONTACT_EDIT -> "保存"
            // 文件管理：左软键展开选项菜单（删除 / 新建文件夹 / 复制 / 粘贴）
            Screen.FILE_MANAGER -> "选项"
            Screen.STORAGE -> "清理"
            Screen.CALCULATOR -> "清空"
            Screen.CALENDAR -> " "
            Screen.NOTE_LIST -> "新建"
            Screen.NOTE_EDIT -> "清空"
            Screen.STOPWATCH -> "重置"
            Screen.UNIT_CONVERTER -> "清空"
            Screen.SNAKE, Screen.TETRIS -> "重开"
            // 三个媒体列表都要先有权限：没授权时左软键改口成「允许」，按下去先申请；
            // 授权之后中键就是播放/查看，左边留空，不再重复一遍
            Screen.MUSIC_LIST, Screen.VIDEO_LIST, Screen.GALLERY_LIST ->
                if (mediaReady) " " else "允许"
            // 录音页：左进列表、中开始/停止、右回上级，三个去向互不重叠
            Screen.RECORDER -> "列表"
            // 录音列表：左删除（二次确认）、中播放、右返回
            Screen.RECORDER_LIST -> "删除"
            Screen.VIDEO_PLAYER -> "外部"
            // 相机左软键切换拍照/录像
            Screen.CAMERA -> if (cameraVideoMode) "拍照模式" else "录像模式"
            // 看图页：左软键留空——中键已经是「系统看图」，两个软键同名会像有两个入口
            Screen.GALLERY_VIEW -> " "
            // 桌面左软键：返回 → 操作（v1.4.1）；挑内容页左软键仍是返回
            Screen.DESKTOP -> "操作"
            Screen.DESKTOP_PICK -> "返回"
            // 操作菜单：左软键 = 删除这一格（空位无名额），右软键 = 待机（见 rightSoftLabel）
            Screen.DESKTOP_ACTIONS -> if (desktopSlots.getOrNull(desktopIndex) == null) " " else "删除"
            Screen.APP_SHORTCUTS -> "添加"
            // 搜索页：左软键打开引擎选择（换百度/Bing/搜狗…）
            Screen.SEARCH -> "引擎"
            else -> " "
        }

    /** 屏幕右下角软键文字 */
    val rightSoftLabel: String
        get() = when (screen) {
            // v1.1.0：输入界面的右软键统一是「退格」（删最后一个字符），不是整条清空
            Screen.MESSAGE_COMPOSER, Screen.NOTE_EDIT, Screen.CONTACT_EDIT -> "退格"
            Screen.DIAL, Screen.CALCULATOR, Screen.UNIT_CONVERTER -> "删除"
            // 搜索框同理：有搜索词时右软键退一格，空着时才是返回
            Screen.CONTACTS -> if (contactQuery.isEmpty()) "返回" else "退格"
            Screen.APP_LIST -> if (appQuery.isEmpty()) "返回" else "退格"
            Screen.MUSIC_LIST -> if (musicQuery.isEmpty()) "返回" else "退格"
            // 待机时右软键是通讯录入口，这是本阶段新增的快捷方式
            Screen.STANDBY -> "通讯录"
            // 桌面右软键 = 删除光标格（付款码已移除）
            Screen.DESKTOP -> "删除"
            // v1.4.1：操作菜单右软键直接回待机（菜单里不再重复列一条「返回待机」）
            Screen.DESKTOP_ACTIONS -> "待机"
            // 搜索页同输入界面：右软键退一个字符；引擎选择页走默认「返回」
            Screen.SEARCH -> "退格"
            else -> "返回"
        }

    /**
     * 屏幕底部中间那一格软键文字，对应键盘中央的 OK 键。
     * 只描述「按下去会发生什么」，不写按键名，避免和左/右软键重复。
     */
    val centerSoftLabel: String
        get() = when (screen) {
            Screen.STANDBY -> "菜单"
            Screen.MENU, Screen.TOOLS, Screen.SETTINGS, Screen.GAMES, Screen.MEDIA -> "打开"
            Screen.FILE_MANAGER -> "打开"
            Screen.DIAL -> "拨号"
            Screen.SMS_LIST -> "查看"
            Screen.MESSAGE_COMPOSER -> "发送"
            Screen.CONTACTS -> "详情"
            Screen.CONTACT_DETAIL, Screen.CALL_LOG -> "拨号"
            Screen.CONTACT_EDIT -> "切换"
            Screen.APP_LIST, Screen.APP_MORE -> "打开"
            // 设置页是「选人去绑」，挑人页才是「绑定」
            Screen.SETTINGS_QUICK -> "选择"
            Screen.SETTINGS_QUICK_PICK -> "绑定"
            Screen.NOTE_LIST -> "查看"
            Screen.NOTE_EDIT -> "保存"
            Screen.CALCULATOR -> "等于"
            Screen.CALENDAR -> "今天"
            Screen.STOPWATCH -> "计时"
            Screen.SNAKE -> "暂停"
            Screen.TETRIS -> "旋转"
            Screen.MUSIC_LIST, Screen.VIDEO_LIST -> "播放"
            // 播放器里中键是开关，标签跟着实际状态走，避免「显示播放其实在暂停」
            Screen.MUSIC_PLAYER -> if (musicPlaying) "暂停" else "播放"
            Screen.VIDEO_PLAYER -> if (videoPlaying) "暂停" else "播放"
            Screen.RECORDER_LIST -> if (recordingPlaying >= 0) "停止" else "播放"
            Screen.RECORDER -> if (recorderRunning) "停止" else "开始"
            // 相机确认键：拍照 / 开始录像 / 停止录像
            Screen.CAMERA -> if (!cameraVideoMode) "拍照"
                else if (cameraRecording) "停止录像" else "开始录像"
            Screen.GALLERY_LIST -> if (galleryInFolder) "查看" else "打开"
            Screen.STORAGE -> "执行"
            Screen.ABOUT -> "确认"
            Screen.SETTINGS_SOUND, Screen.SETTINGS_PROFILE,
            Screen.SETTINGS_NETWORK, Screen.SETTINGS_BATTERY -> "切换"
            // 语音播报页：第一行是开关，第二行只读状态
            Screen.SETTINGS_TTS -> if (ttsIndex == 0) "开关" else " "
            // 无障碍页三行里只有后两行是动作，第一行是只读状态
            Screen.SETTINGS_ACCESSIBILITY -> if (accessibilityIndex == 0) " " else "执行"
            // 更新日志只读：中键不给假动作
            Screen.SETTINGS_CHANGELOG -> " "
            // 数据备份：光标所在行按下去就是执行（导出 / 导入）
            Screen.SETTINGS_BACKUP -> "执行"
            // 方格布局下 OK 是「换下一档」，不是开关
            Screen.CONTROL_CENTER -> "切换"
            // 看图页中键 = 交给系统图库看大图；单位换算、短信详情没有确认动作
            Screen.GALLERY_VIEW -> "系统看图"
            // 桌面上 OK 跟着光标格：空位写「添加」，有内容写「打开」
            Screen.DESKTOP -> if (desktopSlots.getOrNull(desktopIndex) == null) "添加" else "打开"
            // 付款码页中键 = 换一张图
            Screen.DESKTOP_PICK -> "放这里"
            Screen.DESKTOP_ACTIONS -> "执行"
            // 快速通话设置：六行里只有「校准状态」是只读的，其余按下去都有动作
            Screen.SETTINGS_WX_CALL -> if (wxCallIndex == 2) " " else "执行"
            Screen.APP_SHORTCUTS -> "打开"
            Screen.UNIT_CONVERTER, Screen.SMS_DETAIL -> " "
            // 显示设置各行动作不同：3 壁纸开关、4 选壁纸、5/6 布局锁
            Screen.SETTINGS_DISPLAY -> when (displayIndex) {
                3 -> "开关"
                4 -> "选图"
                5, 6 -> "切换"
                else -> " "
            }
            // 搜索页：中键直接搜当前关键词；引擎选择页确认选用；看电视确认播放
            Screen.SEARCH -> "搜索"
            Screen.SEARCH_ENGINES -> "选用"
            Screen.TV -> "播放"
            else -> "确认"
        }
}
