package com.sage.keyphone.logic

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import java.io.File

/**
 * 真实录音：MediaRecorder 把麦克风直接编码成 AAC 写进 m4a 文件。
 *
 * 为什么写应用自己的外部目录（getExternalFilesDir/Recordings）：
 * 1. 这个目录任何 Android 版本都不需要存储权限，只受 RECORD_AUDIO 约束；
 * 2. 用户用文件管理器能看到录音，符合老人「录完能找到」的预期；
 * 3. 卸载应用时系统会连带清掉，不留垃圾文件。
 *
 * 只支持「开 / 停」，不提供暂停续录：MediaRecorder.pause() 是从 API 24 才有，
 * 但各家 ROM 上续录后的文件头容易出问题，老人机宁可一段一段存成独立文件。
 */
class AudioRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var target: File? = null
    private var startedAt = 0L

    /** 是否正在录 */
    val isRecording: Boolean
        get() = recorder != null

    /**
     * 开始录音，返回将要写入的文件；失败（麦克风被占用、设备没有麦克风）返回 null。
     * 调用方必须先确认 RECORD_AUDIO 已授权，否则 prepare() 会抛 SecurityException。
     */
    fun start(): File? {
        if (recorder != null) return target
        val dir = RecordingStore.dir(context)
        if (!dir.exists() && !dir.mkdirs()) return null
        val file = File(dir, RecordingStore.newFileName())
        val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            created.setAudioSource(MediaRecorder.AudioSource.MIC)
            // MPEG_4 + AAC：Android 全版本都能录，系统播放器与电脑都能直接放
            created.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            created.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            created.setAudioEncodingBitRate(64_000)
            created.setAudioSamplingRate(22_050)
            created.setOutputFile(file.absolutePath)
            created.prepare()
            created.start()
            recorder = created
            target = file
            startedAt = SystemClock.elapsedRealtime()
            file
        } catch (e: Exception) {
            // 录音失败必须释放，否则麦克风一直被占着，下次进页面也录不了
            runCatching { created.release() }
            runCatching { file.delete() }
            recorder = null
            target = null
            null
        }
    }

    /** 当前音量峰值，归一化到 0..1，给波形用；未在录时返回 0 */
    fun amplitude(): Float {
        val value = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        return (value / 32767f).coerceIn(0f, 1f)
    }

    /** 已录时长（毫秒），按单调时钟算，不受系统时间被改影响 */
    fun elapsedMs(): Long =
        if (startedAt == 0L) 0L else (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)

    /**
     * 停止并落盘，返回写好的文件；太短（不到半秒）或设备报错时删掉空文件并返回 null。
     * MediaRecorder.stop() 在录制时间过短时会抛 RuntimeException，这是常态不是异常。
     */
    fun stop(): File? {
        val current = recorder ?: return null
        val file = target
        recorder = null
        target = null
        startedAt = 0L
        val ok = try {
            current.stop()
            true
        } catch (e: RuntimeException) {
            false
        }
        runCatching { current.release() }
        if (file == null) return null
        if (!ok || file.length() < 1024L) {
            runCatching { file.delete() }
            return null
        }
        return file
    }

    /** 直接丢弃（退出页面、权限被收回时用），不留给用户半截文件 */
    fun cancel() {
        val current = recorder ?: return
        recorder = null
        startedAt = 0L
        runCatching { current.stop() }
        runCatching { current.release() }
        target?.let { runCatching { it.delete() } }
        target = null
    }
}
