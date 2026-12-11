package com.jonathangunawan.smartcar

import android.app.Application
import com.jonathangunawan.smartcar.di.AppContainer

class SmartCarApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }
}
