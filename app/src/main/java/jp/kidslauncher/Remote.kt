package jp.kidslauncher

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import java.security.SecureRandom

/**
 * Firestore との同期。
 *  requests/{uid}            端末 → 親：つなぎたい（確認コード）
 *  tablets/{uid}             親 → 端末：policy / grant / parentMode
 *  tablets/{uid}/state/now   端末 → 親：電池・いま使っているもの
 */
object Remote {
    val enabled = BuildConfig.FB_APIKEY.isNotEmpty() && BuildConfig.FB_PROJECTID.isNotEmpty()
    var status = if (enabled) "接続中…" else "未設定"; private set
    var code = ""; private set
    var linked = false; private set
    private var uid: String? = null
    private var reg: ListenerRegistration? = null
    private var signing = false
    private var sentAt = 0L
    private var sent = ""

    fun start(c: Context) {
        if (!enabled) return
        if (FirebaseApp.getApps(c).isEmpty()) FirebaseApp.initializeApp(c, FirebaseOptions.Builder()
            .setApiKey(BuildConfig.FB_APIKEY).setProjectId(BuildConfig.FB_PROJECTID)
            .setApplicationId(BuildConfig.FB_APPID).build())
        connect()
    }

    private fun connect() {
        if (signing || reg != null) return
        val auth = FirebaseAuth.getInstance()
        val u = auth.currentUser
        if (u != null) return listen(u.uid)
        signing = true
        auth.signInAnonymously().addOnCompleteListener {
            signing = false
            if (it.isSuccessful) listen(it.result.user!!.uid) else set("接続できません（自動でやり直します）")
        }
    }

    private fun listen(id: String) {
        uid = id
        reg = FirebaseFirestore.getInstance().document("tablets/$id").addSnapshotListener { s, e ->
            if (e != null) { Log.w("Remote", e); reg = null; set("接続できません（自動でやり直します）"); return@addSnapshotListener }
            if (s == null) return@addSnapshotListener
            if (!s.exists()) {
                linked = false
                if (!s.metadata.isFromCache) requestLink(id)
                return@addSnapshotListener
            }
            linked = true; code = ""
            set("つながっています")
            apply(s)
        }
    }

    private fun requestLink(id: String) {
        if (code.isNotEmpty()) return
        code = "%06d".format(SecureRandom().nextInt(1_000_000))
        FirebaseFirestore.getInstance().document("requests/$id")
            .set(mapOf("code" to code, "name" to android.os.Build.MODEL, "at" to FieldValue.serverTimestamp()))
        set("管理画面での承認待ち")
    }

    private fun apply(s: DocumentSnapshot) {
        fun int(k: String, d: Int, r: IntRange) = (s.getLong("policy.$k") ?: d.toLong()).toInt().coerceIn(r)
        val d = Policy()
        Ctl.setPolicy(Policy(int("volumeMax", d.volumeMax, 0..100), int("dailyLimitMin", d.dailyLimitMin, 0..1440),
            int("bedStart", d.bedStart, 0..1439), int("bedEnd", d.bedEnd, 0..1439), s.getBoolean("policy.locked") ?: false))
        val now = System.currentTimeMillis()

        val id = s.getString("grant.id")
        if (id != null && Ctl.once("grant", id)) {
            val app = s.getString("grant.app") ?: ""
            val at = s.getTimestamp("grant.at")?.toDate()?.time ?: now
            // app が空なら「今すぐ終了」
            Ctl.setGrant(if (Video.of(app) == null) null
                else Rules.remoteGrant(id, app, (s.getLong("grant.minutes") ?: 0).toInt(), at, now))
        }
        val pid = s.getString("parentMode.id")
        if (pid != null && Ctl.once("parent", pid)) {
            val at = s.getTimestamp("parentMode.at")?.toDate()?.time ?: now
            if (s.getBoolean("parentMode.on") == true) { if (now - at < 5 * 60_000) { Ctl.enterParent(15); Ctl.goHome() } }
            else if (Ctl.isParent) Ctl.enterKid()
        }
    }

    /** 変わったときはすぐ、変わらなければ画面が点いている間だけ1分ごとに送る */
    fun heartbeat(c: Context) {
        if (!enabled) return
        val now = System.currentTimeMillis()
        if (reg == null && now - sentAt > 30_000) { sentAt = now; connect() }
        val id = uid ?: return
        if (!linked) return
        val on = c.getSystemService(PowerManager::class.java).isInteractive
        val dec = Ctl.decision()
        val cur = if (Ctl.isParent) "parent" else if (!on) "off" else if (dec.block != Block.NONE) dec.block.name.lowercase() else Ctl.current
        val g = Ctl.grant
        val key = "$cur|${g?.id}|${g?.until}"
        if (key == sent && (!on || now - sentAt < 60_000)) return
        sent = key; sentAt = now
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        FirebaseFirestore.getInstance().document("tablets/$id/state/now").set(mapOf(
            "current" to cur,
            "battery" to (b?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100) } ?: -1),
            "charging" to ((b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0),
            "usedMin" to Ctl.usedSec / 60,
            "grantApp" to (g?.app ?: ""), "grantUntil" to (g?.until ?: 0L),
            "missing" to Video.entries.filter { !Ctl.installed(it) }.map { it.key },
            "version" to BuildConfig.VERSION_NAME, "at" to FieldValue.serverTimestamp()))
    }

    private fun set(s: String) { status = s; Ctl.onChange?.invoke() }
}
