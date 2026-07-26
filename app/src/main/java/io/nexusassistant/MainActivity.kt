/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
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
import io.nexusassistant.voice.NexusLocalSpeechInput
import io.nexusassistant.voice.VoicePackInstallState
import io.nexusassistant.voice.VoicePackInstaller
import io.nexusassistant.voice.VoicePackStore
import io.nexusassistant.voice.VoiceActivationPreferences
import io.nexusassistant.voice.VoiceActivationService

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var voiceButton: Button
    private lateinit var voicePackButton: Button
    private lateinit var voicePackStatus: TextView
    private lateinit var verifiedInputButton: Button
    private lateinit var verifiedInputStatus: TextView
    private lateinit var manualInput: EditText
    private lateinit var speechInput: NexusLocalSpeechInput
    private lateinit var localTts: AndroidLocalTts
    private lateinit var executor: CommandExecutor
    private lateinit var voicePreferences: VoiceActivationPreferences
    private lateinit var parentPolicyStore: ParentPolicyStore
    private lateinit var voicePackInstaller: VoicePackInstaller
    private var pendingVoicePackAllowAnyNetwork = false
    private val router = CommandRouter()
    private val proofreader = RuleBasedRussianProofreader()
    private val voicePackListener: (VoicePackInstallState) -> Unit = { state ->
        if (::voicePackButton.isInitialized) {
            updateVoicePackUi(state)
            updateVoiceUi()
        }
    }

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
        voicePackInstaller = VoicePackInstaller.get(applicationContext)
        speechInput = NexusLocalSpeechInput(applicationContext)
        localTts = AndroidLocalTts(applicationContext)
        setContentView(buildContent())
        showDeviceHealth()
    }

    override fun onResume() {
        super.onResume()
        voicePackInstaller.addListener(voicePackListener)
        if (::voiceButton.isInitialized) updateVoiceUi()
        if (::verifiedInputButton.isInitialized) updateVerifiedInputUi()
    }

    override fun onPause() {
        voicePackInstaller.removeListener(voicePackListener)
        super.onPause()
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
            REQUEST_VOICE_PACK -> {
                if (hasNotificationPermission()) {
                    startVoicePackDownload(pendingVoicePackAllowAnyNetwork)
                } else voicePackStatus.text =
                    "Нужно разрешить уведомления: загрузка работает в фоне и всегда видна в шторке."
            }
        }
    }

    private fun buildContent(): ScrollView {
        val wideLayout = shouldUseWideLayout()
        val horizontalPadding = if (wideLayout) 28 else 16
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(horizontalPadding), dp(24), dp(horizontalPadding), dp(38))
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

        status = TextView(this).apply {
            textSize = 16f
            setTextColor(TEXT)
            setLineSpacing(0f, 1.12f)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = rounded(PANEL, LINE, 16)
        }

        val voicePackCard = verticalCard()
        voicePackCard.addView(title("Локальный русский голос", 20f, GOLD, 0))
        voicePackStatus = body("", 12, MUTED)
        voicePackCard.addView(voicePackStatus)
        voicePackButton = secondaryButton("Скачать русский голос") {
            confirmVoicePackDownload()
        }
        voicePackCard.addView(voicePackButton, fullWidth(12))
        updateVoicePackUi(voicePackInstaller.state)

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

        val parentCard = verticalCard()
        parentCard.addView(title("Настройка взрослого", 18f, TEXT, 0))
        verifiedInputStatus = body("", 10, MUTED)
        parentCard.addView(verifiedInputStatus)
        verifiedInputButton = secondaryButton("") { toggleVerifiedInput() }
        parentCard.addView(verifiedInputButton, fullWidth(12))
        parentCard.addView(
            actionButton("Открыть системный доступ к экрану") {
                startActivity(executor.accessibilitySettingsIntent())
            },
            fullWidth(12),
        )
        parentCard.addView(
            body(
                "Для вставки текста в другое приложение нужны оба разрешения: " +
                    "родительское выше и системная служба Nexus Assistant.",
                8,
                MUTED,
            ),
        )
        updateVerifiedInputUi()
        parentCard.addView(
            secondaryButton("Разрешить район для погоды") {
                requestPermissions(
                    arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION),
                    REQUEST_LOCATION,
                )
            },
            fullWidth(10),
        )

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

        addResponsivePair(content, wakeCard, status, 26, wideLayout)
        addResponsivePair(content, voicePackCard, writingCard, 14, wideLayout)
        addResponsivePair(content, peopleCard, parentCard, 14, wideLayout)
        content.addView(testCard, fullWidth(14))

        content.addView(
            body(
                "Без рекламы и нашей телеметрии. Голос, проверка текста, команды и технические " +
                    "данные остаются на устройстве.",
                22,
                MUTED,
            ).apply { gravity = Gravity.CENTER },
        )

        return ScrollView(this).apply {
            id = R.id.nexus_root_scroll
            isFillViewport = true
            isSaveEnabled = true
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

    private fun confirmVoicePackDownload() {
        if (voicePackInstaller.state is VoicePackInstallState.Installed) return
        AlertDialog.Builder(this)
            .setTitle("Скачать русский голос?")
            .setMessage(
                "Пакет занимает около 140 МБ. Он скачивается из нашего GitHub Release, " +
                    "проверяется по SHA‑256 и после установки работает без интернета. " +
                    "Экран можно выключить — загрузка продолжится в фоне.\n\n" +
                    "Можно выбрать Wi‑Fi или любую доступную сеть. Во втором случае " +
                    "приложение может использовать около 140 МБ мобильного трафика.",
            )
            .setNegativeButton("Не сейчас", null)
            .setPositiveButton("Скачать по Wi‑Fi") { _, _ ->
                requestVoicePackDownload(allowAnyNetwork = false)
            }
            .setNeutralButton("Через любую сеть") { _, _ ->
                requestVoicePackDownload(allowAnyNetwork = true)
            }
            .show()
    }

    private fun requestVoicePackDownload(allowAnyNetwork: Boolean) {
        pendingVoicePackAllowAnyNetwork = allowAnyNetwork
        if (hasNotificationPermission()) {
            startVoicePackDownload(allowAnyNetwork)
        } else {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQUEST_VOICE_PACK,
            )
        }
    }

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun startVoicePackDownload(allowAnyNetwork: Boolean) {
        voicePackInstaller.install(allowAnyNetwork)
        voicePackStatus.text =
            if (allowAnyNetwork) {
                "Запускаю фоновую загрузку через доступную сеть, включая мобильную. " +
                    "Её ход будет виден в шторке; экран можно выключить."
            } else {
                "Запускаю фоновую загрузку по Wi‑Fi. Её ход будет виден в шторке; " +
                    "экран можно выключить."
            }
    }

    private fun updateVoicePackUi(state: VoicePackInstallState) {
        when (state) {
            VoicePackInstallState.NotInstalled -> {
                voicePackStatus.text =
                    "Лёгкий установщик не содержит тяжёлых моделей. Скачай пакет один раз — " +
                        "после этого распознавание и красивый русский голос работают локально."
                voicePackButton.text = "Скачать русский голос · 140 МБ"
                voicePackButton.isEnabled = true
            }
            VoicePackInstallState.Installed -> {
                voicePackStatus.text =
                    "Установлен. Русская речь распознаётся и озвучивается локально."
                voicePackButton.text = "Русский голос установлен"
                voicePackButton.isEnabled = false
            }
            is VoicePackInstallState.Downloading -> {
                voicePackStatus.text =
                    "Скачиваю пакет в фоне: ${state.percent}%. Экран можно выключить; " +
                        "при обрыве продолжу с сохранённого места."
                voicePackButton.text = "Загрузка ${state.percent}%"
                voicePackButton.isEnabled = false
            }
            VoicePackInstallState.Verifying -> {
                voicePackStatus.text = "Проверяю подпись версии и SHA‑256."
                voicePackButton.text = "Проверка пакета"
                voicePackButton.isEnabled = false
            }
            VoicePackInstallState.Installing -> {
                voicePackStatus.text = "Устанавливаю модели во внутреннее защищённое хранилище."
                voicePackButton.text = "Установка"
                voicePackButton.isEnabled = false
            }
            is VoicePackInstallState.Failed -> {
                voicePackStatus.text = state.message
                voicePackButton.text = "Повторить загрузку"
                voicePackButton.isEnabled = true
            }
        }
    }

    private fun shouldUseWideLayout(): Boolean {
        val configuration = resources.configuration
        return configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            configuration.screenWidthDp >= TABLET_MIN_WIDTH_DP
    }

    private fun toggleVerifiedInput() {
        val enabled = !parentPolicyStore.read().textEntryEnabled
        parentPolicyStore.setTextEntryEnabled(enabled)
        updateVerifiedInputUi()

        if (!enabled) {
            status.text = "Проверенный голосовой ввод запрещён взрослым."
            AlertDialog.Builder(this)
                .setTitle("Голосовой ввод запрещён")
                .setMessage("Нексус больше не сможет вставлять продиктованный текст в другие приложения.")
                .setPositiveButton("Понятно", null)
                .show()
            return
        }

        status.text =
            "Проверенный голосовой ввод разрешён. Парольные поля всегда остаются закрытыми."
        AlertDialog.Builder(this)
            .setTitle("Голосовой ввод разрешён")
            .setMessage(
                "Родительское разрешение сохранено. Чтобы Нексус действительно вставлял " +
                    "проверенный текст в другие приложения, включи системную службу " +
                    "«Nexus Assistant · голосовое управление». Парольные поля всегда закрыты.",
            )
            .setNegativeButton("Позже", null)
            .setPositiveButton("Открыть настройки") { _, _ ->
                startActivity(executor.accessibilitySettingsIntent())
            }
            .show()
    }

    private fun updateVerifiedInputUi() {
        if (!::verifiedInputButton.isInitialized || !::verifiedInputStatus.isInitialized) return
        val enabled = parentPolicyStore.read().textEntryEnabled
        verifiedInputStatus.text = if (enabled) {
            "Разрешение взрослого: ВКЛЮЧЕНО. Проверка орфографии и подтверждение ребёнком обязательны."
        } else {
            "Разрешение взрослого: ВЫКЛЮЧЕНО. Нексус не может вставлять текст в другие приложения."
        }
        verifiedInputStatus.setTextColor(if (enabled) AQUA else MUTED)
        verifiedInputButton.text =
            if (enabled) "Запретить проверенный голосовой ввод"
            else "Разрешить проверенный голосовой ввод"
        verifiedInputButton.backgroundTintList =
            ColorStateList.valueOf(if (enabled) Color.rgb(48, 82, 75) else Color.rgb(35, 54, 72))
    }

    private fun addResponsivePair(
        parent: LinearLayout,
        first: View,
        second: View,
        topMargin: Int,
        wideLayout: Boolean,
    ) {
        if (!wideLayout) {
            parent.addView(first, fullWidth(topMargin))
            parent.addView(second, fullWidth(CARD_GAP_DP))
            return
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        row.addView(first, weightedCard(endMargin = CARD_GAP_DP / 2))
        row.addView(second, weightedCard(startMargin = CARD_GAP_DP / 2))
        parent.addView(row, fullWidth(topMargin))
    }

    private fun weightedCard(
        startMargin: Int = 0,
        endMargin: Int = 0,
    ) = LinearLayout.LayoutParams(
        0,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        1f,
    ).apply {
        marginStart = dp(startMargin)
        marginEnd = dp(endMargin)
    }

    private fun toggleVoiceActivation() {
        if (voicePreferences.isEnabled) {
            stopVoiceService()
            return
        }
        if (!VoicePackStore(applicationContext).isInstalled) {
            status.text =
                "Голосовая модель ещё не установлена. Сначала скачай «Локальный русский голос» — " +
                    "без неё значок службы может быть виден, но распознавать речь нечем."
            voicePackStatus.text =
                "Нужен локальный пакет речи. Нажми кнопку загрузки; экран после этого можно выключить."
            return
        }
        if (hasVoicePermissions()) startVoiceService()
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
        if (!VoicePackStore(applicationContext).isInstalled) {
            status.text =
                "Голос не запущен: локальная русская модель речи ещё не установлена."
            return
        }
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
        val voicePackReady = VoicePackStore(applicationContext).isInstalled
        voiceButton.text = when {
            enabled -> "Остановить прослушивание"
            !voicePackReady -> "Сначала установить русский голос"
            else -> "Включить голос по имени"
        }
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
        const val REQUEST_VOICE_PACK = 102
        const val TABLET_MIN_WIDTH_DP = 600
        const val CARD_GAP_DP = 14
        val BG = Color.rgb(11, 16, 24)
        val PANEL = Color.rgb(17, 28, 40)
        val LINE = Color.rgb(41, 64, 84)
        val TEXT = Color.rgb(238, 244, 248)
        val MUTED = Color.rgb(145, 162, 180)
        val AQUA = Color.rgb(54, 215, 196)
        val GOLD = Color.rgb(218, 185, 106)
    }
}
