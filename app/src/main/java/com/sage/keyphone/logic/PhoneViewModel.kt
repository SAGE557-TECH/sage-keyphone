package com.sage.keyphone.logic

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.ContactsContract
import android.service.notification.NotificationListenerService
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sage.keyphone.data.LocalContactRepository
import com.sage.keyphone.data.SageDatabase
import com.sage.keyphone.service.RetroNotificationService
import com.sage.keyphone.service.SageAccessibilityService
import com.sage.keyphone.ui.theme.UiScale
import com.sage.keyphone.util.BatteryStatus
import com.sage.keyphone.util.DeviceStatus
import com.sage.keyphone.util.CrashLogger
import com.sage.keyphone.util.PermissionManager
import com.sage.keyphone.util.PinnedApps
import androidx.core.content.FileProvider
import com.sage.keyphone.util.SystemIntents
import com.sage.keyphone.util.SystemToggles
import com.sage.keyphone.util.TTSManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

/**
 * 全部交互的入口：屏幕上的每一个键最终都调用这里的方法。
 * 界面只负责画，不持有业务状态，因此旋转、返回栈重建都不会丢东西。
 */
class PhoneViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = CallHistoryRepository(application)
    private val noteRepository = NoteRepository(application)
    /** 本地通讯录仓库（Room）。第二批的联系人增删改查与拨号反查都走这里。 */
    private val localContacts = LocalContactRepository(
        SageDatabase.get(application).localContactDao()
    )

    /** 开关与偏好单独存一份：属于用户设置，跨进程重启也应该保留 */
    private val settingsPrefs =
        application.getSharedPreferences("retrophone_settings", Context.MODE_PRIVATE)

    /** T9 多击状态机；信息与记事本共用，切界面或保存后重置 */
    private val t9 = T9Input()

    /** 拼音反查表：启动时在后台建好，未就绪时按数字只攒缓冲、不显示候选 */
    @Volatile
    private var dictionary: PinyinDictionary? = null

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private var hintJob: Job? = null
    private var clearMessageJob: Job? = null

    /**
     * 游戏与播放的驱动协程。全部集中在 ViewModel 里：
     * 界面被销毁重建时循环不受影响，离开对应界面时由 stop* 回收，不会泄漏。
     */
    private var snakeJob: Job? = null
    private var tetrisJob: Job? = null
    private var recorderJob: Job? = null
    private var photoJob: Job? = null
    /** 录音删除的二次确认超时 */
    private var deleteArmJob: Job? = null
    /** 删除本地联系人的二次确认标记：第一次只提示，第二次才真删 */
    private var contactDeleteArmed = false

    /**
     * 音乐播放器不在这里了，交给 [MusicController]：
     * 播放器一旦跟着 ViewModel 走，界面一销毁歌就断，后台播放无从谈起。
     * 这里只订阅它的状态并把用户按键转发过去。
     */

    /** 通知权限只在本次运行里问一次，拒绝之后不再反复弹 */
    private var notificationAsked = false

    /** 勿扰授权页只在本次运行里领用户去一次，避免每切一次情景模式就跳一次系统设置 */
    private var dndGuideShown = false

    /** 真实录音机：录的是麦克风，必须确保离开页面时停掉，否则麦克风一直被占用 */
    private var audioRecorder: AudioRecorder? = null

    /** 录音回放的播放器，和音乐播放器分开，两个声音互不干扰 */
    private var recordingPlayer: MediaPlayer? = null

    /** 等待 CALL_PHONE 授权结果的号码；授权回来后才真正拨出 */
    private var pendingCallNumber: String? = null

    /**
     * 应用是否在前台。整点报时只在「用户正在用这台机器」时响：
     * 退到后台还念时间，会盖住别的应用的声音，那是骚扰不是功能。
     */
    private var foreground = true

    /** 上一次整点报时的「小时」；0..23，-1 表示还没报过 */
    private var lastChimeHour = -1

    init {
        // 播放器需要 Application context 才能在后台独立于界面工作
        MusicController.attach(application)
        // 语音引擎同样要在进程早期拿到 Application context，真正 bind 留到开关打开时
        TTSManager.attach(application)
        // 播放状态只有一个来源：控制器每 200ms 推一次进度，界面只做镜像
        viewModelScope.launch {
            MusicController.state.collect { playback ->
                _ui.update {
                    it.copy(
                        musicTracks = playback.tracks,
                        musicIndex = playback.index,
                        musicPlaying = playback.playing,
                        musicProgressMs = playback.positionMs,
                        musicDurationMs = playback.durationMs
                    )
                }
            }
        }
        // 打不开的音频（编码不支持、文件被删）由控制器上报，这里翻成一句中文提示
        viewModelScope.launch {
            MusicController.errors.collect { message -> showHint(message, HINT_LONG_MS) }
        }
        // 电量、信号、铃声状态是环境状态，开机就要有；之后每 15 秒自己重读一次
        refreshStatusBar()
        startStatusTicker()
        startHourlyChime()
        // 语音播报开关是用户偏好：开着就在启动时把引擎带上，不必等用户再进设置点一次
        if (PermissionManager.isTtsEnabled(application)) {
            TTSManager.setEnabled(application, true)
        }
        // SharedPreferences 首次读盘会碰文件，统一放 IO，读完再回填状态
        viewModelScope.launch {
            applyLoadedSnapshot(readSnapshot(), loadWallpaperUri())
            // v1.4.0：启动就读一次存储占用——设置页「存储」摘要不再先闪一个 0.0G，
            // 等用户点进存储页才变成真值
            refreshStorage()
            // v1.4.1：快速通话设置值（开关 / 等待档位 / 校准状态 / 电池优化白名单）
            refreshWxCallState()
        }

        // v1.4.0：应用列表后台预热。首次点「我的应用」时列表已在内存里，不用再等扫描
        ensureAppList()

        // 拼音反查表要扫七千多个 GB2312 汉字，只在后台建一次；
        // 建好之前用户可能已经按了数字，这里回填一次候选，界面不会空着。
        viewModelScope.launch(Dispatchers.Default) {
            val built = PinyinDictionary.build()
            dictionary = built
            if (_ui.value.pinyinDigits.isNotEmpty()) refreshCandidates()
        }

        // 通知监听服务往单例仓库里写，界面只订阅，不持有服务实例。
        // 服务可能在应用没打开时就收了通知，所以这里一启动就能拿到历史列表。
        viewModelScope.launch {
            NotificationStore.items.collect { list ->
                _ui.update { state -> state.copy(notifications = list) }
            }
        }

        // 服务连没连单独订阅：掉线时界面要换一句提示，不能显示成「暂无通知」
        viewModelScope.launch {
            NotificationStore.connected.collect { on ->
                _ui.update { it.copy(notifConnected = on) }
            }
        }

        // 本地通讯录：Room 变更经 Flow 推过来，与系统联系人那份重新合并展示。
        // v1.4.1 修：不再从旧合并列表里"减掉旧本地"倒推系统联系人（容易被覆盖/同名同号删错），
        // 系统联系人单独存 systemContacts，合并只做「本地 + 系统」
        viewModelScope.launch {
            localContacts.observeAll().collect { list ->
                _ui.update {
                    it.copy(
                        localContacts = list,
                        contacts = mergedContacts(list, it.systemContacts)
                    )
                }
            }
        }

        // 授权过但服务没连上时（重装 APK、被系统回收、被强行停止），
        // 系统不会再自动重连，通知就永远进不来了——用户只会看到「暂无通知」。
        // 每次进程启动请求重绑一次，连上后 onListenerConnected 会把当前通知栏补齐。
        rebindNotificationListener()
    }

    /**
     * 让通知监听服务重连一次。
     * 没授权时不做：requestRebind 对未授权的组件是空操作，但没必要每次都试。
     */
    private fun rebindNotificationListener() {
        val context = getApplication<Application>()
        if (!SystemToggles.isNotificationAccessEnabled(context)) return
        runCatching {
            NotificationListenerService.requestRebind(
                ComponentName(context, RetroNotificationService::class.java)
            )
        }
    }

    // ---------------------------------------------------------------- 数字键

    /** 数字键分流：不同界面含义不同，星号与井号在各界面各有约定 */
    fun onDigit(digit: Char) {
        when (_ui.value.screen) {
            Screen.STANDBY -> {
                // v1.3.2：1~9 里绑了常用联系人，按一下就先把人显示出来（绿键才拨，防误触）；
                // 没绑的照旧进拨号页面输入号码
                val slot = digit.digitToIntOrNull() ?: 0
                val quick = _ui.value.quickContacts.firstOrNull { it.slot == slot }
                if (quick != null && _ui.value.quickConfirmSlot == 0) {
                    _ui.update { it.copy(quickConfirmSlot = slot) }
                    speak("${quick.name}，绿键拨打")
                } else {
                    _ui.update {
                        it.copy(
                            screen = Screen.DIAL,
                            dialNumber = digit.toString(),
                            quickConfirmSlot = 0
                        )
                    }
                    prefetchContactsIfNeeded()
                    refreshDialMatchedName(digit.toString())
                    speak(digit.toString())
                }
            }
            Screen.DIAL -> {
                appendDial(digit.toString())
                // 拨号时每按一键念出这个数字：看不见屏幕也能确认自己按对了
                speak(digit.toString())
            }
            Screen.CONTACTS -> {
                // 选项菜单打开时，数字无意义；否则追加搜索条件
                if (!_ui.value.contactMenuOpen && digit.isDigit()) appendContactQuery(digit)
            }
            Screen.MESSAGE_COMPOSER -> {
                if (_ui.value.smsRecipientFocused && digit.isDigit()) {
                    // 收件人栏：按纯号码输入，并实时反查姓名
                    val next = (_ui.value.smsRecipient + digit).take(MAX_DIAL_LENGTH)
                    _ui.update { it.copy(smsRecipient = next) }
                    refreshDialMatchedName(next)
                } else {
                    typeText(digit)
                }
            }
            Screen.CONTACT_EDIT -> typeContactEdit(digit)
            Screen.APP_LIST -> if (digit.isDigit()) appendAppQuery(digit)
            Screen.SETTINGS_QUICK_PICK -> if (digit.isDigit()) {
                _ui.update { it.copy(quickQuery = it.quickQuery + digit, contactIndex = 0) }
            }
            // 桌面：数字 1~9 对应九格，有内容就打开，空位就进去添加
            Screen.DESKTOP -> if (digit.isDigit()) {
                val idx = digit.digitToInt() - 1
                if (idx in 0 until com.sage.keyphone.util.DesktopStore.SIZE) openOrAddDesktopSlot(idx)
            }
            Screen.MUSIC_LIST -> if (digit.isDigit()) appendMusicQuery(digit)
            Screen.NOTE_EDIT -> typeText(digit)
            // v1.4.0：搜索框同样用 T9 输入（长短按规则与记事本一致）
            Screen.SEARCH -> typeText(digit)
            Screen.CALCULATOR -> when (digit) {
                '#' -> calculatorDot()
                '*' -> calculatorOperator()
                else -> calculatorDigit(digit)
            }
            Screen.UNIT_CONVERTER -> when (digit) {
                '#' -> converterDot()
                '*' -> Unit
                else -> converterDigit(digit)
            }
            else -> Unit
        }
    }

    /** 长按 0：信息/记事本输入空格，拨号界面输入「+」 */
    fun onLongZero() {
        when (_ui.value.screen) {
            Screen.MESSAGE_COMPOSER, Screen.NOTE_EDIT, Screen.SEARCH -> typeText('0')
            Screen.CALCULATOR -> calculatorDigit('0')
            Screen.UNIT_CONVERTER -> converterDigit('0')
            Screen.STANDBY -> _ui.update {
                it.copy(screen = Screen.DIAL, dialNumber = "+")
            }
            Screen.DIAL -> appendDial("+")
            else -> Unit
        }
    }

    private fun appendDial(piece: String) {
        _ui.update { state ->
            if (state.dialNumber.length + piece.length > MAX_DIAL_LENGTH) {
                state
            } else {
                state.copy(dialNumber = state.dialNumber + piece)
            }
        }
        refreshDialMatchedName(_ui.value.dialNumber)
    }

    // ---------------------------------------------------------------- T9 文本输入

    /**
     * 信息与记事本共用的输入入口，按当前模式分两路：
     * 拼音模式：2–9 攒数字拼音、1 选字、0 空格、星号切模式；
     * 字母模式：还是原来的多击，星号在 abc / ABC / 拼音 之间循环。
     * 写到哪个字段由当前界面决定，正文不会串到另一个界面。
     */
    private fun typeText(key: Char) {
        val state = _ui.value
        // v1.4.1：搜索页一按键就说明在打关键词，光标跟着回到输入行（否则停在引擎行时右边写着「百度」）
        if (state.screen == Screen.SEARCH && state.searchRow != 1) {
            _ui.update { it.copy(searchRow = 1) }
        }
        if (state.pinyinMode) {
            when (key) {
                '*' -> cycleInputMode()
                '1' -> commitCandidate()
                '0' -> commitSpace()
                in '2'..'9' -> appendPinyinDigit(key)
                // 井号在拼音模式下没有符号可插，保持安静，不弹任何提示
                else -> Unit
            }
            return
        }
        if (key == '*') {
            t9.reset()
            cycleInputMode()
            return
        }
        val typed = t9.press(key, state.draftText, state.upperCase)
        if (typed == state.draftText) return
        setDraft(typed)
    }

    /** 正文只写当前界面的那个字段，避免在信息里输入却落到笔记草稿 */
    private fun setDraft(text: String) {
        _ui.update {
            when (it.screen) {
                Screen.NOTE_EDIT -> it.copy(noteDraft = text)
                // v1.4.0：搜索框独立字段，不与短信正文串
                Screen.SEARCH -> it.copy(searchQuery = text.take(MAX_SEARCH_QUERY_LENGTH))
                else -> it.copy(messageText = text)
            }
        }
    }

    /** 模式循环：拼音 → abc → ABC → 拼音，切模式必须重置多击分组 */
    private fun cycleInputMode() {
        t9.reset()
        _ui.update {
            when {
                it.pinyinMode -> it.copy(
                    pinyinMode = false,
                    upperCase = false,
                    pinyinDigits = "",
                    candidates = emptyList(),
                    candidateIndex = 0,
                    pinyinSyllables = emptyList()
                )
                !it.upperCase -> it.copy(upperCase = true)
                else -> it.copy(upperCase = false, pinyinMode = true)
            }
        }
    }

    /** 数字进缓冲，最多六位，超过就不再接受 */
    private fun appendPinyinDigit(digit: Char) {
        if (_ui.value.pinyinDigits.length >= T9Pinyin.MAX_DIGITS) return
        _ui.update { it.copy(pinyinDigits = it.pinyinDigits + digit, candidateIndex = 0) }
        refreshCandidates()
    }

    /** 按当前数字串重算音节与候选字；词库还没建好就只保留数字 */
    private fun refreshCandidates() {
        val digits = _ui.value.pinyinDigits
        val dict = dictionary
        if (digits.isEmpty() || dict == null) {
            _ui.update {
                it.copy(candidates = emptyList(), candidateIndex = 0, pinyinSyllables = emptyList())
            }
            return
        }
        val syllables = dict.syllablesFor(digits)
        val chars = dict.candidatesFor(syllables)
        _ui.update { it.copy(candidates = chars, candidateIndex = 0, pinyinSyllables = syllables) }
    }

    /** 1 键：把光标处的候选字写进正文，然后清空缓冲准备下一个音节 */
    private fun commitCandidate() {
        val state = _ui.value
        val picked = state.candidates.getOrNull(state.candidateIndex) ?: return
        val text = state.draftText + picked
        t9.reset()
        _ui.update {
            it.copy(
                messageText = if (it.screen == Screen.NOTE_EDIT || it.screen == Screen.SEARCH) it.messageText else text,
                noteDraft = if (it.screen == Screen.NOTE_EDIT) text else it.noteDraft,
                searchQuery = if (it.screen == Screen.SEARCH) text.take(MAX_SEARCH_QUERY_LENGTH) else it.searchQuery,
                pinyinDigits = "",
                candidates = emptyList(),
                candidateIndex = 0,
                pinyinSyllables = emptyList()
            )
        }
    }

    /** 0 键：插入空格，同时结束当前音节 */
    private fun commitSpace() {
        val text = _ui.value.draftText + " "
        t9.reset()
        _ui.update {
            it.copy(
                messageText = if (it.screen == Screen.NOTE_EDIT || it.screen == Screen.SEARCH) it.messageText else text,
                noteDraft = if (it.screen == Screen.NOTE_EDIT) text else it.noteDraft,
                searchQuery = if (it.screen == Screen.SEARCH) text.take(MAX_SEARCH_QUERY_LENGTH) else it.searchQuery,
                pinyinDigits = "",
                candidates = emptyList(),
                candidateIndex = 0,
                pinyinSyllables = emptyList()
            )
        }
    }

    /** 左右键：在候选里挪一格，到头绕回 */
    private fun moveCandidate(step: Int) {
        _ui.update {
            if (it.candidates.isEmpty()) it
            else it.copy(candidateIndex = wrap(it.candidateIndex + step, it.candidates.size))
        }
    }

    /** 上下键：优先在音节之间跳，只有一个音节时才翻页 */
    private fun pageCandidate(step: Int) {
        val state = _ui.value
        if (state.candidates.isEmpty()) return
        val dict = dictionary
        if (dict == null || state.pinyinSyllables.size <= 1) {
            turnCandidatePage(state, step)
            return
        }
        // 94264 同时命中 xiang 与 zhang：上下键直接跳到下一组，
        // 否则想打「张」要按几十次右键，这是同音数字串最难受的地方
        var offset = 0
        val starts = state.pinyinSyllables.map { syllable ->
            val start = offset
            offset += dict.charCount(syllable)
            start
        }.filter { it < state.candidates.size }
        if (starts.size <= 1) {
            turnCandidatePage(state, step)
            return
        }
        val current = starts.indexOfLast { it <= state.candidateIndex }.coerceAtLeast(0)
        val next = wrap(current + step, starts.size)
        _ui.update { it.copy(candidateIndex = starts[next]) }
    }

    /** 只有一个音节时，上下键退化成普通翻页 */
    private fun turnCandidatePage(state: UiState, step: Int) {
        val page = wrap(state.candidatePage + step, state.candidatePageCount)
        val index = (page * T9Pinyin.PAGE_SIZE).coerceAtMost(state.candidates.size - 1)
        _ui.update { it.copy(candidateIndex = index) }
    }

    /**
     * 右软键删除：先退拼音缓冲里的数字，缓冲空了才删正文。
     * 实体机输入法都是这个顺序，否则删一位拼音要点两次。
     */
    private fun deleteDraftChar() {
        t9.reset()
        val state = _ui.value
        if (state.pinyinMode && state.pinyinDigits.isNotEmpty()) {
            _ui.update { it.copy(pinyinDigits = it.pinyinDigits.dropLast(1), candidateIndex = 0) }
            refreshCandidates()
            return
        }
        setDraft(state.draftText.dropLast(1))
    }

    /** 离开输入界面时清掉缓冲，否则下次进来会看到上次没选完的音节 */
    private fun clearPinyin() {
        _ui.update {
            if (it.pinyinDigits.isEmpty() && it.candidates.isEmpty()) {
                it
            } else {
                it.copy(
                    pinyinDigits = "",
                    candidates = emptyList(),
                    candidateIndex = 0,
                    pinyinSyllables = emptyList()
                )
            }
        }
    }

    /**
     * 模拟发送：不申请 SEND_SMS，不发真实短信，只在屏幕提示 2 秒后清空正文。
     * 清空前比对快照，避免把用户在这 2 秒里新输入的内容一起抹掉。
     */
    private fun sendMessage() {
        val snapshot = _ui.value.messageText
        if (snapshot.isBlank()) {
            showHint("内容为空")
            return
        }
        showHint("已发送（模拟）", SENT_HINT_MS)
        // 存储页要统计"短信条数"，这里累加一条并落盘；不触碰任何系统短信
        val sentCount = _ui.value.sentMessageCount + 1
        settingsPrefs.edit().putInt(KEY_SENT_COUNT, sentCount).apply()
        _ui.update { it.copy(sentMessageCount = sentCount) }
        clearMessageJob?.cancel()
        clearMessageJob = viewModelScope.launch {
            delay(SENT_HINT_MS)
            t9.reset()
            clearPinyin()
            _ui.update { state ->
                if (state.messageText == snapshot) state.copy(messageText = "") else state
            }
        }
    }

    // ---------------------------------------------------------------- 方向键

    fun onUp() = handleDirection(up = true)

    fun onDown() = handleDirection(up = false)

    fun onLeft() = handleHorizontal(left = true)

    fun onRight() = handleHorizontal(left = false)

    /** 上下键：列表类界面移动光标，日历改年份，换算改类别 */
    private fun handleDirection(up: Boolean) {
        val step = if (up) -1 else 1
        when (_ui.value.screen) {
            // 待机桌面：上键控制中心、下键下拉系统通知栏（v1.2.0 起不再有 App 内通知中心）
            Screen.STANDBY -> if (up) openControlCenter() else pullNotificationShade()
            // 控制中心是 4×2 方格，上下键跨行（±4），到边界环绕
            Screen.CONTROL_CENTER -> moveControlInGrid(dx = 0, dy = step)
            Screen.MENU -> moveMenu(step)
            Screen.TOOLS -> moveTool(step)
            Screen.CONTACTS -> if (!moveContactMenu(step)) moveContact(step)
            Screen.CONTACT_EDIT -> shiftContactEditField()
            Screen.APP_LIST -> moveAppVertical(step)
            Screen.CALL_LOG -> moveCallLog(step)
            Screen.SETTINGS -> moveSetting(step)
            Screen.SETTINGS_SOUND -> moveSound(step)
            Screen.SETTINGS_PROFILE -> moveProfile(step)
            Screen.SETTINGS_DISPLAY -> moveDisplay(step)
            Screen.SETTINGS_NETWORK -> moveNetwork(step)
            Screen.SETTINGS_BATTERY -> moveBattery(step)
            Screen.SETTINGS_TTS -> moveTts(step)
            Screen.SETTINGS_BACKUP -> moveBackup(step)
            // v1.4.1：快速通话设置页六行上下移动
            Screen.SETTINGS_WX_CALL -> _ui.update {
                it.copy(wxCallIndex = wrap(it.wxCallIndex + step, WX_CALL_ROW_COUNT))
            }
            Screen.FILE_MANAGER -> if (!moveFileMenu(step)) moveFile(step)
            Screen.APP_MORE -> moveMoreApp(step)
            // 桌面：3×3 九格四向移动（环绕）
            Screen.DESKTOP -> moveDesktop(dx = 0, dy = step)
            // v1.4.1：桌面「操作」菜单上下选条目
            Screen.DESKTOP_ACTIONS -> _ui.update {
                val size = it.desktopActions.size
                if (size == 0) it else it.copy(desktopActionIndex = wrap(it.desktopActionIndex + step, size))
            }
            Screen.DESKTOP_PICK -> _ui.update {
                val size = it.desktopPickCandidates.size
                if (size == 0) it else it.copy(desktopPickIndex = wrap(it.desktopPickIndex + step, size))
            }
            Screen.APP_SHORTCUTS -> _ui.update {
                val size = it.appShortcuts.size
                if (size == 0) it else it.copy(appShortcutIndex = wrap(it.appShortcutIndex + step, size))
            }
            // 常用联系人：九个位置等分一屏，直接环绕走
            Screen.SETTINGS_QUICK -> _ui.update {
                it.copy(quickSettingIndex = wrap(it.quickSettingIndex + step, com.sage.keyphone.util.QuickContacts.SLOTS))
            }
            Screen.SETTINGS_QUICK_PICK -> _ui.update {
                val size = it.quickPickCandidates.size
                if (size == 0) it else it.copy(contactIndex = wrap(it.contactIndex + step, size))
            }
            Screen.SETTINGS_ACCESSIBILITY -> moveAccessibility(step)
            Screen.SETTINGS_CHANGELOG -> moveChangelog(step)
            Screen.STORAGE -> moveStorage(step)
            Screen.NOTE_LIST -> moveNote(step)
            Screen.WORLD_CLOCK -> moveWorld(step)
            Screen.CALENDAR -> shiftCalendar(yearStep = step)
            Screen.UNIT_CONVERTER -> shiftCategory(step)
            Screen.GAMES -> moveGame(step)
            // 贪吃蛇：上下键即转向，左右键在下面处理
            Screen.SNAKE -> turnSnake(if (up) Direction.UP else Direction.DOWN)
            // 俄罗斯方块：上键硬降、下键加速一格
            Screen.TETRIS -> _ui.update {
                it.copy(tetris = if (up) it.tetris.hardDrop() else it.tetris.down())
            }
            Screen.MEDIA -> moveMedia(step)
            Screen.MUSIC_LIST -> moveSong(step)
            // 播放页：上下键换上一首/下一首，左右键留给进度
            Screen.MUSIC_PLAYER -> shiftSong(step)
            Screen.RECORDER_LIST -> moveRecording(step)
            Screen.VIDEO_LIST -> moveVideo(step)
            Screen.GALLERY_LIST ->
                if (_ui.value.galleryInFolder) moveGallery(step) else moveGalleryFolder(step)
            Screen.ABOUT ->
                if (_ui.value.aboutSection != 0) _ui.update { it.copy(aboutSection = 0) }
                else moveAbout(step)
            // 输入界面：上下键翻候选页
            Screen.SMS_LIST -> moveSms(step)
            Screen.MESSAGE_COMPOSER, Screen.NOTE_EDIT -> pageCandidate(step)
            // v1.4.1：搜索页的上下键分两种状态——
            // 正在 T9 拼字（有拼音缓冲）时翻候选页；没在拼字时才在「引擎 / 输入框 / 搜索」三行间移动。
            // 以前两处分支同时写了 SEARCH，前一条把后一条挡住，三行永远移不动
            Screen.SEARCH -> if (_ui.value.pinyinDigits.isNotEmpty()) {
                pageCandidate(step)
            } else {
                _ui.update { it.copy(searchRow = wrap(it.searchRow + step, 3)) }
            }
            Screen.SEARCH_ENGINES -> _ui.update {
                it.copy(searchEngineIndex = wrap(it.searchEngineIndex + step, SEARCH_ENGINES.size))
            }
            // v1.4.1：看电视选台
            Screen.TV -> _ui.update {
                val size = it.tvChannels.size
                if (size == 0) it else it.copy(tvChannelIndex = wrap(it.tvChannelIndex + step, size))
            }
            else -> Unit
        }
    }

    /** 左右键：日历改月份，换算改单位对，闹钟改时间，其余界面无绑定 */
    private fun handleHorizontal(left: Boolean) {
        val step = if (left) -1 else 1
        when (_ui.value.screen) {
            // 待机桌面：左进日历，右直接打开「我的应用」（v1.2.0 新增）
            Screen.STANDBY -> if (left) {
                openCalendar(fromStandby = true)
            } else {
                // 从待机右键直接进来的，返回就应该回待机，而不是多绕一层主菜单
                openAppList(fromStandby = true)
            }
            // 「我的应用」左右方向键：常用页 ⇄ 全部页
            Screen.APP_LIST -> moveAppHorizontal(step)
            Screen.DESKTOP -> moveDesktop(dx = step, dy = 0)
            // 文件管理：左右方向键都回上一级目录，比按右软键更符合「层层往外退」的直觉；
            // 到根了同样退回主菜单，否则这两个键在根目录就是失效的
            Screen.FILE_MANAGER -> if (!fileParent()) {
                _ui.update { it.copy(screen = Screen.MENU) }
            }
            // 主菜单：大图标视图一屏一项，左右键也能翻；列表模式仍只让上下键移动
            Screen.MENU -> if (_ui.value.menuGridView) moveMenu(step) else Unit
            // v1.3.2 改成方格后，方向键统一只负责移动光标，
            // 取值靠 OK 键当场切换——方格布局里「左右」既可以是移动也可以是调值，
            // 混在一起老人根本分不清，索性拆干净。
            Screen.CONTROL_CENTER -> moveControlInGrid(dx = step, dy = 0)
            Screen.CALENDAR -> shiftCalendar(monthStep = step)
            Screen.UNIT_CONVERTER -> shiftPair(step)
            Screen.SETTINGS_SOUND ->
                if (_ui.value.soundMenuIndex >= 2) shiftRingtone(step)
            Screen.SETTINGS_DISPLAY -> when (_ui.value.displayIndex) {
                0 -> shiftBrightness(step)
                1 -> shiftTimeout(step)
                2 -> shiftUiScale(step)
                else -> Unit // 壁纸行只靠 OK 键选图
            }
            Screen.SNAKE -> turnSnake(if (left) Direction.LEFT else Direction.RIGHT)
            Screen.TETRIS -> _ui.update { it.copy(tetris = it.tetris.move(step)) }
            // 音乐播放页：左右键按 10 秒为单位调进度，切歌交给上下键
            Screen.MUSIC_PLAYER -> seekMusic(step * 10)
            // 视频：左右键按 10 秒为单位调整进度
            Screen.VIDEO_PLAYER -> seekVideo(step * 10)
            // v1.4.1：快速通话设置——等待时间档位用左右键调（与 OK 循环同一条逻辑）
            Screen.SETTINGS_WX_CALL -> if (_ui.value.wxCallIndex == 1) shiftWxCallDelay(step)
            Screen.GALLERY_VIEW -> shiftGallery(step)
            // 输入界面：左右键在候选字之间挪光标
            Screen.MESSAGE_COMPOSER, Screen.NOTE_EDIT -> moveCandidate(step)
            // v1.4.1：搜索页正在拼字时左右键挪候选光标（否则字永远只能选第一个，
            // 以前这里被「换引擎」占着）；没在拼字时才左右直接换引擎
            Screen.SEARCH -> if (_ui.value.pinyinDigits.isNotEmpty()) {
                moveCandidate(step)
            } else {
                cycleSearchEngine(step)
            }
            else -> Unit
        }
    }

    /**
     * 主菜单挪光标。
     *
     * 大图标视图是 1×1：一屏只有一项，按任何方向都是「下一项 / 上一项」，不存在跳行列的问题；
     * 列表模式同理逐项移动。两种视图的步长一致，按键手感不会因为切了视图而变。
     */
    private fun moveMenu(step: Int) {
        _ui.update { it.copy(menuIndex = wrap(it.menuIndex + step, MENU_ITEMS.size)) }
        // 焦点换一项就念出这一项的名字，看不见屏幕也知道停在哪
        speak(MENU_ITEMS.getOrElse(_ui.value.menuIndex) { "" })
    }

    private fun moveTool(step: Int) {
        _ui.update { it.copy(toolIndex = wrap(it.toolIndex + step, TOOL_ITEMS.size)) }
    }

    private fun moveContact(step: Int) {
        _ui.update {
            val size = it.visibleContacts.size
            if (size == 0) it else it.copy(contactIndex = wrap(it.contactIndex + step, size))
        }
        // 联系人列表：焦点换人就把名字念出来，不用眼睛也能翻
        _ui.value.visibleContacts.getOrNull(_ui.value.contactIndex)?.let { speak(it.name) }
    }

    private fun moveCallLog(step: Int) {
        _ui.update {
            if (it.callLogs.isEmpty()) it
            else it.copy(callLogIndex = wrap(it.callLogIndex + step, it.callLogs.size))
        }
    }

    private fun moveSetting(step: Int) {
        _ui.update { it.copy(settingsIndex = wrap(it.settingsIndex + step, SETTING_CATEGORIES.size)) }
    }

    private fun moveNote(step: Int) {
        _ui.update {
            if (it.notes.isEmpty()) it
            else it.copy(noteIndex = wrap(it.noteIndex + step, it.notes.size))
        }
    }

    private fun moveWorld(step: Int) {
        _ui.update { it.copy(worldIndex = wrap(it.worldIndex + step, WORLD_CITY_COUNT)) }
    }


    private fun wrap(index: Int, size: Int): Int = if (size <= 0) 0 else ((index % size) + size) % size

    // ---------------------------------------------------------------- 确认键

    fun onConfirm() {
        when (_ui.value.screen) {
            Screen.STANDBY -> openMenu()
            Screen.CONTROL_CENTER -> activateControlRow()
            // 桌面 OK：按照光标所在格——空位进「挑内容」（添加），有内容就打开。
            // 之前 OK 固定是扫一扫，用户按 OK 想加格子却弹「打不开微信」，看着像两个功能一起坏了
            Screen.DESKTOP -> openOrAddDesktopSlot(_ui.value.desktopIndex)
            Screen.DESKTOP_PICK -> assignDesktopSlot()
            // v1.4.1：桌面「操作」菜单按当前条目执行
            Screen.DESKTOP_ACTIONS -> runDesktopAction()
            Screen.APP_SHORTCUTS -> launchAppShortcut()
            Screen.MENU -> enterMenuItem(_ui.value.menuIndex)
            Screen.SMS_LIST -> openSmsDetail()
            // 详情页只有「回复」，中键没有动作，留空不装作能做别的事
            Screen.SMS_DETAIL -> Unit
            Screen.MESSAGE_COMPOSER -> {
                // 拼音还没按 1 选字就点了发送：先把候选字落进正文，别让最后一个字丢掉
                if (_ui.value.pinyinDigits.isNotEmpty() && _ui.value.candidates.isNotEmpty()) {
                    commitCandidate()
                }
                sendSmsViaSystem()
            }
            Screen.CONTACTS -> if (!confirmContactMenu()) openContactDetail()
            Screen.CONTACT_DETAIL -> onDial()
            // 编辑页中间软键写的是「切换」，按下就只切字段，不能偷偷保存
            Screen.CONTACT_EDIT -> shiftContactEditField()
            Screen.APP_LIST -> launchSelectedApp()
            Screen.CALL_LOG -> onDial()
            Screen.SETTINGS -> enterSettingCategory(_ui.value.settingsIndex)
            Screen.SETTINGS_SOUND -> activateSoundRow(_ui.value.soundMenuIndex)
            Screen.SETTINGS_PROFILE -> applyProfile(_ui.value.profileIndex)
            Screen.SETTINGS_NETWORK -> activateNetworkRow(_ui.value.networkIndex)
            Screen.SETTINGS_BATTERY -> togglePowerSaving()
            // 语音播报页：第一行是总开关，第二行是只读的引擎状态
            Screen.SETTINGS_TTS -> if (_ui.value.ttsIndex == 0) toggleTts() else Unit
            // 无障碍页：第 2 行去系统设置开启，第 3 行当场试一次「打开最近任务」
            Screen.SETTINGS_ACCESSIBILITY -> activateAccessibilityRow(_ui.value.accessibilityIndex)
            // 更新日志只读，中键没有动作
            Screen.SETTINGS_CHANGELOG -> Unit
            // 数据备份：导出 / 导入
            Screen.SETTINGS_BACKUP -> activateBackupRow()
            // v1.4.1：快速通话后台设置六行
            Screen.SETTINGS_WX_CALL -> activateWxCallRow()
            Screen.FILE_MANAGER -> if (confirmFileMenu()) Unit else openSelectedFile()
            Screen.APP_MORE -> openMoreApp(_ui.value.moreAppIndex)
            // 空格位：把光标那格变成「挑人」状态
            Screen.SETTINGS_QUICK -> _ui.update {
                it.copy(
                    screen = Screen.SETTINGS_QUICK_PICK,
                    quickPickSlot = it.quickSettingIndex + 1,
                    quickQuery = "",
                    contactIndex = 0
                )
            }
            // 挑人页：把选中的联系人绑到这个位（快照姓名与号码）
            Screen.SETTINGS_QUICK_PICK -> bindQuickContact()
            Screen.STORAGE -> activateStorageRow(_ui.value.storageIndex)
            // 显示设置：第 4 行壁纸开关，第 5 行选壁纸
            Screen.SETTINGS_DISPLAY -> when (_ui.value.displayIndex) {
                3 -> toggleWallpaperEnabled()
                4 -> requestWallpaperPicker()
                5 -> toggleAppListLocked()
                6 -> toggleDesktopLocked()
                else -> Unit
            }
            Screen.TOOLS -> enterTool(_ui.value.toolIndex)
            Screen.CALCULATOR -> calculatorEquals()
            Screen.CALENDAR -> goToday()
            Screen.NOTE_LIST -> openNoteDetail()
            Screen.NOTE_EDIT -> saveNote()
            Screen.STOPWATCH -> toggleStopwatch()
            Screen.GAMES -> enterGame(_ui.value.gameIndex)
            Screen.SNAKE -> toggleSnakePause()
            // 俄罗斯方块：确认键顺时针旋转
            Screen.TETRIS -> _ui.update { it.copy(tetris = it.tetris.rotateCw()) }
            Screen.MEDIA -> enterMedia(_ui.value.mediaIndex)
            Screen.MUSIC_LIST -> confirmMediaEntry { openMusicPlayer(_ui.value.songIndex) }
            Screen.MUSIC_PLAYER -> toggleMusic()
            Screen.RECORDER -> toggleRecording()
            Screen.RECORDER_LIST -> playRecording()
            Screen.VIDEO_LIST -> confirmMediaEntry { openVideoPlayer(_ui.value.videoIndex) }
            Screen.VIDEO_PLAYER -> toggleVideo()
            Screen.GALLERY_LIST -> if (_ui.value.galleryInFolder) {
                openGalleryView(_ui.value.galleryIndex)
            } else {
                enterGalleryFolder(_ui.value.galleryFolderIndex)
            }
            Screen.CAMERA -> activateCamera()
            Screen.ABOUT ->
                if (_ui.value.aboutSection != 0) _ui.update { it.copy(aboutSection = 0) }
                else activateAboutRow(_ui.value.aboutIndex)
            // 拨号盘中间软键写着「拨号」，按下去就必须真拨，不能只留个标签
            Screen.DIAL -> onDial()
            // 看图页：中键和触摸图片一样，交给系统图库看大图
            // 看图页左软键已留空（与中键同名）；动作只走中键/点图
            Screen.GALLERY_VIEW -> Unit
            Screen.WORLD_CLOCK, Screen.UNIT_CONVERTER -> Unit
            // 搜索页：引擎行 → 选引擎；输入框/搜索按钮 → 搜
            Screen.SEARCH -> confirmSearchRow()
            Screen.SEARCH_ENGINES -> pickSearchEngine(_ui.value.searchEngineIndex)
            // v1.4.1：看电视 → 播放光标所在频道
            Screen.TV -> playTvChannel()
        }
    }

    /**
     * 显示区触摸点击（v1.4.0）：点中列表 / 格子第 [index] 项。
     *
     * 只负责把光标移到这一项，然后照常调用 [onConfirm]——和按下 OK 键走完全相同的执行链，
     * 不另写一套「触摸版动作」，两边的行为不会分叉。没有行光标的界面（计算器、日历等）
     * 直接忽略，避免点到一半误触确认。
     */
    fun onDisplayRowTap(index: Int) {
        if (index < 0) return
        val state = _ui.value
        when (state.screen) {
            Screen.MENU -> _ui.update { it.copy(menuIndex = index.coerceIn(0, MENU_ITEMS.size - 1)) }
            Screen.SETTINGS -> _ui.update { it.copy(settingsIndex = index.coerceIn(0, SETTING_CATEGORIES.size - 1)) }
            Screen.CONTROL_CENTER -> _ui.update { it.copy(controlIndex = index.coerceIn(0, CONTROL_ROWS.size - 1)) }
            Screen.DESKTOP -> _ui.update {
                it.copy(desktopIndex = index.coerceIn(0, com.sage.keyphone.util.DesktopStore.SIZE - 1))
            }
            Screen.DESKTOP_ACTIONS -> _ui.update {
                it.copy(desktopActionIndex = index.coerceIn(0, (it.desktopActions.size - 1).coerceAtLeast(0)))
            }
            Screen.DESKTOP_PICK -> _ui.update {
                it.copy(desktopPickIndex = index.coerceIn(0, (it.desktopPickCandidates.size - 1).coerceAtLeast(0)))
            }
            Screen.APP_SHORTCUTS -> _ui.update {
                it.copy(appShortcutIndex = index.coerceIn(0, (it.appShortcuts.size - 1).coerceAtLeast(0)))
            }
            Screen.SMS_LIST -> _ui.update {
                it.copy(smsIndex = index.coerceIn(0, (it.smsConversations.size - 1).coerceAtLeast(0)))
            }
            // 通讯录：展开选项菜单时点的是菜单项，否则才是联系人
            Screen.CONTACTS -> _ui.update {
                if (it.contactMenuOpen) {
                    it.copy(contactMenuIndex = index.coerceIn(0, 2))
                } else {
                    it.copy(contactIndex = index.coerceIn(0, (it.visibleContacts.size - 1).coerceAtLeast(0)))
                }
            }
            Screen.CALL_LOG -> _ui.update {
                it.copy(callLogIndex = index.coerceIn(0, (it.callLogs.size - 1).coerceAtLeast(0)))
            }
            // 我的应用：常用页是九格光标、全部页是列表光标
            Screen.APP_LIST -> _ui.update {
                if (it.appView == APP_VIEW_PINNED) {
                    it.copy(pinIndex = index.coerceIn(0, (it.pinnedAppList.size - 1).coerceAtLeast(0)))
                } else {
                    it.copy(appIndex = index.coerceIn(0, (it.visibleAppList.size - 1).coerceAtLeast(0)))
                }
            }
            Screen.APP_MORE -> _ui.update { it.copy(moreAppIndex = index.coerceIn(0, MORE_APPS.size - 1)) }
            Screen.SETTINGS_SOUND -> _ui.update { it.copy(soundMenuIndex = index.coerceIn(0, SOUND_ROW_COUNT - 1)) }
            Screen.SETTINGS_PROFILE -> _ui.update {
                it.copy(profileIndex = index.coerceIn(0, SceneProfile.values().size - 1))
            }
            Screen.SETTINGS_NETWORK -> _ui.update { it.copy(networkIndex = index.coerceIn(0, NETWORK_ROW_COUNT - 1)) }
            Screen.SETTINGS_BATTERY -> _ui.update { it.copy(batteryIndex = index.coerceIn(0, BATTERY_ROW_COUNT - 1)) }
            Screen.SETTINGS_TTS -> _ui.update { it.copy(ttsIndex = index.coerceIn(0, 1)) }
            Screen.SETTINGS_ACCESSIBILITY -> _ui.update {
                it.copy(accessibilityIndex = index.coerceIn(0, ACCESSIBILITY_ROW_COUNT - 1))
            }
            Screen.SETTINGS_CHANGELOG -> _ui.update {
                it.copy(changelogIndex = index.coerceIn(0, (Changelog.rows.size - 1).coerceAtLeast(0)))
            }
            Screen.SETTINGS_BACKUP -> _ui.update { it.copy(backupIndex = index.coerceIn(0, 1)) }
            Screen.SETTINGS_WX_CALL -> _ui.update {
                it.copy(wxCallIndex = index.coerceIn(0, WX_CALL_ROW_COUNT - 1))
            }
            Screen.SETTINGS_DISPLAY -> _ui.update { it.copy(displayIndex = index.coerceIn(0, DISPLAY_ROW_COUNT - 1)) }
            Screen.SETTINGS_QUICK -> _ui.update {
                it.copy(quickSettingIndex = index.coerceIn(0, com.sage.keyphone.util.QuickContacts.SLOTS - 1))
            }
            Screen.SETTINGS_QUICK_PICK -> _ui.update {
                it.copy(contactIndex = index.coerceIn(0, (it.quickPickCandidates.size - 1).coerceAtLeast(0)))
            }
            // 存储：前 5 行只选中不动作（onConfirm 对 0~4 是空操作），后两行是按钮
            Screen.STORAGE -> _ui.update { it.copy(storageIndex = index.coerceIn(0, 6)) }
            Screen.TOOLS -> _ui.update { it.copy(toolIndex = index.coerceIn(0, TOOL_ITEMS.size - 1)) }
            Screen.NOTE_LIST -> _ui.update {
                it.copy(noteIndex = index.coerceIn(0, (it.notes.size - 1).coerceAtLeast(0)))
            }
            Screen.GAMES -> _ui.update { it.copy(gameIndex = index.coerceIn(0, GAME_ITEMS.size - 1)) }
            Screen.MEDIA -> _ui.update { it.copy(mediaIndex = index.coerceIn(0, MEDIA_ITEMS.size - 1)) }
            Screen.MUSIC_LIST -> _ui.update {
                it.copy(songIndex = index.coerceIn(0, (it.visibleMusic.size - 1).coerceAtLeast(0)))
            }
            Screen.VIDEO_LIST -> _ui.update {
                it.copy(videoIndex = index.coerceIn(0, (it.videos.size - 1).coerceAtLeast(0)))
            }
            Screen.RECORDER_LIST -> _ui.update {
                it.copy(recordingIndex = index.coerceIn(0, (it.recordings.size - 1).coerceAtLeast(0)))
            }
            Screen.GALLERY_LIST -> _ui.update {
                if (it.galleryInFolder) {
                    it.copy(galleryIndex = index.coerceIn(0, (it.galleryCount - 1).coerceAtLeast(0)))
                } else {
                    it.copy(galleryFolderIndex = index.coerceIn(0, (it.galleryFolders.size - 1).coerceAtLeast(0)))
                }
            }
            Screen.FILE_MANAGER -> _ui.update {
                if (it.fileMenuOpen) {
                    it.copy(fileMenuIndex = index.coerceIn(0, FILE_MENU_ACTIONS.size - 1))
                } else {
                    it.copy(fileIndex = index.coerceIn(0, (it.fileEntries.size - 1).coerceAtLeast(0)))
                }
            }
            // 搜索页三行（引擎 / 输入框 / 按钮）与引擎选择列表
            Screen.SEARCH -> _ui.update { it.copy(searchRow = index.coerceIn(0, 2)) }
            Screen.SEARCH_ENGINES -> _ui.update {
                it.copy(searchEngineIndex = index.coerceIn(0, SEARCH_ENGINES.size - 1))
            }
            Screen.TV -> _ui.update {
                it.copy(tvChannelIndex = index.coerceIn(0, (it.tvChannels.size - 1).coerceAtLeast(0)))
            }
            Screen.ABOUT -> {
                when (state.aboutSection) {
                    // 主页：选行后走进条目动作（进入日志/隐私/许可/分享等）
                    0 -> _ui.update { it.copy(aboutIndex = index.coerceIn(0, ABOUT_ROW_COUNT - 1)) }
                    // 更新日志分区：只移动光标，不触发确认（确认会退回主页）
                    1 -> {
                        _ui.update {
                            it.copy(changelogIndex = index.coerceIn(0, (Changelog.rows.size - 1).coerceAtLeast(0)))
                        }
                        return
                    }
                    else -> return
                }
            }
            else -> return
        }
        onConfirm()
    }

    /** 长按确认键：记事本列表删除；写短信切换收件人/正文焦点 */
    fun onConfirmLong() {
        when (_ui.value.screen) {
            // 桌面：长按 OK = 删除光标格（扫一扫已移除）
            Screen.DESKTOP -> deleteDesktopSlot()
            Screen.NOTE_LIST -> deleteCurrentNote()
            Screen.MESSAGE_COMPOSER -> toggleSmsRecipientFocus()
            else -> Unit
        }
    }

    /**
     * 调试后门（仅 debug）：按名字直达某个界面，省掉十几下点按。
     * 走各界面自己的入口函数（openAbout / openFileManager），
     * 这样跳过去时的数据刷新逻辑和正常进入完全一致，验的就是真实状态。
     */
    fun debugNavigate(name: String) {
        if (!com.sage.keyphone.BuildConfig.DEBUG) return
        when (name) {
            "STANDBY" -> _ui.update { it.copy(screen = Screen.STANDBY) }
            "MENU" -> _ui.update { it.copy(screen = Screen.MENU, menuIndex = 0) }
            "SETTINGS" -> openSettings()
            "ABOUT" -> openAbout()
            "FILE_MANAGER" -> openFileManager()
            "APP_MORE" -> _ui.update { it.copy(screen = Screen.APP_MORE, moreAppIndex = 0) }
            "SEARCH" -> openSearch()
            "SEARCH_ENGINES" -> openSearchEngines()
            "DESKTOP" -> openDesktop()
            "DESKTOP_ACTIONS" -> {
                openDesktop()
                openDesktopActions()
            }
            "TV" -> openTv()
            "APP_LIST" -> loadInstalledApps()
            "CAMERA" -> requestCamera()
            "GALLERY_LIST" -> {
                _ui.update { it.copy(screen = Screen.GALLERY_LIST, galleryInFolder = false) }
                refreshGalleryFolders()
            }
            "TOOLS" -> _ui.update { it.copy(screen = Screen.TOOLS, toolIndex = 0) }
            "REQUEST_PIN" -> {
                // debug：走真实 requestPinShortcut（应弹我们的 ConfirmPinShortcutActivity 确认页）
                val app = getApplication<Application>()
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    val sm = app.getSystemService(android.content.pm.ShortcutManager::class.java)
                    val target = Intent().setComponent(
                        android.content.ComponentName(
                            com.sage.keyphone.BuildConfig.APPLICATION_ID,
                            "${com.sage.keyphone.BuildConfig.APPLICATION_ID}.MainActivity"
                        )
                    ).setAction(Intent.ACTION_MAIN)
                    val info = android.content.pm.ShortcutInfo.Builder(app, "dbg_pin_test")
                        .setShortLabel("钉测试")
                        .setIntent(target)
                        .build()
                    runCatching {
                        sm?.setDynamicShortcuts(listOf(info))
                        sm?.requestPinShortcut(info, null)
                    }
                }
            }
            "SIMULATE_SHORTCUT" -> {
                // debug：发一条与微信同款的 INSTALL_SHORTCUT 广播，验证动态 receiver 能收到
                val app = getApplication<Application>()
                val target = Intent().setComponent(
                    android.content.ComponentName(
                        com.sage.keyphone.BuildConfig.APPLICATION_ID,
                        "${com.sage.keyphone.BuildConfig.APPLICATION_ID}.MainActivity"
                    )
                )
                val bc = Intent(com.sage.keyphone.util.ShortcutKit.ACTION_INSTALL_SHORTCUT)
                    .putExtra(Intent.EXTRA_SHORTCUT_NAME, "广播快捷方式")
                    .putExtra(Intent.EXTRA_SHORTCUT_INTENT, target)
                app.sendBroadcast(bc)
            }
            "TEST_SHORTCUT" -> {
                // debug：模拟「应用添加到桌面」——塞一个打开 DeepSeek 的快捷方式
                val target = Intent().setComponent(
                    android.content.ComponentName(
                        com.sage.keyphone.BuildConfig.APPLICATION_ID,
                        "${'$'}{com.sage.keyphone.BuildConfig.APPLICATION_ID}.MainActivity"
                    )
                )
                com.sage.keyphone.util.ShortcutKit.add(getApplication(), "测试快捷方式", target, null, null)
                _ui.update {
                    it.copy(desktopSlots = com.sage.keyphone.util.DesktopStore.load(getApplication()))
                }
            }
            "CALENDAR" -> {
                goToday()
                _ui.update { it.copy(screen = Screen.CALENDAR) }
            }
            "CALCULATOR" -> _ui.update { it.copy(screen = Screen.CALCULATOR) }
            "MEDIA" -> _ui.update { it.copy(screen = Screen.MEDIA, mediaIndex = 0) }
            "MUSIC_LIST" -> _ui.update { it.copy(screen = Screen.MUSIC_LIST) }
            "CHANGELOG" -> _ui.update { it.copy(screen = Screen.ABOUT, aboutSection = 1) }
            "PRIVACY" -> _ui.update { it.copy(screen = Screen.ABOUT, aboutSection = 2) }
            "LICENSE" -> _ui.update { it.copy(screen = Screen.ABOUT, aboutSection = 3) }
            "CONTACTS" -> openContacts()
            "SMS_LIST" -> openSms()
            "CALL_LOG" -> openCallLog()
            "BACKUP" -> _ui.update { it.copy(screen = Screen.SETTINGS_BACKUP, backupIndex = 0) }
            "BACKUP_EXPORT_DEMO" -> {
                // debug：把备份写到 filesDir/debug-backup.json（绕过系统文件选择器，验证收集与编码）
                viewModelScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            val data = collectBackupData()
                            val json = com.sage.keyphone.util.BackupCodec.encode(data, Changelog.currentVersion)
                            java.io.File(getApplication<Application>().filesDir, "debug-backup.json")
                                .writeText(json, Charsets.UTF_8)
                            true
                        }.getOrDefault(false)
                    }
                    showHint(if (ok) "debug-backup.json 已生成" else "导出demo失败", HINT_LONG_MS)
                }
            }
            "BACKUP_IMPORT_DEMO" -> {
                // debug：从 filesDir/debug-backup.json 导入（验证解码 + 覆盖写回 + 状态刷新）
                viewModelScope.launch {
                    val file = java.io.File(getApplication<Application>().filesDir, "debug-backup.json")
                    val text = withContext(Dispatchers.IO) {
                        runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
                    }
                    if (text == null) {
                        showHint("没有 debug-backup.json，先导出", HINT_LONG_MS)
                        return@launch
                    }
                    val data = withContext(Dispatchers.IO) {
                        runCatching { importBackupInternal(text) }.getOrNull()
                    }
                    finishImport(data)
                }
            }
            else -> showHint("未知界面：$name", HINT_LONG_MS)
        }
    }

    /** 调试后门：重置引导，下次启动重新走一遍（只 debug 生效） */
    fun debugResetOnboarding() {
        if (!com.sage.keyphone.BuildConfig.DEBUG) return
        PermissionManager.setOnboardingCompleted(getApplication(), false)
        showHint("引导已重置，重启应用后生效", HINT_LONG_MS)
    }

    private fun enterMenuItem(index: Int) {
        when (index) {
            0 -> openSms()
            1 -> openContacts()
            2 -> openCallLog()
            3 -> openTools()
            4 -> openGames()
            5 -> openMedia()
            6 -> openSettings()
            // 索引必须与 MENU_ITEMS 的顺序一一对应（v1.2.0 起共 9 项）：
            // 7 是「文件管理」，8 是「我的应用」；「存储」「关于」已下沉到设置里。
            7 -> openFileManager()
            8 -> loadInstalledApps()
            // 9 是「搜索」（v1.4.0 SAGE 搜索 Lite），10 是「看电视」（v1.4.1）
            9 -> openSearch()
            10 -> openTv()
            // 11 是「更多应用」：外部网页 / 网盘入口，不占本机应用列表
            11 -> _ui.update { it.copy(screen = Screen.APP_MORE, moreAppIndex = 0) }
            else -> Unit
        }
    }

    // ---------------------------------------------------------------- 看电视（v1.4.1）

    /** 主菜单「看电视」：读频道表（assets/tv_channels.json），停在上次/第一个频道 */
    private fun openTv() {
        val loaded = _ui.value.tvChannels.ifEmpty { com.sage.keyphone.util.TvChannels.load(getApplication()) }
        if (loaded.isEmpty()) {
            showHint("频道表读不出来（assets 缺失）", HINT_LONG_MS)
            _ui.update { it.copy(screen = Screen.MENU) }
            return
        }
        _ui.update {
            it.copy(
                screen = Screen.TV,
                tvChannels = loaded,
                tvChannelIndex = it.tvChannelIndex.coerceIn(0, loaded.size - 1)
            )
        }
    }

    /** 确认 / 触摸点台：打开横屏全屏直播页（独立 Activity，WebView 播频道网页） */
    private fun playTvChannel() {
        val state = _ui.value
        val channel = state.tvChannels.getOrNull(state.tvChannelIndex) ?: return
        val intent = Intent(getApplication(), com.sage.keyphone.ui.tv.TvPlayerActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(com.sage.keyphone.ui.tv.TvPlayerActivity.EXTRA_URL, channel.url)
            .putExtra(com.sage.keyphone.ui.tv.TvPlayerActivity.EXTRA_NAME, channel.label)
        if (runCatching { getApplication<Application>().startActivity(intent) }.isFailure) {
            showHint("打不开播放页", HINT_LONG_MS)
        }
    }

    // ---------------------------------------------------------------- 搜索（v1.4.0，SAGE 搜索 Lite）

    /** 主菜单「搜索」入口：进去停在关键词输入行 */
    private fun openSearch() {
        t9.reset()
        clearPinyin()
        _ui.update { it.copy(screen = Screen.SEARCH, searchRow = 1) }
    }

    /** 左软键「引擎」/ 点引擎行：打开引擎选择列表，光标停在当前引擎上 */
    private fun openSearchEngines() {
        val current = SEARCH_ENGINES.indexOfFirst { it.key == _ui.value.searchEngineKey }
        _ui.update {
            it.copy(screen = Screen.SEARCH_ENGINES, searchEngineIndex = current.coerceAtLeast(0))
        }
    }

    /** 引擎选择页确认 / 触摸：记下选择（落盘）并回到搜索页 */
    private fun pickSearchEngine(index: Int) {
        val engine = SEARCH_ENGINES.getOrNull(index) ?: return
        settingsPrefs.edit().putString(KEY_SEARCH_ENGINE, engine.key).apply()
        _ui.update {
            it.copy(searchEngineKey = engine.key, screen = Screen.SEARCH, searchRow = 0)
        }
        showHint("搜索引擎：${engine.label}")
    }

    /** 搜索页左右键切换引擎（写入设置，下次进来仍是这个） */
    private fun cycleSearchEngine(step: Int) {
        val current = SEARCH_ENGINES.indexOfFirst { it.key == _ui.value.searchEngineKey }.coerceAtLeast(0)
        val next = SEARCH_ENGINES[wrap(current + step, SEARCH_ENGINES.size)]
        settingsPrefs.edit().putString(KEY_SEARCH_ENGINE, next.key).apply()
        _ui.update { it.copy(searchEngineKey = next.key) }
        showHint("搜索引擎：${next.label}")
    }

    /** 搜索页确认键：光标在引擎行去选引擎，在输入框 / 按钮上就执行搜索 */
    private fun confirmSearchRow() {
        if (_ui.value.searchRow == 0) openSearchEngines() else performSearch()
    }

    /** 按 lite.html 的逻辑拼出引擎搜索地址，交给系统浏览器打开（不中转、不内嵌 WebView） */
    private fun performSearch() {
        val state = _ui.value
        val query = state.searchQuery.trim()
        if (query.isEmpty()) {
            showHint("先输入关键词", HINT_LONG_MS)
            _ui.update { it.copy(searchRow = 1) }
            return
        }
        val engine = state.currentSearchEngine
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(engine.urlFor(query)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { getApplication<Application>().startActivity(intent) }.isSuccess) {
            showHint("已交给浏览器：${engine.label}")
        } else {
            showHint("本机没有可用的浏览器", HINT_LONG_MS)
        }
    }

    /** 搜索框的系统键盘 / 硬件键盘写回（经 TextActions 进来）；与 T9 输入共用 searchQuery */
    fun onSearchQueryChange(text: String) {
        val trimmed = text.take(MAX_SEARCH_QUERY_LENGTH)
        t9.reset()
        clearPinyin()
        _ui.update { it.copy(searchQuery = trimmed, searchRow = 1) }
    }

    // ---------------------------------------------------------------- 软键

    fun onSoftLeft() {
        val state = _ui.value
        when (state.screen) {
            // v1.3.4：待机左软键从「后台」改成「桌面」——「后台」没多大用处，
            // 换成 3×3 快捷方式桌面（默认九格全空，用户自己填）
            Screen.STANDBY -> openDesktop()
            // v1.4.1：桌面左软键从「返回」改为「操作」——弹出操作菜单（含微信快速通话）；
            // 挑内容页仍然是返回；操作菜单左软键是「删除这一格」（空位无动作），返回桌面走红键 / 系统返回
            Screen.DESKTOP -> openDesktopActions()
            Screen.DESKTOP_PICK -> back()
            Screen.DESKTOP_ACTIONS -> {
                // 空位时左软键标签是空的，按下也不做删除（否则空位会莫名其妙被「删」回桌面）
                if (_ui.value.desktopSlots.getOrNull(_ui.value.desktopIndex) == null) return
                deleteDesktopSlot()
                _ui.update { it.copy(screen = Screen.DESKTOP) }
            }
            // 应用快捷方式页（v1.3.5）：左软键把选中的快捷方式添加到桌面
            Screen.APP_SHORTCUTS -> addCurrentAppShortcut()
            // 控制中心左软键进设置：在面板上看到「WiFi 关着」「亮度 3 档」，
            // 想深改的时候一个键就到位；返回回到控制中心，不掉回主菜单
            Screen.CONTROL_CENTER -> openSettings(returnTo = Screen.CONTROL_CENTER)
            // 主菜单左软键：大图标网格 ⇄ 列表，切换结果落盘，下次进来还是这个视图
            Screen.MENU -> toggleMenuView()
            // 下面这些界面的左软键没有独立动作（中键就是进入/确认），按下不响应；
            // 标签同时是空的，做到「看得见什么就能按出什么」
            Screen.TOOLS, Screen.SETTINGS, Screen.GAMES, Screen.MEDIA -> Unit
            // 文件管理：左软键展开选项菜单（删除 / 新建文件夹 / 复制 / 粘贴）
            Screen.FILE_MANAGER -> toggleFileMenu()
            Screen.STORAGE -> clearCallLogs()
            Screen.DIAL -> _ui.update { it.copy(dialNumber = "") }
            // 短信列表左软键写新短信；详情页左软键回复这一条（正文编辑器共用）
            Screen.SMS_LIST -> openComposer()
            Screen.SMS_DETAIL -> {
                val sms = state.detailedSms
                openComposerWithRecipient(sms?.address.orEmpty())
            }
            Screen.MESSAGE_COMPOSER -> Unit
            Screen.CONTACTS -> toggleContactMenu()
            // 详情页左软键「发短信」：带上这个联系人的号码进写短信页
            Screen.CONTACT_DETAIL -> composeSmsToContact()
            Screen.CONTACT_EDIT -> saveEditingContact()
            // 「我的应用」左软键：把光标所在应用置顶 / 取消置顶
            Screen.APP_LIST -> togglePin()
            // 常用联系人：左软键清掉这一位的绑定
            Screen.SETTINGS_QUICK -> clearQuickContact()
            Screen.CALCULATOR -> calculatorClear()
            Screen.CALENDAR -> Unit
            Screen.NOTE_LIST -> startNewNote()
            Screen.NOTE_EDIT -> {
                // 修：只清了 noteDraft，拼音数字与候选没清，清空后屏幕仍显示上次打了一半的拼音
                t9.reset()
                clearPinyin()
                _ui.update { it.copy(noteDraft = "") }
            }
            Screen.STOPWATCH -> resetStopwatch()
            Screen.UNIT_CONVERTER -> converterClear()
            Screen.MUSIC_LIST, Screen.VIDEO_LIST, Screen.GALLERY_LIST ->
                // 只有没授权时左软键才有标签「允许」：按下去先申请；被永久拒绝就带去设置页，
                // 否则系统弹窗不会再出现，按多少次都没反应
                when {
                    _ui.value.mediaReady -> Unit
                    _ui.value.mediaPermission == PermissionState.DENIED ->
                        SystemIntents.openAppSettings(getApplication())
                    else -> requestMediaPermission()
                }
            // 录音列表左软键是删除（二次确认）
            Screen.RECORDER_LIST -> armDeleteRecording()
            Screen.ABOUT -> Unit
            Screen.SNAKE -> restartSnake()
            Screen.TETRIS -> restartTetris()
            Screen.RECORDER -> openRecorderList()
            Screen.VIDEO_PLAYER -> openVideoExternally()
            Screen.GALLERY_VIEW -> openGalleryInSystem()
            Screen.CAMERA -> toggleCameraMode()
            // 搜索页左软键 = 换引擎；引擎选择页左软键 = 返回搜索
            Screen.SEARCH -> openSearchEngines()
            Screen.SEARCH_ENGINES -> back()
            else -> Unit
        }
    }

    /**
     * 右软键（v1.1.0 起统一约定）：
     * - 输入界面（联系人编辑、写短信、记事本、搜索框、拨号盘）→ 退格，删掉最后一个字符；
     * - 普通界面 → 返回上一级。
     * 退出输入状态交给红键，两个键各管一件事，不会出现「想删一个字却退出了整页」。
     */
    fun onSoftRight() {
        when (_ui.value.screen) {
            // 待机时右软键直接进通讯录，不用先点菜单
            Screen.STANDBY -> openContacts(fromStandby = true)
            // 桌面右软键 = 删除光标格；挑内容页 / 快捷方式页右软键回桌面
            Screen.DESKTOP -> deleteDesktopSlot()
            // v1.4.1：操作菜单右软键 = 待机（菜单页里不再列「返回待机」这一行）
            Screen.DESKTOP_ACTIONS -> _ui.update { it.copy(screen = Screen.STANDBY) }
            Screen.DESKTOP_PICK -> back()
            Screen.APP_SHORTCUTS -> back()
            // 选项菜单展开时，右软键先收菜单，这一次不当返回用
            Screen.CONTACTS -> if (_ui.value.contactMenuOpen) {
                _ui.update { it.copy(contactMenuOpen = false) }
            } else if (_ui.value.contactQuery.isEmpty()) back() else backspaceContactQuery()
            // 文件管理：有选项菜单时先收菜单；否则回上一级目录，到根了就回主菜单。
            // 原来这里只有 fileParent()，在根目录它返回 false 什么也不做——
            // 表现就是「根目录按返回没反应」。
            Screen.FILE_MANAGER -> if (_ui.value.fileMenuOpen) {
                _ui.update { it.copy(fileMenuOpen = false, fileDeleteArmed = false) }
            } else if (!fileParent()) {
                _ui.update { it.copy(screen = Screen.MENU) }
            }
            Screen.CONTACT_EDIT -> backspaceContactEdit()
            Screen.APP_LIST -> if (_ui.value.appQuery.isEmpty()) back() else backspaceAppQuery()
            Screen.SETTINGS_QUICK_PICK ->
                if (_ui.value.quickQuery.isEmpty()) back()
                else _ui.update { it.copy(quickQuery = it.quickQuery.dropLast(1), contactIndex = 0) }
            Screen.MUSIC_LIST -> if (_ui.value.musicQuery.isEmpty()) back() else backspaceMusicQuery()
            Screen.DIAL -> deleteLastDigit()
            Screen.MESSAGE_COMPOSER -> if (_ui.value.smsRecipientFocused) recipientBackspace() else deleteDraftChar()
            Screen.NOTE_EDIT -> deleteDraftChar()
            Screen.SEARCH -> deleteDraftChar()
            Screen.CALCULATOR -> calculatorBackspace()
            Screen.UNIT_CONVERTER -> converterBackspace()
            else -> back()
        }
    }

    /** 右软键长按：信息界面回主菜单；记事本正文里回到笔记列表 */
    fun onSoftRightLong() {
        when (_ui.value.screen) {
            Screen.SMS_LIST, Screen.MESSAGE_COMPOSER -> {
                t9.reset()
                clearPinyin()
                _ui.update { it.copy(screen = Screen.MENU) }
            }
            Screen.NOTE_EDIT -> {
                t9.reset()
                clearPinyin()
                _ui.update { it.copy(screen = Screen.NOTE_LIST, noteDraft = "", noteEditingAt = 0L) }
            }
            // 编辑页右软键短按是删除，长按才是放弃返回，两个动作分开
            Screen.CONTACT_EDIT -> {
                t9.reset()
                clearPinyin()
                showHint("已放弃编辑")
                back()
            }
            // 搜索页长按右软键：清空关键词（短按只退一个字）
            Screen.SEARCH -> {
                t9.reset()
                clearPinyin()
                _ui.update { it.copy(searchQuery = "") }
            }
            else -> Unit
        }
    }

    /** 红色挂断键短按：等同于返回上一层 */
    fun onHangup() = back()

    private fun deleteLastDigit() {
        _ui.update { it.copy(dialNumber = it.dialNumber.dropLast(1)) }
        refreshDialMatchedName(_ui.value.dialNumber)
    }

    private fun back() {
        when (_ui.value.screen) {
            // 待机：有确认条就先收起它，别让老人卡在「按了没反应」的状态
            Screen.STANDBY -> if (_ui.value.quickConfirmSlot != 0) {
                _ui.update { it.copy(quickConfirmSlot = 0) }
            } else {
                Unit
            }
            // 控制中心是从待机拉起来的浮层，返回就是回待机，不进主菜单
            Screen.CONTROL_CENTER -> _ui.update { it.copy(screen = Screen.STANDBY) }
            // 桌面回待机；挑内容页 / 应用快捷方式列表 / 操作菜单回桌面
            Screen.DESKTOP -> _ui.update { it.copy(screen = Screen.STANDBY) }
            Screen.DESKTOP_ACTIONS -> _ui.update { it.copy(screen = Screen.DESKTOP) }
            Screen.DESKTOP_PICK -> _ui.update { it.copy(screen = Screen.DESKTOP) }
            Screen.APP_SHORTCUTS -> _ui.update { it.copy(screen = Screen.DESKTOP) }
            Screen.MENU -> _ui.update { it.copy(screen = Screen.STANDBY) }
            Screen.DIAL -> _ui.update { it.copy(screen = Screen.STANDBY, dialNumber = "") }
            // 短信：列表回主菜单，详情回列表并把光标停回刚才那条
            Screen.SMS_LIST -> _ui.update { it.copy(screen = Screen.MENU) }
            Screen.SMS_DETAIL -> _ui.update {
                it.copy(screen = Screen.SMS_LIST, smsIndex = it.smsDetailIndex)
            }
            Screen.MESSAGE_COMPOSER -> {
                t9.reset()
                clearPinyin()
                _ui.update { it.copy(screen = Screen.MENU) }
            }
            // 通讯录也有两个入口：菜单里进就回菜单，待机右软键进就回待机
            Screen.CONTACTS -> _ui.update {
                it.copy(
                    screen = if (it.contactsFromStandby) Screen.STANDBY else Screen.MENU,
                    contactsFromStandby = false
                )
            }
            Screen.CONTACT_DETAIL -> _ui.update {
                it.copy(screen = Screen.CONTACTS, contactIndex = it.detailIndex)
            }
            Screen.CONTACT_EDIT -> {
                t9.reset()
                clearPinyin()
                _ui.update { it.copy(screen = Screen.CONTACTS, contactMenuOpen = false) }
            }
            Screen.APP_MORE -> _ui.update { it.copy(screen = Screen.MENU) }
            Screen.SETTINGS_QUICK -> _ui.update { it.copy(screen = Screen.SETTINGS) }
            Screen.SETTINGS_QUICK_PICK -> _ui.update {
                it.copy(screen = Screen.SETTINGS_QUICK, quickQuery = "", quickPickSlot = 0)
            }
            Screen.APP_LIST -> _ui.update {
                it.copy(
                    screen = if (it.appListFromStandby) Screen.STANDBY else Screen.MENU,
                    appQuery = "",
                    appListFromStandby = false
                )
            }
            Screen.CALL_LOG -> _ui.update { it.copy(screen = Screen.MENU) }
            Screen.SETTINGS -> _ui.update {
                it.copy(screen = it.settingsReturn, settingsReturn = Screen.MENU)
            }
            Screen.SETTINGS_SOUND, Screen.SETTINGS_PROFILE, Screen.SETTINGS_DISPLAY,
            Screen.SETTINGS_NETWORK, Screen.SETTINGS_BATTERY, Screen.SETTINGS_TTS,
            Screen.SETTINGS_ACCESSIBILITY, Screen.SETTINGS_CHANGELOG, Screen.SETTINGS_BACKUP,
            Screen.SETTINGS_WX_CALL ->
                _ui.update { it.copy(screen = Screen.SETTINGS) }
            // v1.2.0：存储与关于搬进设置，返回退回设置而不是主菜单
            Screen.STORAGE -> _ui.update { it.copy(screen = Screen.SETTINGS) }
            Screen.ABOUT -> if (_ui.value.aboutSection != 0) {
                _ui.update { it.copy(aboutSection = 0) }
            } else {
                _ui.update { it.copy(screen = Screen.SETTINGS, factoryArmed = false) }
            }
            // 文件管理：有菜单先收菜单；在根目录之外就回上级目录；到了根才回主菜单
            Screen.FILE_MANAGER -> if (_ui.value.fileMenuOpen) {
                _ui.update { it.copy(fileMenuOpen = false, fileDeleteArmed = false) }
            } else if (!fileParent()) {
                _ui.update { it.copy(screen = Screen.MENU) }
            }
            Screen.TOOLS -> _ui.update { it.copy(screen = Screen.MENU) }
            Screen.NOTE_EDIT -> {
                t9.reset()
                clearPinyin()
                _ui.update { it.copy(screen = Screen.NOTE_LIST, noteDraft = "", noteEditingAt = 0L) }
            }
            Screen.CALCULATOR, Screen.NOTE_LIST,
            Screen.STOPWATCH, Screen.WORLD_CLOCK, Screen.UNIT_CONVERTER ->
                _ui.update { it.copy(screen = Screen.TOOLS) }
            // 日历有两个入口：工具菜单里进就回工具，待机左方向键进就回待机
            Screen.CALENDAR -> _ui.update {
                it.copy(
                    screen = if (it.calendarFromStandby) Screen.STANDBY else Screen.TOOLS,
                    calendarFromStandby = false
                )
            }
            Screen.GAMES -> _ui.update { it.copy(screen = Screen.MENU) }
            Screen.SNAKE, Screen.TETRIS -> {
                stopGameLoop()
                _ui.update { it.copy(screen = Screen.GAMES) }
            }
            Screen.MEDIA -> _ui.update { it.copy(screen = Screen.MENU) }
            Screen.MUSIC_LIST -> _ui.update { it.copy(screen = Screen.MEDIA) }
            Screen.MUSIC_PLAYER -> _ui.update {
                // 离开播放页不停歌：后台继续放，控制中心与通知栏都能停。
                // 光标跟到正在放的那首，回列表一眼看到放到哪了。
                it.copy(screen = Screen.MUSIC_LIST, songIndex = it.musicIndex)
            }
            Screen.RECORDER -> {
                // 正在录的时候按返回：直接丢弃这一段，不偷偷留半截文件
                stopRecorderLoop()
                audioRecorder?.cancel()
                _ui.update {
                    it.copy(
                        screen = Screen.MEDIA,
                        recorderRunning = false,
                        recorderMs = 0L,
                        waveform = emptyList()
                    )
                }
            }
            // 列表直接回多媒体：否则「录音→列表→录音」会来回弹，用户出不去
            Screen.RECORDER_LIST -> {
                releaseRecordingPlayer()
                _ui.update {
                    it.copy(screen = Screen.MEDIA, recordingPlaying = -1, recordingDeleteArmed = false)
                }
            }
            Screen.VIDEO_LIST -> _ui.update { it.copy(screen = Screen.MEDIA) }
            Screen.VIDEO_PLAYER -> {
                // 视频画面由界面里的 VideoView 负责，这里只把状态置为暂停，
                // 界面在离开时自己 stopPlayback
                _ui.update { it.copy(screen = Screen.VIDEO_LIST, videoPlaying = false) }
            }
            Screen.GALLERY_LIST -> if (_ui.value.galleryInFolder) exitGalleryFolder()
                else _ui.update { it.copy(screen = Screen.MEDIA) }
            Screen.GALLERY_VIEW -> _ui.update { it.copy(screen = Screen.GALLERY_LIST) }
            Screen.CAMERA -> _ui.update { it.copy(screen = Screen.MEDIA) }
            // 搜索：返回主菜单（保留关键词，下次进来还在）；引擎选择返回搜索页
            Screen.SEARCH -> {
                t9.reset()
                clearPinyin()
                _ui.update { it.copy(screen = Screen.MENU, searchRow = 1) }
            }
            Screen.SEARCH_ENGINES -> _ui.update { it.copy(screen = Screen.SEARCH) }
            // 看电视：退出选台回主菜单
            Screen.TV -> _ui.update { it.copy(screen = Screen.MENU) }
        }
    }

    // ---------------------------------------------------------------- 界面跳转

    private fun openMenu() {
        _ui.update { it.copy(screen = Screen.MENU, menuIndex = 0) }
    }

    // ---------------------------------------------------------------- 控制中心

    /**
     * 控制中心：九项的取值全部现读一次系统。
     * 进来必读、改完必回读，所以面板上看到的永远是真值；
     * 读不到的（蓝牙没权限、机器没闪光灯）由界面写「需权限」「不支持」。
     */
    private fun openControlCenter() {
        _ui.update { it.copy(screen = Screen.CONTROL_CENTER, controlIndex = 0) }
        refreshControlStates()
    }

    /** 九个开关的真实取值。系统查询都是毫秒级的读操作，同步读即可 */
    private fun refreshControlStates() {
        val context = getApplication<Application>()
        val bluetooth = DeviceStatus.readBluetooth(context)
        _ui.update {
            it.copy(
                silentMode = SystemToggles.isSilent(context),
                torchAvailable = SystemToggles.hasTorch(context),
                airplaneMode = DeviceStatus.isAirplaneOn(context),
                wifiOn = DeviceStatus.isWifiOn(context),
                bluetoothOn = bluetooth.first,
                bluetoothReadable = bluetooth.second,
                mobileDataOn = DeviceStatus.isMobileDataOn(context),
                volumeLevel = volumeSteps(),
                volumeMax = VOLUME_STEPS,
                volumeMuted = DeviceStatus.isMediaMuted(context)
            )
        }
    }

    private fun moveControl(step: Int) {
        _ui.update { it.copy(controlIndex = wrap(it.controlIndex + step, CONTROL_ROW_COUNT)) }
    }

    // ---------------------------------------------------------------- 系统通知栏 / 主菜单视图

    /**
     * 待机下方向键、左软键：下拉系统通知栏。
     *
     * v1.2.0 去掉了 App 内自建的通知中心——那份列表本来也只能看，
     * 真正的清空、回复、点开都得回系统通知栏，多一层壳反而让老人多按一次。
     * 普通应用没有展开通知栏的 API，只能由无障碍服务代按 GLOBAL_ACTION_NOTIFICATIONS；
     * 没开无障碍时明确说一句去哪里开，不能按了什么都不发生。
     */
    private fun pullNotificationShade() {
        if (SageAccessibilityService.pullDownNotifications()) return
        showHint("在「设置-无障碍服务」开启后可下拉通知栏", HINT_LONG_MS)
    }

    /**
     * 主菜单左软键：大图标网格 ⇄ 列表。
     * 切换结果落盘，下次开机还是用户上次选的那个视图。
     */
    private fun toggleMenuView() {
        val next = !_ui.value.menuGridView
        settingsPrefs.edit().putBoolean(KEY_MENU_GRID, next).apply()
        _ui.update { it.copy(menuGridView = next) }
        showHint(if (next) "大图标视图" else "列表视图")
    }

    /** 待机右方向键 = 直接打开「我的应用」，不必先进主菜单再翻到最后一项 */
    private fun openAppList(fromStandby: Boolean = false) {
        _ui.update { it.copy(appListFromStandby = fromStandby) }
        loadInstalledApps()
    }

    /**
     * 确认键：按行分发。
     * 情景模式、音量、亮度、音乐按下去当场生效；
     * 飞行模式 / Wi-Fi / 蓝牙 / 移动数据这四项只有系统能改（普通应用连写都写不了），
     * 所以按下去打开对应的系统面板，并明确说一句「要在系统里改」，不让用户以为是按键坏了。
     */
    private fun activateControlRow() {
        when (_ui.value.controlIndex) {
            // 确认键 = 换下一档，不用先进"编辑"再退出
            ControlRow.PROFILE -> shiftProfile(1)
            // v1.3.3：OK 改成「加一档」（0~5 循环），不再只是静音切换——
            // 用户按了没变化，以为按键坏了
            ControlRow.VOLUME -> stepVolumeCycle()
            ControlRow.BRIGHTNESS -> shiftBrightness(1)
            ControlRow.MUSIC -> toggleMusicFromCenter()
            ControlRow.WIFI -> openSystemToggle(
                open = { SystemIntents.openWifiPanel(getApplication()) },
                message = "WiFi 要在系统面板里开关"
            )
            ControlRow.TORCH -> toggleTorch()
            // 字体大小：按一下换一档（小 → 标准 → 大 → 特大），立刻生效
            ControlRow.FONT -> shiftUiScale(1)
            // 闹钟：不再自己造一个，直接打开系统闹钟列表，省得两套闹钟互相打架
            ControlRow.ALARM -> openSystemAlarm()
        }
    }

    /** 方格内移动光标：左右 ±1（行内环绕），上下 ±4（两行间环绕） */
    private fun moveControlInGrid(dx: Int, dy: Int) {
        _ui.update {
            val columns = ControlRow.COLUMNS
            val rows = (CONTROL_ROW_COUNT + columns - 1) / columns
            val col = it.controlIndex % columns
            val row = it.controlIndex / columns
            val next = if (dx != 0) {
                row * columns + wrap(col + dx, columns)
            } else {
                wrap(row + dy, rows) * columns + col
            }
            it.copy(controlIndex = next)
        }
    }

    /**
     * 打开系统闹钟（v1.3.4）。
     *
     * 先走标准 action（多数 ROM 支持）；**不接的再按本机品牌猜时钟包名**直接拉起——
     * 有些厂商标配的时钟不响应 AlarmClock 的 action，但它的 launcher 入口一定在。
     * 做一个弹窗列表让用户选？不：老人只想要「按一下就开时钟」，
     * 品牌是启动时确定的（Build.MANUFACTURER），按候选顺序试，打不开才提示。
     */
    private fun openSystemAlarm() {
        val context = getApplication<Application>()
        fun tryAction(action: String): Boolean = runCatching {
            context.startActivity(
                android.content.Intent(action)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess

        if (tryAction(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) return
        if (tryAction(android.provider.AlarmClock.ACTION_SET_ALARM)) return

        for (pkg in brandClockPackages()) {
            if (launchPackageLauncher(context, pkg)) return
        }
        // v1.3.5：最后按应用名兜底——标签里带「时钟/闹钟/Clock/Alarm」的任意应用都试一次。
        // 国产 ROM 包名千奇百怪（还互相抄），品牌表不可能穷举，应用名反而更稳。
        if (launchClockByLabel(context)) return

        // 标准接口 + 品牌包名 + 名字兜底都打不开。带着诊断信息提示：可见几个应用、认出几个时钟，
        // 方便用户截图反馈（到底是"时钟不可见"还是"名字不认识"）
        val (visible, clockPkgs) = clockLabelCandidates(context)
        _ui.update { it.copy(alarmAvailable = false) }
        showHint("没找到闹钟（桌面应用 $visible · 时钟类 ${clockPkgs.size}）", HINT_LONG_MS)
    }

    /**
     * 启动某个包的桌面入口：先 getLaunchIntentForPackage（有 MAIN/LAUNCHER 的 <queries> 声明，
     * 可见包能拿到唯一入口），失败再退 setPackage + MAIN/LAUNCHER（startActivity 不受可见性限制）。
     */
    private fun launchPackageLauncher(context: Application, pkg: String): Boolean {
        val byLaunch = runCatching {
            val intent = context.packageManager.getLaunchIntentForPackage(pkg) ?: return@runCatching false
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (byLaunch) return true
        val launcher = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            .setPackage(pkg)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(launcher) }.isSuccess
    }

    private fun looksLikeClock(label: String): Boolean {
        val l = label.lowercase()
        return l.contains("时钟") || l.contains("時鐘") || l.contains("闹钟") || l.contains("鬧鐘") ||
            l.contains("clock") || l.contains("alarm") || l == "钟" || l == "鍾"
    }

    /**
     * 不再只靠「猜包名」：向系统要**所有桌面可见的入口**（MAIN/LAUNCHER，<queries> 已声明），
     * 加上 getInstalledApplications，再按应用名筛出时钟类。返回（可见应用数, 时钟类包名列表），
     * 失败时用于诊断提示。
     */
    private fun clockLabelCandidates(context: Application): Pair<Int, List<String>> {
        val pm = context.packageManager
        val labels = LinkedHashMap<String, String>() // pkg -> label（保持顺序）
        val launchers = runCatching {
            pm.queryIntentActivities(
                android.content.Intent(android.content.Intent.ACTION_MAIN)
                    .addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0
            )
        }.getOrDefault(emptyList())
        for (ri in launchers) {
            val pkg = ri.activityInfo?.packageName ?: continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault("")
            if (pkg !in labels) labels[pkg] = label
        }
        runCatching { pm.getInstalledApplications(0) }.getOrDefault(emptyList()).forEach { a ->
            val label = runCatching { pm.getApplicationLabel(a).toString() }.getOrDefault("")
            if (a.packageName !in labels) labels[a.packageName] = label
        }
        val clock = labels.filter { (pkg, label) -> pkg != context.packageName && looksLikeClock(label) }.map { it.key }
        return labels.size to clock
    }

    private fun launchClockByLabel(context: Application): Boolean {
        val (_, candidates) = clockLabelCandidates(context)
        for (pkg in candidates) if (launchPackageLauncher(context, pkg)) return true
        return false
    }

    /**
     * 各品牌时钟/闹钟的常见包名（v1.3.5 扩充国内品牌）。
     * 同一品牌不同机型/ROM 写法可能不同，所以按「最可能 → 备选」给候选逐个试到能开为止；
     * 品牌候选之后再兜一遍通用常见包名（不存在的包 startActivity 抛异常，被 runCatching 吃掉）。
     */
    private fun brandClockPackages(): List<String> {
        val id = "${android.os.Build.BRAND} ${android.os.Build.MANUFACTURER} ${android.os.Build.DEVICE}".lowercase()
        val byBrand: List<String> = when {
            id.contains("honor") -> listOf("com.honor.clock", "com.huawei.clock")
            id.contains("huawei") -> listOf("com.huawei.clock", "com.huawei.systemmanager.clock")
            id.contains("vivo") || id.contains("iqoo") -> listOf("com.vivo.clock", "com.vivo.alarmclock", "com.android.BBKClock")
            id.contains("oppo") || id.contains("oneplus") || id.contains("realme") || id.contains("oplus") ->
                listOf("com.oplus.alarmclock", "com.coloros.alarmclock", "com.oneplus.deskclock")
            id.contains("xiaomi") || id.contains("redmi") || id.contains("poco") -> listOf("com.android.deskclock", "com.miui.clock")
            id.contains("meizu") -> listOf("com.meizu.clock", "com.meizu.flyme.clock")
            id.contains("samsung") -> listOf("com.sec.android.app.clockpackage")
            id.contains("motorola") || id.contains("moto") || id.contains("lenovo") || id.contains("zuk") ->
                listOf("com.motorola.clock", "com.lenovo.clock")
            id.contains("zte") || id.contains("nubia") || id.contains("redmagic") -> listOf("cn.nubia.clock", "com.zte.clock")
            id.contains("smartisan") || id.contains("hammer") -> listOf("com.smartisanos.clock", "com.smartisan.clock")
            id.contains("coolpad") -> listOf("com.coolpad.clock")
            id.contains("transsion") || id.contains("tecno") || id.contains("infinix") || id.contains("itel") ->
                listOf("com.transsion.clock")
            id.contains("gionee") -> listOf("com.gionee.clock")
            id.contains("blackshark") -> listOf("com.blackshark.clock")
            else -> emptyList()
        }
        return byBrand + COMMON_CLOCK_PACKAGES.filter { it !in byBrand }
    }

    /** 跳系统面板的三个开关共用一套说辞：先提示为什么不能在这里改，再打开面板 */
    private fun openSystemToggle(open: () -> Boolean, message: String) {
        showHint(message, HINT_LONG_MS)
        if (!open()) showHint("本机没有这个设置页", HINT_LONG_MS)
    }

    /** 音量行：左右键加减一格（共 10 格），改完回读，行里显示系统真值 */
    private fun stepVolume(step: Int) {
        val context = getApplication<Application>()
        val current = volumeSteps()
        val target = (current + step).coerceIn(0, VOLUME_STEPS)
        if (target == current) return
        // 界面是 10 格，系统可能是 15 格或 100 格：按比例换回系统刻度再写下去
        val max = DeviceStatus.mediaVolumeMax(context)
        DeviceStatus.setMediaVolume(context, (target * max + VOLUME_STEPS / 2) / VOLUME_STEPS)
        _ui.update {
            it.copy(
                volumeLevel = target,
                volumeMax = VOLUME_STEPS,
                volumeMuted = DeviceStatus.isMediaMuted(context)
            )
        }
    }

    /** 把系统音量折算成 10 格读数；系统读不到时为 0 */
    private fun volumeSteps(): Int {
        val raw = DeviceStatus.mediaVolume(getApplication())
        val max = DeviceStatus.mediaVolumeMax(getApplication()).coerceAtLeast(1)
        return ((raw * VOLUME_STEPS + max / 2) / max).coerceIn(0, VOLUME_STEPS)
    }

    /** 音量加一档（0~5 循环），控制中心 OK 用。0 档即静音 */
    private fun stepVolumeCycle() {
        val context = getApplication<Application>()
        val current = volumeSteps()
        val next = (current + 1) % (VOLUME_STEPS + 1)
        val max = DeviceStatus.mediaVolumeMax(context).coerceAtLeast(1)
        DeviceStatus.setMediaVolume(context, (next * max + VOLUME_STEPS / 2) / VOLUME_STEPS)
        _ui.update {
            it.copy(
                volumeLevel = next,
                volumeMax = VOLUME_STEPS,
                volumeMuted = DeviceStatus.isMediaMuted(context)
            )
        }
        showHint(if (next == 0) "音量 0（静音）" else "音量 $next/$VOLUME_STEPS")
    }

    private fun toggleVolumeMute() {
        val muted = DeviceStatus.toggleMediaMute(getApplication())
        _ui.update {
            it.copy(
                volumeMuted = muted,
                volumeLevel = volumeSteps(),
                volumeMax = VOLUME_STEPS
            )
        }
        showHint(if (muted) "媒体已静音" else "媒体已恢复")
    }

    /**
     * 情景模式：控制中心里左右键就直接换档并应用，不再分「选中」和「确认」两步——
     * 这里本来就是「按一下、模式就变」的地方。
     */
    private fun shiftProfile(step: Int) {
        val next = wrap(_ui.value.profile.ordinal + step, SceneProfile.values().size)
        applyProfile(next)
    }

    private fun toggleTorch() {
        val context = getApplication<Application>()
        val target = !_ui.value.torchOn
        if (!SystemToggles.hasTorch(context)) {
            _ui.update { it.copy(torchAvailable = false) }
            showHint("该设备没有闪光灯")
            return
        }
        if (SystemToggles.setTorch(context, target)) {
            _ui.update { it.copy(torchOn = target) }
            showHint(if (target) "手电筒已开" else "手电筒已关")
        } else {
            // 相机被别的应用占用时系统会拒绝开灯，如实说出来
            showHint("手电筒被占用，稍后再试")
        }
    }

    /**
     * 待机右方向键：拉起系统天气。
     * 本应用不自建天气页，全部交给系统天气应用或浏览器；
     * 一个都拉不起来时给一句提示，而不是假装已经打开。
     */
    private fun openWeatherApp() {
        if (!SystemIntents.openWeather(getApplication())) {
            showHint("未安装天气应用或浏览器", HINT_LONG_MS)
        }
    }

    // ---------------------------------------------------------------- 短信收件箱

    /**
     * 进短信箱。读短信要 READ_SMS，没给就先申请；
     * 授权回来由 onSmsPermissionResult 接着读，不让用户再按一次。
     */
    private fun openSms() {
        if (!SmsStore.isGranted(getApplication())) {
            _ui.update {
                it.copy(
                    screen = Screen.SMS_LIST,
                    smsPermission = PermissionState.NOT_REQUESTED,
                    smsPermissionTick = it.smsPermissionTick + 1
                )
            }
            showHint("读取短信需要授权", HINT_LONG_MS)
            return
        }
        _ui.update { it.copy(screen = Screen.SMS_LIST, smsIndex = 0, smsPermission = PermissionState.GRANTED) }
        refreshSms()
    }

    /** 收件箱查询：短信可能上千条，整段放 IO，主线程只接收结果 */
    private fun refreshSms() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { SmsStore.read(getApplication()) }
            _ui.update {
                it.copy(
                    smsMessages = list,
                    smsIndex = it.smsIndex.coerceIn(0, (list.size - 1).coerceAtLeast(0))
                )
            }
            if (list.isEmpty()) showHint("收件箱是空的", HINT_LONG_MS)
        }
    }

    private fun moveSms(step: Int) {
        _ui.update {
            if (it.smsMessages.isEmpty()) it
            else it.copy(smsIndex = wrap(it.smsIndex + step, it.smsMessages.size))
        }
    }

    private fun openSmsDetail() {
        val state = _ui.value
        val sms = state.selectedSms
        if (sms == null) {
            showHint("没有可看的短信")
            return
        }
        _ui.update { it.copy(screen = Screen.SMS_DETAIL, smsDetailIndex = it.smsIndex) }
        // v1.2.0：打开一条短信就把正文念出来——这是「不戴眼镜也能看短信」的用法。
        // 只念正文，不念号码：号码逐位念反而盖住了真正要听的内容。
        speak(sms.body)
    }

    /** 权限结果：给了就直接读箱，拒绝就停在列表页并说明原因 */
    fun onSmsPermissionResult(granted: Boolean) {
        _ui.update {
            it.copy(smsPermission = if (granted) PermissionState.GRANTED else PermissionState.DENIED)
        }
        if (granted) {
            refreshSms()
        } else {
            showHint("没给权限，看不到短信", HINT_LONG_MS)
        }
    }

    private fun openComposer() {
        t9.reset()
        clearPinyin()
        // 进信息界面一律回到拼音，这是这台机器的默认输入法；
        // 收件人留空、焦点停在收件人栏，等用户输入号码
        _ui.update {
            it.copy(
                screen = Screen.MESSAGE_COMPOSER,
                pinyinMode = true,
                upperCase = false,
                smsRecipient = "",
                smsRecipientFocused = true,
                dialMatchedName = ""
            )
        }
    }

    private fun openCallLog() {
        _ui.update { it.copy(screen = Screen.CALL_LOG, callLogIndex = 0) }
    }

    /**
     * 进设置。两个入口：主菜单第七项、控制中心左软键。
     * 入口记在 [Screen.settingsReturn] 里，返回时照原路回去，
     * 不会出现「从面板进设置、返回却掉进主菜单」这种迷路。
     */
    private fun openSettings(returnTo: Screen = Screen.MENU) {
        _ui.update {
            it.copy(
                screen = Screen.SETTINGS,
                settingsIndex = 0,
                settingsReturn = returnTo
            )
        }
        // 每次进设置都重读存储：之前只在「存储」子页读过，设置首页的「可用 x.xG」一直停在初始 0.0G
        refreshStorage()
    }

    private fun openStorage() {
        _ui.update { it.copy(screen = Screen.STORAGE, storageIndex = 0) }
        refreshStorage()
    }

    /** StatFs 与目录遍历都碰文件系统，放 IO 线程；结果回主线程 */
    private fun refreshStorage() {
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                SystemIntents.readStorage(getApplication())
            }
            val prefsBytes = withContext(Dispatchers.IO) { computePrefsBytes() }
            _ui.update { it.copy(storage = status, prefsBytes = prefsBytes) }
        }
    }

    /** 网络状态同样是系统服务查询，放 IO 线程避免任何阻塞 */
    private fun refreshNetwork() {
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) {
                SystemIntents.readNetwork(getApplication())
            }
            _ui.update { it.copy(network = status) }
        }
    }

    /** shared_prefs 目录的真实字节数，存储页用它展示「个人设置」占用 */
    private fun computePrefsBytes(): Long {
        val dir = File(getApplication<Application>().applicationInfo.dataDir, "shared_prefs")
        return dir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    private fun moveAbout(step: Int) {
        _ui.update { it.copy(aboutIndex = wrap(it.aboutIndex + step, ABOUT_ROW_COUNT)) }
    }

    /**
     * 关于页的动作（v1.3.0 重写）：
     * 0-4 是只读信息，确认键无操作；
     * 5 更新日志、6 隐私政策、7 开源许可 → 切到对应分区（不再挤在同一个「法律信息」里）；
     * 8 崩溃日志 → 把记录分享出去（没有记录就直说）；
     * 9 关于项目 → 打开 GitHub 仓库；
     * 10 分享应用 → 把下载地址发出去；
     * 11 恢复出厂 → 连按两次才生效，第一次只上膛。
     */
    private fun activateAboutRow(index: Int) {
        when (index) {
            5 -> _ui.update { it.copy(aboutSection = 1, changelogIndex = 0, factoryArmed = false) }
            6 -> _ui.update { it.copy(aboutSection = 2, factoryArmed = false) }
            7 -> _ui.update { it.copy(aboutSection = 3, factoryArmed = false) }
            8 -> {
                if (CrashLogger.count(getApplication()) == 0) {
                    showHint("没有崩溃记录，说明一直运行正常", HINT_LONG_MS)
                } else if (!CrashLogger.share(getApplication())) {
                    showHint("找不到可以分享的应用", HINT_LONG_MS)
                }
            }
            9 -> openProjectPage()
            10 -> shareApp()
            11 -> {
                if (!_ui.value.factoryArmed) {
                    _ui.update { it.copy(factoryArmed = true) }
                    showHint("再按一次确认清除全部数据")
                } else {
                    factoryReset()
                }
            }
            else -> Unit
        }
    }

    /**
     * 恢复出厂（模拟）：清空本应用的 SharedPreferences、通话记录、笔记与缓存目录，
     * 再把界面状态重置为初值。不触碰系统数据，也不影响其它应用。
     *
     * 这里刻意用 commit：清空必须在切换到新状态之前落到磁盘，
     * 否则用户立刻杀进程会看到「清了但没清干净」。
     */
    @SuppressLint("ApplySharedPref")
    private fun factoryReset() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // 三份 SharedPreferences 各清一次：设置项、通话记录、笔记。
                // 用 commit 而不是 apply，确保清空在返回界面前就已经落盘。
                settingsPrefs.edit().clear().commit()
                // 引导标记与设置项存在同一份偏好里，clear 已经带走它；
                // 这里再显式写回 false，避免以后偏好文件被拆开时漏掉这一项。
                PermissionManager.setOnboardingCompleted(getApplication(), false)
                repository.clear()
                noteRepository.clear()
                SystemIntents.clearCache(getApplication())
            }
            t9.reset()
            // 状态整体换回初值，界面立刻看不到旧数据；屏幕停在关于页方便确认
            _ui.value = UiState(
                screen = Screen.ABOUT,
                aboutSection = 0,
                factoryArmed = false,
                deviceInfo = SystemIntents.readDeviceInfo(getApplication())
            )
            // 权限引导标记已清回 false，下次启动会重新走一遍全屏引导，这里必须说清楚
            showHint("已恢复出厂设置，下次启动重新引导权限", HINT_LONG_MS)
        }
    }

    /** 关于项目：打开 GitHub 仓库，源码、Issue、Release 都在那里 */
    private fun openProjectPage() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PROJECT_GITHUB_URL))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        // 不能先 resolveActivity 再启动：Android 11+ 包可见性会让它返回 null，
        // 把「有浏览器」误判成没有（同 openGalleryInSystem 的旧坑）
        val opened = runCatching { getApplication<Application>().startActivity(intent) }.isSuccess
        if (!opened) showHint("没有可用的浏览器，打不开项目主页", HINT_LONG_MS)
    }

    /**
     * 分享应用：把两个下载渠道一起发出去。
     * 只发 GitHub 链接在国内等于没发——对方多半打不开，所以网盘链接和提取码必须一起带上。
     */
    private fun shareApp() {
        val version = _ui.value.deviceInfo.versionName
        val text = buildString {
            appendLine("SAGE 按键机 v$version")
            appendLine("把安卓手机变成一台按键机：方向键 + 软键 + T9 九宫格，老人也能按得动。")
            appendLine()
            appendLine("国内网盘（推荐）：$PROJECT_PAN_URL")
            appendLine("提取码：$PROJECT_PAN_PASSWORD")
            appendLine("GitHub：$PROJECT_GITHUB_URL")
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "SAGE 按键机 v$version")
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(send, "分享到").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = runCatching { getApplication<Application>().startActivity(chooser) }.isSuccess
        if (!opened) showHint("找不到可以分享的应用", HINT_LONG_MS)
    }

    private fun openAbout() {
        // Build 与 PackageManager 都是内存读取，同步取即可，不必切线程
        val info = SystemIntents.readDeviceInfo(getApplication())
        _ui.update {
            it.copy(
                screen = Screen.ABOUT,
                aboutIndex = 0,
                aboutSection = 0,
                factoryArmed = false,
                crashCount = CrashLogger.count(getApplication()),
                deviceInfo = info
            )
        }
    }

    /**
     * 进入设置分类；每个分类是一个独立界面，光标从第一行开始。
     *
     * 索引与 [SETTING_CATEGORIES] 严格一一对应（v1.2.0 起共 10 项）：
     * 5 语音播报、6 存储、7 关于（后两项从主菜单下沉到这里）、8 无障碍、9 更新日志。
     * 存储与关于不再有自己的入口分支，走 [openStorage] / [openAbout]，
     * 这样它们进页面前该读的真机信息（容量、版本号）不会被漏掉。
     */
    private fun enterSettingCategory(index: Int) {
        when (index) {
            6 -> {
                openStorage()
                return
            }
            7 -> {
                openAbout()
                return
            }
        }
        // v1.3.0：更新日志搬进「关于应用」，设置这里只剩九项，8 是无障碍服务
        val target = when (index) {
            0 -> Screen.SETTINGS_SOUND
            1 -> Screen.SETTINGS_PROFILE
            2 -> Screen.SETTINGS_DISPLAY
            3 -> Screen.SETTINGS_NETWORK
            4 -> Screen.SETTINGS_BATTERY
            5 -> Screen.SETTINGS_TTS
            8 -> Screen.SETTINGS_ACCESSIBILITY
            9 -> Screen.SETTINGS_QUICK
            10 -> Screen.SETTINGS_BACKUP
            11 -> Screen.SETTINGS_WX_CALL
            else -> Screen.SETTINGS_QUICK
        }
        _ui.update {
            it.copy(
                screen = target,
                soundMenuIndex = if (target == Screen.SETTINGS_SOUND) 0 else it.soundMenuIndex,
                profileIndex = if (target == Screen.SETTINGS_PROFILE) it.profile.ordinal else it.profileIndex,
                displayIndex = if (target == Screen.SETTINGS_DISPLAY) 0 else it.displayIndex,
                networkIndex = if (target == Screen.SETTINGS_NETWORK) 0 else it.networkIndex,
                batteryIndex = if (target == Screen.SETTINGS_BATTERY) 0 else it.batteryIndex,
                ttsIndex = if (target == Screen.SETTINGS_TTS) 0 else it.ttsIndex,
                backupIndex = if (target == Screen.SETTINGS_BACKUP) 0 else it.backupIndex,
                // v1.4.1：快速通话设置每次从第一行开始
                wxCallIndex = if (target == Screen.SETTINGS_WX_CALL) 0 else it.wxCallIndex,
                accessibilityIndex = if (target == Screen.SETTINGS_ACCESSIBILITY) 0 else it.accessibilityIndex,
                // 每次进更新日志都从最新版本的第一行开始，不记忆上次看到哪
                changelogIndex = if (target == Screen.SETTINGS_CHANGELOG) 0 else it.changelogIndex,
                quickSettingIndex = if (target == Screen.SETTINGS_QUICK) 0 else it.quickSettingIndex,
                quickPickSlot = if (target == Screen.SETTINGS_QUICK) 0 else it.quickPickSlot,
                quickQuery = if (target == Screen.SETTINGS_QUICK) "" else it.quickQuery
            )
        }
        if (target == Screen.SETTINGS_NETWORK) refreshNetwork()
        if (target == Screen.SETTINGS_BATTERY) refreshBattery()
        if (target == Screen.SETTINGS_ACCESSIBILITY) refreshAccessibilityState()
        if (target == Screen.SETTINGS_WX_CALL) refreshWxCallState()
    }

    // ---------------------------------------------------------------- 快速通话设置（v1.4.1）

    /** 从真实状态刷新快速通话设置页要显示的值：开关/等待档位/校准是否有效/电池优化白名单 */
    private fun refreshWxCallState() {
        val app = getApplication<Application>()
        val prefs = settingsPrefs
        val ignoring = runCatching {
            val pm = app.getSystemService(android.os.PowerManager::class.java)
            pm?.isIgnoringBatteryOptimizations(app.packageName) == true
        }.getOrDefault(false)
        _ui.update {
            it.copy(
                wxCallEnabled = prefs.getBoolean(
                    com.sage.keyphone.util.WxCallSettings.KEY_ENABLED, true
                ),
                wxCallDelayIndex = prefs.getInt(
                    com.sage.keyphone.util.WxCallSettings.KEY_DELAY_INDEX,
                    com.sage.keyphone.util.WxCallSettings.DEFAULT_DELAY_INDEX
                ).coerceIn(0, com.sage.keyphone.util.WxCallSettings.DELAY_MS.size - 1),
                wxCallCalibrated = com.sage.keyphone.util.WxCallCalibration.hasValid(app),
                batteryOptimizationIgnored = ignoring
            )
        }
    }

    /** 设置页「快速通话」六行的确认动作 */
    private fun activateWxCallRow() {
        val state = _ui.value
        val app = getApplication<Application>()
        when (state.wxCallIndex) {
            0 -> {
                val next = !state.wxCallEnabled
                settingsPrefs.edit()
                    .putBoolean(com.sage.keyphone.util.WxCallSettings.KEY_ENABLED, next)
                    .apply()
                _ui.update { it.copy(wxCallEnabled = next) }
                showHint(if (next) "快速通话已开启" else "快速通话已关闭（桌面操作里不再显示通话项）")
            }
            1 -> shiftWxCallDelay(1)
            2 -> Unit // 校准状态只读
            3 -> {
                com.sage.keyphone.util.WxCallCalibration.clear(app)
                refreshWxCallState()
                showHint("已清除校准，下次视频/语音通话会按提示重新校准", HINT_LONG_MS)
            }
            4 -> {
                if (state.batteryOptimizationIgnored) {
                    showHint("已在电池优化白名单里，无需重复设置")
                } else if (SystemIntents.requestIgnoreBatteryOptimizations(app)) {
                    showHint("请在弹出的系统页里选择「允许」", HINT_LONG_MS)
                } else {
                    showHint("本机没有电池优化设置页", HINT_LONG_MS)
                }
            }
            5 -> {
                SystemIntents.openAppSettings(app)
                showHint("在应用详情里允许自启动 / 后台运行，并锁定后台", HINT_LONG_MS)
            }
        }
    }

    /** 等待时间档位循环：0.5 / 1 / 1.5 / 2.5 秒（默认 1 秒） */
    private fun shiftWxCallDelay(step: Int) {
        val size = com.sage.keyphone.util.WxCallSettings.DELAY_MS.size
        val next = wrap(_ui.value.wxCallDelayIndex + step, size)
        settingsPrefs.edit()
            .putInt(com.sage.keyphone.util.WxCallSettings.KEY_DELAY_INDEX, next)
            .apply()
        _ui.update { it.copy(wxCallDelayIndex = next) }
        showHint("等待时间：${com.sage.keyphone.util.WxCallSettings.delayLabel(next)}")
    }

    // ---------------------------------------------------------------- 无障碍（v1.1.0）

    /**
     * 重新核对无障碍授权与连接状态。
     * 授权在系统设置里改，应用这边只能「回来时再读一次」；状态栏、设置页摘要都读这一份。
     */
    fun refreshAccessibilityState() {
        val enabled = SageAccessibilityService.isEnabledInSettings(getApplication())
        val connected = SageAccessibilityService.isConnected()
        _ui.update { it.copy(accessibilityEnabled = enabled, accessibilityConnected = connected) }
    }

    private fun moveAccessibility(step: Int) {
        _ui.update {
            it.copy(accessibilityIndex = wrap(it.accessibilityIndex + step, ACCESSIBILITY_ROW_COUNT))
        }
    }

    /** 无障碍页的中键：第 2 行跳系统设置，第 3 行当场试一次打开最近任务 */
    private fun activateAccessibilityRow(index: Int) {
        when (index) {
            1 -> if (!SystemIntents.openAccessibilitySettings(getApplication())) {
                showHint("本机没有无障碍设置页", HINT_LONG_MS)
            }
            2 -> {
                refreshAccessibilityState()
                if (SageAccessibilityService.openRecents()) {
                    showHint("已打开最近任务")
                } else {
                    showHint("服务未开启，请点第 2 行去开启", HINT_LONG_MS)
                }
            }
            // 第一行是只读状态，按下去什么都不做
            else -> Unit
        }
    }

    private fun moveChangelog(step: Int) {
        _ui.update {
            it.copy(changelogIndex = wrap(it.changelogIndex + step, Changelog.rows.size))
        }
    }

    private fun moveSound(step: Int) {
        _ui.update { it.copy(soundMenuIndex = wrap(it.soundMenuIndex + step, SOUND_ROW_COUNT)) }
    }

    private fun moveProfile(step: Int) {
        _ui.update {
            it.copy(profileIndex = wrap(it.profileIndex + step, SceneProfile.values().size))
        }
    }

    private fun moveDisplay(step: Int) {
        _ui.update { it.copy(displayIndex = wrap(it.displayIndex + step, DISPLAY_ROW_COUNT)) }
    }

    private fun moveNetwork(step: Int) {
        _ui.update { it.copy(networkIndex = wrap(it.networkIndex + step, NETWORK_ROW_COUNT)) }
    }

    /** 读系统电量：粘性广播，不注册接收器、不申请权限 */
    private fun refreshBattery() {
        val status = BatteryStatus.read(getApplication())
        _ui.update { it.copy(batteryPercent = status.percent, batteryCharging = status.charging) }
    }

    /**
     * 环境状态：电量、静音、Wi-Fi、蓝牙开关。
     * v1.2.0 去掉了 App 内状态栏，这里不再读信号格数与「正在使用」这类只供画图标的值；
     * 剩下的都是控制中心九行要显示的真值，所以除了进出页面时读一次，还有一个 15 秒心跳。
     */
    private fun refreshStatusBar() {
        val context = getApplication<Application>()
        val battery = BatteryStatus.read(context)
        val bluetooth = DeviceStatus.readBluetooth(context)
        _ui.update {
            it.copy(
                batteryPercent = battery.percent,
                batteryCharging = battery.charging,
                silentMode = SystemToggles.isSilent(context),
                wifiOn = DeviceStatus.isWifiOn(context),
                bluetoothOn = bluetooth.first,
                bluetoothReadable = bluetooth.second
            )
        }
    }

    /**
     * 状态栏心跳。
     * 只读电量、信号、铃声这三个便宜的系统值；音乐进度不在这里——
     * 播放器自己每 200ms 推一次，再加一条轮询只会互相打架。
     */
    private fun startStatusTicker() {
        viewModelScope.launch {
            while (true) {
                delay(STATUS_REFRESH_MS)
                refreshStatusBar()
                // 停在控制中心时一并刷新九个开关：用户可能刚从系统面板改了 Wi-Fi 回来
                if (_ui.value.screen == Screen.CONTROL_CENTER) refreshControlStates()
            }
        }
    }

    private fun moveBattery(step: Int) {
        _ui.update { it.copy(batteryIndex = wrap(it.batteryIndex + step, BATTERY_ROW_COUNT)) }
    }

    private fun moveStorage(step: Int) {
        _ui.update { it.copy(storageIndex = wrap(it.storageIndex + step, STORAGE_ROW_COUNT)) }
    }

    private fun openTools() {
        _ui.update { it.copy(screen = Screen.TOOLS, toolIndex = 0) }
    }

    private fun enterTool(index: Int) {
        when (index) {
            0 -> _ui.update { it.copy(screen = Screen.CALCULATOR) }
            1 -> openCalendar()
            2 -> openNoteList()
            3 -> _ui.update { it.copy(screen = Screen.STOPWATCH) }
            4 -> _ui.update { it.copy(screen = Screen.WORLD_CLOCK, worldIndex = 0) }
            5 -> _ui.update { it.copy(screen = Screen.UNIT_CONVERTER) }
            // 工具菜单第 7 项「闹钟」：不再进自建闹钟页，直接开系统的，
            // 省得用户面对两套闹钟不知道哪个会响
            else -> openSystemAlarm()
        }
    }

    // ---------------------------------------------------------------- 游戏

    private fun openGames() {
        stopGameLoop()
        _ui.update { it.copy(screen = Screen.GAMES, gameIndex = 0) }
    }

    private fun moveGame(step: Int) {
        _ui.update { it.copy(gameIndex = wrap(it.gameIndex + step, GAME_ITEMS.size)) }
    }

    private fun enterGame(index: Int) {
        if (index == 0) restartSnake() else restartTetris()
    }

    /**
     * 开局停在「待开始」：一进界面就开跑会在玩家看清画面之前撞墙。
     * 确认键或任意方向键都能开始，所以不会让人以为按键失灵。
     */
    private fun restartSnake() {
        stopGameLoop()
        _ui.update {
            it.copy(
                screen = Screen.SNAKE,
                snake = newSnake(),
                snakePaused = true,
                snakeReady = true
            )
        }
    }

    /** 确认键暂停/继续；已经结束的局不再响应，避免把结束态「复活」 */
    private fun toggleSnakePause() {
        val state = _ui.value
        if (state.snake.gameOver) return
        val paused = !state.snakePaused
        _ui.update { it.copy(snakePaused = paused, snakeReady = false) }
        if (paused) stopGameLoop() else startSnakeLoop()
    }

    /** 转向；若正停在待开始状态，顺手开局，省一次确认 */
    private fun turnSnake(direction: Direction) {
        val state = _ui.value
        if (state.snake.gameOver) return
        val turning = state.snake.turn(direction)
        val resume = state.snakePaused
        _ui.update { it.copy(snake = turning, snakePaused = false, snakeReady = false) }
        if (resume) startSnakeLoop()
    }

    /** 蛇自己按固定节奏前进；暂停、结束、离开界面都会让循环自然退出 */
    private fun startSnakeLoop() {
        stopGameLoop()
        snakeJob = viewModelScope.launch {
            while (true) {
                delay(SNAKE_TICK_MS)
                val state = _ui.value
                if (state.screen != Screen.SNAKE || state.snakePaused || state.snake.gameOver) break
                val stepped = state.snake.step()
                // 结束态由界面正文直接显示得分，这里不再弹提示，避免同一句话出现两次
                _ui.update { it.copy(snake = stepped) }
                if (stepped.gameOver) break
            }
        }
    }

    private fun restartTetris() {
        stopGameLoop()
        _ui.update { it.copy(screen = Screen.TETRIS, tetris = newTetris()) }
        tetrisJob = viewModelScope.launch {
            while (true) {
                delay(TETRIS_TICK_MS)
                val state = _ui.value
                if (state.screen != Screen.TETRIS || state.tetris.gameOver) break
                val fallen = state.tetris.down()
                _ui.update { it.copy(tetris = fallen) }
                if (fallen.gameOver) break
            }
        }
    }

    private fun stopGameLoop() {
        snakeJob?.cancel()
        snakeJob = null
        tetrisJob?.cancel()
        tetrisJob = null
    }

    // ---------------------------------------------------------------- 多媒体

    private fun openMedia() {
        stopMediaLoops()
        _ui.update { it.copy(screen = Screen.MEDIA, mediaIndex = 0) }
        // 一进多媒体就把各类媒体的数量读出来，右栏直接显示真实条数而不是「未读取」
        refreshMediaCounts()
        refreshRecordings(keepSelection = true)
    }

    /**
     * 预读三类媒体。
     * 只在对应列表还空着时填充：用户已经翻过的列表保持原样，免得把光标指向的位置换掉。
     * 三条查询都走 IO，读的是整库，量级和进具体页面时一样。
     */
    private fun refreshMediaCounts() {
        val app = getApplication<Application>()
        val audioReady = MediaLibrary.isGranted(app, MediaLibrary.Kind.AUDIO)
        val videoReady = MediaLibrary.isGranted(app, MediaLibrary.Kind.VIDEO)
        val imageReady = MediaLibrary.isGranted(app, MediaLibrary.Kind.IMAGE)
        // 一个都没授权：不用查，进具体页面时会引导申请
        if (!audioReady && !videoReady && !imageReady) return
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                MediaSnapshot(
                    audio = if (audioReady) MediaLibrary.audio(app) else emptyList(),
                    videos = if (videoReady) MediaLibrary.videos(app) else emptyList(),
                    images = if (imageReady) MediaLibrary.images(app) else emptyList()
                )
            }
            _ui.update {
                it.copy(
                    musicTracks = it.musicTracks.ifEmpty { loaded.audio },
                    videos = it.videos.ifEmpty { loaded.videos },
                    galleryItems = it.galleryItems.ifEmpty { loaded.images }
                )
            }
        }
    }

    /** 预读结果，避免在 update 里连写三个字段时重复查库 */
    private data class MediaSnapshot(
        val audio: List<MediaItem>,
        val videos: List<MediaItem>,
        val images: List<MediaItem>
    )

    private fun moveMedia(step: Int) {
        _ui.update { it.copy(mediaIndex = wrap(it.mediaIndex + step, MEDIA_ITEMS.size)) }
    }

    private fun enterMedia(index: Int) {
        when (index) {
            // 音乐、视频、图库都要先读系统媒体库，没有权限时先申请
            0 -> openMusicList()
            1 -> {
                // 进录音页：确保没有半截录音残留，并顺手把已保存的录音读出来
                stopRecorderLoop()
                audioRecorder?.cancel()
                refreshRecordings()
                _ui.update {
                    it.copy(
                        screen = Screen.RECORDER,
                        recorderRunning = false,
                        recorderMs = 0L,
                        waveform = emptyList(),
                        recorderPermission = when {
                            hasRecordPermission() -> PermissionState.GRANTED
                            it.recorderPermission == PermissionState.DENIED -> PermissionState.DENIED
                            else -> PermissionState.NOT_REQUESTED
                        }
                    )
                }
            }
            2 -> openVideoList()
            3 -> openGallery()
            // 每次进相机都从拍照模式干净开始，并在这里同步真实权限状态
            else -> requestCamera()
        }
    }

    // ---- 媒体权限 ----

    /**
     * 媒体权限的统一入口。
     * 三个列表共用一套权限，所以哪一页发现没授权都从这里发起，
     * 真正的系统弹窗由 Activity 的 ActivityResult 完成（见 mediaPermissionTick）。
     */
    private fun requestMediaPermission() {
        _ui.update {
            it.copy(
                mediaPermission = PermissionState.NOT_REQUESTED,
                mediaPermissionTick = it.mediaPermissionTick + 1
            )
        }
        showHint("请允许访问照片与媒体", HINT_LONG_MS)
    }

    /** 系统权限框回来：给了就把用户刚想看的那一页直接打开，没给就提示去设置 */
    fun onMediaPermissionResult(granted: Boolean) {
        _ui.update {
            it.copy(
                mediaPermission = if (granted) PermissionState.GRANTED else PermissionState.DENIED,
                mediaPermissionTick = 0
            )
        }
        if (!granted) {
            showHint("未允许访问，可在设置里开启", HINT_LONG_MS)
            return
        }
        // 用户是在媒体菜单里点进来的，按光标位置把他送回来
        when (_ui.value.mediaIndex) {
            0 -> openMusicList()
            2 -> openVideoList()
            3 -> openGallery()
        }
    }

    /**
     * 三个媒体界面的公共前置：先确认这一类媒体有没有权限。
     * 有权限就顺手把状态同步成 GRANTED（用户可能在系统设置里刚开过，界面状态还停在旧值），
     * 没权限就发起申请，界面停在原地等结果。
     */
    private fun ensureMediaReady(kind: MediaLibrary.Kind, onReady: () -> Unit) {
        if (!MediaLibrary.isGranted(getApplication(), kind)) {
            requestMediaPermission()
            return
        }
        if (_ui.value.mediaPermission != PermissionState.GRANTED) {
            _ui.update { it.copy(mediaPermission = PermissionState.GRANTED) }
        }
        onReady()
    }

    /** 媒体列表的确认键：没授权就先申请，不能弹「请先选择歌曲」这种误导提示 */
    private fun confirmMediaEntry(action: () -> Unit) {
        if (_ui.value.mediaReady) action() else requestMediaPermission()
    }

    // ---- 音乐 ----

    private fun openMusicList() = ensureMediaReady(MediaLibrary.Kind.AUDIO) {
        viewModelScope.launch {
            val tracks = withContext(Dispatchers.IO) {
                MediaLibrary.audio(getApplication())
            }
            // 队列交给控制器：正在放的那首如果还在库里就接着放，重新进列表不会把歌打断
            MusicController.setQueue(tracks)
            val playing = MusicController.state.value.index
            _ui.update {
                it.copy(screen = Screen.MUSIC_LIST, songIndex = playing, musicQuery = "")
            }
            if (tracks.isEmpty()) showHint("本机没有找到音乐", HINT_LONG_MS)
        }
    }

    /** 歌曲列表加一位 T9 数字；光标回到过滤结果的第一首 */
    private fun appendMusicQuery(digit: Char) {
        _ui.update { it.copy(musicQuery = it.musicQuery + digit, songIndex = 0) }
    }

    private fun clearMusicQuery() {
        _ui.update { it.copy(musicQuery = "", songIndex = 0) }
    }

    /** 音乐搜索：右软键逐字退格 */
    private fun backspaceMusicQuery() {
        _ui.update { it.copy(musicQuery = it.musicQuery.dropLast(1), songIndex = 0) }
    }

    /** 把过滤后列表里的光标位置换算成 musicTracks 里的真实位置 */
    private fun realSongIndex(displayIndex: Int): Int {
        val state = _ui.value
        if (state.musicQuery.isEmpty()) return displayIndex
        val item = state.visibleMusic.getOrNull(displayIndex) ?: return -1
        return state.musicTracks.indexOf(item)
    }

    /** 列表里只挪光标，不动正在放的那首；有搜索时按过滤后的条数移动 */
    private fun moveSong(step: Int) {
        _ui.update {
            val size = if (it.musicQuery.isEmpty()) it.musicTracks.size else it.visibleMusic.size
            if (size == 0) it else it.copy(songIndex = wrap(it.songIndex + step, size))
        }
    }

    /** 列表确认键：从选中的这首开始放；过滤时换算回真实下标 */
    private fun openMusicPlayer(displayIndex: Int) {
        val index = realSongIndex(displayIndex)
        if (index < 0 || _ui.value.musicTracks.getOrNull(index) == null) {
            showHint("请先选择歌曲")
            return
        }
        _ui.update { it.copy(screen = Screen.MUSIC_PLAYER, songIndex = index) }
        MusicController.play(index)
        requestNotificationPermission()
    }

    /** 播放页中键：暂停 / 继续 */
    private fun toggleMusic() {
        MusicController.toggle()
        requestNotificationPermission()
    }

    /**
     * 控制中心第一行：看一眼在放什么，按一下播 / 停。
     * 队列为空时现读一次音乐库，从第一首开始放——老人从待机按两下就该有声音，
     * 不该再让他钻进多媒体菜单里找歌。
     */
    private fun toggleMusicFromCenter() {
        if (MusicController.state.value.tracks.isNotEmpty()) {
            MusicController.toggle()
            requestNotificationPermission()
            return
        }
        if (!_ui.value.mediaReady) {
            requestMediaPermission()
            return
        }
        viewModelScope.launch {
            val tracks = withContext(Dispatchers.IO) { MediaLibrary.audio(getApplication()) }
            if (tracks.isEmpty()) {
                showHint("本机没有找到音乐", HINT_LONG_MS)
                return@launch
            }
            MusicController.setQueue(tracks)
            MusicController.play(0)
            requestNotificationPermission()
        }
    }

    /** 左右键切歌：原本在放就接着放，原本暂停就只换曲目（控制中心与播放页共用） */
    private fun shiftSong(step: Int) {
        val state = MusicController.state.value
        if (state.tracks.isEmpty()) {
            showHint("还没有在放歌")
            return
        }
        MusicController.play(wrap(state.index + step, state.tracks.size), autoPlay = state.playing)
        requestNotificationPermission()
    }

    /**
     * 音乐进度：左右键按 10 秒为单位前后跳，和视频播放页的操作一致。
     * 还没按过播放（播放器没建起来）时跳不了，如实提示先播放，
     * 不把进度数字改掉却不出声。
     */
    private fun seekMusic(stepSeconds: Int) {
        val state = MusicController.state.value
        if (state.tracks.isEmpty()) {
            showHint("还没有在放歌")
            return
        }
        val target = state.positionMs + stepSeconds * 1000L
        if (!MusicController.seekTo(target)) showHint("先按确认键开始播放")
    }

    /**
     * Android 13 起，通知栏没授权就看不到播放控制（歌照放，只是没有那条通知）。
     * 只在第一次播放时问一次，拒绝之后不再打扰。
     */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (notificationAsked) return
        val granted = ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) return
        notificationAsked = true
        _ui.update { it.copy(musicNotificationTick = it.musicNotificationTick + 1) }
    }

    /** 通知权限结果：拒绝也照样后台放歌，只是没有通知栏控制，这里只记下不再重问 */
    fun onNotificationPermissionResult(granted: Boolean) {
        notificationAsked = true
        if (!granted) showHint("没给通知权限，锁屏上就没有播放控制", HINT_LONG_MS)
    }

    // ---- 录音（真实麦克风，停止即落盘） ----

    /**
     * 中键：开 / 停。
     * 第一次按下先查 RECORD_AUDIO，没授权就走系统弹窗，授权回来由
     * onRecordPermissionResult 接着开录，不会让用户再按一次。
     */
    private fun toggleRecording() {
        if (_ui.value.recorderRunning) {
            val saved = stopRecording()
            if (saved != null) showHint("已保存 ${RecordingStore.friendlyName(saved)}")
            return
        }
        if (!hasRecordPermission()) {
            requestRecordPermission()
            return
        }
        startRecording()
    }

    private fun hasRecordPermission(): Boolean = ContextCompat.checkSelfPermission(
        getApplication(),
        Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED

    private fun requestRecordPermission() {
        _ui.update {
            it.copy(
                recorderPermission = PermissionState.NOT_REQUESTED,
                recorderPermissionTick = it.recorderPermissionTick + 1
            )
        }
        showHint("请允许使用麦克风", HINT_LONG_MS)
    }

    /** 系统权限框回来：给了直接开录，没给说清楚去哪儿开 */
    fun onRecordPermissionResult(granted: Boolean) {
        _ui.update {
            it.copy(
                recorderPermission = if (granted) PermissionState.GRANTED else PermissionState.DENIED,
                recorderPermissionTick = 0
            )
        }
        if (granted) {
            startRecording()
        } else {
            showHint("未允许使用麦克风，可在设置里开启", HINT_LONG_MS)
        }
    }

    private fun startRecording() {
        val recorder = audioRecorder ?: AudioRecorder(getApplication()).also { audioRecorder = it }
        val file = recorder.start()
        if (file == null) {
            showHint("无法录音，麦克风可能被别的应用占用", HINT_LONG_MS)
            return
        }
        _ui.update {
            it.copy(recorderRunning = true, recorderMs = 0L, waveform = emptyList())
        }
        stopRecorderLoop()
        recorderJob = viewModelScope.launch {
            while (true) {
                delay(RECORDER_STEP_MS)
                val active = audioRecorder ?: break
                if (!active.isRecording) break
                val level = active.amplitude()
                _ui.update {
                    it.copy(
                        recorderMs = active.elapsedMs(),
                        // 波形只保留最近一格宽度，滚动感来自「新的从右边进来」
                        waveform = (it.waveform + level).takeLast(WAVEFORM_BARS)
                    )
                }
            }
        }
    }

    /**
     * 停止并落盘，返回保存好的文件（录得太短会被 AudioRecorder 丢掉并返回 null）。
     * 界面回到「待机 00:00.00」，文件在录音列表里。
     */
    private fun stopRecording(): File? {
        stopRecorderLoop()
        val file = audioRecorder?.stop()
        _ui.update {
            it.copy(recorderRunning = false, recorderMs = 0L, waveform = emptyList())
        }
        return file
    }

    private fun stopRecorderLoop() {
        recorderJob?.cancel()
        recorderJob = null
    }

    /**
     * 应用切到后台时调用。
     * Android 9 起后台用麦克风会被系统静音：继续「录」只会得到一个空的静音文件，
     * 所以这里直接停下并落盘，回来时用户还能在列表里找到刚才那段。
     */
    fun onHostStop() {
        if (!_ui.value.recorderRunning) return
        val saved = stopRecording()
        if (saved != null) {
            refreshRecordings(keepSelection = true)
            showHint("已保存 ${RecordingStore.friendlyName(saved)}", HINT_LONG_MS)
        }
    }

    /** 录音列表刷新：读目录 + 读每段时长都在 IO 线程，主线程只接收结果 */
    private fun refreshRecordings(keepSelection: Boolean = false) {
        viewModelScope.launch {
            val clips = withContext(Dispatchers.IO) { RecordingStore.list(getApplication()) }
            _ui.update {
                val target = if (keepSelection) {
                    it.recordingIndex.coerceIn(0, (clips.size - 1).coerceAtLeast(0))
                } else {
                    0
                }
                it.copy(
                    recordings = clips,
                    recordingIndex = target,
                    recordingPlaying = -1,
                    recordingDeleteArmed = false
                )
            }
        }
    }

    private fun moveRecording(step: Int) {
        _ui.update {
            val size = it.recordings.size
            if (size == 0) it else it.copy(recordingIndex = wrap(it.recordingIndex + step, size))
        }
    }

    /** 中键：播放 / 停止。放的是真实文件，播完自动复位 */
    private fun playRecording() {
        val state = _ui.value
        val clip = state.selectedRecording
        if (clip == null) {
            showHint("还没有录音")
            return
        }
        if (state.recordingPlaying == state.recordingIndex) {
            stopRecordingPlayback()
            return
        }
        releaseRecordingPlayer()
        val player = MediaPlayer()
        val started = try {
            player.setDataSource(clip.path)
            player.setOnCompletionListener { stopRecordingPlayback() }
            // 返回 true 表示错误已处理，避免系统再走默认处理打出红字日志
            player.setOnErrorListener { _, _, _ ->
                stopRecordingPlayback()
                showHint("这段录音无法播放", HINT_LONG_MS)
                true
            }
            player.prepare()
            player.start()
            true
        } catch (e: Exception) {
            false
        }
        if (!started) {
            runCatching { player.release() }
            showHint("这段录音无法播放", HINT_LONG_MS)
            return
        }
        recordingPlayer = player
        _ui.update { it.copy(recordingPlaying = state.recordingIndex) }
    }

    private fun stopRecordingPlayback() {
        releaseRecordingPlayer()
        _ui.update { it.copy(recordingPlaying = -1) }
    }

    private fun releaseRecordingPlayer() {
        val current = recordingPlayer ?: return
        recordingPlayer = null
        runCatching { current.stop() }
        runCatching { current.release() }
    }

    /**
     * 左软键删除：第一次按下只是「上膛」并提示，3 秒内再按才真删。
     * 老人机上误触一次就丢文件是不可接受的，加这一步比弹对话框更省事。
     */
    private fun armDeleteRecording() {
        val clip = _ui.value.selectedRecording
        if (clip == null) {
            showHint("还没有录音")
            return
        }
        if (!_ui.value.recordingDeleteArmed) {
            _ui.update { it.copy(recordingDeleteArmed = true) }
            showHint("再按一次删除 ${clip.name}", DELETE_ARM_MS)
            deleteArmJob?.cancel()
            deleteArmJob = viewModelScope.launch {
                delay(DELETE_ARM_MS)
                _ui.update { it.copy(recordingDeleteArmed = false) }
            }
            return
        }
        deleteArmJob?.cancel()
        stopRecordingPlayback()
        val removed = RecordingStore.delete(clip.path)
        _ui.update { it.copy(recordingDeleteArmed = false) }
        refreshRecordings(keepSelection = true)
        showHint(if (removed) "已删除" else "删除失败，文件可能已被移走")
    }

    // ---- 视频 ----

    private fun openVideoList() = ensureMediaReady(MediaLibrary.Kind.VIDEO) {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                MediaLibrary.videos(getApplication())
            }
            _ui.update {
                it.copy(
                    screen = Screen.VIDEO_LIST,
                    videos = items,
                    videoIndex = 0,
                    videoPlaying = false,
                    videoDurationMs = items.firstOrNull()?.durationMs ?: 0L
                )
            }
            if (items.isEmpty()) showHint("本机没有找到视频", HINT_LONG_MS)
        }
    }

    private fun moveVideo(step: Int) {
        _ui.update {
            if (it.videos.isEmpty()) it
            else it.copy(videoIndex = wrap(it.videoIndex + step, it.videos.size))
        }
    }

    /**
     * 进视频播放界面。真正解码与画面由界面里的 VideoView 负责，
     * 这里只切换状态并把播放置为 true，让界面按这个状态 start/pause。
     */
    private fun openVideoPlayer(index: Int) {
        val item = _ui.value.videos.getOrNull(index)
        if (item == null) {
            showHint("请先选择视频")
            return
        }
        _ui.update {
            it.copy(
                screen = Screen.VIDEO_PLAYER,
                videoIndex = index,
                videoPlaying = true,
                videoDurationMs = item.durationMs,
                videoPositionMs = 0L,
                videoSeekTarget = null
            )
        }
    }

    private fun toggleVideo() {
        if (_ui.value.selectedVideo == null) {
            showHint("请先选择视频")
            return
        }
        _ui.update { it.copy(videoPlaying = !it.videoPlaying) }
    }

    /**
     * 播放界面每 300ms 上报一次真实位置。
     * 跳转要基于真实位置算，而位置只有 VideoView 知道，所以由界面上报、状态留着。
     */
    fun onVideoProgress(positionMs: Long, durationMs: Long) {
        _ui.update {
            if (it.screen != Screen.VIDEO_PLAYER) it
            else it.copy(
                videoPositionMs = positionMs,
                // 头信息里的时长偶尔偏小，取较大的那个，读数才不会出现「0:05 / 0:03」
                videoDurationMs = maxOf(it.videoDurationMs, durationMs)
            )
        }
    }

    /** 左右键：快退 / 快进 10 秒。目标写进状态，界面拿去 seek 后再清空 */
    private fun seekVideo(stepSeconds: Int) {
        val state = _ui.value
        if (state.screen != Screen.VIDEO_PLAYER) return
        if (state.videoDurationMs <= 0L) {
            showHint("视频还没准备好")
            return
        }
        val target = (state.videoPositionMs + stepSeconds * 1000L)
            .coerceIn(0L, state.videoDurationMs)
        _ui.update { it.copy(videoSeekTarget = target, videoPositionMs = target) }
    }

    /** 界面 seek 完成：清掉请求，避免重组时又跳一次 */
    fun onVideoSeekApplied() {
        _ui.update { it.copy(videoSeekTarget = null) }
    }

    /** 界面里的 VideoView 放完时回调；播放状态归界面持有，这里只负责记下来 */
    fun onVideoEnded() {
        if (_ui.value.screen != Screen.VIDEO_PLAYER) return
        _ui.update { it.copy(videoPlaying = false) }
        showHint("播放结束")
    }

    /** 左软键：把播放交给系统，按真实原因给出不同提示而不是一律「没有播放器」 */
    private fun openVideoExternally() {
        val message = when (SystemIntents.openVideo(getApplication())) {
            SystemIntents.VideoOpenResult.OPENED -> "已交给系统播放器"
            SystemIntents.VideoOpenResult.NO_PERMISSION -> "需照片与媒体权限才能读取本机视频"
            SystemIntents.VideoOpenResult.NO_VIDEO -> "本机没有找到视频"
            SystemIntents.VideoOpenResult.NO_PLAYER -> "没有可用的视频播放器"
        }
        showHint(message, HINT_LONG_MS)
    }

    // ---- 图库与相机 ----

    /** 进图库：先查照片权限，再按文件夹分组读出相册 */
    private fun openGallery() = ensureMediaReady(MediaLibrary.Kind.IMAGE) {
        refreshGalleryFolders()
        _ui.update {
            it.copy(
                screen = Screen.GALLERY_LIST,
                galleryInFolder = false,
                galleryFolderIndex = 0,
                galleryIndex = 0,
                galleryImage = null,
                galleryLoading = false
            )
        }
    }

    /** 从 MediaStore 重新读文件夹分组；拍照/录像保存后也调用它刷新 */
    private fun refreshGalleryFolders() {
        viewModelScope.launch {
            val folders = withContext(Dispatchers.IO) {
                MediaLibrary.imageFolders(getApplication())
            }
            _ui.update {
                it.copy(
                    galleryFolders = folders,
                    galleryFolderIndex = if (folders.isEmpty()) 0
                        else it.galleryFolderIndex.coerceIn(0, folders.size - 1)
                )
            }
        }
    }

    /** 打开选中的文件夹，把该文件夹的照片读进 galleryItems */
    private fun enterGalleryFolder(index: Int) {
        val folder = _ui.value.galleryFolders.getOrNull(index)
        if (folder == null) {
            showHint("没有选中的文件夹")
            return
        }
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                MediaLibrary.imagesInFolder(getApplication(), folder.name)
            }
            _ui.update {
                it.copy(
                    galleryInFolder = true,
                    galleryItems = items,
                    galleryIndex = 0,
                    galleryImage = null
                )
            }
        }
    }

    /** 从文件夹返回文件夹列表 */
    private fun exitGalleryFolder() {
        _ui.update {
            it.copy(
                galleryInFolder = false,
                galleryItems = emptyList(),
                galleryIndex = 0,
                galleryImage = null
            )
        }
    }

    /**
     * 看图页：把当前这张交给系统图库看大图（ACTION_VIEW）。
     *
     * v1.2.0 不再在 App 内自己做全屏缩放：液晶屏只有几厘米见方，捏合手势在这个尺寸上
     * 又难对准又没有实际收益，交给系统看图应用能双指缩放、能分享、能识别。
     * App 里保留的只是一个「原图预览」，点击图片或按确认键都会跳出去。
     */
    private fun openGalleryInSystem() {
        val state = _ui.value
        // 相机本次运行里拍的照片只存在内存（Bitmap），没有可交给系统的 Uri
        val uri = state.galleryItems.getOrNull(state.galleryIndex)?.uri
        if (uri == null) {
            showHint("这张照片只在应用内，无法交给系统图库", HINT_LONG_MS)
            return
        }
        // 交给系统图库：它负责缩放、分享、识别，比在几厘米见方的屏上自己捏合更实用
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "image/*")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // 直接启动、失败再提示。旧写法先 resolveActivity：Android 11+ 包可见性下它可能是 null，
        // 于是「明明打开了系统图库」却被判成失败，screen 不退回列表——用户返回时仍停在看图页
        val opened = runCatching { getApplication<Application>().startActivity(intent) }.isSuccess
        if (opened) {
            // 已经把图交给系统了，App 内的看图页就别再挂在栈上——
            // 否则从系统图库返回，会先看到 App 自己那个看图界面，要按两次才回到列表（窗口叠加感）。
            _ui.update { it.copy(screen = Screen.GALLERY_LIST) }
        } else {
            showHint("本机没有可用的看图应用", HINT_LONG_MS)
        }
    }

    /** 看图页点图片：与确认键、左软键同一个动作，交给系统图库看大图 */
    fun onGalleryOpenExternal() = openGalleryInSystem()

    /** 看图页屏内返回按钮：回到照片列表 */
    fun onGalleryViewBack() {
        _ui.update { it.copy(screen = Screen.GALLERY_LIST) }
    }

    /** 文件夹列表里挪光标 */
    private fun moveGalleryFolder(step: Int) {
        _ui.update {
            val size = it.galleryFolders.size
            if (size == 0) it else it.copy(galleryFolderIndex = wrap(it.galleryFolderIndex + step, size))
        }
    }

    /** 列表里挪光标：只移动高亮，不解码图片，翻得再快也不吃内存 */
    private fun moveGallery(step: Int) {
        _ui.update {
            val count = it.galleryCount
            if (count == 0) it else it.copy(galleryIndex = wrap(it.galleryIndex + step, count))
        }
    }

    /** 进看图页：先把上一张的位图清掉，再按当前序号解码 */
    private fun openGalleryView(index: Int) {
        _ui.update {
            val count = it.galleryCount
            if (count == 0) {
                it
            } else {
                it.copy(
                    screen = Screen.GALLERY_VIEW,
                    galleryIndex = wrap(index, count),
                    galleryImage = null
                )
            }
        }
        loadCurrentPhoto()
    }

    /** 看图页左右翻：先切序号，再解码新的一张 */
    private fun shiftGallery(step: Int) {
        _ui.update {
            val count = it.galleryCount
            if (count == 0) it
            else it.copy(
                galleryIndex = wrap(it.galleryIndex + step, count),
                galleryImage = null
            )
        }
        loadCurrentPhoto()
    }

    /**
     * 解码当前选中的那张系统照片。
     * 本次运行里用相机拍的照片本来就在内存里，不需要再解码，直接把位图交给界面。
     * 解码在 IO 线程进行，回来时用户可能已经翻到别的图，因此要核对序号。
     */
    private fun loadCurrentPhoto() {
        val state = _ui.value
        val index = state.galleryIndex
        val item = state.galleryItems.getOrNull(index)
        if (item == null) {
            // 选中的是相机实拍，或者列表已经空了；界面直接读 cameraShots
            _ui.update { it.copy(galleryImage = null, galleryLoading = false) }
            return
        }
        _ui.update { it.copy(galleryImage = null, galleryLoading = true) }
        photoJob?.cancel()
        photoJob = viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                MediaLibrary.loadBitmap(getApplication(), item.uri, IMAGE_MAX_PX)
            }
            val current = _ui.value
            if (current.screen == Screen.GALLERY_VIEW && current.galleryIndex == index) {
                _ui.update { it.copy(galleryImage = bitmap, galleryLoading = false) }
                if (bitmap == null) showHint("这张图打不开", HINT_LONG_MS)
            }
        }
    }

    // ---- CameraX ----

    /**
     * 进入相机页：**先把权限状态与系统实际权限对齐**，再切界面。
     *
     * 之前多媒体菜单是直接 `screen = CAMERA`，cameraPermission 仍然是初始值，
     * 于是第一次按「拍照」被当成「还没授权」而转去申请权限——相机没拍、也没有任何提示，
     * 用户看到的就是「点了没反应」。
     */
    private fun requestCamera() {
        val granted = ContextCompat.checkSelfPermission(
            getApplication<Application>(), Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        _ui.update {
            it.copy(
                screen = Screen.CAMERA,
                cameraPermission = if (granted) PermissionState.GRANTED else PermissionState.NOT_REQUESTED,
                cameraVideoMode = false,
                cameraRecording = false,
                cameraMessage = ""
            )
        }
    }

    /** 相机页缺权限时由界面触发一次申请 */
    fun requestCameraPermission() {
        _ui.update { it.copy(cameraPermissionTick = it.cameraPermissionTick + 1) }
    }

    fun onCameraPermissionResult(granted: Boolean) {
        _ui.update {
            it.copy(
                cameraPermission = if (granted) PermissionState.GRANTED else PermissionState.DENIED,
                cameraMessage = if (granted) "" else "相机权限被拒绝，去系统设置开启"
            )
        }
    }

    /** 相机确认键：拍照模式拍一张；录像模式开始/停止录像 */
    private fun activateCamera() {
        val state = _ui.value
        // 用真实权限而不是 UiState 快照：状态可能还没从系统回调同步过来，
        // 那种情况下按「拍照」只会静默转去申请权限，用户以为按键坏了
        val granted = ContextCompat.checkSelfPermission(
            getApplication<Application>(), Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            _ui.update { it.copy(cameraPermission = PermissionState.NOT_REQUESTED) }
            requestCameraPermission()
            return
        }
        if (state.cameraPermission != PermissionState.GRANTED) {
            _ui.update { it.copy(cameraPermission = PermissionState.GRANTED) }
        }
        if (!state.cameraVideoMode) {
            _ui.update { it.copy(cameraPhotoTick = it.cameraPhotoTick + 1) }
        } else if (state.cameraRecording) {
            _ui.update { it.copy(cameraRecordStopTick = it.cameraRecordStopTick + 1) }
        } else {
            _ui.update { it.copy(cameraRecordStartTick = it.cameraRecordStartTick + 1) }
        }
    }

    /** 挑人页确认：把当前联系人绑到 quickPickSlot */
    private fun bindQuickContact() {
        val state = _ui.value
        if (state.quickPickSlot !in 1..com.sage.keyphone.util.QuickContacts.SLOTS) return
        val contact = state.quickPickCandidates.getOrNull(state.contactIndex) ?: return
        val next = com.sage.keyphone.util.QuickContacts.bind(
            getApplication(), state.quickPickSlot, contact.name, contact.number
        )
        _ui.update {
            it.copy(
                quickContacts = next,
                screen = Screen.SETTINGS_QUICK,
                quickSettingIndex = state.quickPickSlot - 1,
                quickQuery = "",
                quickPickSlot = 0
            )
        }
        showHint("${state.quickPickSlot} → ${contact.name}")
    }

    private fun clearQuickContact() {
        val slot = _ui.value.quickSettingIndex + 1
        val next = com.sage.keyphone.util.QuickContacts.clear(getApplication(), slot)
        _ui.update { it.copy(quickContacts = next) }
        showHint("已清除 $slot 号")
    }

    private fun moveMoreApp(step: Int) {
        _ui.update {
            if (MORE_APPS.isEmpty()) it
            else it.copy(moreAppIndex = wrap(it.moreAppIndex + step, MORE_APPS.size))
        }
    }

    /**
     * 打开「更多应用」里的一条。
     * 用浏览器（ACTION_VIEW + http/https）而不是 WebView：这些页面本来就给手机浏览器做的，
     * 塞进几厘米见方的屏幕里反而难用。没有浏览器时明确说一句，不要静默失败。
     */
    private fun openMoreApp(index: Int) {
        val app = MORE_APPS.getOrNull(index) ?: return
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(app.url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = runCatching { getApplication<Application>().startActivity(intent) }.isSuccess
        if (!opened) {
            showHint("没有可用的浏览器，打不开「${app.name}」", HINT_LONG_MS)
            return
        }
        if (app.password.isNotEmpty()) {
            // 网盘需要手动输提取码，先把码亮出来，省得用户回头再找
            showHint("提取码 ${app.password}，请在网页里填入", HINT_LONG_MS)
        }
    }

    /** 相机左软键：在拍照 / 录像之间切换；录像中不允许切模式 */
    private fun toggleCameraMode() {
        if (_ui.value.cameraRecording) {
            showHint("请先停止录像")
            return
        }
        _ui.update { it.copy(cameraVideoMode = !it.cameraVideoMode) }
    }

    /** 拍照/录像完成：刷新相册并提示 */
    fun onCameraMediaSaved(isVideo: Boolean) {
        showHint(if (isVideo) "视频已保存到相册" else "照片已保存到相册", 1500L)
        refreshGalleryFolders()
        _ui.update { it.copy(cameraFlashTick = if (isVideo) it.cameraFlashTick else it.cameraFlashTick + 1) }
    }

    fun onCameraError(message: String) {
        _ui.update { it.copy(cameraMessage = message) }
        showHint(message, HINT_LONG_MS)
    }

    fun onCameraRecordingChanged(recording: Boolean) {
        _ui.update { it.copy(cameraRecording = recording) }
    }

    // ---- 壁纸 ----

    /** 常用页布局锁（v1.3.4）：锁上后不能置顶/取消置顶 */
    private fun toggleAppListLocked() {
        val next = !_ui.value.appListLocked
        settingsPrefs.edit().putBoolean(KEY_APP_LIST_LOCKED, next).apply()
        _ui.update { it.copy(appListLocked = next) }
        showHint(if (next) "常用页已锁定，不能改置顶" else "常用页已解锁")
    }

    /** 桌面布局锁（v1.3.4）：锁上后不能删/加格子 */
    private fun toggleDesktopLocked() {
        val next = !_ui.value.desktopLocked
        settingsPrefs.edit().putBoolean(KEY_DESKTOP_LOCKED, next).apply()
        _ui.update { it.copy(desktopLocked = next) }
        showHint(if (next) "桌面已锁定，不能删改" else "桌面已解锁")
    }

    /** 壁纸显示开关（v1.3.3）：关掉后主页按纯色渲染，已选的图留着不删 */
    private fun toggleWallpaperEnabled() {
        val next = !_ui.value.wallpaperEnabled
        settingsPrefs.edit().putBoolean(KEY_WALLPAPER_ENABLED, next).apply()
        _ui.update { it.copy(wallpaperEnabled = next) }
        showHint(if (next) "壁纸已开启" else "壁纸已关闭")
    }

    /** 让 Activity 拉起系统图片选择器；选中的 Uri 由 [onWallpaperPicked] 回填 */
    private fun requestWallpaperPicker() {
        _ui.update { it.copy(wallpaperPickerTick = it.wallpaperPickerTick + 1) }
    }

    /**
     * 选择器给的 content:// Uri 只在本次进程内有效，重启后就失效了——
     * 之前直接存字符串，所以「退出软件壁纸就没了」。这里把图复制到应用私有目录再存 file://，
     * 之后无论重启、杀进程都能正常读。
     */
    fun onWallpaperPicked(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val dest = java.io.File(app.filesDir, "wallpaper.img")
                    val input = app.contentResolver.openInputStream(uri)
                        ?: return@runCatching ""
                    input.use { src -> dest.outputStream().use { out -> src.copyTo(out) } }
                    Uri.fromFile(dest).toString()
                }.getOrDefault("")
            }
            if (saved.isEmpty()) {
                showHint("壁纸设置失败，换一张试试", HINT_LONG_MS)
                return@launch
            }
            settingsPrefs.edit().putString(KEY_WALLPAPER, saved).apply()
            _ui.update { it.copy(wallpaperUri = saved) }
            showHint("壁纸已设置")
        }
    }

    /** 启动时读壁纸；旧版本存的 content:// 已经失效，顺手清掉，避免留下一张永远加载不出的路径 */
    private fun loadWallpaper(): String {
        val raw = settingsPrefs.getString(KEY_WALLPAPER, "").orEmpty()
        if (raw.isEmpty()) return ""
        val path = if (raw.startsWith("file://")) Uri.parse(raw).path else null
        if (path == null || !java.io.File(path).exists()) {
            settingsPrefs.edit().remove(KEY_WALLPAPER).apply()
            return ""
        }
        return raw
    }

    fun clearWallpaper() {
        settingsPrefs.edit().remove(KEY_WALLPAPER).apply()
        _ui.update { it.copy(wallpaperUri = "") }
        showHint("已恢复默认背景")
    }

    /**
     * 系统相机回传的缩略图。null 表示用户取消；成功则入图库并播一次白屏闪光。
     * 图只存在内存里，不写文件，因此不需要任何存储权限。
     */
    fun onCameraResult(bitmap: Bitmap?) {
        if (bitmap == null) {
            showHint("已取消拍照")
            return
        }
        _ui.update {
            it.copy(
                cameraShots = listOf(bitmap) + it.cameraShots,
                cameraFlashTick = it.cameraFlashTick + 1
            )
        }
        showHint("照片已保存至图库", 1500L)
    }

    /** 设备没有相机应用时由 Activity 捕获异常后回调到这里 */
    fun onCameraUnavailable() {
        showHint("无可用相机")
    }

    /** 打开录音列表：录音页右软键的入口，保存后也会自动跳过来 */
    /** 打开录音列表：录音页左软键的入口。正在录就先停下并落盘，不留半截文件 */
    private fun openRecorderList() {
        val saved = stopRecording()
        refreshRecordings()
        _ui.update { it.copy(screen = Screen.RECORDER_LIST, recordingPlaying = -1) }
        if (saved != null) showHint("已保存 ${RecordingStore.friendlyName(saved)}")
    }

    /**
     * 离开多媒体时收掉录音相关资源。
     * 音乐不在这里停：它由前台服务和控制器持有，进多媒体菜单不该把正在放的歌掐掉。
     */
    private fun stopMediaLoops() {
        // 麦克风更要注意：不 stop 的话别的应用拿不到麦克风，用户会以为手机坏了
        stopRecorderLoop()
        audioRecorder?.cancel()
        releaseRecordingPlayer()
    }

    // ---------------------------------------------------------------- 计算器

    private fun calculatorDigit(digit: Char) {
        _ui.update { it.copy(calculator = it.calculator.digit(digit)) }
    }

    private fun calculatorDot() {
        _ui.update { it.copy(calculator = it.calculator.dot()) }
    }

    private fun calculatorOperator() {
        _ui.update { it.copy(calculator = it.calculator.nextOperator()) }
    }

    private fun calculatorEquals() {
        _ui.update { it.copy(calculator = it.calculator.evaluate()) }
    }

    private fun calculatorBackspace() {
        _ui.update { it.copy(calculator = it.calculator.backspace()) }
    }

    private fun calculatorClear() {
        _ui.update { it.copy(calculator = it.calculator.clear()) }
    }

    // ---------------------------------------------------------------- 日历

    private fun openCalendar(fromStandby: Boolean = false) {
        val now = java.util.Calendar.getInstance()
        _ui.update {
            it.copy(
                screen = Screen.CALENDAR,
                calendarYear = now.get(java.util.Calendar.YEAR),
                calendarMonth = now.get(java.util.Calendar.MONTH) + 1,
                calendarFromStandby = fromStandby
            )
        }
    }

    /** 跨年时自动进退位；年份不设上下限，切换时只做整数加减 */
    private fun shiftCalendar(monthStep: Int = 0, yearStep: Int = 0) {
        _ui.update { state ->
            var year = state.calendarYear + yearStep
            var month = state.calendarMonth + monthStep
            while (month > 12) {
                month -= 12
                year += 1
            }
            while (month < 1) {
                month += 12
                year -= 1
            }
            // 年份卡在 1900..2100：以前不设限，一直按上/下能从 2026 翻到公元 0 年
            if (year !in CALENDAR_YEAR_MIN..CALENDAR_YEAR_MAX) return@update state
            state.copy(calendarYear = year, calendarMonth = month)
        }
    }

    private fun goToday() {
        val now = java.util.Calendar.getInstance()
        _ui.update {
            it.copy(
                calendarYear = now.get(java.util.Calendar.YEAR),
                calendarMonth = now.get(java.util.Calendar.MONTH) + 1
            )
        }
    }

    // ---------------------------------------------------------------- 记事本

    private fun openNoteList() {
        _ui.update { it.copy(screen = Screen.NOTE_LIST, noteIndex = 0) }
        refreshNotes()
    }

    private fun refreshNotes() {
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { noteRepository.getAll() }
            _ui.update {
                it.copy(
                    notes = list,
                    noteIndex = it.noteIndex.coerceIn(0, maxOf(0, list.size - 1))
                )
            }
        }
    }

    private fun startNewNote() {
        t9.reset()
        clearPinyin()
        _ui.update {
            it.copy(
                screen = Screen.NOTE_EDIT,
                noteDraft = "",
                noteEditingAt = 0L,
                pinyinMode = true,
                upperCase = false
            )
        }
    }

    private fun openNoteDetail() {
        val state = _ui.value
        val note = state.notes.getOrNull(state.noteIndex)
        if (note == null) {
            showHint("暂无笔记")
            return
        }
        t9.reset()
        clearPinyin()
        _ui.update {
            it.copy(
                screen = Screen.NOTE_EDIT,
                noteDraft = note.content,
                noteEditingAt = note.timestamp,
                pinyinMode = true,
                upperCase = false
            )
        }
    }

    /** 保存：编辑已有笔记时先按时间戳删掉旧的再插入，保持“最新在前”的排序约定 */
    private fun saveNote() {
        val state = _ui.value
        val content = state.noteDraft.trim()
        if (content.isEmpty()) {
            showHint("内容为空")
            return
        }
        val editingAt = state.noteEditingAt
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                if (editingAt != 0L) noteRepository.delete(editingAt)
                noteRepository.add(Note(content, System.currentTimeMillis()))
            }
            t9.reset()
            // 修：保存后只重置了多击状态，没清拼音缓冲——未选字的数字串会留到下一次编辑，
            // 再进来输入时新数字直接接在旧串后面
            clearPinyin()
            _ui.update {
                it.copy(
                    notes = list,
                    noteIndex = 0,
                    screen = Screen.NOTE_LIST,
                    noteDraft = "",
                    noteEditingAt = 0L
                )
            }
            showHint("已保存")
        }
    }

    private fun deleteCurrentNote() {
        val state = _ui.value
        val note = state.notes.getOrNull(state.noteIndex) ?: return
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { noteRepository.delete(note.timestamp) }
            _ui.update {
                it.copy(
                    notes = list,
                    noteIndex = it.noteIndex.coerceIn(0, maxOf(0, list.size - 1))
                )
            }
            showHint("已删除", 1000L)
        }
    }

    // ---------------------------------------------------------------- 秒表

    private fun toggleStopwatch() {
        // 修：与界面一致改用 elapsedRealtime（单调时钟），改系统时间不会影响秒表
        val now = android.os.SystemClock.elapsedRealtime()
        _ui.update { state ->
            if (state.stopwatchRunning) {
                state.copy(
                    stopwatchRunning = false,
                    stopwatchBaseMs = state.stopwatchBaseMs + (now - state.stopwatchStartedAt)
                )
            } else {
                state.copy(stopwatchRunning = true, stopwatchStartedAt = now)
            }
        }
    }

    private fun resetStopwatch() {
        _ui.update {
            it.copy(stopwatchRunning = false, stopwatchBaseMs = 0L, stopwatchStartedAt = 0L)
        }
    }

    // ---------------------------------------------------------------- 单位换算

    private fun converterDigit(digit: Char) {
        if (!digit.isDigit()) return
        _ui.update { state ->
            if (state.converterInput.length >= CONVERTER_MAX_LENGTH) {
                state
            } else {
                val base = if (state.converterInput == "0") "" else state.converterInput
                state.copy(converterInput = base + digit)
            }
        }
    }

    private fun converterDot() {
        _ui.update { state ->
            if (state.converterInput.contains('.')) state
            else state.copy(
                converterInput = if (state.converterInput.isEmpty()) "0." else state.converterInput + "."
            )
        }
    }

    private fun converterBackspace() {
        _ui.update { it.copy(converterInput = it.converterInput.dropLast(1)) }
    }

    private fun converterClear() {
        _ui.update { it.copy(converterInput = "") }
    }

    private fun shiftCategory(step: Int) {
        _ui.update { state ->
            val category = wrap(state.converterCategory + step, UnitConverter.categories.size)
            state.copy(converterCategory = category, converterPair = 0)
        }
    }

    private fun shiftPair(step: Int) {
        _ui.update { state ->
            val count = UnitConverter.pairCount(state.converterCategory)
            state.copy(converterPair = wrap(state.converterPair + step, count))
        }
    }

    // ---------------------------------------------------------------- 闹钟（仅界面）


    /** 左键：小时 +1，23 之后回到 0 */

    /** 右键：分钟 +5，55 之后回到 0 */

    // ---------------------------------------------------------------- 通讯录

    /** 搜索条件最多 12 位，够按全拼数字找人，也不会无限增长 */
    private fun appendContactQuery(digit: Char) {
        val state = _ui.value
        if (state.permission != PermissionState.GRANTED) return
        if (state.contactQuery.length >= MAX_CONTACT_QUERY) return
        val query = state.contactQuery + digit
        val hits = state.contacts.count {
            ContactFilter.matches(it.searchDigits, it.number, query)
        }
        _ui.update { it.copy(contactQuery = query, contactIndex = 0) }
        if (hits == 0) showHint("无匹配联系人")
    }

    private fun clearContactQuery() {
        _ui.update { it.copy(contactQuery = "", contactIndex = 0) }
    }

    /**
     * 搜索框退格：只删最后一个字符，光标回到第一项。
     * v1.1.0 之前这里是「一次清空」，和右软键的「退格」语义对不上，改成逐字退。
     */
    private fun backspaceContactQuery() {
        _ui.update { it.copy(contactQuery = it.contactQuery.dropLast(1), contactIndex = 0) }
    }

    /** 搜索框直接写入（系统键盘 / 硬件键盘走这条），与 T9 数字过滤共用同一个查询串 */
    fun onContactQueryChange(text: String) {
        _ui.update {
            it.copy(contactQuery = text.take(MAX_CONTACT_QUERY), contactIndex = 0)
        }
    }

    /** 编辑页姓名：系统键盘输入直接落到字段上，同时清掉拼音缓冲，避免两套输入打架 */
    fun onEditingNameChange(text: String) {
        t9.reset()
        _ui.update {
            it.copy(
                editingContactName = text.take(MAX_CONTACT_NAME),
                pinyinDigits = "",
                candidates = emptyList(),
                candidateIndex = 0,
                pinyinSyllables = emptyList()
            )
        }
    }

    /** 编辑页号码：只留数字与 +，最长 20 位 */
    fun onEditingNumberChange(text: String) {
        _ui.update {
            it.copy(
                editingContactNumber = text.filter { c -> c.isDigit() || c == '+' }
                    .take(MAX_DIAL_LENGTH)
            )
        }
    }

    /** 写短信收件人：同上，号码栏不收汉字 */
    fun onSmsRecipientChange(text: String) {
        val number = text.filter { c -> c.isDigit() || c == '+' || c == ' ' || c == '-' }
            .take(MAX_DIAL_LENGTH)
        _ui.update { it.copy(smsRecipient = number) }
        refreshDialMatchedName(number)
    }

    /** 写短信正文 / 记事本正文：系统键盘输入直接写当前界面的草稿 */
    fun onDraftChange(text: String) {
        t9.reset()
        _ui.update {
            if (it.screen == Screen.NOTE_EDIT) {
                it.copy(noteDraft = text, pinyinDigits = "", candidates = emptyList())
            } else {
                it.copy(messageText = text, pinyinDigits = "", candidates = emptyList())
            }
        }
    }

    private fun openContacts(fromStandby: Boolean = false) {
        val state = _ui.value
        _ui.update {
            it.copy(
                screen = Screen.CONTACTS,
                contactIndex = 0,
                contactQuery = "",
                contactsFromStandby = fromStandby,
                contactsLoading = state.permission == PermissionState.GRANTED
            )
        }
        when (state.permission) {
            PermissionState.GRANTED -> loadContacts()
            PermissionState.NOT_REQUESTED -> requestContactsPermission()
            PermissionState.DENIED -> Unit
        }
    }

    private fun requestContactsPermission() {
        _ui.update { it.copy(permissionRequestTick = it.permissionRequestTick + 1) }
    }

    fun onContactsPermissionResult(granted: Boolean) {
        if (granted) {
            _ui.update {
                it.copy(permission = PermissionState.GRANTED, permissionRequestTick = 0)
            }
            if (_ui.value.screen == Screen.CONTACTS) loadContacts()
        } else {
            _ui.update {
                it.copy(
                    permission = PermissionState.DENIED,
                    contactsLoading = false,
                    contacts = emptyList(),
                    systemContacts = emptyList(),
                    permissionRequestTick = 0
                )
            }
        }
    }

    /**
     * 读取系统联系人并与本地 Room 联系人合并。
     * v1.4.1 修（t-1）：以前这里直接 `contacts = list`（系统联系人），
     * 一打开通讯录 / 授权回来重新读，就把本地添加的联系人整批盖没了——
     * 「添加之后没有显示了」就是这条：新增后看到过，再进通讯录就消失。
     */
    private fun loadContacts() {
        _ui.update { it.copy(contactsLoading = true) }
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) { queryContacts() }
            _ui.update {
                it.copy(
                    systemContacts = list,
                    contacts = mergedContacts(it.localContacts, list),
                    contactsLoading = false,
                    contactIndex = 0
                )
            }
        }
    }

    private fun openContactDetail() {
        val state = _ui.value
        if (state.visibleContacts.getOrNull(state.contactIndex) == null) {
            showHint("暂无联系人")
        } else {
            _ui.update {
                it.copy(screen = Screen.CONTACT_DETAIL, detailIndex = it.contactIndex)
            }
        }
    }

    /** 查询放 IO 线程；结果回主线程由协程自动切回 */
    private fun queryContacts(): List<ContactEntry> {
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val sortOrder = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
        // 同一号码可能有多条（不同账号、不同号码类型），按号码去重后按姓名排序
        val deduped = LinkedHashMap<String, ContactEntry>()
        try {
            getApplication<Application>().contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val nameIndex = cursor.getColumnIndexOrThrow(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                )
                val numberIndex = cursor.getColumnIndexOrThrow(
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                )
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIndex)?.trim().orEmpty()
                    val number = cursor.getString(numberIndex)
                        ?.filter { it.isDigit() || it == '+' }
                        .orEmpty()
                    if (number.length < 3) continue
                    if (!deduped.containsKey(number)) {
                        val label = name.ifEmpty { "未命名" }
                        deduped[number] = ContactEntry(
                            name = label,
                            number = number,
                            searchDigits = ContactFilter.buildIndex(label)
                        )
                    }
                }
            }
        } catch (e: SecurityException) {
            return emptyList()
        } catch (e: Exception) {
            return emptyList()
        }
        return deduped.values.sortedBy { it.name }
    }

    /**
     * 详情页要拨的号码。
     * 与详情页显示同一来源（[UiState.selectedContact]），搜索过滤后下标才对得上。
     */
    private fun selectedContactNumber(): String? = _ui.value.selectedContact?.number

    // ---------------------------------------------------------------- 设置：声音

    private fun activateSoundRow(index: Int) {
        when (index) {
            0 -> {
                val enabled = !_ui.value.soundEnabled
                _ui.update { it.copy(soundEnabled = enabled) }
                settingsPrefs.edit().putBoolean(KEY_SOUND, enabled).apply()
                showHint(if (enabled) "按键音已开启" else "按键音已关闭")
            }
            1 -> {
                // 省电模式强制关振动，这里直接拒绝并说明原因，免得用户以为开关坏了
                if (_ui.value.powerSaving) {
                    showHint("省电模式下振动不可用")
                    return
                }
                val enabled = !_ui.value.vibrateEnabled
                _ui.update { it.copy(vibrateEnabled = enabled) }
                settingsPrefs.edit().putBoolean(KEY_VIBRATE, enabled).apply()
                showHint(if (enabled) "振动已开启" else "振动已关闭")
            }
            else -> previewRingtone()
        }
    }

    /** 左右键切铃声档位；电话与短信各自记住，互不影响 */
    private fun shiftRingtone(step: Int) {
        val state = _ui.value
        if (state.soundMenuIndex == 2) {
            val next = wrap(state.ringtoneCall + step, RINGTONE_NAMES.size)
            settingsPrefs.edit().putInt(KEY_RING_CALL, next).apply()
            _ui.update { it.copy(ringtoneCall = next) }
            showHint("电话铃声：${RINGTONE_NAMES[next]}")
        } else {
            val next = wrap(state.ringtoneSms + step, RINGTONE_NAMES.size)
            settingsPrefs.edit().putInt(KEY_RING_SMS, next).apply()
            _ui.update { it.copy(ringtoneSms = next) }
            showHint("短信铃声：${RINGTONE_NAMES[next]}")
        }
    }

    /** 试听交给界面层：ToneGenerator 由 SoundVibrate 持有，ViewModel 不碰音频资源 */
    private fun previewRingtone() {
        val state = _ui.value
        val index = if (state.soundMenuIndex == 2) state.ringtoneCall else state.ringtoneSms
        _ui.update {
            it.copy(
                ringtonePreviewTick = it.ringtonePreviewTick + 1,
                ringtonePreviewIndex = index
            )
        }
        showHint("试听：${RINGTONE_NAMES[index]}")
    }

    // ---------------------------------------------------------------- 设置：情景模式

    private fun applyProfile(index: Int) {
        val profile = SceneProfile.values().getOrNull(index) ?: return
        val maxRing = RINGTONE_NAMES.size - 1
        // 预设一次性落到 SharedPreferences，避免只改了界面状态、重启后又变回原样
        settingsPrefs.edit()
            .putString(KEY_PROFILE, profile.name)
            .putBoolean(KEY_SOUND, profile.sound)
            .putBoolean(KEY_VIBRATE, profile.vibrate)
            .apply()
        _ui.update {
            it.copy(
                profile = profile,
                profileIndex = index,
                soundEnabled = profile.sound,
                vibrateEnabled = profile.vibrate,
                ringtoneCall = if (profile.maxRing) maxRing else it.ringtoneCall,
                ringtoneSms = if (profile.maxRing) maxRing else it.ringtoneSms
            )
        }
        // 情景模式改的是「这台机器响不响」：会议、学习模式顺手把系统铃声也压成静音，
        // 其余的恢复响铃。改系统铃声要勿扰访问权限，没有权限时改不动，
        // 这时只说应用内已切换，并在提示里点出「系统静音需勿扰权限」，不装成已经静音了。
        val wantSilent = !profile.sound
        val ringerChanged = SystemToggles.setSilent(getApplication(), wantSilent)
        if (ringerChanged) _ui.update { it.copy(silentMode = wantSilent) }
        if (wantSilent && !ringerChanged) {
            // 没有勿扰权限时系统不让改铃声：说清原因，并且只在本次运行里送一次授权页。
            // 每次切模式都跳系统设置会把用户搞糊涂（他只想换个模式），
            // 但第一次必须给条路，否则手机照样响，他会以为这个功能坏了。
            if (!dndGuideShown) {
                dndGuideShown = true
                showHint("系统静音需勿扰权限，已打开设置", HINT_LONG_MS)
                SystemIntents.openNotificationPolicySettings(getApplication())
            } else {
                showHint("同步系统静音需勿扰权限", HINT_LONG_MS)
            }
            return
        }
        showHint("已切换到${profile.label}模式")
    }

    // ---------------------------------------------------------------- 设置：显示

    private fun shiftBrightness(step: Int) {
        // v1.3.3：循环换档（1→2→3→4→5→1），并且不再被省电模式锁死——
        // 省电已改为跳系统，本应用不替系统做决定
        val range = BRIGHTNESS_MAX - BRIGHTNESS_MIN + 1
        val next = BRIGHTNESS_MIN + wrap((_ui.value.brightness - BRIGHTNESS_MIN) + step, range)
        if (next == _ui.value.brightness) return
        settingsPrefs.edit().putInt(KEY_BRIGHTNESS, next).apply()
        _ui.update { it.copy(brightness = next) }
        showHint("亮度：$next 档")
    }

    private fun shiftTimeout(step: Int) {
        val next = wrap(_ui.value.timeoutIndex + step, SCREEN_TIMEOUT_LABELS.size)
        settingsPrefs.edit().putInt(KEY_TIMEOUT, next).apply()
        _ui.update { it.copy(timeoutIndex = next) }
        showHint("亮屏时间：${SCREEN_TIMEOUT_LABELS[next]}")
    }

    /**
     * 切换界面缩放档位。写盘后立刻更新状态，屏幕与键盘在同一次重组里换字号，
     * 用户按一下就能看到结果，不需要退出界面。
     */
    private fun shiftUiScale(step: Int) {
        val next = _ui.value.uiScale.shift(step)
        if (next == _ui.value.uiScale) return
        settingsPrefs.edit().putString(KEY_UI_SCALE, next.name).apply()
        _ui.update { it.copy(uiScale = next) }
        showHint("界面缩放：${next.label}")
    }

    // ---------------------------------------------------------------- 设置：网络

    /**
     * 网络页只读系统状态，没有开关能力（普通应用改不了 Wi-Fi/蓝牙）。
     * 前三行确认键等于重新读一次，后两行跳系统设置让用户自己改。
     */
    private fun activateNetworkRow(index: Int) {
        when (index) {
            3 -> toggleDirectDial()
            4 -> {
                val opened = SystemIntents.openWifiSettings(getApplication())
                showHint(if (opened) "已打开系统 Wi-Fi 设置" else "本机没有该设置页")
            }
            5 -> {
                val opened = SystemIntents.openBluetoothSettings(getApplication())
                showHint(if (opened) "已打开系统蓝牙设置" else "本机没有该设置页")
            }
            else -> {
                refreshNetwork()
                showHint("已刷新网络状态")
            }
        }
    }

    /** 直接拨号开关；开启后绿键先查 CALL_PHONE，只在真正拨号时才申请权限 */
    private fun toggleDirectDial() {
        val enabled = !_ui.value.directDial
        settingsPrefs.edit().putBoolean(KEY_DIRECT_DIAL, enabled).apply()
        _ui.update {
            it.copy(
                directDial = enabled,
                callPermission = if (hasCallPermission()) PermissionState.GRANTED else PermissionState.NOT_REQUESTED
            )
        }
        showHint(if (enabled) "直接拨号已开启" else "直接拨号已关闭")
    }

    // ---------------------------------------------------------------- 设置：电池

    /** 省电模式：不再由本应用模拟，直接打开系统的省电设置页 */
    private fun togglePowerSaving() {
        val context = getApplication<Application>()
        val opened = runCatching {
            context.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
        if (!opened) showHint("本机没有省电设置页", HINT_LONG_MS)
    }

    // ---------------------------------------------------------------- 文件管理（v1.2.0）

    /**
     * 根目录。
     *
     * 分区存储（Android 10 起）下共享存储的根目录只允许读媒体文件，
     * `listFiles()` 常常直接返回 null；这时硬撑着显示「空文件夹」比看不到更糟。
     * 所以先试共享存储，列不出来就退到应用专属外部目录——那里一定可读写，
     * 用户存的东西在文件管理器和电脑 USB 里都能看到。
     */
    private val fileRoot: File by lazy {
        val shared = Environment.getExternalStorageDirectory()
        if (shared != null && shared.canRead() && shared.listFiles() != null) {
            shared
        } else {
            getApplication<Application>().getExternalFilesDir(null)
                ?: getApplication<Application>().filesDir
        }
    }

    /** 从主菜单进文件管理：定位到根目录，光标回到第一项 */
    private fun openFileManager() {
        // 没有「所有文件访问」就只能看不能改，先带用户去打开，回来就能正常删除/新建/复制
        val writable = PermissionManager.hasAllFilesAccess(getApplication())
        _ui.update { it.copy(fileWritable = writable) }
        if (!writable) {
            showHint("开启「允许管理所有文件」后才能删除、新建、复制", HINT_LONG_MS)
            PermissionManager.openAllFilesAccessSettings(getApplication())
        }
        loadFileDir(fileRoot.absolutePath, resetCursor = true)
    }

    /**
     * 读一个目录并切过去。列举放在 IO 线程：目录里几千个文件时主线程会卡住按键。
     *
     * [resetCursor] 为 false 时保留光标位置（回前台重扫时用），越界则夹回范围内。
     * [focusName] 指定要定位到的条目名——从子目录退回上级时用它把光标停回刚才那个目录，
     * 否则「返回上一级」会回到列表第一项，用户得重新找自己在哪。
     */
    private fun loadFileDir(path: String, resetCursor: Boolean, focusName: String? = null) {
        if (path.isEmpty()) return
        viewModelScope.launch {
            val entries = withContext(Dispatchers.IO) { readDir(path) }
            _ui.update {
                val focusIndex = focusName?.let { name ->
                    entries.indexOfFirst { it.name == name }
                } ?: -1
                it.copy(
                    screen = Screen.FILE_MANAGER,
                    filePath = path,
                    fileEntries = entries,
                    fileIndex = when {
                        focusIndex >= 0 -> focusIndex
                        resetCursor -> 0
                        else -> it.fileIndex.coerceIn(0, (entries.size - 1).coerceAtLeast(0))
                    },
                    fileMenuOpen = false,
                    fileDeleteArmed = false
                )
            }
        }
    }

    /** 目录优先、同类按名字排序：文件管理器里「文件夹在前」是所有人的肌肉记忆 */
    private fun readDir(path: String): List<FileEntry> = runCatching {
        val files = File(path).listFiles() ?: return emptyList()
        files.map {
            FileEntry(
                name = it.name,
                path = it.absolutePath,
                isDir = it.isDirectory,
                sizeBytes = if (it.isDirectory) 0L else it.length(),
                modifiedMs = it.lastModified()
            )
        }.sortedWith(compareByDescending<FileEntry> { it.isDir }.thenBy { it.name.lowercase() })
    }.getOrDefault(emptyList())

    /**
     * 回上一级目录。
     * 不允许爬出 [fileRoot]：越界之后读到的只会是空目录，退到一个「看起来什么都没有」的地方
     * 会让人以为文件丢了。返回 false 表示已经在根目录，由调用方决定退回主菜单。
     */
    /**
     * 回上一级目录。返回 false 表示「已经到根了」，由调用方决定退回主菜单。
     *
     * 两个曾经的 bug：
     * 1. 原来用 `parent.absolutePath.startsWith(fileRoot)` 判断边界，在根目录时 parent 在 root 之外，
     *    返回 false —— 但右软键分支只调了本函数、没有兜底，于是「根目录按返回毫无反应」。
     * 2. 原来 resetCursor = true，退回上级光标跳到第一项，用户找不到刚才是从哪个目录出来的。
     *    现在把当前目录名传进去定位。
     */
    private fun fileParent(): Boolean {
        val path = _ui.value.filePath
        if (path.isEmpty()) return false
        // 已经在根目录（或根之外），交给调用方回主菜单
        if (path == fileRoot.absolutePath) return false
        if (!path.startsWith(fileRoot.absolutePath)) return false
        val current = File(path)
        val parent = current.parentFile ?: return false
        if (parent.absolutePath == path) return false
        loadFileDir(parent.absolutePath, resetCursor = false, focusName = current.name)
        return true
    }

    private fun moveFile(step: Int) {
        _ui.update {
            if (it.fileEntries.isEmpty()) it
            else it.copy(fileIndex = wrap(it.fileIndex + step, it.fileEntries.size))
        }
    }

    /** 左软键：展开 / 收起选项菜单；收起时顺手把删除的「上膛」状态清掉 */
    private fun toggleFileMenu() {
        _ui.update {
            if (it.fileMenuOpen) it.copy(fileMenuOpen = false, fileDeleteArmed = false)
            else it.copy(fileMenuOpen = true, fileMenuIndex = 0, fileDeleteArmed = false)
        }
    }

    private fun moveFileMenu(step: Int): Boolean {
        val state = _ui.value
        if (!state.fileMenuOpen) return false
        _ui.update {
            it.copy(fileMenuIndex = wrap(it.fileMenuIndex + step, FILE_MENU_COUNT), fileDeleteArmed = false)
        }
        return true
    }

    /** 菜单展开时确认键执行菜单项；返回 true 表示这一下被菜单吃掉了，不再打开文件 */
    private fun confirmFileMenu(): Boolean {
        val state = _ui.value
        if (!state.fileMenuOpen) return false
        when (state.fileMenuIndex) {
            0 -> deleteSelectedFile()
            1 -> createFolderHere()
            2 -> copySelectedFile()
            3 -> cutSelectedFile()
            else -> pasteIntoCurrentDir()
        }
        return true
    }

    /** 确认键：目录就进去，文件就交给系统打开 */
    private fun openSelectedFile() {
        val state = _ui.value
        val entry = state.fileEntries.getOrNull(state.fileIndex)
        if (entry == null) {
            showHint("这个文件夹是空的")
            return
        }
        if (entry.isDir) {
            loadFileDir(entry.path, resetCursor = true)
            return
        }
        // 走 FileProvider：Android 7 起直接传 file:// 会被系统拦下（FileUriExposedException）
        val app = getApplication<Application>()
        val uri = runCatching {
            FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", File(entry.path))
        }.getOrNull()
        if (uri == null) {
            showHint("打不开：系统不允许把 ${entry.name} 交给其它应用", HINT_LONG_MS)
            return
        }
        // 类型按后缀猜：猜不到用 */*，至少会列出所有能「打开」的应用
        val mime = when (entry.name.substringAfterLast('.', "").lowercase()) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp" -> "image/*"
            "mp4", "mkv", "3gp", "avi", "mov" -> "video/*"
            "mp3", "m4a", "wav", "ogg", "flac", "aac" -> "audio/*"
            "txt", "log", "md" -> "text/plain"
            "pdf" -> "application/pdf"
            "apk" -> "application/vnd.android.package-archive"
            else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val opened = runCatching { app.startActivity(intent) }.isSuccess
        if (!opened) {
            showHint("打不开：本机没有能处理 ${fileExtension(entry.name)} 的应用", HINT_LONG_MS)
        }
    }

    /**
     * 删除：第一下只「上膛」并说清删的是什么，第二下才真删。
     * 删除目录会连内容一起删，这一步必须让用户明确知道自己删的是整个文件夹。
     */
    private fun deleteSelectedFile() {
        val state = _ui.value
        val entry = state.fileEntries.getOrNull(state.fileIndex)
        if (entry == null) {
            _ui.update { it.copy(fileMenuOpen = false) }
            showHint("没有选中的文件")
            return
        }
        if (!state.fileDeleteArmed) {
            _ui.update { it.copy(fileDeleteArmed = true) }
            showHint(
                if (entry.isDir) "再按一次删除文件夹「${entry.name}」及其中全部内容"
                else "再按一次删除「${entry.name}」",
                HINT_LONG_MS
            )
            return
        }
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                val target = File(entry.path)
                if (target.isDirectory) target.deleteRecursively() else target.delete()
            }
            _ui.update { it.copy(fileMenuOpen = false, fileDeleteArmed = false) }
            if (deleted) {
                showHint("已删除 ${entry.name}")
                loadFileDir(_ui.value.filePath, resetCursor = false)
            } else {
                // 分区存储下共享目录里的文件常常是「看得见、删不掉」，如实说清而不是假装删了
                showHint("删除失败：系统不允许改动这个位置", HINT_LONG_MS)
            }
        }
    }

    /** 新建文件夹：重名时自动加序号，不会出现「建了却看不见」 */
    private fun createFolderHere() {
        val dir = File(_ui.value.filePath)
        viewModelScope.launch {
            val created = withContext(Dispatchers.IO) {
                var index = 0
                var target = File(dir, "新建文件夹")
                while (target.exists() && index < 99) {
                    index++
                    target = File(dir, "新建文件夹($index)")
                }
                target.mkdirs()
            }
            _ui.update { it.copy(fileMenuOpen = false) }
            if (created) {
                showHint("已新建文件夹")
                loadFileDir(dir.absolutePath, resetCursor = false)
            } else {
                showHint("新建失败：系统不允许在这个位置写入", HINT_LONG_MS)
            }
        }
    }

    /** 复制：只记住路径，等用户切到目标目录再粘贴，中间不占内存也不复制内容 */
    private fun copySelectedFile() {
        val entry = _ui.value.fileEntries.getOrNull(_ui.value.fileIndex)
        if (entry == null) {
            _ui.update { it.copy(fileMenuOpen = false) }
            showHint("没有选中的文件")
            return
        }
        _ui.update {
            it.copy(
                fileCopiedPath = entry.path,
                fileClipMode = FILE_CLIP_COPY,
                fileMenuOpen = false
            )
        }
        showHint("已复制「${entry.name}」，到目标目录选「粘贴」")
    }

    /**
     * 剪切：记下源路径并标记为「搬移」，到目标目录选「粘贴」时走 renameTo，
     * 成功后源文件就不在了。与复制共用同一个剪贴板槽位，二者互斥。
     */
    private fun cutSelectedFile() {
        val entry = _ui.value.fileEntries.getOrNull(_ui.value.fileIndex)
        if (entry == null) {
            _ui.update { it.copy(fileMenuOpen = false) }
            showHint("没有选中的文件")
            return
        }
        _ui.update {
            it.copy(
                fileCopiedPath = entry.path,
                fileClipMode = FILE_CLIP_CUT,
                fileMenuOpen = false
            )
        }
        showHint("已剪切「${entry.name}」，到目标目录选「粘贴」")
    }

    /** 粘贴：重名时加「(副本)」，不覆盖已有文件 */
    private fun pasteIntoCurrentDir() {
        val state = _ui.value
        val source = state.fileCopiedPath
        val cut = state.fileClipMode == FILE_CLIP_CUT
        if (source.isEmpty()) {
            _ui.update { it.copy(fileMenuOpen = false) }
            showHint("剪贴板是空的，先「复制」或「剪切」一个文件")
            return
        }
        val dir = File(state.filePath)
        viewModelScope.launch {
            val target = withContext(Dispatchers.IO) {
                val src = File(source)
                if (!src.exists()) return@withContext null
                // 同一个目录里粘贴没有意义，原样返回让上层说一句「已经在这里了」
                if (src.parentFile?.absolutePath == dir.absolutePath) return@withContext src
                var index = 0
                var dst = File(dir, src.name)
                while (dst.exists() && index < 99) {
                    index++
                    val suffix = if (index == 1) "(副本)" else "(副本$index)"
                    dst = File(dir, src.name + suffix)
                }
                if (cut) {
                    if (moveTo(src, dst)) dst else null
                } else {
                    runCatching {
                        if (src.isDirectory) src.copyRecursively(dst, overwrite = false)
                        else src.copyTo(dst)
                    }.getOrNull()?.let { dst }
                }
            }
            _ui.update { it.copy(fileMenuOpen = false) }
            if (target == null) {
                // 没搬成，剪贴板留着，换个目录还能再试一次
                showHint(
                    if (cut) "剪切失败：没有权限搬动这个位置" else "粘贴失败：系统不允许写入这个位置",
                    HINT_LONG_MS
                )
            } else if (target.path == source) {
                // 同一个目录里粘贴：什么都不用做，也别把剪贴板清掉
                showHint("「${target.name}」已经在这个目录里了")
            } else {
                // 粘贴成了才清剪贴板：剪切再粘第二次本来也没有源了，复制留着容易误粘两遍
                _ui.update { it.copy(fileCopiedPath = "", fileClipMode = FILE_CLIP_COPY) }
                showHint(if (cut) "已移动${target.name}" else "已粘贴${target.name}")
                loadFileDir(dir.absolutePath, resetCursor = false)
            }
        }
    }

    /**
     * 搬动文件/目录：先试 renameTo（同分区是原子操作，瞬间完成、不占双份空间）。
     * 跨分区（比如内部存储搬到 SD 卡）rename 一定失败，退回「复制一份 + 删掉源」，
     * 中途失败就把半截目标清掉，不留垃圾。
     */
    private fun moveTo(src: File, dst: File): Boolean {
        if (src.renameTo(dst)) return true
        val copied = runCatching {
            if (src.isDirectory) src.copyRecursively(dst, overwrite = false) else src.copyTo(dst)
        }.isSuccess
        if (!copied) {
            runCatching { dst.deleteRecursively() }
            return false
        }
        runCatching { src.deleteRecursively() }
        return true
    }

    /** 文件后缀，只用于「打不开」时的那一句提示 */
    private fun fileExtension(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot in 0 until name.length - 1) name.substring(dot + 1) else "这类文件"
    }

    // ---------------------------------------------------------------- 存储

    private fun activateStorageRow(index: Int) {
        when (index) {
            5 -> clearCallLogs()
            6 -> clearMediaCache()
            // 前五行只用于查看，确认键不执行动作
            else -> Unit
        }
    }

    /** 真实删除 cacheDir 里的内容，然后把容量重新读一遍 */
    private fun clearMediaCache() {
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) {
                SystemIntents.clearCache(getApplication())
            }
            refreshStorage()
            showHint(
                if (freed > 0L) "已清理缓存 ${formatBytes(freed)}" else "缓存已经是空的"
            )
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576f)
        bytes >= 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024f)
        else -> "$bytes B"
    }

    private fun clearCallLogs() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repository.clear() }
            _ui.update { it.copy(callLogs = emptyList(), callLogIndex = 0) }
            showHint("已清空通话记录")
        }
    }

    // ---------------------------------------------------------------- 拨号

    /** 当前界面可直接拨出的号码；绿键与拨号逻辑共用同一判断 */
    private fun currentDialNumber(): String {
        val state = _ui.value
        return when (state.screen) {
            Screen.DIAL -> state.dialNumber
            Screen.CONTACT_DETAIL -> selectedContactNumber().orEmpty()
            Screen.CALL_LOG -> state.callLogs.getOrNull(state.callLogIndex)?.number.orEmpty()
            else -> ""
        }.trim()
    }

    /**
     * 绿色拨号键（全局）：当前界面有号码就直接拨出，没有就进拨号盘等待输入。
     * 屏幕软键与物理 KEYCODE_CALL 都走这里，行为始终一致。
     */
    fun onGreenKey() {
        // 待机确认条：绿键把这个常用联系人拨出去
        val quick = _ui.value.quickConfirmContact
        if (_ui.value.screen == Screen.STANDBY && quick != null) {
            _ui.update {
                it.copy(
                    quickConfirmSlot = 0,
                    screen = Screen.DIAL,
                    dialNumber = quick.number,
                    dialMatchedName = quick.name
                )
            }
            onDial()
            return
        }
        if (currentDialNumber().isNotEmpty()) {
            onDial()
            return
        }
        t9.reset()
        clearPinyin()
        _ui.update { it.copy(screen = Screen.DIAL, dialNumber = "") }
    }

    /**
     * 输入类界面：这些界面里「右软键=退格、红键=退出输入状态」。
     * 搜索框也算输入界面——它有正在输入的查询串，红键退出的应当是输入状态而不是整个列表。
     */
    private fun isTextEntryScreen(screen: Screen): Boolean = when (screen) {
        Screen.CONTACT_EDIT, Screen.MESSAGE_COMPOSER, Screen.NOTE_EDIT,
        Screen.CONTACTS, Screen.APP_LIST, Screen.MUSIC_LIST,
        // v1.4.0：搜索页也在输入文字——红键先落字再退回主菜单，不直接回待机
        Screen.SEARCH -> true
        else -> false
    }

    /**
     * 「工具」下面一层的页面。这些页面按红键应该退回工具菜单（不是回主页），
     * 与右软键、系统返回键的退出一致。记事本编辑页不在这里：它还要再上一级回到记事本列表，
     * 走的是 [isTextEntryScreen] 那条「先落字、再退一级」的路。
     */
    private fun isToolSubScreen(screen: Screen): Boolean = when (screen) {
        Screen.CALCULATOR, Screen.NOTE_LIST, Screen.STOPWATCH,
        Screen.WORLD_CLOCK, Screen.UNIT_CONVERTER, Screen.CALENDAR -> true
        else -> false
    }

    /**
     * 红键退出输入状态前，先把还没选字的拼音落进文本。
     * 不这么做的话，用户打了一半拼音就按红键退出，回到上一级再进来，那个字就凭空消失了。
     */
    private fun commitPendingInput() {
        val state = _ui.value
        if (state.pinyinDigits.isEmpty()) return
        if (state.candidates.isEmpty()) {
            clearPinyin()
            return
        }
        when (state.screen) {
            Screen.CONTACT_EDIT -> if (state.editingContactField == 0) commitToContactName()
            Screen.MESSAGE_COMPOSER, Screen.NOTE_EDIT -> commitCandidate()
            else -> clearPinyin()
        }
    }

    /**
     * 红色挂断键短按（回归 v1.1.0 语义，三档）：
     * - 主页：打开系统最近任务（后台），需要无障碍服务；没开启就给一句提示，不假装成功；
     * - 输入界面：退出输入状态，返回上一级，**已输入的内容一个字都不删**；
     * - 其它界面：直接回主页。
     * 右软键与红键因此各管一件事：删字归右软键，退出归红键。
     */
    fun onRedKey() {
        val state = _ui.value

        if (state.screen == Screen.STANDBY) {
            // 待机上有常用联系人确认条时，红键的含义是「取消」——确认条自己写着「红键取消」，
            // 不能再先走锁屏分支，否则用户按红键想取消，却弹出「开启无障碍可锁屏」的提示
            if (state.quickConfirmSlot != 0) {
                _ui.update { it.copy(quickConfirmSlot = 0) }
                return
            }
            // v1.3.0：主页红键从「打开后台」改为「锁屏」——老人的使用习惯是先按红键合上机器
            if (SageAccessibilityService.lockScreen()) return
            showHint("在「设置-无障碍服务」开启后，主页红键可锁屏", HINT_LONG_MS)
            return
        }

        // 选项菜单展开时，红键先收起菜单，这一次不算退出
        if (state.screen == Screen.CONTACTS && state.contactMenuOpen) {
            _ui.update { it.copy(contactMenuOpen = false) }
            return
        }
        if (state.screen == Screen.FILE_MANAGER && state.fileMenuOpen) {
            _ui.update { it.copy(fileMenuOpen = false, fileDeleteArmed = false) }
            return
        }
        // 引擎选择页：红键 / 系统返回退回搜索页
        if (state.screen == Screen.SEARCH_ENGINES) {
            back()
            return
        }

        if (isTextEntryScreen(state.screen)) {
            // 先把拼音缓冲落进正文再退，已输入的字一个都不丢
            commitPendingInput()
            back()
            return
        }

        // 设置子页（v1.3.3）：红键退一级。以前这里没处理，会掉到 else 的 goHome() 直接回待机，
        // 用户紧接着再按红键就锁屏了——「在常用联系人界面点红键直接锁屏」就是这么来的
        if (state.screen == Screen.SETTINGS_SOUND || state.screen == Screen.SETTINGS_PROFILE ||
            state.screen == Screen.SETTINGS_DISPLAY || state.screen == Screen.SETTINGS_NETWORK ||
            state.screen == Screen.SETTINGS_BATTERY || state.screen == Screen.SETTINGS_TTS ||
            state.screen == Screen.SETTINGS_ACCESSIBILITY || state.screen == Screen.SETTINGS_CHANGELOG ||
            state.screen == Screen.SETTINGS_BACKUP || state.screen == Screen.SETTINGS_WX_CALL ||
            state.screen == Screen.SETTINGS_QUICK || state.screen == Screen.SETTINGS_QUICK_PICK
        ) {
            back()
            return
        }

        // 工具类的子页面（计算器、记事本、秒表、世界时钟、单位换算、闹钟、日历）：
        // 红键退回工具菜单，而不是一路跳回主页 —— 按一下退一步，跟右软键走同一条路径，
        // 两个键不会给出两种结果。日历用 back() 还能自动区分入口：从待机左键进来的回待机。
        if (isToolSubScreen(state.screen)) {
            back()
            return
        }

        goHome()
    }

    /** 回主页（待机）：清掉输入缓冲，避免下次进来还残留半串数字 */
    private fun goHome() {
        t9.reset()
        clearPinyin()
        _ui.update { it.copy(screen = Screen.STANDBY, dialNumber = "") }
    }

    fun onDial() {
        val state = _ui.value
        val number = currentDialNumber()
        if (number.isEmpty()) {
            showHint("请先输入号码")
            return
        }
        if (!state.directDial) {
            executeDial(number, directCall = false)
            return
        }
        if (hasCallPermission()) {
            _ui.update { it.copy(callPermission = PermissionState.GRANTED) }
            executeDial(number, directCall = true)
            return
        }
        // 未授权：记下号码，等 Activity 的权限结果回来再决定直拨还是回退
        pendingCallNumber = number
        _ui.update {
            it.copy(
                callPermission = PermissionState.NOT_REQUESTED,
                callPermissionTick = it.callPermissionTick + 1
            )
        }
    }

    fun onCallPermissionResult(granted: Boolean) {
        val number = pendingCallNumber
        pendingCallNumber = null
        _ui.update {
            it.copy(
                callPermission = if (granted) PermissionState.GRANTED else PermissionState.DENIED,
                callPermissionTick = 0
            )
        }
        if (number != null) executeDial(number, directCall = granted)
    }

    private fun executeDial(number: String, directCall: Boolean) {
        val result = SystemIntents.placeCall(getApplication(), number, directCall)
        if (!result.launched) {
            // 精简 ROM 上可能一个拨号应用都没有，说清楚原因比干说「无法拨号」有用
            showHint("本机没有可用的拨号应用", HINT_LONG_MS)
            return
        }
        showHint(if (result.fellBackToDialer) "未授权，已打开拨号盘" else "已发起拨号")
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                repository.add(CallRecord(number, System.currentTimeMillis(), CALL_TYPE_DIALED))
            }
            _ui.update { it.copy(callLogs = updated, callLogIndex = 0) }
        }
    }

    private fun hasCallPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

    // ---------------------------------------------------------------- 宿主回调

    /** 从系统设置页返回时权限可能已变更，回到前台再核对一次 */
    fun onHostResume() {
        // 每次回到前台都重读一次常用联系人：号码可能在系统通讯录里被改过
        syncAndReloadDesktop()
        _ui.update {
            it.copy(
                quickContacts = com.sage.keyphone.util.QuickContacts.load(getApplication())
            )
        }
        val contactsGranted = ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        val state = _ui.value
        if (contactsGranted && state.permission != PermissionState.GRANTED) {
            _ui.update { it.copy(permission = PermissionState.GRANTED) }
            if (state.screen == Screen.CONTACTS) loadContacts()
        }
        if (hasCallPermission() && state.callPermission != PermissionState.GRANTED) {
            _ui.update { it.copy(callPermission = PermissionState.GRANTED) }
        }
        // 用户可能刚从系统设置里开关了 Wi-Fi/蓝牙，回来时按当前界面刷新一次
        // 状态栏也一起刷：从系统面板回来时电量、信号、静音状态都可能已经变了
        refreshStatusBar()
        // 无障碍授权同样是在系统设置里改的，回到前台必须重读，否则设置页永远显示「未开启」
        refreshAccessibilityState()
        // v1.4.1：从电池优化系统页回来、或校准状态变化后，快速通话设置页要跟着刷新
        refreshWxCallState()
        when (state.screen) {
            Screen.SETTINGS_NETWORK -> refreshNetwork()
            Screen.STORAGE -> refreshStorage()
            Screen.SETTINGS_BATTERY -> refreshBattery()
            // 从飞行模式 / Wi-Fi / 蓝牙面板回来，九个开关都得按新状态重画
            Screen.CONTROL_CENTER -> refreshControlStates()
            // 停在文件管理时重扫当前目录：别的应用可能刚往这个目录里放了文件，
            // 顺带重查「所有文件访问」——用户刚从系统设置授权回来，界面要立刻从只读变成可写
            Screen.FILE_MANAGER -> {
                _ui.update {
                    it.copy(fileWritable = PermissionManager.hasAllFilesAccess(getApplication()))
                }
                loadFileDir(_ui.value.filePath, resetCursor = false)
            }
            else -> Unit
        }
        // 通知使用权也是同样的道理：用户从授权页返回后，界面要立刻从「需开启」切到列表
        val notifAccess = SystemToggles.isNotificationAccessEnabled(getApplication())
        if (notifAccess != state.notifEnabled) {
            _ui.update { it.copy(notifEnabled = notifAccess) }
        }
        // 授权被收回时把内存里的通知一起清掉：既避免待机行还写着「有 N 条通知」，
        // 也不让已读不到的通知内容继续留在进程里
        if (!notifAccess && state.notifications.isNotEmpty()) {
            NotificationStore.clear()
        }
    }

    private fun showHint(text: String, durationMs: Long = HINT_MS) {
        hintJob?.cancel()
        _ui.update { it.copy(hint = text) }
        hintJob = viewModelScope.launch {
            delay(durationMs)
            _ui.update { it.copy(hint = null) }
        }
    }

    // ---------------------------------------------------------------- 语音播报（TTS）

    /**
     * 全局唯一的播报入口。
     * 开关关着、引擎没就绪时 [TTSManager.speak] 自己会丢弃，这里不做二次判断，
     * 免得「开关判断」散落到十几个调用点、漏掉一处就变成关不掉。
     */
    private fun speak(text: String) = TTSManager.speak(text)

    /**
     * 整点报时：每 20 秒看一次墙钟，跨过整点且应用在前台时念一句「现在时间 X 点整」。
     *
     * 不用 AlarmManager：那是给「应用已经退出也要响」的场景准备的，需要精确闹钟权限，
     * 而这里明确定义为「App 在前台时」，一个便宜的轮询足够，也不会在半夜把老人吵醒。
     */
    private fun startHourlyChime() {
        viewModelScope.launch {
            while (true) {
                delay(HOUR_CHIME_STEP_MS)
                if (!_ui.value.ttsEnabled || !foreground) continue
                val now = Calendar.getInstance()
                val hour = now.get(Calendar.HOUR_OF_DAY)
                if (lastChimeHour == -1) {
                    // 刚启动：只记下当前小时，不补报已经过去的那个整点
                    lastChimeHour = hour
                    continue
                }
                if (hour == lastChimeHour) continue
                // 整点后 5 分钟内才出声：进程刚被系统放回来时不要补一句半小时前的时间
                if (now.get(Calendar.MINUTE) < 5) {
                    lastChimeHour = hour
                    speak("现在时间 $hour 点整")
                }
            }
        }
    }

    /** 设置里的语音播报开关：落盘 + 立刻初始化/释放引擎，并在设置页给一句反馈 */
    private fun toggleTts() {
        val next = !_ui.value.ttsEnabled
        PermissionManager.setTtsEnabled(getApplication(), next)
        TTSManager.setEnabled(getApplication(), next)
        _ui.update { it.copy(ttsEnabled = next) }
        if (next) {
            speak("语音播报已开启")
            showHint(
                when (TTSManager.state) {
                    TTSManager.State.UNAVAILABLE -> "本机没有可用的语音引擎"
                    else -> "语音播报已开启"
                },
                HINT_LONG_MS
            )
        } else {
            showHint("语音播报已关闭")
        }
    }

    private fun moveTts(step: Int) {
        _ui.update { it.copy(ttsIndex = wrap(it.ttsIndex + step, TTS_ROW_COUNT)) }
    }

    /**
     * 退出应用时把手电筒关掉。
     * 闪光灯是硬件状态，不随界面消失，忘了关会一直亮着耗电。
     */
    override fun onCleared() {
        if (_ui.value.torchOn) {
            SystemToggles.setTorch(getApplication(), false)
        }
        // 音乐故意不释放：界面退出后还要继续放，这是「后台播放」的定义；
        // 真要停由通知栏或控制中心来停，或系统回收服务时自动收尾
        // 录音机则必须交还：麦克风被占着，别的应用和来电都用不了
        audioRecorder?.cancel()
        releaseRecordingPlayer()
        super.onCleared()
    }

    // ================================================================ 第二批：通讯录 / 短信 / 应用 / 通知

    // ---------------------------------------------------------------- 本地联系人（Room）

    /** 把本地联系人与系统联系人合并：本地在前、系统在后，各自带上 T9 索引 */
    private fun mergedContacts(locals: List<com.sage.keyphone.data.LocalContact>, system: List<ContactEntry>): List<ContactEntry> {
        val localEntries = locals.map {
            ContactEntry(
                name = it.name,
                number = it.number,
                searchDigits = ContactFilter.buildIndex(it.name)
            )
        }
        return localEntries + system
    }

    /**
     * 重新加载本地 + 系统两份联系人并合并。
     * 本地直接查 Room（不依赖 Flow 什么时候推到，避免保存后那一瞬还是旧表）；
     * [select] 非空时把光标停到这个人身上，让刚保存的联系人立刻出现在屏幕里。
     */
    private fun reloadMergedContacts(select: ContactEntry? = null) {
        viewModelScope.launch {
            val locals = withContext(Dispatchers.IO) { localContacts.all() }
            val system = withContext(Dispatchers.IO) { queryContacts() }
            val merged = mergedContacts(locals, system)
            val target = select?.let { s ->
                merged.indexOfFirst { it.name == s.name && it.number == s.number }
            } ?: -1
            _ui.update {
                it.copy(
                    localContacts = locals,
                    systemContacts = system,
                    contacts = merged,
                    contactsLoading = false,
                    contactIndex = if (target >= 0) target else it.contactIndex.coerceIn(0, (merged.size - 1).coerceAtLeast(0))
                )
            }
        }
    }

    private val contactMenuLabels = listOf("添加联系人", "编辑联系人", "删除联系人")

    fun toggleContactMenu() {
        val state = _ui.value
        if (state.screen != Screen.CONTACTS) return
        if (state.permission == PermissionState.DENIED) {
            SystemIntents.openAppSettings(getApplication())
            return
        }
        _ui.update { it.copy(contactMenuOpen = !it.contactMenuOpen, contactMenuIndex = 0) }
    }

    /** 菜单打开时，上下键在选项间移动 */
    private fun moveContactMenu(step: Int): Boolean {
        if (!_ui.value.contactMenuOpen || _ui.value.screen != Screen.CONTACTS) return false
        _ui.update { it.copy(contactMenuIndex = wrap(it.contactMenuIndex + step, contactMenuLabels.size)) }
        return true
    }

    /** 选项菜单里的确认：执行添加/编辑/删除 */
    private fun confirmContactMenu(): Boolean {
        if (!_ui.value.contactMenuOpen || _ui.value.screen != Screen.CONTACTS) return false
        val index = _ui.value.contactMenuIndex
        _ui.update { it.copy(contactMenuOpen = false) }
        when (index) {
            0 -> startAddContact()
            1 -> startEditContact()
            2 -> deleteSelectedContact()
        }
        return true
    }

    private fun startAddContact() {
        t9.reset()
        clearPinyin()
        _ui.update {
            it.copy(
                screen = Screen.CONTACT_EDIT,
                editingContactId = 0L,
                editingContactName = "",
                editingContactNumber = "",
                editingContactField = 0
            )
        }
    }

    private fun startEditContact() {
        val state = _ui.value
        val contact = state.visibleContacts.getOrNull(state.contactIndex)
        if (contact == null) {
            showHint("没有选中的联系人")
            return
        }
        // 只有本地联系人能编辑；系统联系人只读
        val local = state.localContacts.firstOrNull {
            it.number == contact.number && it.name == contact.name
        }
        if (local == null) {
            showHint("系统联系人不可编辑", HINT_LONG_MS)
            return
        }
        t9.reset()
        clearPinyin()
        _ui.update {
            it.copy(
                screen = Screen.CONTACT_EDIT,
                editingContactId = local.id,
                editingContactName = local.name,
                editingContactNumber = local.number,
                editingContactField = 0
            )
        }
    }

    private fun deleteSelectedContact() {
        val state = _ui.value
        val contact = state.visibleContacts.getOrNull(state.contactIndex)
        if (contact == null) {
            showHint("没有选中的联系人")
            return
        }
        val local = state.localContacts.firstOrNull {
            it.number == contact.number && it.name == contact.name
        }
        if (local == null) {
            showHint("系统联系人不可删除", HINT_LONG_MS)
            return
        }
        // 删除是不可逆的，第一次先要一次确认，4 秒内不再按就自动取消
        if (!contactDeleteArmed) {
            contactDeleteArmed = true
            showHint("再按一次删除 ${local.name}", DELETE_ARM_MS)
            deleteArmJob?.cancel()
            deleteArmJob = viewModelScope.launch {
                delay(DELETE_ARM_MS)
                contactDeleteArmed = false
            }
            return
        }
        contactDeleteArmed = false
        deleteArmJob?.cancel()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { localContacts.delete(local) }
            showHint("已删除联系人")
            reloadMergedContacts()
        }
    }

    /** 保存编辑中的联系人（新增或更新） */
    private fun saveEditingContact() {
        val state = _ui.value
        val name = state.editingContactName.trim()
        val number = state.editingContactNumber.trim()
        if (name.isEmpty()) {
            // 校验不过就顺手把光标挪到缺的那一栏，不然用户还得自己按 OK 找
            _ui.update { it.copy(editingContactField = 0) }
            showHint("姓名为空，请输入姓名", HINT_LONG_MS)
            return
        }
        if (number.isEmpty()) {
            _ui.update { it.copy(editingContactField = 1) }
            showHint("号码为空，请输入号码", HINT_LONG_MS)
            return
        }
        // 还有没选完的拼音就先落进姓名，别存成一个半截的字；落完要重新读一次
        if (_ui.value.pinyinDigits.isNotEmpty() && _ui.value.candidates.isNotEmpty()) {
            commitToContactName()
        }
        val finalName = _ui.value.editingContactName.trim()
        val finalNumber = _ui.value.editingContactNumber.trim()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                if (state.editingContactId == 0L) {
                    localContacts.add(finalName, finalNumber)
                } else {
                    localContacts.update(
                        com.sage.keyphone.data.LocalContact(
                            id = state.editingContactId,
                            name = finalName,
                            number = finalNumber
                        )
                    )
                }
            }
            showHint("已保存")
            // 清掉搜索条件，免得之前残留的查询把刚保存的人滤掉；光标定位到刚保存的联系人
            _ui.update { it.copy(screen = Screen.CONTACTS, contactQuery = "") }
            reloadMergedContacts(
                select = ContactEntry(
                    name = finalName,
                    number = finalNumber,
                    searchDigits = ContactFilter.buildIndex(finalName)
                )
            )
        }
    }

    /** 联系人编辑页：上下键 / OK 键切换姓名、号码字段 */
    private fun shiftContactEditField() {
        _ui.update { it.copy(editingContactField = if (it.editingContactField == 0) 1 else 0) }
    }

    /** 编辑页右软键「删除」：先退拼音缓冲，再按当前字段退一格 */
    private fun backspaceContactEdit() {
        val state = _ui.value
        if (state.pinyinDigits.isNotEmpty()) {
            _ui.update { it.copy(pinyinDigits = it.pinyinDigits.dropLast(1), candidateIndex = 0) }
            refreshCandidates()
            return
        }
        _ui.update {
            if (it.editingContactField == 1) {
                it.copy(editingContactNumber = it.editingContactNumber.dropLast(1))
            } else {
                it.copy(editingContactName = it.editingContactName.dropLast(1))
            }
        }
    }

    /**
     * 联系人编辑页输入：
     * 号码栏只收数字；姓名栏走拼音缓冲（2–9 攒音、1 选字、0 空格）。
     * 姓名固定用拼音，不做字母多击——两套输入混在一个字段里只会让人更糊涂。
     */
    private fun typeContactEdit(key: Char) {
        val state = _ui.value
        if (state.editingContactField == 1) {
            if (key.isDigit() && state.editingContactNumber.length < MAX_DIAL_LENGTH) {
                _ui.update { it.copy(editingContactNumber = it.editingContactNumber + key) }
            }
            return
        }
        when {
            key == '1' -> commitToContactName()
            key == '0' -> _ui.update { it.copy(editingContactName = it.editingContactName + " ") }
            key in '2'..'9' -> {
                if (state.pinyinDigits.length < T9Pinyin.MAX_DIGITS) {
                    _ui.update { it.copy(pinyinDigits = it.pinyinDigits + key) }
                    refreshCandidates()
                }
            }
            key == '*' -> showHint("姓名按拼音输入，1 选字")
        }
    }

    private fun commitToContactName() {
        val state = _ui.value
        val candidate = state.candidates.getOrNull(state.candidateIndex)
        if (candidate == null) {
            if (state.pinyinDigits.isNotEmpty()) showHint("没有候选字，按删除键改拼音")
            return
        }
        _ui.update {
            it.copy(
                editingContactName = it.editingContactName + candidate,
                pinyinDigits = "",
                candidates = emptyList(),
                candidateIndex = 0,
                pinyinSyllables = emptyList()
            )
        }
    }

    /** 详情页左软键：带号码进入写短信 */
    private fun composeSmsToContact() {
        val state = _ui.value
        val contact = state.selectedContact
        if (contact == null) {
            showHint("没有选中的联系人")
            return
        }
        openComposerWithRecipient(contact.number)
    }

    private fun openComposerWithRecipient(recipient: String) {
        t9.reset()
        clearPinyin()
        _ui.update {
            it.copy(
                screen = Screen.MESSAGE_COMPOSER,
                messageText = "",
                smsRecipient = recipient,
                smsRecipientFocused = recipient.isEmpty(),
                pinyinMode = true,
                upperCase = false,
                dialMatchedName = ""
            )
        }
        // 预填的号码也反查一次姓名，写短信页顶部就能看到「联系人：张三」
        if (recipient.isNotEmpty()) refreshDialMatchedName(recipient)
    }

    // ---------------------------------------------------------------- 号码实时反查姓名

    /**
     * 输入号码变化时反查姓名。
     *
     * 只在内存里匹配 [UiState.contacts]（系统联系人在进界面时一次性读出、本地联系人由 Room Flow 推送），
     * 绝不在这里查库或查 ContactsContract —— 每按一个数字就发两次查询，输入 11 位会把主线程拖死。
     * 查不到就保持空，不让用户感到卡顿。
     */
    private fun refreshDialMatchedName(number: String) {
        val digits = number.filter { it.isDigit() }
        if (digits.length < 3) {
            if (_ui.value.dialMatchedName.isNotEmpty()) _ui.update { it.copy(dialMatchedName = "") }
            return
        }
        val hit = _ui.value.contacts.firstOrNull { contact ->
            val n = contact.number.filter { it.isDigit() }
            n.isNotEmpty() && (n.endsWith(digits) || digits.endsWith(n) || n.contains(digits))
        }
        val name = hit?.name.orEmpty()
        if (name != _ui.value.dialMatchedName) _ui.update { it.copy(dialMatchedName = name) }
    }

    /**
     * 拨号盘/写短信页可能在没进过通讯录时就用，这里把系统联系人补一次（只在首次、后台、一次）。
     * 之后所有反查都走内存，数据库变动只更新本地那部分（Room Flow 已负责）。
     */
    private var contactsPrefetched = false
    private fun prefetchContactsIfNeeded() {
        if (contactsPrefetched || _ui.value.contacts.isNotEmpty()) return
        contactsPrefetched = true
        viewModelScope.launch {
            val system = withContext(Dispatchers.IO) { queryContacts() }
            _ui.update { state ->
                // 本地那份以 Room 的 localContacts 为准，系统部分单独存下来
                state.copy(
                    systemContacts = system,
                    contacts = mergedContacts(state.localContacts, system)
                )
            }
        }
    }

    // ---------------------------------------------------------------- 我的应用（PackageManager）

    /**
     * 扫描已安装的第三方应用（带 launcher 入口的）。
     * 「我的应用」和「桌面挑内容」共用：桌面挑内容页第一次打开时 appList 还是空表，
     * 不先扫一遍就只剩微信两项可选。
     */
    private suspend fun scanInstalledApps(): List<AppInfo> = withContext(Dispatchers.IO) {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val context = getApplication<Application>()
        val pm = context.packageManager
        val self = context.packageName
        // 修（v1.4.0）：原来 getInstalledApplications(GET_META_DATA) 全量拉一遍，再对每个包
        // 调 getLaunchIntentForPackage（一次 Binder 往返）+ 读 label。应用多时逐包 IPC 是主要瓶颈。
        // 现在只做一次 queryIntentActivities(MAIN/LAUNCHER)：AndroidManifest 的 <queries> 已声明
        // MAIN/LAUNCHER，包可见性不受限；返回的 ActivityInfo 自带 applicationInfo 与 label，
        // 整个扫描只剩一次跨进程调用。
        val launcherIntent = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(launcherIntent, 0) }.getOrDefault(emptyList())
        val seen = HashSet<String>(resolved.size)
        val result = ArrayList<AppInfo>(resolved.size)
        for (ri in resolved) {
            val ai = ri.activityInfo ?: continue
            val pkg = ai.packageName
            if (pkg == self || !seen.add(pkg)) continue
            val appInfo = ai.applicationInfo ?: continue
            // 与原过滤条件一致：只要第三方应用（系统预装、系统应用更新包都不算）
            if (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0) continue
            if (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0) continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
            result += AppInfo(label, pkg, buildAppSearchIndex(label, pkg))
        }
        result.sortBy { it.label }
        android.util.Log.d(
            "SagePerf",
            "scanInstalledApps: ${result.size} apps in ${android.os.SystemClock.elapsedRealtime() - startedAt}ms"
        )
        result
    }


    /** 上次扫描完成的单调时刻；用来判断内存里的应用表是否还新鲜（v1.4.0） */
    private var appScanAt = 0L

    /** 正在跑的扫描任务：初始化预热与进入「我的应用」撞在一起时只扫一遍 */
    private var appScanJob: Job? = null

    /**
     * 后台扫描已安装应用并回填状态（启动预热 / 进「我的应用」共用）。
     * 同一时刻只允许一个任务在跑：以前初始化预热和用户点进「我的应用」并发时会各扫一遍。
     */
    private fun ensureAppList() {
        if (appScanJob?.isActive == true) return
        appScanJob = viewModelScope.launch {
            val apps = scanInstalledApps()
            appScanAt = android.os.SystemClock.elapsedRealtime()
            // 置顶表里可能有已经卸掉的应用，用本次扫描结果过滤并回写，
            // 避免常用区留一个点不开的空位
            val installed = apps.mapTo(HashSet()) { it.packageName }
            // 首次运行会预置 4 个常用应用（只播种已安装的），之后只做卸载清理
            val cleaned = PinnedApps.seedDefaults(getApplication(), installed)
            _ui.update {
                it.copy(
                    appList = apps,
                    appListLoading = false,
                    pinnedPackages = cleaned,
                    pinIndex = it.pinIndex.coerceIn(0, (cleaned.size - 1).coerceAtLeast(0)),
                    appIndex = if (it.appQuery.isEmpty()) {
                        it.appIndex.coerceIn(0, (apps.size - 1).coerceAtLeast(0))
                    } else {
                        it.appIndex
                    }
                )
            }
        }
    }

    private fun loadInstalledApps() {
        val pinned = PinnedApps.load(getApplication())
        val hasCache = _ui.value.appList.isNotEmpty()
        _ui.update {
            it.copy(
                // v1.4.0：有缓存就直接展示列表，不再每次进界面都先闪「读取中」；
                // 没有缓存（首次/刚清理过）才显示加载态
                appListLoading = !hasCache,
                screen = Screen.APP_LIST,
                appIndex = 0,
                pinIndex = 0,
                appQuery = "",
                pinnedPackages = pinned,
                // 常用页有内容才默认停在常用页；一个都没置顶时直接进全部页，
                // 否则老人打开就是一片空白，会以为应用没了
                appView = if (pinned.isEmpty()) APP_VIEW_ALL else APP_VIEW_PINNED
            )
        }
        // 缓存 30 秒内有效：这段时间重复进出不重扫；过期或有新装的包再后台刷新
        val fresh = hasCache &&
            android.os.SystemClock.elapsedRealtime() - appScanAt in 0 until APP_SCAN_TTL_MS
        if (!fresh) ensureAppList()
    }

    /** 应用名的 T9 索引：中文走拼音数字，英文名按字母映射，再拼上包名 */
    private fun buildAppSearchIndex(label: String, packageName: String): String {
        val nameDigits = ContactFilter.buildIndex(label)
        val pkgDigits = ContactFilter.digitsOf(packageName)
        return "$nameDigits|$pkgDigits"
    }

    private fun appendAppQuery(digit: Char) {
        // 在常用页按数字键时自动切到全部页：常用页只有 6 项，在那里搜索没有意义，
        // 而且搜完停在常用页会看到「结果为空」，容易误以为没找到
        _ui.update { state ->
            state.copy(appQuery = state.appQuery + digit, appIndex = 0, appView = APP_VIEW_ALL)
        }
    }

    // ---------------------------------------------------------------- 桌面（v1.3.4）

    /** 待机左软键：打开桌面 */
    private fun openDesktop() {
        // 不是默认桌面时读不到 pinned / 长按快捷方式，提前讲清楚，别让用户以为功能坏了
        val app = getApplication<Application>()
        if (!com.sage.keyphone.util.ShortcutKit.canReceiveShortcuts(app)) {
            showHint("把 SAGE 设为默认桌面才能接收「添加到桌面」", HINT_LONG_MS)
        } else if (!com.sage.keyphone.util.ShortcutKit.canPinShortcuts(app)) {
            showHint("系统判定此桌面不支持钉快捷方式，微信会提示无法添加", HINT_LONG_MS)
        }
        _ui.update {
            it.copy(
                screen = Screen.DESKTOP,
                desktopIndex = it.desktopIndex.coerceIn(0, com.sage.keyphone.util.DesktopStore.SIZE - 1),
                desktopActionIndex = 0
            )
        }
    }

    /** 桌面左软键「操作」（v1.4.1）：进入菜单，光标停在第一项 */
    private fun openDesktopActions() {
        _ui.update {
            it.copy(screen = Screen.DESKTOP_ACTIONS, desktopActionIndex = 0)
        }
    }

    /**
     * 执行桌面「操作」菜单光标所在的那一条（v1.4.1）。
     * 视频 / 语音通话只对微信联系人快捷方式出现：点快捷方式已进入聊天页，
     * 再由无障碍服务按校准好的 3 个位置自动点「+ → 视频通话 → 语音/视频通话」。
     */
    private fun runDesktopAction() {
        val state = _ui.value
        val action = state.desktopActions.getOrNull(state.desktopActionIndex) ?: return
        val slot = state.desktopSlots.getOrNull(state.desktopIndex)
        when (action.kind) {
            DesktopAction.KIND_VIDEO, DesktopAction.KIND_VOICE -> {
                val mode = if (action.kind == DesktopAction.KIND_VIDEO) {
                    com.sage.keyphone.util.WxCall.Mode.VIDEO
                } else {
                    com.sage.keyphone.util.WxCall.Mode.VOICE
                }
                if (slot == null) {
                    showHint("这一格是空的，先添加内容", HINT_LONG_MS)
                    return
                }
                val app = getApplication<Application>()
                if (!com.sage.keyphone.util.WxCallSettings.enabled(app)) {
                    showHint("快速通话已关闭，可在「设置 → 快速通话」开启", HINT_LONG_MS)
                    return
                }
                // 先确认无障碍服务在跑：没开就直接把用户带到「设置 → 无障碍服务」那一页
                if (!SageAccessibilityService.isConnected()) {
                    refreshAccessibilityState()
                    _ui.update { it.copy(screen = Screen.SETTINGS_ACCESSIBILITY, accessibilityIndex = 1) }
                    showHint("先在「无障碍服务」开启辅助服务，再回来试快速通话", HINT_LONG_MS)
                    return
                }
                _ui.update { it.copy(screen = Screen.DESKTOP) }
                // v1.4.1 提速：给无障碍服务一个「本应用马上要切后台」的发起标记，
                // 它看到 onPause 就知道微信已被拉起，只等设置里的等待档位（默认 1 秒）
                com.sage.keyphone.util.WxCall.noteLaunch()
                if (!com.sage.keyphone.util.WxCall.launchShortcut(app, slot)) {
                    com.sage.keyphone.util.WxCall.clearLaunch()
                    showHint("快捷方式打不开，可能微信已更新，请重新从微信「添加到桌面」", HINT_LONG_MS)
                    return
                }
                if (!SageAccessibilityService.startWxCall(mode)) {
                    com.sage.keyphone.util.WxCall.clearLaunch()
                    showHint("辅助服务未连接，请到「设置 → 无障碍服务」重新开启", HINT_LONG_MS)
                }
            }
            DesktopAction.KIND_OPEN -> {
                if (slot == null) {
                    _ui.update { it.copy(desktopIndex = state.desktopIndex) }
                    openOrAddDesktopSlot(state.desktopIndex)
                } else {
                    _ui.update { it.copy(screen = Screen.DESKTOP) }
                    launchDesktopSlot(slot)
                }
            }
        }
    }

    /** 桌面光标 3×3 四向移动（环绕） */
    private fun moveDesktop(dx: Int, dy: Int) {
        _ui.update {
            val n = com.sage.keyphone.util.DesktopStore.SIZE
            val cols = 3
            val row = it.desktopIndex / cols
            val col = it.desktopIndex % cols
            val next = if (dx != 0) {
                row * cols + wrap(col + dx, cols)
            } else {
                wrap(row + dy, (n + cols - 1) / cols) * cols + col
            }
            it.copy(desktopIndex = next.coerceIn(0, n - 1))
        }
    }

    /**
     * 数字键 1~9：有内容 → 启动；空位 → 进挑内容页（锁定时不加）。
     * 桌面数字键就是九格的直达键，不再需要先移动光标。
     */
    private fun openOrAddDesktopSlot(index: Int) {
        val state = _ui.value
        val slot = state.desktopSlots.getOrNull(index)
        if (slot == null) {
            if (state.desktopLocked) {
                showHint("桌面布局已锁定，先到设置解锁", HINT_LONG_MS)
                return
            }
            // v1.4.1：把系统里已 pinned、桌面却没有的快捷方式一并列出，用户可主动挑。
            // 不再只靠微信推送/确认页/回调那几条不可靠的信号（重加同一联系人时系统常不给通知）。
            val pinnedCandidates = com.sage.keyphone.util.ShortcutKit.availablePinned(getApplication())
            _ui.update {
                it.copy(
                    screen = Screen.DESKTOP_PICK,
                    desktopPickSlot = index,
                    desktopPickIndex = 0,
                    desktopPinnedCandidates = pinnedCandidates
                )
            }
            // 没进过「我的应用」时 appList 还是空表 → 挑内容页只剩微信两项可挑。
            // 这里补一次扫描（后台加载，不挡界面）；已预热过就是空操作
            if (state.appList.isEmpty()) ensureAppList()
            return
        }
        _ui.update { it.copy(desktopIndex = index) }
        launchDesktopSlot(slot)
    }

    private fun launchDesktopSlot(slot: com.sage.keyphone.util.DesktopSlot) {
        if (slot.kind == com.sage.keyphone.util.DesktopSlot.KIND_SHORTCUT) {
            if (!com.sage.keyphone.util.ShortcutKit.launch(getApplication(), slot)) {
                showHint("快捷方式打不开，可能原应用已改动", HINT_LONG_MS)
            }
            return
        }
        when (SystemIntents.openApp(getApplication(), slot.packageName)) {
            SystemIntents.AppOpenResult.OPENED -> Unit
            SystemIntents.AppOpenResult.NOT_INSTALLED -> showHint("应用已卸载，可从桌面删掉这一格")
            SystemIntents.AppOpenResult.FAILED -> showHint("无法打开该应用")
        }
    }
    /**
     * 应用快捷方式页（v1.3.5）：把光标所在的应用快捷方式放进桌面第一个空格。
     * 放完留在列表里（用户可能一次要加好几个），提示落在第几格。
     */
    private fun addCurrentAppShortcut() {
        val state = _ui.value
        val item = state.appShortcuts.getOrNull(state.appShortcutIndex) ?: return
        if (state.desktopLocked) {
            showHint("桌面布局已锁定，先到设置解锁", HINT_LONG_MS)
            return
        }
        val result = com.sage.keyphone.util.ShortcutKit.addAppShortcut(getApplication(), item)
        when {
            result > 0 -> {
                onDesktopStoreChanged()
                showHint("已把「${item.label}」添加到桌面第 $result 格")
            }
            result == 0 -> showHint("「${item.label}」已经在桌面上了")
            else -> showHint("桌面 9 格已满，先删掉一格再加", HINT_LONG_MS)
        }
    }

    /**
     * 长按桌面上的应用图标：弹出该应用自己声明的快捷方式（dynamic + manifest）。
     * 微信下就是「扫一扫 / 收付款 / 我的二维码」——OPPO 等其他桌面长按图标显示收款码
     * 走的就是这套 LauncherApps.getShortcuts。没有快捷方式的应用直接提示。
     */
    fun openAppShortcuts(packageName: String) {
        val items = com.sage.keyphone.util.ShortcutKit.appShortcuts(getApplication(), packageName)
        if (items.isEmpty()) {
            showHint("这个应用没有长按快捷方式", HINT_LONG_MS)
            return
        }
        val label = _ui.value.desktopSlots.firstOrNull { it?.packageName == packageName }?.label
            ?: packageName
        _ui.update {
            it.copy(
                screen = Screen.APP_SHORTCUTS,
                appShortcuts = items,
                shortcutAppLabel = label,
                appShortcutIndex = 0
            )
        }
    }

    private fun launchAppShortcut() {
        val state = _ui.value
        val item = state.appShortcuts.getOrNull(state.appShortcutIndex) ?: return
        // 走 LauncherApps.startShortcut（内部 Activity 用普通 startActivity 打不开，用户实测过）
        if (!com.sage.keyphone.util.ShortcutKit.launchAppShortcut(
                getApplication(), item.packageName, item.id, item.intentUri
            )
        ) {
            showHint("快捷方式打不开，可能原应用已改动", HINT_LONG_MS)
        }
    }

    /** 拉一次 pinned 快捷方式并刷新桌面（onResume / LauncherApps 回调共用） */
    fun syncAndReloadDesktop() {
        com.sage.keyphone.util.ShortcutKit.syncPinned(getApplication())
        onDesktopStoreChanged()
    }

    /** 收到快捷方式数据变化后刷新桌面格子（内容没变就不触发重组） */
    fun onDesktopStoreChanged() {
        val slots = com.sage.keyphone.util.DesktopStore.load(getApplication())
        _ui.update { if (it.desktopSlots == slots) it else it.copy(desktopSlots = slots) }
    }

    /** 删除光标所在的桌面格（右软键或长按 OK 触发）；布局锁定时不动 */
    private fun deleteDesktopSlot() {
        val state = _ui.value
        val idx = state.desktopIndex
        val slot = state.desktopSlots.getOrNull(idx) ?: return
        if (state.desktopLocked) {
            showHint("桌面布局已锁定，先到设置解锁", HINT_LONG_MS)
            return
        }
        val slots = state.desktopSlots.toMutableList()
        slots[idx] = null
        com.sage.keyphone.util.DesktopStore.save(getApplication(), slots)
        // 快捷方式删了就别在下次同步时自动补回来
        if (slot.kind == com.sage.keyphone.util.DesktopSlot.KIND_SHORTCUT &&
            slot.packageName.isNotEmpty() && slot.shortcutId.isNotEmpty()
        ) {
            com.sage.keyphone.util.ShortcutKit.ignore(
                getApplication(),
                com.sage.keyphone.util.ShortcutKit.keyOf(slot.packageName, slot.shortcutId)
            )
        }
        _ui.update { it.copy(desktopSlots = slots) }
        showHint("已删除第 ${idx + 1} 格：${slot.label}")
    }





    /** 挑内容页确认：把选中的候选放进 desktopPickSlot 那一格 */
    private fun assignDesktopSlot() {
        val state = _ui.value
        val candidate = state.desktopPickCandidates.getOrNull(state.desktopPickIndex) ?: return
        val slots = state.desktopSlots.toMutableList()
        slots[state.desktopPickSlot.coerceIn(0, slots.lastIndex)] = candidate
        com.sage.keyphone.util.DesktopStore.save(getApplication(), slots)
        // 主动挑中一个系统 pinned 快捷方式 = 明确的添加意图：
        // 若它以前被删过（在黑名单里），解除墓碑，否则下次删掉又会留下旧记录
        if (candidate.kind == com.sage.keyphone.util.DesktopSlot.KIND_SHORTCUT &&
            candidate.shortcutId.isNotEmpty()
        ) {
            com.sage.keyphone.util.ShortcutKit.unignore(
                getApplication(),
                listOf(
                    com.sage.keyphone.util.ShortcutKit.keyOf(
                        candidate.packageName, candidate.shortcutId
                    )
                )
            )
        }
        _ui.update { it.copy(desktopSlots = slots, screen = Screen.DESKTOP) }
        showHint("第 ${state.desktopPickSlot + 1} 格已放入 ${candidate.label}")
    }

    /** 数字键长按（v1.3.4）：在桌面删掉对应那一格；锁定时不动 */
    fun onDigitLong(key: String) {
        if (_ui.value.screen != Screen.DESKTOP) return
        val idx = key.firstOrNull()?.digitToIntOrNull()?.minus(1) ?: return
        if (idx !in 0 until com.sage.keyphone.util.DesktopStore.SIZE) return
        if (_ui.value.desktopLocked) {
            showHint("桌面布局已锁定，先到设置解锁", HINT_LONG_MS)
            return
        }
        val slot = _ui.value.desktopSlots.getOrNull(idx) ?: return
        val slots = _ui.value.desktopSlots.toMutableList()
        slots[idx] = null
        com.sage.keyphone.util.DesktopStore.save(getApplication(), slots)
        _ui.update { it.copy(desktopSlots = slots, desktopIndex = idx) }
        showHint("已删除第 ${idx + 1} 格：${slot.label}")
    }

    /**
     * 上下键（v1.3.3，3×3）：
     * - 常用页：按列上下走（±3）；**第一行再按上 → 切到全部页**
     * - 全部页：列表上下走；**顶部再按上 → 切回常用页**
     *
     * 为什么把「切视图」从左右挪到上下越界：3×3 以后左右是格子横移，
     * 再拿左右切换会和移动打架；「顶到头再按上」是老人也懂的边界行为。
     */
    private fun moveAppVertical(step: Int) {
        _ui.update { state ->
            if (state.appView == APP_VIEW_PINNED) {
                val list = state.pinnedAppList
                if (list.isEmpty()) return@update state.copy(appView = APP_VIEW_ALL, appIndex = 0)
                val rows = (list.size + 2) / 3
                val row = state.pinIndex / 3
                val col = state.pinIndex % 3
                val targetRow = row + step
                if (targetRow < 0) {
                    state.copy(appView = APP_VIEW_ALL, appIndex = 0, appQuery = "")
                } else {
                    val idx = wrap(targetRow, rows) * 3 + col
                    state.copy(pinIndex = if (idx < list.size) idx else list.size - 1)
                }
            } else {
                val size = state.visibleAppList.size
                when {
                    size == 0 -> state
                    step < 0 && state.appIndex == 0 -> state.copy(appView = APP_VIEW_PINNED, pinIndex = 0)
                    else -> state.copy(appIndex = wrap(state.appIndex + step, size))
                }
            }
        }
    }

    /** 左右键（v1.3.3，3×3）：常用页行内横移；全部页左右 = 切回常用页 */
    private fun moveAppHorizontal(step: Int) {
        if (_ui.value.appView == APP_VIEW_ALL) {
            toggleAppView()
            return
        }
        _ui.update { state ->
            val size = state.pinnedAppList.size
            if (size == 0) return@update state
            val row = state.pinIndex / 3
            val col = state.pinIndex % 3
            val nextCol = wrap(col + step, 3)
            val idx = row * 3 + nextCol
            // 这一行不满 3 个时（如只剩 1 个），横移停在当前行最后一个，不跳到下一行
            val lastInRow = minOf(row * 3 + 2, size - 1)
            state.copy(pinIndex = if (idx <= lastInRow) idx else state.pinIndex)
        }
    }

    /** 左右键：常用页 ⇄ 全部页。两页各自保留光标，切回来还停在原处 */
    private fun toggleAppView() {
        _ui.update {
            it.copy(appView = if (it.appView == APP_VIEW_PINNED) APP_VIEW_ALL else APP_VIEW_PINNED)
        }
    }

    /**
     * 左软键：把光标所在的应用置顶 / 取消置顶。
     * 只在全部页提供——常用页里按「置顶」没有意义，那里本来就已经是置顶项。
     */
    private fun togglePin() {
        val state = _ui.value
        if (state.appListLocked) {
            showHint("常用页布局已锁定，先到设置解锁", HINT_LONG_MS)
            return
        }
        if (state.appView == APP_VIEW_PINNED) {
            // 常用页里取消置顶：直接从这个位置移除，光标夹回范围内
            val app = state.pinnedAppList.getOrNull(state.pinIndex) ?: return
            val next = state.pinnedPackages - app.packageName
            PinnedApps.save(getApplication(), next)
            _ui.update {
                it.copy(
                    pinnedPackages = next,
                    pinIndex = it.pinIndex.coerceIn(0, (next.size - 1).coerceAtLeast(0)),
                    appView = if (next.isEmpty()) APP_VIEW_ALL else it.appView
                )
            }
            showHint("已取消置顶：${app.label}")
            return
        }
        val app = state.currentApp ?: return
        val pinned = state.pinnedPackages
        if (pinned.contains(app.packageName)) {
            val next = pinned - app.packageName
            PinnedApps.save(getApplication(), next)
            _ui.update { it.copy(pinnedPackages = next) }
            showHint("已取消置顶：${app.label}")
            return
        }
        if (pinned.size >= PinnedApps.MAX) {
            showHint("常用位置已满（${PinnedApps.MAX} 个），先取消一个", HINT_LONG_MS)
            return
        }
        val next = pinned + app.packageName
        PinnedApps.save(getApplication(), next)
        // 置顶后**留在全部页**：用户往往一口气挑好几个，跳走会打断节奏。
        // 想立刻看常用页，按一次右方向键即可。
        _ui.update { it.copy(pinnedPackages = next) }
        showHint("已置顶：${app.label}（第 ${next.size} 个）", HINT_LONG_MS)
    }

    private fun clearAppQuery() {
        _ui.update { it.copy(appQuery = "", appIndex = 0) }
    }

    /** 我的应用搜索：右软键逐字退格 */
    private fun backspaceAppQuery() {
        _ui.update { it.copy(appQuery = it.appQuery.dropLast(1), appIndex = 0) }
    }

    private fun launchSelectedApp() {
        val state = _ui.value
        // 常用页与全部页各有各的光标，统一通过 currentApp 取，避免在常用页按确认却启动了列表里的别的应用
        val app = state.currentApp
        if (app == null) {
            showHint(if (state.appView == APP_VIEW_PINNED) "还没有常用应用，按选项键置顶" else "没有匹配的应用")
            return
        }
        when (SystemIntents.openApp(getApplication(), app.packageName)) {
            SystemIntents.AppOpenResult.OPENED -> showHint("已打开 ${app.label}")
            SystemIntents.AppOpenResult.NOT_INSTALLED -> showHint("应用已卸载")
            SystemIntents.AppOpenResult.FAILED -> showHint("无法打开该应用")
        }
    }

    // ---------------------------------------------------------------- 发短信（ACTION_SENDTO）

    /** 唤醒系统短信应用并预填号码与正文；不申请 SEND_SMS，也不在本应用内真正发出 */
    private fun sendSmsViaSystem() {
        val state = _ui.value
        val recipient = state.smsRecipient.trim()
        val body = state.messageText
        if (recipient.isEmpty()) {
            showHint("请先填写收件人号码")
            _ui.update { it.copy(smsRecipientFocused = true) }
            return
        }
        if (body.isEmpty()) {
            showHint("请输入短信内容")
            _ui.update { it.copy(smsRecipientFocused = false) }
            return
        }
        // fromParts 会替号码做编码：带 +86、空格、括号的号码也不会把 URI 拼坏
        val uri = Uri.fromParts("smsto", recipient, null)
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            getApplication<Application>().startActivity(intent)
            showHint("已交给系统短信应用", HINT_LONG_MS)
        } catch (e: android.content.ActivityNotFoundException) {
            showHint("本机没有短信应用", HINT_LONG_MS)
        }
    }

    /** 写短信页：长按 OK 在收件人 / 正文之间切换焦点 */
    private fun toggleSmsRecipientFocus() {
        if (_ui.value.screen != Screen.MESSAGE_COMPOSER) return
        _ui.update { it.copy(smsRecipientFocused = !it.smsRecipientFocused) }
    }

    /** 收件人栏退一格；正文退格沿用 deleteDraftChar */
    private fun recipientBackspace() {
        _ui.update { it.copy(smsRecipient = it.smsRecipient.dropLast(1)) }
        refreshDialMatchedName(_ui.value.smsRecipient)
    }

    // ---------------------------------------------------------------- 通知

    /** init 里一次性读出来的快照，避免在构造期多次改状态 */
    // ---------------------------------------------------------------- 数据备份（v1.3.8）

    private fun moveBackup(step: Int) {
        _ui.update { it.copy(backupIndex = wrap(it.backupIndex + step, 2)) }
    }

    private fun activateBackupRow() {
        when (_ui.value.backupIndex) {
            0 -> _ui.update { it.copy(backupExportTick = it.backupExportTick + 1) }
            else -> _ui.update { it.copy(backupImportTick = it.backupImportTick + 1) }
        }
    }

    /** 系统保存位置选好了：把备份 JSON 写到用户选的 uri */
    fun onBackupExportFile(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                runCatching {
                    val backup = collectBackupData()
                    val json = com.sage.keyphone.util.BackupCodec.encode(backup, Changelog.currentVersion)
                    val app = getApplication<Application>()
                    val out = app.contentResolver.openOutputStream(uri, "wt") ?: error("打不开写入流")
                    out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    backup
                }.getOrNull()
            }
            if (data == null) {
                showHint("导出失败，换个位置再试", HINT_LONG_MS)
            } else {
                showHint(
                    "已导出：联系人${data.contacts.size} 笔记${data.notes.size} 通话${data.callHistory.size}",
                    HINT_LONG_MS
                )
            }
        }
    }

    /** 系统文件选好了：读备份、校验、覆盖导入 */
    fun onBackupImportFile(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val text = app.contentResolver.openInputStream(uri)?.use {
                        readLimitedText(it, com.sage.keyphone.util.BackupCodec.MAX_TEXT_LENGTH)
                    }
                    if (text == null) null else importBackupInternal(text)
                }.getOrNull()
            }
            finishImport(data)
        }
    }

    /** 导入后统一收尾：提示 + 刷新界面状态（真机导入与 debug 后门共用） */
    private suspend fun finishImport(data: com.sage.keyphone.util.BackupData?) {
        if (data == null) {
            showHint("备份文件无效或版本不支持，数据未改动", HINT_LONG_MS)
            return
        }
        refreshAfterImport()
        showHint(
            "已导入：联系人${data.contacts.size} 笔记${data.notes.size} 通话${data.callHistory.size}",
            HINT_LONG_MS
        )
    }

    /** 收集全部可备份数据（调用方自己套 IO 线程，或直接用本方法的 withContext） */
    private suspend fun collectBackupData(): com.sage.keyphone.util.BackupData {
        val app = getApplication<Application>()
        return withContext(Dispatchers.IO) {
            val settings = LinkedHashMap<String, Any>()
            settingsPrefs.all.forEach { (key, value) ->
                when (value) {
                    is Boolean, is Int, is Long, is Double, is String -> settings[key] = value
                    is Float -> settings[key] = value.toDouble()
                }
            }
            com.sage.keyphone.util.BackupData(
                notes = noteRepository.getAll().map {
                    com.sage.keyphone.util.BackupNote(it.content, it.timestamp)
                },
                contacts = localContacts.all().map {
                    com.sage.keyphone.util.BackupContact(it.name, it.number)
                },
                quickContacts = com.sage.keyphone.util.QuickContacts.load(app).map {
                    com.sage.keyphone.util.BackupQuickContact(it.slot, it.name, it.number)
                },
                callHistory = repository.load().map {
                    com.sage.keyphone.util.BackupCall(it.number, it.timestamp, it.type)
                },
                desktop = com.sage.keyphone.util.DesktopStore.load(app).mapIndexedNotNull { index, slot ->
                    if (slot == null) null else com.sage.keyphone.util.BackupSlot(
                        index = index,
                        kind = slot.kind,
                        packageName = slot.packageName,
                        label = slot.label,
                        intentUri = slot.intentUri,
                        shortcutId = slot.shortcutId,
                        iconFile = slot.iconFile
                    )
                },
                pinnedApps = com.sage.keyphone.util.PinnedApps.load(app),
                settings = settings,
                shortcutIgnored = com.sage.keyphone.util.ShortcutKit.ignoredKeys(app)
            )
        }
    }

    /** 把备份内容写回各仓库（调用方需在 IO 线程） */
    private suspend fun applyBackupData(data: com.sage.keyphone.util.BackupData) {
        val app = getApplication<Application>()
        // 设置：整体替换 retrophone_settings（备份是全量的，缺的键回到默认）
        val editor = settingsPrefs.edit().clear()
        data.settings.forEach { (key, value) ->
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Double -> editor.putFloat(key, value.toFloat())
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
            }
        }
        editor.apply()

        noteRepository.replaceAll(data.notes.map { Note(it.content, it.timestamp) })
        repository.replaceAll(data.callHistory.map { CallRecord(it.number, it.timestamp, it.type) })
        com.sage.keyphone.util.QuickContacts.replaceAll(
            app,
            data.quickContacts.map {
                com.sage.keyphone.util.QuickContact(it.slot, it.name, it.number)
            }
        )
        val slots = MutableList<com.sage.keyphone.util.DesktopSlot?>(
            com.sage.keyphone.util.DesktopStore.SIZE
        ) { null }
        data.desktop.forEach { slot ->
            if (slot.index in 0 until com.sage.keyphone.util.DesktopStore.SIZE) {
                slots[slot.index] = com.sage.keyphone.util.DesktopSlot(
                    kind = slot.kind,
                    packageName = slot.packageName,
                    label = slot.label,
                    intentUri = slot.intentUri,
                    shortcutId = slot.shortcutId,
                    iconFile = slot.iconFile
                )
            }
        }
        com.sage.keyphone.util.DesktopStore.save(app, slots)
        com.sage.keyphone.util.PinnedApps.save(
            app,
            data.pinnedApps.distinct().take(com.sage.keyphone.util.PinnedApps.MAX)
        )
        com.sage.keyphone.util.ShortcutKit.replaceIgnored(app, data.shortcutIgnored)

        // 本地联系人：先清后插
        localContacts.clear()
        data.contacts.forEach { localContacts.add(it.name, it.number) }
    }

    /** 解析 + 写回（调用方需在 IO 线程）；失败返回 null */
    private suspend fun importBackupInternal(text: String): com.sage.keyphone.util.BackupData? {
        val data = com.sage.keyphone.util.BackupCodec.decode(text) ?: return null
        applyBackupData(data)
        return data
    }

    /** 导入后把内存里的界面状态全部对齐磁盘上的新数据 */
    private suspend fun refreshAfterImport() {
        val app = getApplication<Application>()
        applyLoadedSnapshot(readSnapshot(), loadWallpaperUri())
        val notes = withContext(Dispatchers.IO) { noteRepository.getAll() }
        val quick = withContext(Dispatchers.IO) { com.sage.keyphone.util.QuickContacts.load(app) }
        val desktop = withContext(Dispatchers.IO) { com.sage.keyphone.util.DesktopStore.load(app) }
        val pinned = withContext(Dispatchers.IO) { com.sage.keyphone.util.PinnedApps.load(app) }
        _ui.update {
            it.copy(
                notes = notes,
                quickContacts = quick,
                desktopSlots = desktop,
                pinnedPackages = pinned
            )
        }
        TTSManager.setEnabled(app, _ui.value.ttsEnabled)
    }

    /** 带长度上限地读一个输入流（UTF-8）；超限返回 null，避免误选超大文件把内存吃满 */
    private fun readLimitedText(input: java.io.InputStream, limit: Int): String? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buf, 0, n)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    // ---------------------------------------------------------------- 设置快照（init 与导入恢复共用）

    /** 从 SharedPreferences / 仓库读一份设置快照 */
    private suspend fun readSnapshot(): LoadedSnapshot = withContext(Dispatchers.IO) {
        LoadedSnapshot(
            sound = settingsPrefs.getBoolean(KEY_SOUND, true),
            vibrate = settingsPrefs.getBoolean(KEY_VIBRATE, true),
            directDial = settingsPrefs.getBoolean(KEY_DIRECT_DIAL, false),
            uiScale = UiScale.fromName(settingsPrefs.getString(KEY_UI_SCALE, null)),
            profile = SceneProfile.values().firstOrNull {
                it.name == settingsPrefs.getString(KEY_PROFILE, null)
            } ?: SceneProfile.STANDARD,
            brightness = settingsPrefs.getInt(KEY_BRIGHTNESS, BRIGHTNESS_MAX),
            timeoutIndex = settingsPrefs.getInt(KEY_TIMEOUT, 1),
            powerSaving = false,
            wallpaperEnabled = settingsPrefs.getBoolean(KEY_WALLPAPER_ENABLED, true),
            appListLocked = settingsPrefs.getBoolean(KEY_APP_LIST_LOCKED, false),
            desktopLocked = settingsPrefs.getBoolean(KEY_DESKTOP_LOCKED, false),
            ringtoneCall = settingsPrefs.getInt(KEY_RING_CALL, 0),
            ringtoneSms = settingsPrefs.getInt(KEY_RING_SMS, 1),
            sentMessageCount = settingsPrefs.getInt(KEY_SENT_COUNT, 0),
            ttsEnabled = settingsPrefs.getBoolean(KEY_TTS, false),
            menuGridView = settingsPrefs.getBoolean(KEY_MENU_GRID, false),
            searchEngine = settingsPrefs.getString(KEY_SEARCH_ENGINE, null) ?: DEFAULT_SEARCH_ENGINE,
            callLogs = repository.load()
        )
    }

    private suspend fun loadWallpaperUri(): String = withContext(Dispatchers.IO) { loadWallpaper() }

    /** 把快照写进 UiState */
    private fun applyLoadedSnapshot(loaded: LoadedSnapshot, wallUri: String) {
        _ui.update {
            it.copy(
                soundEnabled = loaded.sound,
                vibrateEnabled = loaded.vibrate,
                directDial = loaded.directDial,
                uiScale = loaded.uiScale,
                profile = loaded.profile,
                profileIndex = loaded.profile.ordinal,
                brightness = loaded.brightness.coerceIn(BRIGHTNESS_MIN, BRIGHTNESS_MAX),
                timeoutIndex = loaded.timeoutIndex.coerceIn(0, SCREEN_TIMEOUT_LABELS.size - 1),
                powerSaving = loaded.powerSaving,
                wallpaperEnabled = loaded.wallpaperEnabled,
                appListLocked = loaded.appListLocked,
                desktopLocked = loaded.desktopLocked,
                ringtoneCall = loaded.ringtoneCall.coerceIn(0, RINGTONE_NAMES.size - 1),
                ringtoneSms = loaded.ringtoneSms.coerceIn(0, RINGTONE_NAMES.size - 1),
                sentMessageCount = loaded.sentMessageCount,
                ttsEnabled = loaded.ttsEnabled,
                menuGridView = loaded.menuGridView,
                searchEngineKey = loaded.searchEngine,
                callLogs = loaded.callLogs,
                wallpaperUri = wallUri
            )
        }
    }

    private data class LoadedSnapshot(
        val sound: Boolean,
        val vibrate: Boolean,
        val directDial: Boolean,
        val uiScale: UiScale,
        val profile: SceneProfile,
        val brightness: Int,
        val timeoutIndex: Int,
        val powerSaving: Boolean,
        val wallpaperEnabled: Boolean,
        val appListLocked: Boolean,
        val desktopLocked: Boolean,
        val ringtoneCall: Int,
        val ringtoneSms: Int,
        val sentMessageCount: Int,
        val ttsEnabled: Boolean,
        val menuGridView: Boolean,
        val searchEngine: String,
        val callLogs: List<CallRecord>
    )

    private companion object {
        const val KEY_SOUND = "key_sound"
        const val KEY_VIBRATE = "key_vibrate"
        const val KEY_DIRECT_DIAL = "direct_dial"
        const val KEY_UI_SCALE = "ui_scale"
        const val KEY_PROFILE = "scene_profile"
        const val KEY_BRIGHTNESS = "brightness"
        const val KEY_TIMEOUT = "screen_timeout"
        const val KEY_POWER_SAVE = "power_saving"
        const val KEY_WALLPAPER_ENABLED = "wallpaper_enabled"
        const val KEY_APP_LIST_LOCKED = "app_list_locked"
        /** 不存在的包 startActivity 会抛、被 runCatching 吃掉，所以可以放心全试 */
        private val COMMON_CLOCK_PACKAGES = listOf(
            "com.android.deskclock", "com.huawei.clock", "com.vivo.clock",
            "com.oplus.alarmclock", "com.coloros.alarmclock", "com.sec.android.app.clockpackage",
            "com.oneplus.deskclock", "com.miui.clock"
        )
        const val KEY_DESKTOP_LOCKED = "desktop_locked"
        const val KEY_RING_CALL = "ringtone_call"
        const val KEY_RING_SMS = "ringtone_sms"
        const val KEY_SENT_COUNT = "sent_message_count"
        const val KEY_WALLPAPER = "wallpaper_uri"
        /** v1.2.0：主菜单视图模式（大图标网格 / 列表） */
        /** v1.2.0：语音播报总开关（与引导页共用 PermissionManager.KEY_TTS_ENABLED 的同一个值） */
        const val KEY_TTS = "tts_enabled"
        const val KEY_MENU_GRID = "menu_grid_view"
        /** v1.4.0：搜索 Lite 的默认搜索引擎 key（对应 lite.html 的 localStorage sage_lite_engine） */
        const val KEY_SEARCH_ENGINE = "search_engine"
        const val HINT_MS = 1600L
        /** 需要用户读完的提示：权限缺失、功能不可用这类，留长一点 */
        const val HINT_LONG_MS = 2600L
        /** 清空通知后等系统落地再回读的时间：太短会误报「没清掉」 */
        const val CLEAR_VERIFY_MS = 800L
        /** 状态栏心跳间隔：电量与信号变化都很慢，15 秒足够，也不会明显费电 */
        const val STATUS_REFRESH_MS = 15_000L
        const val SENT_HINT_MS = 2000L
        /** 删除录音的二次确认窗口：太短老人按不过来，太长又容易误删 */
        const val DELETE_ARM_MS = 4000L
        const val CONVERTER_MAX_LENGTH = 10
        const val WORLD_CITY_COUNT = 4
        const val CALENDAR_YEAR_MIN = 1900
        const val CALENDAR_YEAR_MAX = 2100

        /** 应用列表内存缓存有效时长：30 秒内重复打开「我的应用」直接复用，不重扫（v1.4.0） */
        private const val APP_SCAN_TTL_MS = 30_000L
        /** 整点报时的检查间隔：20 秒足够卡进整点后那一分钟，也不费电 */
        const val HOUR_CHIME_STEP_MS = 20_000L
    }
}
