package com.modernchat.mobile.storage

import android.content.Context
import android.content.SharedPreferences

actual object Prefs {

    private const val FILE_NAME = "modernchat"

    private var prefs: SharedPreferences? = null

    /** 由宿主 Application 在 onCreate 时注入 */
    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
    }

    private fun require(): SharedPreferences? = prefs

    actual fun get(key: String): String {
        return require()?.getString(key, "") ?: ""
    }

    actual fun set(key: String, value: String) {
        require()?.edit()?.putString(key, value)?.apply()
    }
}