package com.manishsubah.freesetu

import android.app.Application
import com.manishsubah.freesetu.di.startDependencies

/** Android creates this once per process, but an activity again after every rotation. */
class FreeSetuApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startDependencies(this)
    }
}
