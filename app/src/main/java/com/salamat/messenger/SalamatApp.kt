package com.salamat.messenger

import android.app.Application

class SalamatApp : Application() {

    lateinit var session: Session
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        session = Session(this)
    }

    companion object {
        lateinit var instance: SalamatApp
            private set
    }
}
