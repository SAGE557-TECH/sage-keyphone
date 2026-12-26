package com.sage.keyphone.util

import android.Manifest
import android.app.SearchManager
import android.bluetooth.BluetoothManager
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface

/** 拨号结果：是否真的启动了界面、用的是直拨还是拨号盘、是否发生过回退 */
data class DialResult(
    val launched: Boolean,
    val usedDirectCall: Boolean,
    val fellBackToDialer: Boolean
)

/** 关于页展示的设备与运行环境，全部来自 Build 与 PackageManager 的真实值 */
data class DeviceInfo(
    val model: String = "",
    val androidVersion: String = "",
    val abi: String = "",
    val screenPx: String = "",
    val screenDp: String = "",
    val versionName: String = "",
    val versionCode: Long = 0L
)

/**
 * 网络状态快照。bluetoothReadable 为 false 表示系统不让读：
 * Android 12 起读取蓝牙开关需要 BLUETOOTH_CONNECT，本应用不申请该运行时权限，
 * 于是如实标注「无法读取」，而不是编一个开关状态出来。
 */
data class NetworkStatus(
    val wifiConnected: Boolean = false,
    val wifiIp: String = "",
    val bluetoothOn: Boolean = false,
    val bluetoothReadable: Boolean = true,
    val mobileConnected: Boolean = false
)

/** 存储快照：总量来自 StatFs，App 数据来自自己的目录，安装包来自 sourceDir */
data class StorageStatus(
    val totalBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val cacheBytes: Long = 0L,
    val filesBytes: Long = 0L,
    val apkBytes: Long = 0L
) {
    val usedBytes: Long
        get() = (totalBytes - availableBytes).coerceAtLeast(0L)

    /** App 数据 = 缓存 + 私有文件，清理缓存只会让这一项变小 */
    val dataBytes: Long
        get() = cacheBytes + filesBytes
}

/** 与系统交互的入口，集中在这里便于替换和排查 */
object SystemIntents {

    /** 厂商自定义的天气 Action，不属于官方 API，只能尽力而为 */
    private const val ACTION_VIEW_WEATHER = "android.intent.action.VIEW_WEATHER"

    /**
     * 拨号统一入口。
     *
     * directCall = false：只走 ACTION_DIAL，预填号码，绝不申请 CALL_PHONE。
     * directCall = true：优先 ACTION_CALL；遇到 SecurityException（权限被拒或被系统回收）
     * 时自动回退到 ACTION_DIAL，并把 fellBackToDialer 标出来让界面提示用户。
     *
     * 两种情况都加 NEW_TASK，因为调用方持的是 Application Context。
     */
    fun placeCall(context: Context, number: String, directCall: Boolean): DialResult {
        if (!directCall) {
            return DialResult(
                launched = openDialer(context, number),
                usedDirectCall = false,
                fellBackToDialer = false
            )
        }
        val callIntent = Intent(Intent.ACTION_CALL, telUri(number))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(callIntent)
            DialResult(launched = true, usedDirectCall = true, fellBackToDialer = false)
        } catch (e: SecurityException) {
            // 权限在运行期被拒或被系统回收，退回到预填号码的拨号盘
            DialResult(
                launched = openDialer(context, number),
                usedDirectCall = false,
                fellBackToDialer = true
            )
        } catch (e: ActivityNotFoundException) {
            // 设备没有可处理 ACTION_CALL 的应用，静默降级，不算「未授权」
            DialResult(
                launched = openDialer(context, number),
                usedDirectCall = false,
                fellBackToDialer = false
            )
        }
    }

    /** 只打开系统拨号盘并预填号码，不需要任何拨号权限 */
    private fun openDialer(context: Context, number: String): Boolean {
        val intent = Intent(Intent.ACTION_DIAL, telUri(number))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /**
     * 外部播放视频的四种结果。分开返回而不是一个 Boolean：
     * 「没权限」「库里没有视频」「没有播放器」对用户是三句不同的话，
     * 统一说成「没有可用播放器」会把人往错误方向指。
     */
    enum class VideoOpenResult { OPENED, NO_PERMISSION, NO_VIDEO, NO_PLAYER }

    /**
     * 把视频播放交给系统：先在本机媒体库里找一条真实视频，拿它的 content Uri 拉起播放器。
     *
     * 之前用的是构造出来的 content://media/external/video/media/1 —— 那台机器上并不存在 id=1 的视频，
     * 播放器多半报「无法播放」，等于给了个假入口。现在改成真查一次 MediaStore。
     */
    fun openVideo(context: Context): VideoOpenResult {
        if (!hasVideoReadPermission(context)) return VideoOpenResult.NO_PERMISSION
        val uri = latestVideoUri(context) ?: return VideoOpenResult.NO_VIDEO
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "video/*")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // 不先 resolveActivity：Android 11+ 包可见性下它可能是 null，会把「有播放器」误判成没有
        return try {
            context.startActivity(intent)
            VideoOpenResult.OPENED
        } catch (e: ActivityNotFoundException) {
            VideoOpenResult.NO_PLAYER
        } catch (e: SecurityException) {
            // 少数 ROM 会拦截跨应用 content 协议访问，视同没有可用的播放器
            VideoOpenResult.NO_PLAYER
        }
    }

    /** 读视频缩略库所需权限：Android 13 起是 READ_MEDIA_VIDEO，之前是读外部存储 */
    private fun hasVideoReadPermission(context: Context): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * 取本机最新的一条视频。
     * 没有权限时 query 会抛 SecurityException，库里没有视频时游标为空，两种情况都返回 null。
     */
    private fun latestVideoUri(context: Context): Uri? = runCatching {
        val projection = arrayOf(MediaStore.Video.Media._ID)
        context.contentResolver.query(
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            MediaStore.Video.Media.DATE_ADDED + " DESC"
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0))
        }
    }.getOrNull()

    /** 按包名启动一个已安装的应用，三种结果分开返回：没装、点不开、成功 */
    enum class AppOpenResult { OPENED, NOT_INSTALLED, FAILED }

    /**
     * 判断包名对应的应用是否可用。
     * getLaunchIntentForPackage 返回 null 就说明没有可启动的入口；
     * Android 11 起这个查询受包可见性限制，三个常用包名必须在 Manifest 的 <queries> 里声明，
     * 否则即使装着也会被判成未安装。
     */
    fun isAppInstalled(context: Context, packageName: String): Boolean =
        runCatching {
            context.packageManager.getLaunchIntentForPackage(packageName) != null
        }.getOrDefault(false)

    /**
     * 用包名拉起应用（微信 / 支付宝 / 抖音）。
     *
     * 只认 launchIntent：走包名查询能保证打开的是这个应用本身，
     * 不会被别的应用抢注同一条隐式 Intent。用 Application Context 启动，必须带 NEW_TASK。
     */
    fun openApp(context: Context, packageName: String): AppOpenResult {
        val intent = runCatching {
            context.packageManager.getLaunchIntentForPackage(packageName)
        }.getOrNull() ?: return AppOpenResult.NOT_INSTALLED
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            AppOpenResult.OPENED
        } catch (e: ActivityNotFoundException) {
            // 有入口但打不开（多为被禁用），和没装是两句话，分开返回
            AppOpenResult.FAILED
        } catch (e: SecurityException) {
            // 个别 ROM 会拦截跨应用启动，视同打不开
            AppOpenResult.FAILED
        }
    }

    /**
     * 引导加入电池优化白名单（v1.4.1 快速通话后台保活）。
     * 先发 ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS（需 Manifest 声明
     * REQUEST_IGNORE_BATTERY_OPTIMIZATIONS，系统弹确认框）；个别精简 ROM 没这个
     * Activity 时退回电池优化列表页让用户自己勾。
     */
    fun requestIgnoreBatteryOptimizations(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val app = context.applicationContext
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.fromParts("package", app.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { app.startActivity(direct) }.isSuccess) return true
        return runCatching {
            app.startActivity(
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
    }

    /** 跳本应用详情页，供通讯录权限被拒后引导用户手动开启 */
    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // 极少数精简系统没有设置页入口，静默失败即可，界面仍停留在权限提示
        }
    }

    /** 跳系统 Wi-Fi 设置页；个别精简系统没有该页面，退回网络总设置页 */
    fun openWifiSettings(context: Context): Boolean {
        if (launchSetting(context, Settings.ACTION_WIFI_SETTINGS)) return true
        return launchSetting(context, Settings.ACTION_WIRELESS_SETTINGS)
    }

    /** 跳系统蓝牙设置页；同样做一级降级 */
    fun openBluetoothSettings(context: Context): Boolean {
        if (launchSetting(context, Settings.ACTION_BLUETOOTH_SETTINGS)) return true
        return launchSetting(context, Settings.ACTION_WIRELESS_SETTINGS)
    }

    /**
     * Wi-Fi 快捷面板：Android 10 起这块是悬浮面板，关掉就回到本应用，
     * 比跳进系统设置页再退回来顺手。老系统退回 Wi-Fi 设置页。
     */
    fun openWifiPanel(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (launchSetting(context, Settings.Panel.ACTION_WIFI)) return true
        }
        return openWifiSettings(context)
    }

    /**
     * 飞行模式设置页。
     * 改飞行模式需要 WRITE_SECURE_SETTINGS（系统签名），第三方应用只能把用户送到开关处。
     */
    fun openAirplaneSettings(context: Context): Boolean {
        if (launchSetting(context, Settings.ACTION_AIRPLANE_MODE_SETTINGS)) return true
        return launchSetting(context, Settings.ACTION_WIRELESS_SETTINGS)
    }

    /**
     * 移动数据：Android 10 起「互联网」面板里就带数据开关，老系统退回数据用量页，
     * 再不行就退回网络总设置，保证按下去总能到得了能改它的地方。
     */
    fun openMobileDataPanel(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (launchSetting(context, Settings.Panel.ACTION_INTERNET_CONNECTIVITY)) return true
        }
        if (launchSetting(context, Settings.ACTION_DATA_USAGE_SETTINGS)) return true
        return launchSetting(context, Settings.ACTION_WIRELESS_SETTINGS)
    }

    /** 通知使用权列表页；少数 ROM 没有这个页面，退回设置首页 */
    fun openNotificationListenerSettings(context: Context): Boolean {
        if (launchSetting(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) return true
        return launchSetting(context, Settings.ACTION_SETTINGS)
    }

    /** 勿扰（通知策略）授权页：控制中心的静音开关需要它 */
    fun openNotificationPolicySettings(context: Context): Boolean {
        if (launchSetting(context, Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) return true
        return launchSetting(context, Settings.ACTION_SETTINGS)
    }

    /**
     * 无障碍服务列表页。
     *
     * 直接跳到系统无障碍总列表（不同 ROM 的深层入口不一样，硬拼 intent 反而会失败），
     * 用户在里面找到「SAGE 按键机 辅助服务」勾上即可；万一这台机器没有这个页面，
     * 再退回设置首页，保证按下去总能到一个地方。
     */
    fun openAccessibilitySettings(context: Context): Boolean {
        if (launchSetting(context, Settings.ACTION_ACCESSIBILITY_SETTINGS)) return true
        return launchSetting(context, Settings.ACTION_SETTINGS)
    }

    /**
     * 拉起系统天气，不自建天气界面。
     *
     * 依次尝试：weather:// 协议 → 厂商常用的 VIEW_WEATHER Action → 浏览器搜索页 → 系统网页搜索。
     * 每一次 startActivity 都可能抛 ActivityNotFoundException，逐个降级；
     * 全部失败返回 false，由界面提示「未安装天气应用或浏览器」。
     * 用 Application Context 启动，必须带 NEW_TASK。
     */
    fun openWeather(context: Context): Boolean {
        val candidates = listOf(
            Intent(Intent.ACTION_VIEW, Uri.parse("weather://")),
            Intent(ACTION_VIEW_WEATHER),
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://www.baidu.com/s?wd=" + Uri.encode("天气"))
            ),
            Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, "天气")
        )
        for (base in candidates) {
            val intent = Intent(base).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return true
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: SecurityException) {
                // 个别 ROM 会拦截未知协议的跨应用跳转，视同「没有这个应用」
                continue
            }
        }
        return false
    }

    /** 通用设置页跳转，失败返回 false 由调用方提示 */
    fun launchSetting(context: Context, action: String): Boolean {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /**
     * 从 content 协议里读出文件名，只取显示名，不打开、不复制文件。
     * 系统文件选择器返回的 Uri 不需要任何存储权限即可查询 OpenableColumns。
     */
    fun displayNameOf(context: Context, uri: Uri): String? {
        val projection = arrayOf(OpenableColumns.DISPLAY_NAME)
        return try {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column < 0) null else cursor.getString(column)
            }
        } catch (e: RuntimeException) {
            // 少数 Provider 会抛 SecurityException/IllegalArgumentException，退回到路径末段
            uri.lastPathSegment
        }
    }

    // ---------------------------------------------------------------- 真机信息

    /** 设备型号、Android 版本、架构、屏幕分辨率，以及本应用的版本号 */
    fun readDeviceInfo(context: Context): DeviceInfo {
        val metrics = context.resources.displayMetrics
        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val versionCode = when {
            packageInfo == null -> 0L
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> packageInfo.longVersionCode
            else -> packageInfo.versionCode.toLong()
        }
        return DeviceInfo(
            model = Build.MODEL.ifBlank { "未知" },
            androidVersion = "${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）",
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "未知",
            screenPx = "${metrics.widthPixels}×${metrics.heightPixels}",
            screenDp = "${(metrics.widthPixels / metrics.density).toInt()}×" +
                "${(metrics.heightPixels / metrics.density).toInt()}",
            versionName = packageInfo?.versionName ?: "1.0.0",
            versionCode = versionCode
        )
    }

    /**
     * 真实网络状态：Wi-Fi 与移动数据看当前活动网络的传输类型；
     * Wi-Fi 已连接时再从网卡枚举里取 IPv4，这条路不需要定位权限。
     */
    fun readNetwork(context: Context): NetworkStatus {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val capabilities = manager?.let { cm -> cm.getNetworkCapabilities(cm.activeNetwork) }
        val wifi = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        val mobile = capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        val bluetooth = readBluetooth(context)
        return NetworkStatus(
            wifiConnected = wifi,
            wifiIp = if (wifi) wifiIpv4(manager) else "",
            bluetoothOn = bluetooth.first,
            bluetoothReadable = bluetooth.second,
            mobileConnected = mobile
        )
    }

    /**
     * 取 Wi-Fi 的 IPv4。优先用 LinkProperties：这是活动网络的地址表，
     * 只要 ACCESS_NETWORK_STATE 就能读，比 WifiManager 少一个定位权限，
     * 也比自己遍历网卡可靠（部分 ROM 的网卡属性在应用进程里读不全）。
     */
    private fun wifiIpv4(manager: ConnectivityManager?): String {
        if (manager != null) {
            val link = runCatching {
                manager.getLinkProperties(manager.activeNetwork)
            }.getOrNull()
            val address = link?.linkAddresses
                ?.map { it.address }
                ?.filterIsInstance<Inet4Address>()
                ?.firstOrNull()
                ?.hostAddress
            if (!address.isNullOrBlank()) return address
        }
        return ipv4FromInterfaces()
    }

    /**
     * 兜底：遍历网卡找 wlan 的 IPv4。
     * 每个接口属性单独容错：某些网卡的 isUp 会抛 SocketException，
     * 整段包在一个 try 里的话一个坏网卡就会让结果变成空串。
     */
    private fun ipv4FromInterfaces(): String {
        val interfaces = runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        }.getOrDefault(emptyList())
        for (networkInterface in interfaces) {
            val name = runCatching { networkInterface.name }.getOrNull() ?: continue
            if (!name.startsWith("wlan")) continue
            val up = runCatching { networkInterface.isUp }.getOrDefault(false)
            val loopback = runCatching { networkInterface.isLoopback }.getOrDefault(true)
            if (!up || loopback) continue
            val addresses = runCatching {
                networkInterface.inetAddresses.toList()
            }.getOrDefault(emptyList())
            addresses.filterIsInstance<Inet4Address>().firstOrNull()?.let { address ->
                val host = address.hostAddress
                if (!host.isNullOrBlank()) return host
            }
        }
        return ""
    }

    /**
     * 蓝牙开关：返回值第二项表示是否读得到。
     * Android 12 起 isEnabled 需要 BLUETOOTH_CONNECT，本应用不申请，
     * 因此退回系统设置里的 BLUETOOTH_ON 常量；仍读不到就如实标注。
     */
    private fun readBluetooth(context: Context): Pair<Boolean, Boolean> {
        val adapter =
            (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
                ?: return false to false
        return try {
            adapter.isEnabled to true
        } catch (e: SecurityException) {
            val enabled = Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.BLUETOOTH_ON,
                0
            ) == 1
            enabled to false
        }
    }

    // ---------------------------------------------------------------- 存储

    /** 真实内部存储：StatFs 取总量与可用量，App 数据只统计自己的目录 */
    fun readStorage(context: Context): StorageStatus {
        val stat = StatFs(Environment.getDataDirectory().absolutePath)
        return StorageStatus(
            totalBytes = stat.totalBytes,
            availableBytes = stat.availableBytes,
            cacheBytes = dirSize(context.cacheDir),
            filesBytes = dirSize(context.filesDir),
            apkBytes = runCatching { File(context.packageCodePath).length() }.getOrDefault(0L)
        )
    }

    /** 递归统计目录大小；目录不存在时按 0 处理 */
    fun dirSize(dir: File?): Long {
        if (dir == null || !dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    /** 真实删除缓存目录里的内容，返回释放的字节数 */
    fun clearCache(context: Context): Long {
        val cacheDir = context.cacheDir ?: return 0L
        var freed = 0L
        cacheDir.listFiles()?.forEach { child ->
            val size = dirSize(child)
            if (runCatching { child.deleteRecursively() }.getOrDefault(false)) freed += size
        }
        return freed
    }

    /** tel: 的 scheme-specific part 按原样拼装，保证「+」前缀不被二次编码 */
    private fun telUri(number: String): Uri = Uri.fromParts("tel", number, null)
}
