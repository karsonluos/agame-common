package com.robining.games.frame.common

import android.app.Activity
import com.robining.games.frame.startup.StartUpContext
import com.tencent.mmkv.MMKV

object GameContext {
    val mmkv by lazy {
        MMKV.initialize(StartUpContext.context)
        MMKV.defaultMMKV()
    }
    var supportBgm = false
        private set

    var launchActivity: Class<out Activity>? = null

    fun init(supportBgm: Boolean = false) {
        this.supportBgm = supportBgm
    }

    fun <T : Activity> initLaunchActivity(launchActivityClazz: Class<T>) {
        launchActivity = launchActivityClazz
    }
}