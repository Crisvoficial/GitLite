package com.gitlite.app

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import android.view.WindowInsetsController

object ThemeHelper {
    fun getOverrideConfig(mode: String): Configuration? {
        val nightMask = when (mode) {
            "light" -> Configuration.UI_MODE_NIGHT_NO
            "dark" -> Configuration.UI_MODE_NIGHT_YES
            else -> return null
        }
        return Configuration().apply {
            uiMode = nightMask
        }
    }

    fun applyStatusBar(activity: Activity) {
        try {
            val uiMode = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val isDark = uiMode == Configuration.UI_MODE_NIGHT_YES
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val ctrl = activity.window.insetsController ?: return
                val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                ctrl.setSystemBarsAppearance(if (isDark) 0 else mask, mask)
            }
        } catch (_: Throwable) {
            // Ignorar en ROMs con comportamiento no estándar
        }
    }

    fun nextMode(current: String): String = when (current) {
        "system" -> "light"
        "light" -> "dark"
        else -> "system"
    }

    fun label(mode: String): String = when (mode) {
        "light" -> "Claro"
        "dark" -> "Oscuro"
        else -> "Sistema"
    }
}
