package com.pomodorotimer.app.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.pomodorotimer.app.data.WorkspaceStore
import com.pomodorotimer.app.domain.Language

object NotificationChannels {

    const val ONGOING = "timer_ongoing"
    const val FINISHED = "timer_finished"
    const val FINISHED_SILENT = "timer_finished_silent"
    const val MUSIC = "music_playback"

    fun musicNotificationsEnabled(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val channelEnabled = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.getNotificationChannel(MUSIC)?.importance != NotificationManager.IMPORTANCE_NONE
        } else true
        val enabled = WorkspaceStore(context).loadActive()?.state?.settings?.notifications ?: true
        return MusicNotificationPolicy.showMediaControls(enabled && manager.areNotificationsEnabled(), channelEnabled)
    }

    fun ensure(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val english = WorkspaceStore(context).loadActive()?.state?.settings?.language == Language.EN
        fun name(id: String, zh: String, en: String): Boolean =
            manager.getNotificationChannel(id)?.name?.toString() != if (english) en else zh
        if (name(ONGOING, "计时进行中", "Timer running")) {
            manager.createNotificationChannel(
                NotificationChannel(
                    ONGOING,
                    if (english) "Timer running" else "计时进行中",
                    // Silent: the countdown is always visible in the shade, it must not buzz.
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                },
            )
        }
        if (name(MUSIC, "音乐播放", "Music playback")) {
            manager.createNotificationChannel(
                NotificationChannel(
                    MUSIC,
                    if (english) "Music playback" else "音乐播放",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    setShowBadge(false)
                    setSound(null, null)
                },
            )
        }
        if (name(FINISHED_SILENT, "计时结束（静音）", "Timer finished (silent)")) {
            manager.createNotificationChannel(NotificationChannel(FINISHED_SILENT, if (english) "Timer finished (silent)" else "计时结束（静音）", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(false)
            })
        }
        if (name(FINISHED, "计时结束", "Timer finished")) {
            manager.createNotificationChannel(
                NotificationChannel(
                    FINISHED,
                    if (english) "Timer finished" else "计时结束",
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
        }
    }
}
