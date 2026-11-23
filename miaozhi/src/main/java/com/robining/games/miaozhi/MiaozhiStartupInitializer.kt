package com.robining.games.miaozhi

import android.content.Context
import androidx.startup.Initializer
import com.robining.games.frame.startup.StartUpContext

/** Automatically applies Miaozhi business defaults to `:frame` on process startup. */
class MiaozhiStartupInitializer : Initializer<Unit> {
    override fun create(context: Context) {
        Miaozhi.applyToFrame(context.applicationContext)
    }

    override fun dependencies(): MutableList<Class<out Initializer<*>>> =
        mutableListOf(StartUpContext::class.java)
}
