package com.sage.keyphone.logic

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.PowerManager
import com.sage.keyphone.service.MusicService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 音乐播放的唯一真源。
 *
 * 播放器原本放在 ViewModel 里，一离开播放页就被释放，所以「后台播放」根本无从谈起。
 * 现在播放器、队列、进度全部收在这个进程级单例里：
 * 界面只读 [state]、只下发动作，Activity 退出、界面重组都不影响声音。
 *
 * 它自己不持有任何界面，也不负责通知——保活与通知栏控制交给 [MusicService]，
 * 两边通过同一个 StateFlow 对齐状态。播放器归本对象所有还有一个好处：
 * 服务被系统回收重启时，只要进程还在，正在放的歌不会被打断。
 *
 * 这里确实持有一个 Context，但它是 Application context（attach 时已转换），
 * 生命周期与进程一致，不会泄漏任何 Activity，所以抑制这条静态字段告警。
 */
@SuppressLint("StaticFieldLeak")
object MusicController {

    /** 一处状态：队列、当前下标、是否在放、进度与时长 */
    data class Playback(
        val tracks: List<MediaItem> = emptyList(),
        val index: Int = 0,
        val playing: Boolean = false,
        val positionMs: Long = 0L,
        val durationMs: Long = 0L
    ) {
        val current: MediaItem?
            get() = tracks.getOrNull(index)
    }

    /** 进度轮询间隔：200ms 足够让秒数跳得自然，又不会让界面持续高帧重绘 */
    private const val TICK_MS = 200L

    private val _state = MutableStateFlow(Playback())
    val state: StateFlow<Playback> = _state.asStateFlow()

    /**
     * 播放失败的提示（编码不支持、文件被删、SD 卡拔出）。
     * 控制器不弹提示，由界面层订阅后决定怎么说。
     */
    private val _errors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val errors: SharedFlow<String> = _errors.asSharedFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var context: Context? = null
    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private var focusRequest: AudioFocusRequest? = null

    /** 服务是否已经在跑：已经在跑就不重复 startForegroundService，避免后台启动受限 */
    @Volatile
    private var serviceAlive = false

    private val audioAttributes: AudioAttributes = AudioAttributes.Builder()
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .build()

    /** 来电、别的应用抢音频焦点时先暂停，不跟系统争 */
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> pause()
            else -> Unit
        }
    }

    /** 进程启动时把 Application context 交进来；重复调用无副作用 */
    fun attach(context: Context) {
        if (this.context == null) this.context = context.applicationContext
    }

    // ---------------------------------------------------------------- 队列

    /**
     * 换一批歌（每次进音乐列表都会调用）。
     *
     * 正在放的那首如果还在新队列里，就保持播放、把下标跟过去——
     * 从列表退出去再回来不该把歌从头打断；不在队列里（歌曲被删了）才停。
     */
    fun setQueue(tracks: List<MediaItem>) {
        val old = _state.value
        if (tracks.isEmpty()) {
            releasePlayer()
            _state.update {
                it.copy(tracks = emptyList(), index = 0, playing = false, positionMs = 0L, durationMs = 0L)
            }
            shutdownService()
            return
        }
        val keep = old.current?.let { cur -> tracks.indexOfFirst { it.uri == cur.uri } } ?: -1
        if (keep >= 0) {
            _state.update { it.copy(tracks = tracks, index = keep) }
        } else {
            releasePlayer()
            _state.update {
                it.copy(
                    tracks = tracks,
                    index = 0,
                    playing = false,
                    positionMs = 0L,
                    durationMs = tracks.first().durationMs
                )
            }
            shutdownService()
        }
    }

    /** 只挪下标不开声：用于在列表里换光标后显示这一首的信息 */
    fun select(index: Int) {
        val tracks = _state.value.tracks
        if (tracks.isEmpty()) return
        val target = index.coerceIn(0, tracks.size - 1)
        _state.update { it.copy(index = target, durationMs = tracks[target].durationMs) }
    }

    // ---------------------------------------------------------------- 播放动作

    /**
     * 从第 [index] 首开始放。
     * @param autoPlay false 时只把这一首设为当前，不建播放器（列表里选歌时不至于立刻出声）
     */
    fun play(index: Int, autoPlay: Boolean = true) {
        val ctx = context ?: return
        val tracks = _state.value.tracks
        val track = tracks.getOrNull(index) ?: return
        releasePlayer()
        _state.update {
            it.copy(
                index = index,
                playing = autoPlay,
                positionMs = 0L,
                durationMs = track.durationMs
            )
        }
        if (!autoPlay) return
        if (!requestFocus()) {
            // 电话占用音频通道时系统会拒绝；如实停下，而不是假装在放
            _state.update { it.copy(playing = false) }
            _errors.tryEmit("音频被占用，稍后再试")
            return
        }
        ensureService(ctx)

        val mp = MediaPlayer()
        player = mp
        mp.setAudioAttributes(audioAttributes)
        // 熄屏后 CPU 休眠会把解码掐断，播放期间要一张局部唤醒锁；权限在清单里，属普通权限
        mp.setWakeMode(ctx, PowerManager.PARTIAL_WAKE_LOCK)
        mp.setOnPreparedListener { ready ->
            ready.start()
            _state.update { it.copy(playing = true) }
            startTicker()
        }
        mp.setOnCompletionListener {
            // 放完自动接下一首；直接在这个回调里建新播放器会释放正在回调的实例，让一帧再切
            scope.launch {
                delay(1L)
                next(autoPlay = true)
            }
        }
        mp.setOnErrorListener { _, _, _ ->
            _state.update { it.copy(playing = false) }
            _errors.tryEmit("这首歌打不开")
            true
        }
        try {
            mp.setDataSource(ctx, track.uri)
            mp.prepareAsync()
        } catch (e: Exception) {
            // setDataSource 会抛 IOException / IllegalArgumentException / SecurityException
            releasePlayer()
            _state.update { it.copy(playing = false) }
            _errors.tryEmit("这首歌打不开")
        }
    }

    /** 播放 / 暂停 */
    fun toggle() {
        val current = player
        val state = _state.value
        if (current == null) {
            // 没建过播放器（刚启动、或上一首被释放）：从当前下标重新加载
            play(state.index)
            return
        }
        if (state.playing) {
            pause()
        } else {
            if (!requestFocus()) {
                _errors.tryEmit("音频被占用，稍后再试")
                return
            }
            runCatching { current.start() }
            _state.update { it.copy(playing = true) }
            startTicker()
            context?.let { ensureService(it) }
        }
    }

    /** 暂停（来电、抢焦点、用户按键都走这里） */
    fun pause() {
        val current = player ?: return
        if (!_state.value.playing) return
        runCatching { current.pause() }
        stopTicker()
        _state.update { it.copy(playing = false, positionMs = positionOf(current)) }
    }

    /** 下一首 / 上一首；原本在放就接着放，原本暂停就只换曲目 */
    fun skip(step: Int) {
        val state = _state.value
        if (state.tracks.isEmpty()) return
        val target = wrapIndex(state.index + step, state.tracks.size)
        play(target, autoPlay = state.playing)
    }

    fun next(autoPlay: Boolean = _state.value.playing) {
        val state = _state.value
        if (state.tracks.isEmpty()) return
        play(wrapIndex(state.index + 1, state.tracks.size), autoPlay)
    }

    fun previous() {
        val state = _state.value
        if (state.tracks.isEmpty()) return
        play(wrapIndex(state.index - 1, state.tracks.size), autoPlay = state.playing)
    }

    /**
     * 跳到指定位置（进度控制）。
     *
     * 播放器还没建起来（从来没按过播放）时返回 false，由界面提示「先开始播放」——
     * 只改一个数字却不出声，比什么都不做更让人困惑。
     * 目标位置按当前时长夹紧，拖到末尾等于放完，不会再往后多算。
     */
    fun seekTo(positionMs: Long): Boolean {
        val current = player ?: return false
        val duration = _state.value.durationMs
        val target = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        val ok = runCatching { current.seekTo(target.toInt()) }.isSuccess
        if (ok) _state.update { it.copy(positionMs = target) }
        return ok
    }

    /**
     * 停止并释放播放器，队列与下标保留（列表还能看到、能再按播放）。
     * 退出应用、清空队列时调用。
     */
    fun stop() {
        releasePlayer()
        _state.update { it.copy(playing = false, positionMs = 0L) }
        shutdownService()
    }

    // ---------------------------------------------------------------- 服务握手

    internal fun onServiceAlive(alive: Boolean) {
        serviceAlive = alive
    }

    private fun ensureService(ctx: Context) {
        if (!serviceAlive) MusicService.start(ctx)
    }

    private fun shutdownService() {
        serviceAlive = false
        context?.let { MusicService.stop(it) }
    }

    // ---------------------------------------------------------------- 内部

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (true) {
                val mp = player ?: break
                val position = runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)
                val duration = runCatching { mp.duration.toLong() }.getOrDefault(0L)
                _state.update {
                    it.copy(
                        positionMs = position,
                        durationMs = if (duration > 0L) duration else it.durationMs
                    )
                }
                delay(TICK_MS)
            }
        }
    }

    private fun stopTicker() {
        ticker?.cancel()
        ticker = null
    }

    private fun positionOf(mp: MediaPlayer): Long =
        runCatching { mp.currentPosition.toLong() }.getOrDefault(0L)

    /** 释放播放器；stop 在未 prepare 完时会抛 IllegalStateException，所以全部兜住 */
    private fun releasePlayer() {
        stopTicker()
        val current = player ?: return
        player = null
        runCatching { current.stop() }
        runCatching { current.release() }
        abandonFocus()
    }

    private fun wrapIndex(index: Int, size: Int): Int =
        if (size <= 0) 0 else ((index % size) + size) % size

    /** 申请音频焦点；老系统走已废弃的重载，行为一致 */
    private fun requestFocus(): Boolean {
        val manager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(audioAttributes)
                .setOnAudioFocusChangeListener(focusListener)
                .build()
            focusRequest = request
            manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) ==
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonFocus() {
        val manager = context?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(focusListener)
        }
    }
}
