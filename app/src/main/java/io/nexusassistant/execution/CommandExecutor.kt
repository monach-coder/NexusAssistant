/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.execution

import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.provider.Settings
import io.nexusassistant.accessibility.NexusAccessibilityService
import io.nexusassistant.command.AssistantCommand
import io.nexusassistant.safety.ChildSafetyPolicy
import io.nexusassistant.safety.ParentPolicyStore
import io.nexusassistant.safety.SafetyVerdict
import java.util.Locale

class CommandExecutor(
    private val context: Context,
    private val parentPolicyStore: ParentPolicyStore,
    private val safetyPolicy: ChildSafetyPolicy,
) {
    fun execute(command: AssistantCommand): String = when (command) {
        is AssistantCommand.Conversation ->
            "Разговорная локальная нейросеть будет подключена на следующем этапе."
        is AssistantCommand.OpenApp -> openApp(command)
        is AssistantCommand.TypeText -> act(
            command,
            action = { NexusAccessibilityService.typeText(command.text) },
            success = "Готово, написал.",
            unavailable = "Сначала включи мою службу голосового управления.",
        )
        is AssistantCommand.ClickText -> act(
            command,
            action = { NexusAccessibilityService.clickText(command.label) },
            success = "Нажал.",
            unavailable = "Я не нашёл такую кнопку или мне не разрешено её нажать.",
        )
        is AssistantCommand.WebSearch -> {
            val decision = safetyPolicy.evaluate(command, parentPolicyStore.read())
            if (decision.verdict != SafetyVerdict.ALLOW) decision.childMessage
            else "Интернет-поиск будет подключён только через детский безопасный контур."
        }
    }

    fun accessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun openApp(command: AssistantCommand.OpenApp): String {
        val match = findLaunchableApp(command.appName)
            ?: return "Я не нашёл приложение «${command.appName}»."
        val decision = safetyPolicy.evaluate(
            command,
            parentPolicyStore.read(),
            resolvedPackage = match.activityInfo.packageName,
        )
        if (decision.verdict != SafetyVerdict.ALLOW) return decision.childMessage

        val launch = context.packageManager
            .getLaunchIntentForPackage(match.activityInfo.packageName)
            ?: return "Это приложение нельзя открыть обычным способом."
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return "Открываю ${match.loadLabel(context.packageManager)}."
    }

    private fun act(
        command: AssistantCommand,
        action: () -> Boolean,
        success: String,
        unavailable: String,
    ): String {
        val decision = safetyPolicy.evaluate(command, parentPolicyStore.read())
        if (decision.verdict != SafetyVerdict.ALLOW) return decision.childMessage
        return if (action()) success else unavailable
    }

    private fun findLaunchableApp(requestedName: String): ResolveInfo? {
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val normalized = requestedName.lowercase(Locale.forLanguageTag("ru-RU"))
        return context.packageManager
            .queryIntentActivities(launchIntent, 0)
            .sortedBy { it.loadLabel(context.packageManager).toString().length }
            .firstOrNull {
                it.loadLabel(context.packageManager)
                    .toString()
                    .lowercase(Locale.forLanguageTag("ru-RU"))
                    .contains(normalized)
            }
    }
}

