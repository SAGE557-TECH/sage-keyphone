package com.sage.keyphone.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * 全屏触控引导用到的步骤与权限知识集中在这里。
 *
 * v1.0.0 引导流程：欢迎 → 隐私政策 → 权限申请 → 特色介绍(3 卡) → 开始使用。
 * 界面只负责画大字和大按钮，权限清单、是否已满足等由本类回答。
 */
object PermissionManager {

    /** 引导步骤：顺序即展示顺序 */
    enum class Step {
        WELCOME,      // 欢迎页
        POLICY,       // 隐私政策声明（勾选同意）
        PERMISSIONS,  // 权限申请（一键申请所需运行时权限）
        QUICK_CONTACTS, // v1.3.2：绑定 1~9 常用联系人（放在权限之后，因为要先能读通讯录）
        FEATURES,     // 特色介绍（HorizontalPager 三张卡）
        FINISH        // 开始使用
    }

    /** 标记引导是否走完的偏好键；恢复出厂设置会把它清回 false */
    const val KEY_ONBOARDING_DONE = "has_completed_permission_onboarding"

    /**
     * 语音播报总开关。放在这里而不是 ViewModel 的私有键里，是因为
     * 引导页（Activity 侧）与设置页（ViewModel 侧）都要读写同一份开关，
     * 两边各写一个常量最容易写串成两个键。
     */
    const val KEY_TTS_ENABLED = "tts_enabled"

    /** 与设置项共用同一个偏好文件，这样恢复出厂设置清空设置时引导标记一并被清掉 */
    private const val PREFS_NAME = "retrophone_settings"

    /** 语音播报是否开启；默认关闭，符合「按需开启」 */
    fun isTtsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TTS_ENABLED, false)

    /** 写语音播报开关。用 commit：立刻要按这个值决定是否绑定语音引擎 */
    @SuppressLint("ApplySharedPref")
    fun setTtsEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_TTS_ENABLED, enabled).commit()
    }

    /** 引导是否已完成；读不到键时按未完成处理，即首次启动 */
    fun isOnboardingCompleted(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ONBOARDING_DONE, false)

    /**
     * 是否已拿到「所有文件访问」（MANAGE_EXTERNAL_STORAGE）。
     *
     * Android 11 起共享存储走分区存储：没有这个权限，文件管理器只能列目录、不能删除/新建/复制，
     * 按下去只会得到「系统不允许在这个位置写入」。它是特殊权限，只能在系统设置里单独打开，
     * 所以这里给出状态查询 + 一键跳转。
     */
    fun hasAllFilesAccess(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    /** 跳到本应用的「所有文件访问」授权页；个别 ROM 没有应用级页面，退回权限总表 */
    fun openAllFilesAccessSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val appPage = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = runCatching { context.startActivity(appPage) }.isSuccess
        if (opened) return
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /**
     * 写引导标记。用 commit 而不是 apply：
     * 写完马上就要切到按键机界面，进程被立刻杀掉也不能把这笔丢掉。
     */
    @SuppressLint("ApplySharedPref")
    fun setOnboardingCompleted(context: Context, completed: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONBOARDING_DONE, completed).commit()
    }

    /**
     * 一键申请的全部运行时权限：相机、通讯录、通话记录、拨号、短信、媒体、录音、通知。
     * 通知「使用权」（读取其它应用通知）是特殊权限，系统设置里勾选，[SystemToggles] 处理，
     * 这里申请的是 POST_NOTIFICATIONS（本应用发通知的权限），两者不是一回事。
     */
    fun allRuntimePermissions(): Array<String> {
        val base = mutableListOf(
            Manifest.permission.CAMERA,
            Manifest.permission.READ_CONTACTS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_SMS,
            Manifest.permission.RECORD_AUDIO
        )
        base.addAll(mediaPermissions())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            base.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return base.distinct().toTypedArray()
    }

    /** 兼容旧调用：某一步要申请的权限，只有 PERMISSIONS 步有内容 */
    fun permissionsOf(step: Step): Array<String> =
        if (step == Step.PERMISSIONS) allRuntimePermissions() else emptyArray()

    /**
     * 照片与媒体：Android 13 起图片、视频、音频必须分开申请；Android 14 起还能只给「部分照片」。
     * 媒体界面里发现没授权时也走这一份，保证引导和运行时申请的是同一组权限。
     */
    fun mediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        )
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** 通知「使用权」（读取其它应用通知）是否已授予 */
    fun isNotificationAccessGranted(context: Context): Boolean =
        SystemToggles.isNotificationAccessEnabled(context)

    /** 下一步；完成页之后仍是完成页 */
    fun next(step: Step): Step = when (step) {
        Step.WELCOME -> Step.POLICY
        Step.POLICY -> Step.PERMISSIONS
        Step.PERMISSIONS -> Step.QUICK_CONTACTS
        Step.QUICK_CONTACTS -> Step.FEATURES
        Step.FEATURES -> Step.FINISH
        Step.FINISH -> Step.FINISH
    }

    /** 上一步；第一步之前没有上一步，返回 null */
    fun previous(step: Step): Step? = when (step) {
        Step.WELCOME -> null
        Step.POLICY -> Step.WELCOME
        Step.PERMISSIONS -> Step.POLICY
        Step.FEATURES -> Step.QUICK_CONTACTS
        Step.QUICK_CONTACTS -> Step.PERMISSIONS
        Step.FINISH -> Step.FEATURES
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
