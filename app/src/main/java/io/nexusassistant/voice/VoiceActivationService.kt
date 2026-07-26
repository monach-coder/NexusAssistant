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
import io.nexusassistant.MainActivity
import io.nexusassistant.R
import io.nexusassistant.command.AssistantCommand
import io.nexusassistant.command.CommandRouter
import io.nexusassistant.execution.CommandExecutor
import io.nexusassistant.identity.Introduction
import io.nexusassistant.identity.IntroductionParser
import io.nexusassistant.identity.NotInstalledVoiceIdentityEngine
import io.nexusassistant.identity.VoiceProfileRegistry
import io.nexusassistant.memory.ConfidentialMemoryManager
import io.nexusassistant.safety.ChildSafetyPolicy
import io.nexusassistant.safety.ParentPolicyStore
import io.nexusassistant.text.ProofreadResult
import io.nexusassistant.text.RuleBasedRussianProofreader

/**
 * Visible foundation service for voice activation.
 *
 * Android SpeechRecognizer is used only as a temporary on-device prototype.
 * It will be replaced by a low-power keyword spotter without changing the
 * notification, command, proofreading, or safety state machines.
 */
class VoiceActivationService : Service() {
    private enum class Mode {
        WAKE_NAME,
        COMMAND,
        CONFIRM_TEXT,
    }

    private val handler = Handler(Looper.getMainLooper())
    private val router = CommandRouter()
    private val proofreader = RuleBasedRussianProofreader()
    private val introductionParser = IntroductionParser()
    private val voiceProfiles = VoiceProfileRegistry()
    private val voiceIdentityEngine = NotInstalledVoiceIdentityEngine()
    private lateinit var preferences: VoiceActivationPreferences
    private lateinit var speechInput: NexusLocalSpeechInput
    private lateinit var localTts: AndroidLocalTts
    private lateinit var executor: CommandExecutor
    private lateinit var confidentialMemory: ConfidentialMemoryManager
    private lateinit var wakePhraseParser: WakePhraseParser
    private var mode = Mode.WAKE_NAME
    private var pendingText: ProofreadResult? = null
    private var destroyed = false
    private var consecutiveErrors = 0
    private var nextListenDelayMs: Long? = null

    override fun onCreate() {
        super.onCreate()
        preferences = VoiceActivationPreferences(this)
        wakePhraseParser = WakePhraseParser(preferences.assistantName)
        speechInput = NexusLocalSpeechInput(this)
        localTts = AndroidLocalTts(this)
        executor = CommandExecutor(
            applicationContext,
            ParentPolicyStore(applicationContext),
            ChildSafetyPolicy(),
        )
        confidentialMemory = ConfidentialMemoryManager(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopVoiceActivation()
            return START_NOT_STICKY
        }

        preferences.isEnabled = true
        startVisibleForeground(
            title = "${preferences.assistantName} готов",
            text = "Микрофон включён локально · скажи «${preferences.assistantName}»",
        )
        scheduleListening()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        speechInput.destroy()
        localTts.destroy()
        super.onDestroy()
    }

    private fun scheduleListening(delayMs: Long = 350L) {
        if (destroyed || !preferences.isEnabled) return
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(::listenOnce, delayMs)
    }

    private fun listenOnce() {
        if (destroyed || !preferences.isEnabled) return
        if (!speechInput.isAvailable) {
            updateNotification(
                "${preferences.assistantName}: нужна локальная модель речи",
                "Открой приложение, чтобы увидеть состояние",
            )
            scheduleListening(10_000L)
            return
        }

        speechInput.listen(
            onReady = {
                val text = when (mode) {
                    Mode.WAKE_NAME -> "Слушаю имя локально · скажи «${preferences.assistantName}»"
                    Mode.COMMAND -> "Имя услышано · слушаю команду"
                    Mode.CONFIRM_TEXT -> "Проверка текста · скажи «да, пиши» или «нет»"
                }
                updateNotification("${preferences.assistantName} слушает", text)
            },
            onPartial = { partial ->
                updateNotification("${preferences.assistantName} слушает", "Распознаю: $partial")
            },
            onText = ::handleRecognizedText,
            onFinished = {
                val requestedDelay = nextListenDelayMs
                nextListenDelayMs = null
                scheduleListening(
                    requestedDelay ?: if (consecutiveErrors > 0) {
                        700L * consecutiveErrors.coerceAtMost(5)
                    } else {
                        350L
                    },
                )
            },
            reportError = {
                consecutiveErrors++
                updateNotification("${preferences.assistantName} слушает", "Тихо. Продолжаю через мгновение")
            },
        )
    }

    private fun handleRecognizedText(recognized: String) {
        consecutiveErrors = 0
        when (mode) {
            Mode.WAKE_NAME -> {
                val wakeMatch = wakePhraseParser.parse(recognized) ?: return
                val command = wakeMatch.command
                if (command == null) {
                    mode = Mode.COMMAND
                    updateNotification("${preferences.assistantName} услышал имя", "Теперь скажи команду")
                    localTts.speak("Я здесь. Что сделать?")
                    confidentialMemory.observeAssistantReply("Я здесь. Что сделать?")
                    nextListenDelayMs = 1_250L
                } else {
                    processCommand(command)
                }
            }
            Mode.COMMAND -> processCommand(recognized)
            Mode.CONFIRM_TEXT -> handleTextConfirmation(recognized)
        }
    }

    private fun processCommand(text: String) {
        confidentialMemory.observeChildUtterance(text)
        val introduction = introductionParser.parse(text)
        if (introduction != null) {
            beginIntroduction(introduction)
            return
        }

        when (val command = router.route(text)) {
            is AssistantCommand.TypeText -> beginProofread(command.text)
            else -> {
                val reply = executor.execute(command)
                localTts.speak(reply)
                confidentialMemory.observeAssistantReply(reply)
                updateNotification("${preferences.assistantName} выполнил команду", reply)
                mode = Mode.WAKE_NAME
                nextListenDelayMs = 1_500L
            }
        }
    }

    private fun beginIntroduction(introduction: Introduction) {
        voiceProfiles.prepareIntroduction(introduction)
        mode = Mode.WAKE_NAME
        val reply = if (voiceIdentityEngine.isReady) {
            "Очень приятно, ${introduction.displayName}. Теперь произнеси три короткие фразы, " +
                "чтобы я научился узнавать твой голос."
        } else {
            "Очень приятно, ${introduction.displayName}. Я понял, что это " +
                "${introduction.relationship}. Для постоянного узнавания голоса мне ещё нужен " +
                "локальный модуль голосового отпечатка. В облако запись не отправится."
        }
        updateNotification("Новое знакомство", reply)
        localTts.speak(reply)
        confidentialMemory.observeAssistantReply(reply)
        nextListenDelayMs = 2_500L
    }

    private fun beginProofread(text: String) {
        val result = proofreader.proofread(text)
        pendingText = result
        mode = Mode.CONFIRM_TEXT
        val changes = result.changes
            .takeIf { it.isNotEmpty() }
            ?.joinToString(", ")
            ?: "ошибок не нашёл"
        updateNotification(
            "Текст проверен",
            "«${result.corrected}» · скажи «да, пиши»",
        )
        localTts.speak(
            "Я проверил текст. Правильно так: ${result.corrected} " +
                "$changes. Скажи: да, пиши. Или: нет.",
        )
        confidentialMemory.observeAssistantReply(
            "Я проверил текст. Правильно так: ${result.corrected}",
        )
        nextListenDelayMs = 2_000L
    }

    private fun handleTextConfirmation(text: String) {
        confidentialMemory.observeChildUtterance(text)
        val normalized = text.lowercase()
        when {
            CONFIRM_WORDS.any(normalized::contains) -> {
                val result = pendingText
                if (result == null) {
                    resetToWakeName("Текст для вставки потерялся. Давай повторим.")
                    return
                }
                val reply = executor.execute(
                    AssistantCommand.TypeText(
                        text = result.corrected,
                        originalText = result.original,
                    ),
                )
                pendingText = null
                resetToWakeName(reply)
            }
            REJECT_WORDS.any(normalized::contains) -> {
                pendingText = null
                resetToWakeName("Хорошо, не пишу. Назови меня и продиктуй ещё раз.")
            }
            else -> {
                localTts.speak("Скажи: да, пиши. Или: нет.")
                nextListenDelayMs = 900L
            }
        }
    }

    private fun resetToWakeName(reply: String) {
        mode = Mode.WAKE_NAME
        localTts.speak(reply)
        confidentialMemory.observeAssistantReply(reply)
        updateNotification("${preferences.assistantName} готов", reply)
        nextListenDelayMs = 1_500L
    }

    private fun stopVoiceActivation() {
        preferences.isEnabled = false
        speechInput.destroy()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startVisibleForeground(title: String, text: String) {
        val notification = notification(title, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(title: String, text: String) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification(title, text))
    }

    private fun notification(title: String, text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VoiceActivationService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nexus_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setColor(Color.rgb(54, 215, 196))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(0, "Остановить", stopIntent).build())
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Голос Nexus Assistant",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Всегда показывает, когда помощник слушает фразу активации"
            setShowBadge(true)
            enableVibration(false)
            setSound(null, null)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_START = "io.nexusassistant.action.START_VOICE"
        const val ACTION_STOP = "io.nexusassistant.action.STOP_VOICE"
        private const val CHANNEL_ID = "nexus_voice_activation"
        private const val NOTIFICATION_ID = 1105
        private val CONFIRM_WORDS = setOf("да", "пиши", "верно", "правильно")
        private val REJECT_WORDS = setOf("нет", "не пиши", "отмена", "заново")
    }
}
