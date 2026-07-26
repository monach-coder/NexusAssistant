/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.nexusassistant.command.AssistantCommand
import io.nexusassistant.command.CommandRouter
import io.nexusassistant.device.DeviceHealthMonitor
import io.nexusassistant.device.DeviceHealthNarrator
import io.nexusassistant.execution.CommandExecutor
import io.nexusassistant.location.AndroidDeviceLocationContext
import io.nexusassistant.safety.ChildSafetyPolicy
import io.nexusassistant.safety.ParentPolicyStore
import io.nexusassistant.text.RuleBasedRussianProofreader
import io.nexusassistant.ui.NexusEmblemView
import io.nexusassistant.voice.AndroidLocalTts
import io.nexusassistant.voice.AndroidOnDeviceSpeechInput
import io.nexusassistant.voice.VoiceActivationPreferences
import io.nexusassistant.voice.VoiceActivationService

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var voiceButton: Button
    private lateinit var manualInput: EditText
    private lateinit var speechInput: AndroidOnDeviceSpeechInput
    private lateinit var localTts: AndroidLocalTts
    private lateinit var executor: CommandExecutor
    private lateinit var voicePreferences: VoiceActivationPreferences
    private lateinit var parentPolicyStore: ParentPolicyStore
    private val router = CommandRouter()
    private val proofreader = RuleBasedRussianProofreader()

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_NexusAssistant)
        super.onCreate(savedInstanceState)

        parentPolicyStore = ParentPolicyStore(applicationContext)
        executor = CommandExecutor(
            applicationContext,
            parentPolicyStore,
            ChildSafetyPolicy(),
        )
        voicePreferences = VoiceActivationPreferences(applicationContext)
        speechInput = AndroidOnDeviceSpeechInput(applicationContext)
        localTts = AndroidLocalTts(applicationContext)
        setContentView(buildContent())
        showDeviceHealth()
    }

    override fun onResume() {
        super.onResume()
        if (::voiceButton.isInitialized) updateVoiceUi()
    }

    override fun onDestroy() {
        speechInput.destroy()
        localTts.destroy()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQUEST_VOICE -> {
                if (hasVoicePermissions()) startVoiceService()
                else status.text =
                    "Чтобы голос был честно виден и работал, разреши микрофон и уведомления."
            }
            REQUEST_LOCATION -> showLocationStatus()
        }
    }

    private fun buildContent(): ScrollView {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(38))
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(BG, Color.rgb(12, 20, 30), Color.rgb(8, 13, 20)),
            )
        }

        content.addView(NexusEmblemView(this), centered(156, 156))
        content.addView(title("NEXUS ASSISTANT", 28f, TEXT, 14))
        content.addView(title("детский локальный помощник", 14f, MUTED, 6))

        val wakeCard = verticalCard()
        wakeCard.addView(title("Скажи: «${voicePreferences.assistantName}»", 24f, AQUA, 0))
        wakeCard.addView(body("Помощник услышит имя, покажет это в шторке и будет ждать голосовую команду.", 14))
        voiceButton = actionButton("Включить голос по имени") { toggleVoiceActivation() }
        wakeCard.addView(voiceButton, fullWidth(18))
        content.addView(wakeCard, fullWidth(26))

        status = TextView(this).apply {
            textSize = 16f
            setTextColor(TEXT)
            setLineSpacing(0f, 1.12f)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = rounded(PANEL, LINE, 16)
        }
        content.addView(status, fullWidth(14))

        val writingCard = verticalCard()
        writingCard.addView(title("Голосовая грамотность", 20f, GOLD, 0))
        writingCard.addView(
            body(
                "Перед вставкой Нексус обязательно проверит орфографию и знаки препинания, " +
                    "прочитает правильный вариант и спросит: «Писать?»",
                12,
            ),
        )
        writingCard.addView(body("Пример: «Нексус, напиши мама я скоро приду»", 8, AQUA))
        content.addView(writingCard, fullWidth(14))

        val peopleCard = verticalCard()
        peopleCard.addView(title("Знакомство с близкими", 20f, AQUA, 0))
        peopleCard.addView(
            body(
                "Главный профиль принадлежит ребёнку. Он сможет сказать: " +
                    "«Нексус, познакомься, это мама Оля». После локального знакомства " +
                    "помощник узнаёт уверенно совпавший голос и всегда обращается по имени.",
                12,
            ),
        )
        peopleCard.addView(
            body(
                "Голос служит только для персонального обращения, но не заменяет родительский PIN.",
                8,
                GOLD,
            ),
        )
        content.addView(peopleCard, fullWidth(14))

        val parentCard = verticalCard()
        parentCard.addView(title("Настройка взрослого", 18f, TEXT, 0))
        parentCard.addView(
            secondaryButton("Разрешить проверенный голосовой ввод") {
                parentPolicyStore.setTextEntryEnabled(true)
                status.text = "Проверенный голосовой ввод разрешён взрослым. Парольные поля всегда закрыты."
            },
            fullWidth(12),
        )
        parentCard.addView(
            actionButton("Разрешения голосового управления экраном") {
                startActivity(executor.accessibilitySettingsIntent())
            },
            fullWidth(12),
        )
        parentCard.addView(
            secondaryButton("Разрешить район для погоды") {
                requestPermissions(
                    arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION),
                    REQUEST_LOCATION,
                )
            },
            fullWidth(10),
        )
        content.addView(parentCard, fullWidth(14))

        val testCard = verticalCard()
        testCard.addView(title("Проверка вручную", 17f, MUTED, 0))
        manualInput = EditText(this).apply {
            hint = "Например: напиши мама я скоро приду"
            setHintTextColor(Color.rgb(96, 116, 132))
            setTextColor(TEXT)
            textSize = 16f
            minLines = 2
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(Color.rgb(14, 22, 33), Color.rgb(44, 64, 86), 12)
        }
        testCard.addView(manualInput, fullWidth(12))
        testCard.addView(
            secondaryButton("Проверить и выполнить") {
                handleManualText(manualInput.text.toString())
            },
            fullWidth(10),
        )
        content.addView(testCard, fullWidth(14))

        content.addView(
            body(
                "Без рекламы и нашей телеметрии. Голос, проверка текста, команды и технические " +
                    "данные остаются на планшете.",
                22,
                MUTED,
            ).apply { gravity = Gravity.CENTER },
        )

        return ScrollView(this).apply {
            isFillViewport = true
            setBackgroundColor(BG)
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
    }

    private fun toggleVoiceActivation() {
        if (voicePreferences.isEnabled) stopVoiceService()
        else if (hasVoicePermissions()) startVoiceService()
        else requestVoicePermissions()
    }

    private fun requestVoicePermissions() {
        val permissions = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions += Manifest.permission.POST_NOTIFICATIONS
        }
        requestPermissions(permissions.toTypedArray(), REQUEST_VOICE)
    }

    private fun hasVoicePermissions(): Boolean {
        val microphoneGranted =
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val notificationsGranted =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        return microphoneGranted && notificationsGranted
    }

    private fun startVoiceService() {
        val intent = Intent(this, VoiceActivationService::class.java)
            .setAction(VoiceActivationService.ACTION_START)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
        voicePreferences.isEnabled = true
        updateVoiceUi()
        status.text = "Голос включён. Значок в шторке показывает, что ${voicePreferences.assistantName} слушает."
    }

    private fun stopVoiceService() {
        startService(
            Intent(this, VoiceActivationService::class.java)
                .setAction(VoiceActivationService.ACTION_STOP),
        )
        voicePreferences.isEnabled = false
        updateVoiceUi()
        status.text = "Голос остановлен. Значок прослушивания убран."
    }

    private fun updateVoiceUi() {
        val enabled = voicePreferences.isEnabled
        voiceButton.text = if (enabled) "Остановить прослушивание" else "Включить голос по имени"
        voiceButton.backgroundTintList = ColorStateList.valueOf(if (enabled) GOLD else AQUA)
        voiceButton.setTextColor(Color.rgb(8, 18, 24))
    }

    private fun handleManualText(text: String) {
        if (text.isBlank()) return
        val command = router.route(text)
        if (command is AssistantCommand.TypeText) {
            val checked = proofreader.proofread(command.text)
            status.text = buildString {
                append("Проверено: ")
                append(checked.corrected)
                append("\n")
                append(checked.changes.joinToString().ifBlank { "Ошибок не найдено." })
                append("\n\nДля голосовой вставки ребёнок ещё подтверждает правильный вариант.")
            }
            localTts.speak("Правильно так: ${checked.corrected}")
            return
        }
        val reply = executor.execute(command)
        status.text = "Команда: $text\n\n$reply"
        localTts.speak(reply)
    }

    private fun showDeviceHealth() {
        val snapshot = DeviceHealthMonitor(applicationContext).snapshot()
        val narrator = DeviceHealthNarrator()
        status.text = listOfNotNull(
            narrator.status(snapshot),
            narrator.warning(snapshot),
            "Локальный голос: ${if (speechInput.isAvailable) "готов" else "нужна модель"}",
            "Активация: ${if (voicePreferences.isEnabled) "слушает имя" else "выключена"}",
        ).joinToString("\n")
    }

    private fun showLocationStatus() {
        val granted = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            status.text = "Местоположение не разрешено. Погода будет недоступна."
            return
        }
        val snapshot = AndroidDeviceLocationContext(applicationContext).snapshot()
        status.text = if (snapshot == null) {
            "Доступ к примерному району разрешён. Жду первое системное определение места."
        } else {
            "Примерный район для погоды доступен. Точные координаты в память не записываются."
        }
    }

    private fun verticalCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(18), dp(18), dp(18))
        background = rounded(PANEL, LINE, 18)
    }

    private fun title(text: String, size: Float, color: Int, top: Int) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        if (top > 0) setPadding(0, dp(top), 0, 0)
    }

    private fun body(
        text: String,
        top: Int,
        color: Int = MUTED,
    ) = TextView(this).apply {
        this.text = text
        textSize = 14f
        setTextColor(color)
        setLineSpacing(0f, 1.12f)
        if (top > 0) setPadding(0, dp(top), 0, 0)
    }

    private fun actionButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 16f
        minHeight = dp(54)
        setTextColor(Color.rgb(8, 18, 24))
        backgroundTintList = ColorStateList.valueOf(AQUA)
        setOnClickListener { action() }
    }

    private fun secondaryButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 15f
        minHeight = dp(50)
        setTextColor(TEXT)
        backgroundTintList = ColorStateList.valueOf(Color.rgb(35, 54, 72))
        setOnClickListener { action() }
    }

    private fun rounded(fill: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(1), stroke)
    }

    private fun centered(width: Int, height: Int) = LinearLayout.LayoutParams(dp(width), dp(height)).apply {
        gravity = Gravity.CENTER_HORIZONTAL
    }

    private fun fullWidth(topMargin: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { setMargins(0, dp(topMargin), 0, 0) }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val REQUEST_VOICE = 100
        const val REQUEST_LOCATION = 101
        val BG = Color.rgb(11, 16, 24)
        val PANEL = Color.rgb(17, 28, 40)
        val LINE = Color.rgb(41, 64, 84)
        val TEXT = Color.rgb(238, 244, 248)
        val MUTED = Color.rgb(145, 162, 180)
        val AQUA = Color.rgb(54, 215, 196)
        val GOLD = Color.rgb(218, 185, 106)
    }
}
