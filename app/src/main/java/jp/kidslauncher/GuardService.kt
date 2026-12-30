package jp.kidslauncher

import android.app.*
import android.content.*
import android.os.*
import android.speech.tts.TextToSpeech
import android.widget.Toast
import java.util.Locale

/** 時間切れ・音量・遠隔操作を見張る常駐サービス */
class GuardService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private val loop = object : Runnable {
        override fun run() {
            Ctl.tick()?.let {
                Toast.makeText(this@GuardService, it, Toast.LENGTH_LONG).show()
                tts?.speak(it, TextToSpeech.QUEUE_FLUSH, null, "warn")
            }
            Remote.heartbeat(this@GuardService)
            h.postDelayed(this, 5000)
        }
    }
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> if (Ctl.isParent) Ctl.enterKid()
                "android.media.VOLUME_CHANGED_ACTION" -> Ctl.capVolume()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("guard", "見守り", NotificationManager.IMPORTANCE_MIN))
        startForeground(1, Notification.Builder(this, "guard").setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("こどもホーム").build())
        registerReceiver(rx, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction("android.media.VOLUME_CHANGED_ACTION") })
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) tts?.language = Locale.JAPAN }
        Remote.start(this)
        h.post(loop)
    }
    override fun onStartCommand(i: Intent?, f: Int, id: Int) = START_STICKY
    override fun onDestroy() { h.removeCallbacks(loop); unregisterReceiver(rx); tts?.shutdown(); super.onDestroy() }
    override fun onBind(i: Intent?): IBinder? = null

    companion object { fun start(c: Context) { c.startForegroundService(Intent(c, GuardService::class.java)) } }
}
