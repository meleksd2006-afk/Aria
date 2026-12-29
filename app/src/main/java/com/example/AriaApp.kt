package com.example

import android.app.Application
import com.example.di.AppGraph
import com.example.root.RootShell

class AriaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        RootShell.init()
        AppGraph.install(this)
    }
}
