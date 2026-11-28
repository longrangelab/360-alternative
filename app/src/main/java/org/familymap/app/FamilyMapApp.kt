package org.familymap.app

import android.app.Application
import org.familymap.app.service.Notifier
import org.osmdroid.config.Configuration
import java.io.File

class FamilyMapApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        Configuration.getInstance().apply {
            userAgentValue = "FamilyMap/${BuildConfig.VERSION_NAME} (open-source family locator)"
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
            tileFileSystemCacheMaxBytes = 200L * 1024 * 1024
        }
    }
}
