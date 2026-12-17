package com.modernchat.mobile

import android.app.Application
import com.modernchat.mobile.storage.ChatCache
import com.modernchat.mobile.storage.Prefs

class KRApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        ChatCache.init(this)
    }

    companion object {
        lateinit var instance: Application
            private set
    }
}