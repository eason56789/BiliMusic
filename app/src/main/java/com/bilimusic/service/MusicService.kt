package com.bilimusic.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle

/**
 * 承载后台播放的前台服务。
 *
 * 播放器（MusicPlayer 单例）持有 ExoPlayer 与 MediaSessionCompat，
 * 本服务只负责：
 *  1. 以 START_STICKY 前台服务保活进程，保证退到后台/滑掉任务后播放不中断；
 *  2. 每次播放状态/歌曲变化时，把最新的媒体通知通过 startForeground() 更新。
 *
 * 注意：后台播放与进程保活依赖前台服务，滑掉任务（onTaskRemoved）时不能 stopSelf()。
 */
class MusicService : Service() {

    companion object {
        private const val TAG = "MusicService"
        const val CHANNEL_ID = "playback"
        const val NOTIFICATION_ID = 1

        // 最新的媒体通知（由 MusicPlayer 更新），用于 onStartCommand 时立即前台化
        @Volatile
        private var pendingNotification: Notification? = null

        @Volatile
        private var activeService: MusicService? = null

        /** 开始播放时调用：拉起前台服务（若未启动） */
        fun startIfNeeded(context: Context, notification: Notification?) {
            if (notification != null) pendingNotification = notification
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, MusicService::class.java)
                )
            } catch (e: Exception) {
                Log.w(TAG, "startForegroundService failed", e)
            }
        }

        /** 播放状态/歌曲变化时调用：更新前台通知（含首次前台化） */
        fun update(context: Context, notification: Notification?) {
            pendingNotification = notification
            val service = activeService
            if (service != null) {
                service.refreshForeground(notification)
            } else {
                // 服务尚未创建：先按普通通知展示，保证用户可见
                try {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(NOTIFICATION_ID, notification)
                } catch (_: Exception) {}
            }
        }

        /** 停止播放时调用：移除前台通知并停止服务 */
        fun stop(context: Context) {
            activeService?.let { s ->
                try {
                    s.stopForeground(true)
                    s.stopSelf()
                } catch (e: Exception) {
                    Log.w(TAG, "stopForeground failed", e)
                }
            }
            try {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .cancel(NOTIFICATION_ID)
            } catch (_: Exception) {}
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        activeService = this
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "音乐播放", NotificationManager.IMPORTANCE_LOW).apply {
                description = "播放控制"
                setShowBadge(false)
            }
            getSystemService(Context.NOTIFICATION_SERVICE)?.let {
                (it as NotificationManager).createNotificationChannel(channel)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        refreshForeground(pendingNotification)
        return START_STICKY
    }

    /** 用最新通知刷新前台状态（API 29+ 需带 mediaPlayback 类型） */
    private fun refreshForeground(notification: Notification?) {
        val n = notification ?: buildMinimalNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, n)
            }
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed", e)
            try {
                startForeground(NOTIFICATION_ID, buildMinimalNotification())
            } catch (_: Exception) {}
        }
    }

    private fun buildMinimalNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("BiliMusic")
            .setContentText("正在播放")
            .setOngoing(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setStyle(MediaStyle().setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 不能 stopSelf()：滑掉最近任务时后台播放仍需继续
        // START_STICKY 已保证进程存活时服务不会停止
    }

    override fun onDestroy() {
        if (activeService === this) activeService = null
        super.onDestroy()
    }
}
