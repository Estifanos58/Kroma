package com.example.platform.scheduling

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import com.example.domain.model.RotationTriggerMode
import java.util.Locale

data class BatteryHealthStatus(
    val isIgnoringBatteryOptimizations: Boolean,
    val manufacturer: String,
    val recommendation: String,
)

/**
 * Evaluates Dark Mode / Day-Night rotation triggers and reports OEM battery-optimization guidance.
 */
object RotationTriggerEvaluator {

    fun isTriggerSatisfied(
        mode: RotationTriggerMode,
        hourOfDay: Int,
        isSystemDarkMode: Boolean,
    ): Boolean {
        val hour = hourOfDay.coerceIn(0, 23)
        return when (mode) {
            RotationTriggerMode.ALWAYS -> true
            RotationTriggerMode.DARK_MODE_ONLY -> isSystemDarkMode
            RotationTriggerMode.NIGHT_HOURS -> hour >= 19 || hour < 7
            RotationTriggerMode.DAY_HOURS -> hour in 7..18
        }
    }

    fun isSystemDarkMode(context: Context): Boolean {
        val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    fun evaluateBatteryHealth(context: Context): BatteryHealthStatus {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoring = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        } else {
            true
        }
        val mfr = Build.MANUFACTURER.orEmpty().trim()
        val recommendation = oemTipFor(mfr, ignoring)
        return BatteryHealthStatus(
            isIgnoringBatteryOptimizations = ignoring,
            manufacturer = mfr.ifBlank { "Android" },
            recommendation = recommendation,
        )
    }

    internal fun oemTipFor(manufacturer: String, ignoringOptimizations: Boolean): String {
        if (ignoringOptimizations) {
            return "Unrestricted background execution is active. Scheduled rotations will run reliably."
        }
        val key = manufacturer.lowercase(Locale.US)
        return when {
            key.contains("samsung") -> "On Samsung, set Kroma's battery usage to Unrestricted and keep it out of Deep Sleeping Apps."
            key.contains("xiaomi") || key.contains("redmi") || key.contains("poco") ->
                "On Xiaomi/MIUI, enable Autostart and select No Restrictions in Battery Saver for Kroma."
            key.contains("oneplus") -> "On OnePlus, disable battery optimization for Kroma and allow background activity."
            key.contains("huawei") || key.contains("honor") ->
                "On Huawei/Honor, disable Manage Automatically under App Launch and allow background running."
            key.contains("oppo") || key.contains("realme") || key.contains("vivo") ->
                "Allow background activity and disable power-saving freezes for Kroma in App Battery settings."
            else -> "Allow unrestricted battery usage so Doze doesn't delay scheduled wallpaper rotations."
        }
    }
}
