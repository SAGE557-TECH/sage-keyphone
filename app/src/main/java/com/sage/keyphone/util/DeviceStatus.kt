package com.sage.keyphone.util

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager

/**
 * 状态栏与控制中心要读的系统真值：信号、飞行模式、媒体音量、Wi-Fi / 蓝牙 / 移动数据。
 *
 * 全部按「读得到就给真值，读不到就明确说读不到」处理：
 * 信号读不到返回 -1（界面画飞行图标或空格子），蓝牙读不到返回 readable=false（界面写「需权限」）。
 * 绝不在读失败时编一个「开」或「满格」出来——老人分不清哪一行是真的，会照着假状态做判断。
 */
object DeviceStatus {

    /**
     * 信号快照。
     * level 0..4 对应四格，-1 表示无服务或读不到；
     * airplane 为 true 时 level 一定也是 -1，界面优先画飞行图标。
     */
    data class Signal(
        val level: Int = -1,
        val airplane: Boolean = false
    )

    // ---------------------------------------------------------------- 信号与飞行模式

    fun isAirplaneOn(context: Context): Boolean = runCatching {
        Settings.Global.getInt(
            context.contentResolver,
            Settings.Global.AIRPLANE_MODE_ON,
            0
        ) == 1
    }.getOrDefault(false)

    /**
     * 读一次信号强度。
     *
     * 只是「看看信号几格」，不涉及定位：TelephonyManager#getSignalStrength 不需要运行时权限，
     * 也没有申请任何电话相关权限；飞行模式或没插卡时直接按无信号返回，不再去查。
     */
    fun readSignal(context: Context): Signal {
        if (isAirplaneOn(context)) return Signal(level = -1, airplane = true)
        val manager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return Signal()
        // 没插卡（平板、卡被拔掉）时没有可显示的强度，按无信号处理
        val simReady = runCatching { manager.simState }.getOrDefault(-1) ==
            TelephonyManager.SIM_STATE_READY
        if (!simReady) return Signal()
        val level = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { manager.signalStrength?.level ?: -1 }.getOrDefault(-1)
        } else {
            legacyLevel(manager)
        }
        return Signal(level = level.coerceIn(-1, 4), airplane = false)
    }

    /**
     * Android 9 以前没有 SignalStrength#level，只能按「有没有注册到网络」粗分。
     *
     * 这里只看 networkOperator：它不需要任何权限。
     * 不用 serviceState —— 那个接口要 READ_PHONE_STATE 与定位权限，本应用一概不申请，
     * 调了只会抛异常，还会让「读信号」变成一个要权限的功能。
     */
    private fun legacyLevel(manager: TelephonyManager): Int = runCatching {
        if (!manager.networkOperator.isNullOrEmpty()) 3 else -1
    }.getOrDefault(-1)

    // ---------------------------------------------------------------- 媒体音量

    private fun audio(context: Context): AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    fun mediaVolume(context: Context): Int = runCatching {
        audio(context)?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
    }.getOrDefault(0)

    fun mediaVolumeMax(context: Context): Int = runCatching {
        audio(context)?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
    }.getOrDefault(0).coerceAtLeast(1)

    /** 音乐流是否静音：音量被压到 0 或按下了静音，两者在系统里是不同状态 */
    fun isMediaMuted(context: Context): Boolean = runCatching {
        audio(context)?.isStreamMute(AudioManager.STREAM_MUSIC) == true
    }.getOrDefault(false)

    /**
     * 直接设定媒体音量（[value] 是系统自己的刻度，调用方按需要折算）。
     * 界面用 10 格显示，一格对应系统的等分点，所以这里需要能一次到位而不是逐格加减。
     */
    fun setMediaVolume(context: Context, value: Int): Int {
        val manager = audio(context) ?: return 0
        val max = mediaVolumeMax(context)
        val target = value.coerceIn(0, max)
        runCatching { manager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
        return runCatching { manager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(target)
    }

    /** 一键静音 / 恢复，返回切换后是否处于静音 */
    fun toggleMediaMute(context: Context): Boolean {
        val manager = audio(context) ?: return false
        runCatching {
            manager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
        }
        return isMediaMuted(context)
    }

    // ---------------------------------------------------------------- 三个网络开关

    /**
     * Wi-Fi 开关。
     * Android 10 起应用改不了它（setWifiEnabled 直接返回 false），但读仍然可以；
     * 个别 ROM 在应用进程里把 isWifiEnabled 读成 false，再退回系统全局值核对一次。
     */
    fun isWifiOn(context: Context): Boolean {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        val enabled = runCatching { wifi?.isWifiEnabled == true }.getOrDefault(false)
        if (enabled) return true
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.WIFI_ON, 0) != 0
        }.getOrDefault(false)
    }

    /**
     * Wi-Fi 是否**真的在用**：开着并且当前上网走的就是 Wi-Fi。
     *
     * 只读开关不够——开关打开但没连上任何网络（路由器关了、密码错了）时，
     * 状态栏上顶着一个 Wi-Fi 图标会让人以为「有网」，实际流量走的是蜂窝。
     * 用 activeNetwork 的能力判断，不需要额外权限（ACCESS_NETWORK_STATE 已声明）。
     */
    fun isWifiConnected(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = runCatching { manager.activeNetwork }.getOrNull() ?: return false
        val caps = runCatching { manager.getNetworkCapabilities(network) }.getOrNull() ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /**
     * 蓝牙是否在**真的用**：连着蓝牙耳机/音箱，或者连着别的蓝牙设备。
     *
     * 两条路：
     * 1. 音频输出里出现 A2DP/SCO 设备 —— AudioManager.getDevices 不需要任何权限，
     *    Android 12 起也能用，是判断「正戴着蓝牙耳机」最可靠的办法；
     * 2. Android 11 及以下还能直接读 connectedDevices，连了手环这类非音频设备也算在用。
     *
     * Android 12 起读 adapter 需要 BLUETOOTH_CONNECT，本应用不申请该权限，
     * 因此那一步会抛 SecurityException 并被收敛成 false——宁可不显示图标，
     * 也不把「开着但什么都没连」画成一个蓝牙标志。
     */
    @SuppressLint("MissingPermission")
    fun isBluetoothInUse(context: Context): Boolean {
        if (hasBluetoothAudio(context)) return true
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            ?: return false
        // 已连接的设备只能按 profile 问：没有「全部已连接设备」这种无参接口。
        // 耳机、音箱（A2DP/HEADSET）和手环、手表（GATT）三类覆盖了日常会连的东西
        return CONNECTED_PROFILES.any { profile ->
            runCatching { manager.getConnectedDevices(profile).isNotEmpty() }.getOrDefault(false)
        }
    }

    /** 判断「连了东西」要问的 profile，顺序按常见程度排 */
    private val CONNECTED_PROFILES = intArrayOf(
        BluetoothProfile.A2DP,
        BluetoothProfile.HEADSET,
        BluetoothProfile.GATT
    )

    /** 当前音频输出里有没有蓝牙设备（耳机、音箱、车载） */
    private fun hasBluetoothAudio(context: Context): Boolean {
        val manager = audio(context) ?: return false
        return runCatching {
            manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { device ->
                device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            }
        }.getOrDefault(false)
    }

    /**
     * 蓝牙开关：第二项表示是否读得到。
     * Android 12 起 isEnabled 需要 BLUETOOTH_CONNECT，本应用不申请这个运行时权限，
     * 因此退回系统全局值并标注「需权限」，界面据此把这一行写成「需权限」而不是假开关。
     */
    fun readBluetooth(context: Context): Pair<Boolean, Boolean> {
        val adapter = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: return false to false
        return try {
            adapter.isEnabled to true
        } catch (e: SecurityException) {
            val enabled = runCatching {
                Settings.Global.getInt(context.contentResolver, Settings.Global.BLUETOOTH_ON, 0) == 1
            }.getOrDefault(false)
            enabled to false
        }
    }

    /**
     * 移动数据开关：读系统全局值。
     * 普通应用只能读不能写（改它要系统签名），所以界面显示真值、按确认键跳系统面板。
     */
    fun isMobileDataOn(context: Context): Boolean = runCatching {
        // Settings.Global.MOBILE_DATA 从 API 17 起就是这个键，直接写字符串少一次跨版本判断
        Settings.Global.getInt(context.contentResolver, "mobile_data", 0) == 1
    }.getOrDefault(false)
}
