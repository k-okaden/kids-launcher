package jp.kidslauncher

import android.app.Application
import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class App : Application() {
    override fun onCreate() { super.onCreate(); Ctl.init(this) }
}

class Admin : DeviceAdminReceiver()

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Ctl.enterKid()
        GuardService.start(c)
    }
}
