package com.sage.keyphone.util

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * 按键音与振动。
 *
 * ToneGenerator 是系统 DTMF 发生器，单例复用：每次按键 new 一个会明显增加延迟，
 * 且部分机型上会因资源耗尽导致后续按键无声。异常时降级为静音，不影响功能。
 */
class SoundVibrate(context: Context) {

    private val appContext = context.applicationContext

    private val toneGenerator: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_DTMF, VOLUME)
    } catch (e: RuntimeException) {
        null
    }

    /**
     * 一次按键的反馈。digit 为数字/星号/井号时播放对应 DTMF 双音，
     * 方向键、软键、功能键没有 DTMF 含义，用系统提示音代替。
     */
    fun keyFeedback(digit: Char?, soundEnabled: Boolean, vibrateEnabled: Boolean) {
        if (soundEnabled) playTone(digit)
        if (vibrateEnabled) vibrate()
    }

    private fun playTone(digit: Char?) {
        val generator = toneGenerator ?: return
        val tone = if (digit == null) ToneGenerator.TONE_PROP_BEEP else dtmfTone(digit)
        try {
            generator.startTone(tone, TONE_MS)
        } catch (e: RuntimeException) {
            // 音频设备被占用时忽略，不打断按键流程
        }
    }

    private fun dtmfTone(digit: Char): Int = when (digit) {
        in '0'..'9' -> ToneGenerator.TONE_DTMF_0 + (digit - '0')
        // 系统常量名就是 S(星号)/P(井号)，不是 STAR/POUND
        '*' -> ToneGenerator.TONE_DTMF_S
        '#' -> ToneGenerator.TONE_DTMF_P
        else -> ToneGenerator.TONE_PROP_BEEP
    }

    /**
     * 试听铃声。三种内置提示音用不同 toneType 模拟音高差异，
     * 全程不加载音频文件，因此不需要任何资源与权限。
     */
    fun previewRingtone(index: Int) {
        val generator = toneGenerator ?: return
        val tone = when (index) {
            0 -> ToneGenerator.TONE_PROP_BEEP
            1 -> ToneGenerator.TONE_SUP_RINGTONE
            else -> ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
        }
        try {
            generator.startTone(tone, PREVIEW_MS)
        } catch (e: RuntimeException) {
            // 音频通道被占用时静默跳过，不影响设置页其余操作
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val vibrator = resolveVibrator() ?: return
        if (!vibrator.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(
                VibrationEffect.createOneShot(VIBRATE_MS, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        } else {
            // API 24/25 没有 VibrationEffect，走旧接口
            vibrator.vibrate(VIBRATE_MS)
        }
    }

    private fun resolveVibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    /** Activity 销毁时释放音频资源，避免 ToneGenerator 泄漏 native 资源 */
    fun release() {
        toneGenerator?.release()
    }

    private companion object {
        const val VOLUME = 85
        const val TONE_MS = 55
        const val VIBRATE_MS = 15L
        const val PREVIEW_MS = 600
    }
}
