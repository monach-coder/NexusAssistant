/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.nexusassistant.command.CommandRouter
import io.nexusassistant.device.DeviceHealthMonitor
import io.nexusassistant.device.DeviceHealthNarrator
import io.nexusassistant.execution.CommandExecutor
import io.nexusassistant.safety.ChildSafetyPolicy
import io.nexusassistant.safety.ParentPolicyStore
import io.nexusassistant.voice.AndroidLocalTts
import io.nexusassistant.voice.AndroidOnDeviceSpeechInput

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var manualInput: EditText
    private lateinit var speechInput: AndroidOnDeviceSpeechInput
    private lateinit var localTts: AndroidLocalTts
    private lateinit var executor: CommandExecutor
    private val router = CommandRouter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        executor = CommandExecutor(
            applicationContext,
            ParentPolicyStore(applicationContext),
            ChildSafetyPolicy(),
        )
        speechInput = AndroidOnDeviceSpeechInput(applicationContext)
        localTts = AndroidLocalTts(applicationContext)
        setContentView(buildContent())
        showDeviceHealth()
    }

    override fun onDestroy() {
        speechInput.destroy()
        localTts.destroy()
        super.onDestroy()
    }

    private fun buildContent(): ScrollView {
        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(36), dp(28), dp(36))
            setBackgroundColor(Color.rgb(245, 242, 255))
        }

        content.addView(TextView(this).apply {
            text = "Nexus Assistant"
            textSize = 30f
            setTextColor(Color.rgb(43, 28, 84))
            gravity = Gravity.CENTER
        })
        content.addView(TextView(this).apply {
            text = "Локальный детский компаньон · фундамент 0.1"
            textSize = 16f
            setTextColor(Color.rgb(90, 76, 120))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(24))
        })

        status = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.rgb(39, 34, 50))
            setPadding(dp(18), dp(18), dp(18), dp(18))
            setBackgroundColor(Color.WHITE)
        }
        content.addView(
            status,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        content.addView(Button(this).apply {
            text = "Слушать локально"
            setOnClickListener { startListening() }
        }, fullWidth(dp(16)))

        manualInput = EditText(this).apply {
            hint = "Например: напиши привет"
            textSize = 17f
            minLines = 2
        }
        content.addView(manualInput, fullWidth(dp(10)))

        content.addView(Button(this).apply {
            text = "Выполнить команду"
            setOnClickListener { handleText(manualInput.text.toString()) }
        }, fullWidth(dp(10)))

        content.addView(Button(this).apply {
            text = "Включить голосовое управление экраном"
            setOnClickListener { startActivity(executor.accessibilitySettingsIntent()) }
        }, fullWidth(dp(10)))

        content.addView(TextView(this).apply {
            text = "В этой сборке нет разрешения INTERNET. Голос, команды и технические " +
                "данные обрабатываются только на планшете."
            textSize = 14f
            setTextColor(Color.rgb(76, 67, 92))
            setPadding(0, dp(22), 0, 0)
        })

        return ScrollView(this).apply { addView(content) }
    }

    private fun fullWidth(topMargin: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { setMargins(0, topMargin, 0, 0) }

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_AUDIO)
            return
        }
        status.text = "Слушаю…"
        speechInput.listen(
            onText = ::handleText,
            reportError = { status.text = it },
        )
    }

    private fun handleText(text: String) {
        if (text.isBlank()) return
        val reply = executor.execute(router.route(text))
        status.text = "Услышал: $text\n\n$reply"
        localTts.speak(reply)
    }

    private fun showDeviceHealth() {
        val snapshot = DeviceHealthMonitor(applicationContext).snapshot()
        val narrator = DeviceHealthNarrator()
        status.text = listOfNotNull(
            narrator.status(snapshot),
            narrator.warning(snapshot),
            "Локальный голос: ${if (speechInput.isAvailable) "готов" else "нужна модель"}",
        ).joinToString("\n")
    }

    companion object {
        private const val REQUEST_AUDIO = 100
    }
}
