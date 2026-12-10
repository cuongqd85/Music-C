package com.cloudpulse.music

import android.app.Application
import com.cloudpulse.music.di.AppContainer

class CloudPulseApplication : Application() {
  lateinit var appContainer: AppContainer
    private set

  override fun onCreate() {
    super.onCreate()
    appContainer = AppContainer(this)
  }
}
