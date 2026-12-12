package com.example.data.stage11

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ExportGuardLevel {
    OK,
    WARNING,
    BLOCKED
}

data class DevicePowerThermalState(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val batteryTempCelsius: Float = 28.0f,
    val thermalStatusCode: Int = 0,
    val thermalLabelAr: String = "طبيعية",
    val isHeavyThermalThrottle: Boolean = false,
    val isLowBattery: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class ExportGuardDecision(
    val allowed: Boolean,
    val level: ExportGuardLevel,
    val messageAr: String
)

class ThermalAndBatteryGuard(private val context: Context) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(readCurrentSnapshot())
    val state: StateFlow<DevicePowerThermalState> = _state.asStateFlow()

    fun refreshNow(): DevicePowerThermalState {
        val snap = readCurrentSnapshot()
        _state.value = snap
        return snap
    }

    fun evaluateExportSafety(
        thermalSafeGuardEnabled: Boolean,
        chargingOnlyMode: Boolean,
        isHeavyTask: Boolean = true,
        snapshot: DevicePowerThermalState = refreshNow()
    ): ExportGuardDecision {
        if (chargingOnlyMode && isHeavyTask && !snapshot.isCharging) {
            return ExportGuardDecision(
                allowed = false,
                level = ExportGuardLevel.BLOCKED,
                messageAr = "وضع التصدير أثناء الشحن فقط مفعّل — وصّل الشاحن أو أوقف الخيار من الإعدادات (${snapshot.batteryPercent}%)"
            )
        }
        if (thermalSafeGuardEnabled && isHeavyTask) {
            if (snapshot.isHeavyThermalThrottle || snapshot.batteryTempCelsius >= CRITICAL_TEMP_C) {
                return ExportGuardDecision(
                    allowed = false,
                    level = ExportGuardLevel.BLOCKED,
                    messageAr = "الحماية الحرارية نشطة: حرارة الجهاز مرتفعة (${formatTemp(snapshot.batteryTempCelsius)}°C / ${snapshot.thermalLabelAr}) — انتظر ليبرد الجهاز لتفادي سقوط الإطارات"
                )
            }
            if (snapshot.isLowBattery && !snapshot.isCharging) {
                return ExportGuardDecision(
                    allowed = false,
                    level = ExportGuardLevel.BLOCKED,
                    messageAr = "البطارية منخفضة جداً (${snapshot.batteryPercent}%) — تم إيقاف التصدير الطويل مؤقتاً لحماية الملف من التلف"
                )
            }
            if (snapshot.batteryTempCelsius >= WARN_TEMP_C) {
                return ExportGuardDecision(
                    allowed = true,
                    level = ExportGuardLevel.WARNING,
                    messageAr = "تنبيه حراري: درجة حرارة البطارية ${formatTemp(snapshot.batteryTempCelsius)}°C — يُفضل التصدير في مكان جيد التهوية"
                )
            }
        }
        return ExportGuardDecision(
            allowed = true,
            level = ExportGuardLevel.OK,
            messageAr = "حالة الطاقة والحرارة ممتازة (${snapshot.batteryPercent}% • ${formatTemp(snapshot.batteryTempCelsius)}°C)"
        )
    }

    private fun readCurrentSnapshot(): DevicePowerThermalState {
        val batteryIntent = runCatching {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 100

        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val rawTempTenths = batteryIntent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280) ?: 280
        val tempC = (rawTempTenths / 10f).coerceIn(-10f, 95f)

        val thermalStatus = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
            }.getOrDefault(0)
        } else {
            0
        }

        val thermalLabel = when (thermalStatus) {
            0 -> "طبيعية"
            1 -> "دفء خفيف"
            2 -> "متوسطة"
            3 -> "مرتفعة (Severe)"
            4 -> "حرجة (Critical)"
            5, 6 -> "طوارئ حرارية"
            else -> "طبيعية"
        }

        val isHeavyThermal = thermalStatus >= 3 || tempC >= CRITICAL_TEMP_C
        val isLowBattery = batteryPct in 1..LOW_BATTERY_THRESHOLD_PCT

        return DevicePowerThermalState(
            batteryPercent = batteryPct,
            isCharging = isCharging,
            batteryTempCelsius = tempC,
            thermalStatusCode = thermalStatus,
            thermalLabelAr = thermalLabel,
            isHeavyThermalThrottle = isHeavyThermal,
            isLowBattery = isLowBattery,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    private fun formatTemp(c: Float): String = String.format(java.util.Locale.US, "%.1f", c)

    companion object {
        const val WARN_TEMP_C = 39.5f
        const val CRITICAL_TEMP_C = 43.0f
        const val LOW_BATTERY_THRESHOLD_PCT = 15
    }
}
