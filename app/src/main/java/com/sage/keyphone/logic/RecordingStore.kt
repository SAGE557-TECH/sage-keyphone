package com.sage.keyphone.logic

import android.content.Context
import android.media.MediaMetadataRetriever
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 录音文件仓库：只管「目录在哪、有哪些文件、删一个」。
 * 目录与 AudioRecorder 共用，保证录完立刻能在列表里看到。
 */
object RecordingStore {

    private const val DIR_NAME = "Recordings"

    /** 录音目录；exFatal 外部目录不可用时退回内部存储，保证始终能写 */
    fun dir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, DIR_NAME)
    }

    fun newFileName(): String =
        "REC_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".m4a"

    /** 目录下的录音，新的在前；任何异常都收敛成空列表，不让界面因读文件崩掉 */
    fun list(context: Context): List<RecordingClip> {
        val files = runCatching {
            dir(context).listFiles { f -> f.isFile && f.extension.equals("m4a", true) }
                ?.sortedByDescending { it.lastModified() }
                .orEmpty()
        }.getOrDefault(emptyList())
        return files.mapNotNull { clipOf(it) }
    }

    /**
     * 时长从文件本身读（MediaMetadataRetriever），不使用文件名或文件大小估算。
     * 头信息损坏时返回 0，界面显示「--:--」而不是一个假的数字。
     */
    fun clipOf(file: File): RecordingClip? {
        if (!file.exists()) return null
        val retriever = MediaMetadataRetriever()
        val duration = try {
            retriever.setDataSource(file.absolutePath)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
        return RecordingClip(
            path = file.absolutePath,
            name = friendlyName(file),
            durationMs = duration,
            sizeBytes = file.length()
        )
    }

    fun delete(path: String): Boolean = runCatching { File(path).delete() }.getOrDefault(false)

    /** 把 REC_20261212_193000.m4a 显示成「12-12 19:30」，文件名对老人没有意义 */
    fun friendlyName(file: File): String {
        val raw = file.nameWithoutExtension
        val stamp = raw.removePrefix("REC_")
        return if (stamp.length == 15) {
            "${stamp.substring(4, 6)}-${stamp.substring(6, 8)} " +
                "${stamp.substring(9, 11)}:${stamp.substring(11, 13)}"
        } else {
            raw
        }
    }
}
