/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.voice

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import io.nexusassistant.MainActivity
import io.nexusassistant.R
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps the verified voice-pack transfer alive while the screen is off.
 *
 * The foreground notification makes the work visible. A time-bounded partial
 * wake lock keeps only the CPU awake; it does not keep the display on.
 */
class VoicePackDownloadService : Service() {
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "nexus-voice-pack-download")
    }
    private val workRunning = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var installer: VoicePackInstaller
    private var wakeLock: PowerManager.WakeLock? = null
    private var listenerAdded = false
    private val stateListener: (VoicePackInstallState) -> Unit = ::updateProgressNotification

    override fun onCreate() {
        super.onCreate()
        installer = VoicePackInstaller.get(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_DOWNLOAD) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        startVisibleForeground(
            notification(
                title = "Подготавливаю русский голос",
                text = "Проверяю сохранённую часть загрузки",
                ongoing = true,
            ),
        )
        if (!listenerAdded) {
            listenerAdded = true
            installer.addListener(stateListener)
        }
        if (!workRunning.compareAndSet(false, true)) return START_REDELIVER_INTENT

        val allowAnyNetwork = intent.getBooleanExtra(EXTRA_ALLOW_ANY_NETWORK, false)
        worker.execute {
            acquireCpuWakeLock()
            val finalState = try {
                installer.installInForeground(allowAnyNetwork)
            } finally {
                releaseCpuWakeLock()
                workRunning.set(false)
            }
            mainHandler.post {
                finishForegroundWork(finalState)
            }
        }
        return START_REDELIVER_INTENT
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (listenerAdded) installer.removeListener(stateListener)
        mainHandler.removeCallbacksAndMessages(null)
        releaseCpuWakeLock()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun acquireCpuWakeLock() {
        val powerManager = getSystemService(PowerManager::class.java)
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "$packageName:voice-pack-download",
        ).apply {
            setReferenceCounted(false)
            acquire(MAX_WAKE_LOCK_MS)
        }
    }

    private fun releaseCpuWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun updateProgressNotification(state: VoicePackInstallState) {
        val progressNotification = when (state) {
            VoicePackInstallState.NotInstalled -> notification(
                title = "Русский голос ожидает загрузки",
                text = "Нажми в приложении, чтобы начать",
                ongoing = true,
            )
            VoicePackInstallState.Installed -> notification(
                title = "Русский голос готов",
                text = "Распознавание и озвучивание теперь работают локально",
                ongoing = true,
            )
            is VoicePackInstallState.Downloading -> notification(
                title = "Загружаю русский голос · ${state.percent}%",
                text = "Экран можно выключить · при обрыве загрузка продолжится",
                progress = state.percent,
                ongoing = true,
            )
            VoicePackInstallState.Verifying -> notification(
                title = "Проверяю голосовой пакет",
                text = "Сверяю размер и SHA‑256",
                ongoing = true,
            )
            VoicePackInstallState.Installing -> notification(
                title = "Устанавливаю русский голос",
                text = "Переношу проверенные модели во внутреннее хранилище",
                ongoing = true,
            )
            is VoicePackInstallState.Failed -> notification(
                title = "Загрузка русского голоса остановлена",
                text = state.message,
                ongoing = true,
            )
        }
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, progressNotification)
    }

    private fun finishForegroundWork(state: VoicePackInstallState) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        val finalNotification = when (state) {
            VoicePackInstallState.Installed -> notification(
                title = "Русский голос установлен",
                text = "Nexus Assistant готов говорить и распознавать речь локально",
                ongoing = false,
            )
            is VoicePackInstallState.Failed -> notification(
                title = "Загрузка сохранена",
                text = state.message,
                ongoing = false,
            )
            else -> notification(
                title = "Загрузка русского голоса остановлена",
                text = "Открой Nexus Assistant, чтобы продолжить",
                ongoing = false,
            )
        }
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, finalNotification)
        stopSelf()
    }

    private fun startVisibleForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun notification(
        title: String,
        text: String,
        progress: Int? = null,
        ongoing: Boolean,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nexus_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setColor(Color.rgb(54, 215, 196))
            .setContentIntent(openIntent)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .apply {
                progress?.let { setProgress(100, it, false) }
            }
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Загрузка моделей Nexus Assistant",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Показывает загрузку и проверку локальных моделей"
            setShowBadge(true)
            enableVibration(false)
            setSound(null, null)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_DOWNLOAD = "io.nexusassistant.action.DOWNLOAD_VOICE_PACK"
        const val EXTRA_ALLOW_ANY_NETWORK = "allow_any_network"
        private const val CHANNEL_ID = "nexus_model_downloads"
        private const val NOTIFICATION_ID = 1106
        private const val MAX_WAKE_LOCK_MS = 2L * 60L * 60L * 1_000L
    }
}
