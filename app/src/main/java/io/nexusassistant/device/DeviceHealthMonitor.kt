/*
 * SPDX-License-Identifier: MPL-2.0
 */
package io.nexusassistant.device

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Environment
import android.os.PowerManager

data class DeviceHealthSnapshot(
    val batteryPercent: Int?,
    val isCharging: Boolean,
    val batteryTemperatureCelsius: Float?,
    val isPowerSaveMode: Boolean,
    val availableMemoryBytes: Long,
    val lowMemory: Boolean,
    val freeStorageBytes: Long,
)

class DeviceHealthMonitor(private val context: Context) {
    fun snapshot(): DeviceHealthSnapshot {
        val battery = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val rawTemperature = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1

        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val storage = Environment.getDataDirectory()

        return DeviceHealthSnapshot(
            batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else null,
            isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL,
            batteryTemperatureCelsius = rawTemperature
                .takeIf { it >= 0 }
                ?.let { it / 10f },
            isPowerSaveMode = context
                .getSystemService(PowerManager::class.java)
                .isPowerSaveMode,
            availableMemoryBytes = memory.availMem,
            lowMemory = memory.lowMemory,
            freeStorageBytes = storage.usableSpace,
        )
    }
}

class DeviceHealthNarrator {
    fun status(snapshot: DeviceHealthSnapshot): String {
        val charge = snapshot.batteryPercent?.let { "$it%" } ?: "неизвестен"
        val power = if (snapshot.isCharging) "идёт зарядка" else "работает от батареи"
        return "Заряд $charge, $power."
    }

    fun warning(snapshot: DeviceHealthSnapshot): String? = when {
        snapshot.batteryTemperatureCelsius != null &&
            snapshot.batteryTemperatureCelsius >= 45f ->
            "Планшет сильно нагрелся. Давай дадим ему немного отдохнуть."
        snapshot.batteryPercent != null &&
            snapshot.batteryPercent <= 10 &&
            !snapshot.isCharging ->
            "Осталось ${snapshot.batteryPercent} процентов. Пора поставить планшет на зарядку."
        snapshot.batteryPercent != null &&
            snapshot.batteryPercent <= 20 &&
            !snapshot.isCharging ->
            "Заряд уже ${snapshot.batteryPercent} процентов. Скоро понадобится зарядка."
        snapshot.lowMemory ->
            "Планшету не хватает свободной памяти. Я временно уменьшу свою нагрузку."
        snapshot.freeStorageBytes < 1_000_000_000L ->
            "На планшете осталось мало места. Лучше попросить взрослого проверить хранилище."
        else -> null
    }
}

