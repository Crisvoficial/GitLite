package com.gitlite.app

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("gitlite_prefs", Context.MODE_PRIVATE)

    var token: String
        get() = sp.getString("pat_token", "") ?: ""
        set(value) = sp.edit().putString("pat_token", value.trim()).apply()

    var userLogin: String
        get() = sp.getString("user_login", "") ?: ""
        set(value) = sp.edit().putString("user_login", value).apply()

    var userName: String
        get() = sp.getString("user_name", "") ?: ""
        set(value) = sp.edit().putString("user_name", value).apply()

    var userAvatar: String
        get() = sp.getString("user_avatar", "") ?: ""
        set(value) = sp.edit().putString("user_avatar", value).apply()

    /** "system", "light" o "dark" */
    var themeMode: String
        get() = sp.getString("theme_mode", "system") ?: "system"
        set(value) = sp.edit().putString("theme_mode", value).apply()

    /** Índice de color de acento */
    var accentIndex: Int
        get() = sp.getInt("accent_index", 0)
        set(value) = sp.edit().putInt("accent_index", value).apply()

    /** Idioma destino para traducir ("es", "en", "pt", "fr", "it", "de") */
    var targetLang: String
        get() = sp.getString("target_lang", "es") ?: "es"
        set(value) = sp.edit().putString("target_lang", value).apply()

    /** App elegida con "Siempre" para abrir archivos ("" = preguntar cada vez) */
    var filePickerPkg: String
        get() = sp.getString("file_picker_pkg", "") ?: ""
        set(value) = sp.edit().putString("file_picker_pkg", value).apply()

    fun clearSession() {
        sp.edit()
            .remove("pat_token")
            .remove("user_login")
            .remove("user_name")
            .remove("user_avatar")
            .apply()
    }
}
