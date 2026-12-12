package ro.vatra.app

import android.app.Application

/**
 * Aplicația: creează canalele de notificare și expune instanța pentru obiectele singleton
 * (Session, VatraDb.get(VatraApp.instance), Net). Fără framework de DI.
 */
class VatraApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        NotificationChannels.createAll(this)
    }

    companion object {
        lateinit var instance: VatraApp
            private set
    }
}
