package com.sage.keyphone.util

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * 全局语音播报（TTS）。
 *
 * 为什么做成单例：`TextToSpeech` 的初始化要绑系统语音引擎（几百毫秒到两秒），
 * 每次播报都新建一个既慢又会漏资源。整个进程只持有一个引擎，
 * 界面与 ViewModel 都只调 [speak]，谁也不用管初始化状态。
 *
 * 「按需开启」：默认不初始化、不占内存也不偷跑语音引擎。
 * 只有用户在引导页或设置里打开开关时才会 [setEnabled] → 真正 bind 引擎；
 * 开关关掉立刻 [stop] 并释放，不会出现关了还在念的情况。
 *
 * 引擎缺失（精简 ROM 常删掉 Pico TTS）时不假装成功：[speak] 直接丢弃，
 * [state] 变成 [State.UNAVAILABLE]，设置页据此显示「本机没有语音引擎」。
 */
object TTSManager {

    /** 语音引擎的可用状态，设置页与摘要都读它 */
    enum class State {
        /** 开关关着，从未初始化 */
        DISABLED,
        /** 正在 bind 引擎 */
        INITIALIZING,
        /** 就绪，可以播报 */
        READY,
        /** 本机没有可用语音引擎，或中文语音包缺失 */
        UNAVAILABLE
    }

    @Volatile
    var state: State = State.DISABLED
        private set

    private var engine: TextToSpeech? = null

    /** 引擎还没就绪时只留最后一句，就绪后补播；不留队列，避免开机时攒一串话 */
    private var pending: String? = null

    private var appContext: Context? = null

    /** 只初始化一次；失败后不再重试，否则每次按键都会重新 bind 一遍 */
    private var initAttempted = false

    /** 准备 Application context；进程启动时调一次即可 */
    fun attach(context: Context) {
        if (appContext == null) appContext = context.applicationContext
    }

    /** 总开关。打开时异步初始化，关闭时立刻停止并释放引擎 */
    fun setEnabled(context: Context, enabled: Boolean) {
        attach(context)
        if (!enabled) {
            pending = null
            stop()
            release()
            state = State.DISABLED
            return
        }
        if (state == State.READY || state == State.INITIALIZING) return
        initEngine()
    }

    /**
     * 播报一句。没开开关、文本为空、引擎不可用一律静默返回——
     * 播报是锦上添花，任何情况下都不能因为它打断按键操作。
     */
    fun speak(text: String) {
        val content = text.trim()
        if (content.isEmpty()) return
        when (state) {
            State.READY -> engine?.speak(content, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
            State.INITIALIZING -> pending = content
            else -> Unit
        }
    }

    /** 立刻停掉正在念的那句（翻页太快时用，避免上一句盖住下一句） */
    fun stop() {
        runCatching { engine?.stop() }
    }

    /** 进程退出时释放引擎；TTS 服务在后台常驻会一直占着音频焦点 */
    fun shutdown() {
        release()
        state = State.DISABLED
        initAttempted = false
    }

    private fun initEngine() {
        val context = appContext ?: return
        if (initAttempted) return
        initAttempted = true
        state = State.INITIALIZING
        engine = TextToSpeech(context) { status ->
            if (status != TextToSpeech.SUCCESS) {
                state = State.UNAVAILABLE
                return@TextToSpeech
            }
            val tts = engine ?: return@TextToSpeech
            val result = tts.setLanguage(Locale.CHINA)
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                // 没中文语音包时退回系统默认语言：念英文数字总比完全不出声好
                val fallback = tts.setLanguage(Locale.getDefault())
                if (fallback == TextToSpeech.LANG_MISSING_DATA ||
                    fallback == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    state = State.UNAVAILABLE
                    return@TextToSpeech
                }
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) = Unit
                @Deprecated("引擎回调的老接口，保留实现以兼容低版本")
                override fun onError(utteranceId: String?) = Unit
            })
            state = State.READY
            pending?.let { speak(it) }
            pending = null
        }
    }

    private fun release() {
        runCatching { engine?.shutdown() }
        engine = null
    }

    /** 一句话的 id，系统按它回调进度；本应用不关心回调，只要求唯一 */
    private const val UTTERANCE_ID = "sage-tts"
}
