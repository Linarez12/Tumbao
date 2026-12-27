package com.osbin.tumbao

import android.app.Application
import com.osbin.tumbao.data.Library
import com.osbin.tumbao.data.MusicRepo

class TumbaoApp : Application() {
    lateinit var repo: MusicRepo
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        CrashLog.install(this)
        com.osbin.tumbao.data.NetworkState.start(this)
        repo = MusicRepo(Library(this), this)
        com.osbin.tumbao.data.Sesion.revisar()
    }

    companion object {
        lateinit var instance: TumbaoApp
            private set
        val repo get() = instance.repo
    }
}
