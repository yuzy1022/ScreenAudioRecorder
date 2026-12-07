package com.example.screenaudiorecorder

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_RECORDING, "녹화 중", NotificationManager.IMPORTANCE_LOW).apply {
                description = "녹화 진행 상태와 일시정지/정지 버튼"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, "녹화 완료", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "녹화 파일 저장 완료 알림"
            }
        )
    }

    companion object {
        const val CHANNEL_RECORDING = "recording"
        const val CHANNEL_DONE = "done"
    }
}
