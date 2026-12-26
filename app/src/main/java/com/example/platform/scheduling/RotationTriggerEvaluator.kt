package com.example.platform.scheduling

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.example.domain.model.RotationTriggerMode
import java.util.Locale

data class BatteryHealthStatus(
    val isIgnoringBatteryOptimizations: Boolean,
    val manufacturer: String,
    val recommendation: String,
    val brand: String = "",
    val oemDisplayName: String = manufacturer,
    val steps: List<String> = emptyList(),
    val isAggressiveOem: Boolean = false,
)

/**
 * Evaluates Dark Mode / Day-Night rotation triggers and reports OEM battery-optimization guidance,
 * including Tecno (HiOS), Infinix (XOS), and itel (itelOS) devices.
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
        val brand = Build.BRAND.orEmpty().trim()
        val displayName = oemDisplayNameFor(mfr, brand)
        val aggressive = isAggressiveOem(mfr, brand)
        val recommendation = oemTipFor(mfr, ignoring, brand)
        val steps = if (ignoring && !aggressive) emptyList() else checklistFor(mfr, brand, ignoring)
        return BatteryHealthStatus(
            isIgnoringBatteryOptimizations = ignoring,
            manufacturer = mfr.ifBlank { "Android" },
            recommendation = recommendation,
            brand = brand,
            oemDisplayName = displayName,
            steps = steps,
            isAggressiveOem = aggressive,
        )
    }

    fun isTranssionOem(manufacturer: String, brand: String = ""): Boolean {
        val key = "${manufacturer.lowercase(Locale.US)} ${brand.lowercase(Locale.US)}"
        return key.contains("tecno") ||
            key.contains("infinix") ||
            key.contains("itel") ||
            key.contains("transsion")
    }

    fun isAggressiveOem(manufacturer: String, brand: String = ""): Boolean {
        if (isTranssionOem(manufacturer, brand)) return true
        val key = "${manufacturer.lowercase(Locale.US)} ${brand.lowercase(Locale.US)}"
        return key.contains("xiaomi") ||
            key.contains("redmi") ||
            key.contains("poco") ||
            key.contains("huawei") ||
            key.contains("honor") ||
            key.contains("oppo") ||
            key.contains("realme") ||
            key.contains("vivo") ||
            key.contains("oneplus") ||
            key.contains("samsung")
    }

    fun oemDisplayNameFor(manufacturer: String, brand: String = ""): String {
        val combined = "${manufacturer.lowercase(Locale.US)} ${brand.lowercase(Locale.US)}"
        return when {
            combined.contains("tecno") -> "Tecno · HiOS"
            combined.contains("infinix") -> "Infinix · XOS"
            combined.contains("itel") -> "itel · itelOS"
            combined.contains("transsion") -> "Transsion"
            manufacturer.isNotBlank() -> manufacturer
            brand.isNotBlank() -> brand
            else -> "Android"
        }
    }

    internal fun oemTipFor(
        manufacturer: String,
        ignoringOptimizations: Boolean,
        brand: String = "",
    ): String {
        val key = "${manufacturer.lowercase(Locale.US)} ${brand.lowercase(Locale.US)}"
        if (ignoringOptimizations) {
            return if (isTranssionOem(manufacturer, brand)) {
                "Android battery optimization is disabled. Also double-check Phone Master / Auto-start so HiOS, XOS, or itelOS doesn't stop background rotation."
            } else {
                "Unrestricted background execution is active. Scheduled rotations will run reliably."
            }
        }
        return when {
            key.contains("tecno") ->
                "On Tecno (HiOS), allow Kroma in Phone Master → Auto-start, set Battery to Unrestricted, and turn off Power Marathon freezing."
            key.contains("infinix") ->
                "On Infinix (XOS), enable Auto-start in Phone Master, allow background running in Battery Lab, and set Battery to Unrestricted."
            key.contains("itel") ->
                "On itel (itelOS), allow Auto-start and background activity in Phone Master / Battery settings so rotation keeps running."
            key.contains("transsion") ->
                "On Tecno/Infinix/itel devices, enable Auto-start in Phone Master and set Kroma's battery usage to Unrestricted."
            key.contains("samsung") ->
                "On Samsung, set Kroma's battery usage to Unrestricted and keep it out of Deep Sleeping Apps."
            key.contains("xiaomi") || key.contains("redmi") || key.contains("poco") ->
                "On Xiaomi/MIUI, enable Autostart and select No Restrictions in Battery Saver for Kroma."
            key.contains("oneplus") ->
                "On OnePlus, disable battery optimization for Kroma and allow background activity."
            key.contains("huawei") || key.contains("honor") ->
                "On Huawei/Honor, disable Manage Automatically under App Launch and allow background running."
            key.contains("oppo") || key.contains("realme") || key.contains("vivo") ->
                "Allow background activity and disable power-saving freezes for Kroma in App Battery settings."
            else -> "Allow unrestricted battery usage so Doze doesn't delay scheduled wallpaper rotations."
        }
    }

    fun checklistFor(
        manufacturer: String,
        brand: String = "",
        ignoringOptimizations: Boolean = false,
    ): List<String> {
        val steps = mutableListOf<String>()
        if (!ignoringOptimizations) {
            steps += "Set Kroma's Battery usage to Unrestricted / Don't optimize."
        }
        if (isTranssionOem(manufacturer, brand)) {
            steps += "Open Phone Master → Auto-start Management → turn Kroma ON."
            steps += "In Battery / Power Marathon, allow background activity for Kroma."
            steps += "Lock Kroma in the Recents screen so cleaning apps won't stop it."
        } else {
            val key = "${manufacturer.lowercase(Locale.US)} ${brand.lowercase(Locale.US)}"
            when {
                key.contains("xiaomi") || key.contains("redmi") || key.contains("poco") -> {
                    steps += "Enable Autostart in Security → Permissions → Autostart."
                    steps += "Set Battery Saver for Kroma to No Restrictions."
                }
                key.contains("samsung") -> {
                    steps += "Add Kroma to Never sleeping apps under Battery → Background usage limits."
                }
                key.contains("huawei") || key.contains("honor") -> {
                    steps += "Turn off Manage automatically in App Launch and enable Auto-launch & Run in background."
                }
                key.contains("oppo") || key.contains("realme") || key.contains("vivo") -> {
                    steps += "Enable Allow background activity / Auto-start in App Battery settings."
                }
            }
        }
        return steps
    }

    /**
     * Ordered list of safe, permission-free settings intents.
     * Deliberately avoids ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS to remain Play Policy compliant.
     */
    fun buildBatterySettingsIntents(
        packageName: String,
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty(),
    ): List<Intent> {
        val intents = mutableListOf<Intent>()
        if (isTranssionOem(manufacturer, brand)) {
            listOf(
                ComponentName("com.transsion.phonemanager", "com.itel.autobootmanager.activity.AutoBootMgrActivity"),
                ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity"),
                ComponentName("com.cyin.himgr", "com.cyin.himgr.autostart.AutoStartActivity"),
                ComponentName("com.transsion.power", "com.transsion.power.activity.PowerManagerActivity"),
            ).forEach { component ->
                intents += Intent().setComponent(component)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            intents += Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
        intents += Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        return intents
    }

    fun launchBatterySettings(
        context: Context,
        preferAppDetails: Boolean = false,
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty(),
    ): Boolean {
        if (preferAppDetails) {
            val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
            }
            return runCatching { context.startActivity(details) }.isSuccess
        }
        val pm = context.packageManager
        val candidates = buildBatterySettingsIntents(
            packageName = context.packageName,
            manufacturer = manufacturer,
            brand = brand,
        )
        for (intent in candidates) {
            val resolvable = runCatching { intent.resolveActivity(pm) != null }.getOrDefault(false)
            if (resolvable && runCatching { context.startActivity(intent) }.isSuccess) {
                return true
            }
        }
        return false
    }
}

