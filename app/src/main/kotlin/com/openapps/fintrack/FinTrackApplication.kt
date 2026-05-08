package com.openapps.fintrack

import android.app.Application
import com.openapps.fintrack.data.EncryptedPrefsHelper

class FinTrackApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        EncryptedPrefsHelper.init(this)
    }
}
