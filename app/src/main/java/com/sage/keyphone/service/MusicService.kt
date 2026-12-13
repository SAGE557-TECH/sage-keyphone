package com.sage.keyphone.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.sage.keyphone.MainActivity
import com.sage.keyphone.R
import com.sage.keyphone.logic.MusicController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 音乐前台服务：让声音在退出界面、熄屏之后继续放，并把控制摆到通知栏和锁屏上。
 *
 * 分工很清楚——播放归 [MusicController]，本服务只做两件事：
 * 1. 用 mediaPlayback 类型的前台服务把进程留在前台，系统才不会在后台把解码掐掉；
 * 2. 把控制器状态同步到 MediaSession 与通知，接收通知栏 / 蓝牙耳机 / 锁屏的操作。
 *
 * 是否在放、放到哪一首都不在这里判断，全部读控制器的 StateFlow，
 * 避免「界面显示在放、通知显示已停」这种两套状态。
 */
class MusicService : Service() {

    companion object {
        private const val CHANNEL_ID = "music_playback"
        private const val NOTIFICATION_ID = 1001

        private const val ACTION_TOGGLE = "com.sage.keyphone.music.TOGGLE"
        private const val ACTION_NEXT = "com.sage.keyphone.music.NEXT"
        private const val ACTION_PREV = "com.sage.keyphone.music.PREV"

        /** 用 startForegroundService 拉起；后台启动受限时静默失败，声音仍由控制器决定 */
        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, MusicService::class.java)
                )
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, MusicService::class.java)) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observeJob: Job? = null
    private lateinit var session: MediaSession

    /**
     * 上一次画进通知的内容：播放状态 + 曲目下标 + 队列长度。
     * 进度每 200ms 变一次，但通知上的文字只在换歌/播放暂停时才变，
     * 不加这层判断等于每秒五次重发通知，既耗电又会闪。
     */
    private var lastNotified: Triple<Boolean, Int, Int>? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSession(this, "RetroPhoneMusic").apply {
            setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    if (!MusicController.state.value.playing) MusicController.toggle()
                }

                override fun onPause() = MusicController.pause()

                override fun onSkipToNext() = MusicController.next(autoPlay = true)

                override fun onSkipToPrevious() = MusicController.previous()

                override fun onStop() = MusicController.stop()
            })
            isActive = true
        }
        MusicController.onServiceAlive(true)
        observeJob = scope.launch {
            MusicController.state.collect { publish(it) }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 前台服务必须在 5 秒内先挂上通知，否则系统直接判 ANR；
        // 动作放在挂完通知之后再执行
        publish(MusicController.state.value)
        when (intent?.action) {
            ACTION_TOGGLE -> MusicController.toggle()
            ACTION_NEXT -> MusicController.next(autoPlay = true)
            ACTION_PREV -> MusicController.previous()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 从最近任务里划掉不等于要停歌：老人常用「划掉所有后台」清手机，
        // 真停了歌他会以为坏了。通知还在，随时能停。
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        MusicController.onServiceAlive(false)
        observeJob?.cancel()
        scope.cancel()
        runCatching { session.isActive = false; session.release() }
        // 服务没了一起走：没有通知就没有控制入口，声音不该在看不见的地方继续放
        MusicController.stop()
        super.onDestroy()
    }

    /** 把控制器状态同步给 MediaSession 与通知 */
    private fun publish(state: MusicController.Playback) {
        val track = state.current
        if (track == null) {
            // 队列空了：撤掉通知并退出前台，服务自己收尾
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        val key = Triple(state.playing, state.index, state.tracks.size)
        if (key != lastNotified) {
            lastNotified = key
            // 有曲目就一直挂在前台：暂停时也留着，通知栏上的播放键才点得动。
            // 暂停时用的是同一个 id，系统不会重复提醒。
            startForeground(NOTIFICATION_ID, buildNotification(state, track.name, track.detail))
            session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, track.name)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, track.detail)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, state.durationMs)
                    .build()
            )
        }
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
                )
                .setState(
                    if (state.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    state.positionMs,
                    if (state.playing) 1f else 0f
                )
                .build()
        )
    }

    private fun buildNotification(
        state: MusicController.Playback,
        title: String,
        artist: String
    ): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val subtitle = if (state.playing) "播放中 · $artist" else "已暂停 · $artist"
        // Android 8 才按渠道发通知；8 以下没有渠道概念，走老构造函数
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
            .setSmallIcon(R.drawable.ic_note)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openApp)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(state.playing)
            .addAction(action(android.R.drawable.ic_media_previous, "上一首", ACTION_PREV))
            .addAction(
                action(
                    if (state.playing) android.R.drawable.ic_media_pause
                    else android.R.drawable.ic_media_play,
                    if (state.playing) "暂停" else "播放",
                    ACTION_TOGGLE
                )
            )
            .addAction(action(android.R.drawable.ic_media_next, "下一首", ACTION_NEXT))
            // 系统媒体控件：Android 13 起通知栏的媒体卡片走的就是这一套
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
        return builder.build()
    }

    /** 通知上的按钮。图标用系统媒体图标，不额外打包图片资源 */
    private fun action(iconRes: Int, title: String, action: String): Notification.Action =
        Notification.Action.Builder(
            Icon.createWithResource(this, iconRes),
            title,
            serviceIntent(action)
        ).build()

    private fun serviceIntent(action: String): PendingIntent = PendingIntent.getService(
        this,
        0,
        Intent(this, MusicService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        // 低优先级：只在通知栏挂着，不响不震，不打断老人正在做的事
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "音乐播放", NotificationManager.IMPORTANCE_LOW).apply {
                description = "显示正在播放的歌，并提供播放控制"
                setShowBadge(false)
            }
        )
    }
}
