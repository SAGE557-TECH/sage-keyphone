package com.sage.keyphone.util

import android.app.NotificationManager
import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import androidx.core.app.NotificationManagerCompat

/**
 * 三个开关对应的系统能力：通知读取授权、静音、手电筒。
 *
 * 都写成「能读到真值、设置失败返回 false」的形式，界面据此显示真实状态或引导，
 * 绝不先假设成功再把开关画成打开。
 */
object SystemToggles {

    /** 本应用是否在「通知使用权」名单里；读不到就算没开 */
    fun isNotificationAccessEnabled(context: Context): Boolean = runCatching {
        NotificationManagerCompat.getEnabledListenerPackages(context)
            .contains(context.packageName)
    }.getOrDefault(false)

    /** 当前是否静音（包括振动模式之外的 RINGER_MODE_SILENT） */
    fun isSilent(context: Context): Boolean = runCatching {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.ringerMode == AudioManager.RINGER_MODE_SILENT
    }.getOrDefault(false)

    /**
     * 改铃声模式。Android 6 起必须有勿扰访问权限，
     * 没有权限时这里直接返回 false，由界面提示去系统里授权，而不是静默失败。
     */
    fun setSilent(context: Context, silent: Boolean): Boolean = runCatching {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!manager.isNotificationPolicyAccessGranted) return false
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.ringerMode =
            if (silent) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
        true
    }.getOrDefault(false)

    /**
     * 手电筒：找一颗带闪光灯的摄像头直接开关。
     * setTorchMode 不需要 CAMERA 权限，也不算占用相机；设备没有闪光灯时返回 false。
     */
    fun setTorch(context: Context, on: Boolean): Boolean = runCatching {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = torchCameraId(manager) ?: return false
        manager.setTorchMode(id, on)
        true
    }.getOrDefault(false)

    /** 设备是否具备可用的闪光灯，功能页据此提示「不支持」而不是给个按了没反应的开关 */
    fun hasTorch(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        torchCameraId(manager) != null
    }.getOrDefault(false)

    private fun torchCameraId(manager: CameraManager): String? {
        return try {
            manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (e: CameraAccessException) {
            // 相机被别的应用独占或驱动异常，此时当它没有闪光灯，界面显示不支持
            null
        }
    }
}
