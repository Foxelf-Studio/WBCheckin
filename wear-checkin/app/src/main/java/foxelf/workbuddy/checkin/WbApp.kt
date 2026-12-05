package foxelf.workbuddy.checkin

import android.app.Application
import android.content.Context
import foxelf.workbuddy.checkin.data.AccountStore
import foxelf.workbuddy.checkin.data.LogStore
import foxelf.workbuddy.checkin.data.SettingsStore
import foxelf.workbuddy.checkin.repo.WorkBuddyRepo

class AppContainer(context: Context) {
    val settings = SettingsStore(context)
    val accounts = AccountStore(context)
    val logs = LogStore(context)
    val repo = WorkBuddyRepo(accounts, logs, settings)
}

class WbApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
