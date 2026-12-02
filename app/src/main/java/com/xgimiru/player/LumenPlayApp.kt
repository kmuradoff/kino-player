package com.xgimiru.player

import android.app.Application
import com.xgimiru.player.ui.Str

/** Lumen Play's process: interface texts are read from the resources from the first moment ([Str]). */
class LumenPlayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Str.init(this)
    }
}
