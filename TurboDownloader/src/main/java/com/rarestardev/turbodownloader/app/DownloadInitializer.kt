package com.rarestardev.turbodownloader.app

import android.content.Context
import androidx.startup.Initializer
import com.rarestardev.turbodownloader.service.NotificationHelper

/**
 * AndroidX Startup initializer that creates the download notification channel when the app
 * process starts. It is registered in the library manifest; apps do not call it.
 */
class DownloadInitializer : Initializer<Unit> {

    /** Creates the notification channel. */
    override fun create(context: Context) {
        NotificationHelper.createChannel(context.applicationContext)
    }


    /** Has no dependencies on other initializers. */
    override fun dependencies(): List<Class<out Initializer<*>>> {
        return emptyList()
    }
}