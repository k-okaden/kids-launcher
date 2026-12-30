package jp.kidslauncher

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.PowerManager
import android.os.UserManager
import android.provider.Settings
import android.util.Base64
import android.util.Log
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalTime
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** モード・許可・利用時間の状態と、端末ロックの適用。すべてメインスレッドから呼ぶ。 */
@SuppressLint("StaticFieldLeak")
object Ctl {
    private lateinit var ctx: Context
    private lateinit var sp: SharedPreferences
    private lateinit var dpm: DevicePolicyManager
    private lateinit var admin: ComponentName

    /** 画面を描き直してほしいとき */
    var onChange: (() -> Unit)? = null

    var policy = Policy(); private set
    var grant: Grant? = null; private set
    var parentUntil = 0L; private set
    /** いま前に出ているもの：home / game / 動画の key / parent */
    var current = "home"
    private var lastTick = 0L
    private var warned = ""

    private val kidRestrictions = listOf(
        UserManager.DISALLOW_SAFE_BOOT, UserManager.DISALLOW_FACTORY_RESET, UserManager.DISALLOW_ADD_USER,
        UserManager.DISALLOW_INSTALL_APPS, UserManager.DISALLOW_UNINSTALL_APPS, UserManager.DISALLOW_MODIFY_ACCOUNTS,
        UserManager.DISALLOW_CREATE_WINDOWS,
    )

    fun init(c: Context) {
        ctx = c.applicationContext
        sp = ctx.getSharedPreferences("ctl", Context.MODE_PRIVATE)
        dpm = ctx.getSystemService(DevicePolicyManager::class.java)
        admin = ComponentName(ctx, Admin::class.java)
        val d = Policy()
        policy = Policy(sp.getInt("vol", d.volumeMax), sp.getInt("limit", d.dailyLimitMin),
            sp.getInt("bedS", d.bedStart), sp.getInt("bedE", d.bedEnd), sp.getBoolean("locked", false))
        sp.getString("gApp", null)?.let { grant = Grant(sp.getString("gId", "")!!, it, sp.getLong("gUntil", 0)) }
        // プロセスが落ちて上がり直したときは、必ずこどもモードから始める
        if (isOwner) applyKidLock()
    }

    val isOwner get() = dpm.isDeviceOwnerApp(ctx.packageName)
    val isParent get() = System.currentTimeMillis() < parentUntil
    val hasPin get() = sp.contains("pin")

    fun decision() = Rules.decide(policy, grant, usedSec, LocalTime.now().run { hour * 60 + minute }, System.currentTimeMillis())

    // ---- 利用時間 ----
    val usedSec: Int get() = if (sp.getString("day", "") == LocalDate.now().toString()) sp.getInt("used", 0) else 0
    private fun addUsed(sec: Int) = sp.edit().putInt("used", usedSec + sec).putString("day", LocalDate.now().toString()).apply()

    // ---- 方針・許可 ----
    fun setPolicy(p: Policy) {
        if (p == policy) return
        val newlyLocked = p.locked && !policy.locked
        policy = p
        sp.edit().putInt("vol", p.volumeMax).putInt("limit", p.dailyLimitMin).putInt("bedS", p.bedStart)
            .putInt("bedE", p.bedEnd).putBoolean("locked", p.locked).apply()
        capVolume()
        if (newlyLocked && !isParent && isOwner) runCatching { dpm.lockNow() }
        enforce()
    }

    fun setGrant(g: Grant?) {
        if (g == grant) return
        grant = g
        warned = ""
        sp.edit().apply {
            if (g == null) { remove("gApp"); remove("gId"); remove("gUntil") }
            else { putString("gApp", g.app); putString("gId", g.id); putLong("gUntil", g.until) }
        }.apply()
        enforce()
    }

    // ---- モード ----
    fun enterParent(minutes: Int = 30) {
        parentUntil = System.currentTimeMillis() + minutes * 60_000L
        current = "parent"
        if (isOwner) {
            for (r in kidRestrictions) dpm.clearUserRestriction(admin, r)
            runCatching { dpm.setStatusBarDisabled(admin, false) }
            screenTimeout(10 * 60_000) // アプリを入れている途中で画面が消え、親モードが終わるのを防ぐ
            // stopLockTask は1つの画面分しか外れないので、許可を空にして全部外す
            dpm.setLockTaskPackages(admin, emptyArray())
            goHome()
        }
        onChange?.invoke()
    }

    fun enterKid() {
        parentUntil = 0
        current = "home"
        if (isOwner) applyKidLock()
        goHome()
        onChange?.invoke()
    }

    private fun applyKidLock() {
        for (r in kidRestrictions) dpm.addUserRestriction(admin, r)
        runCatching { dpm.setStatusBarDisabled(admin, true) }
        runCatching { dpm.setKeyguardDisabled(admin, true) }
        dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_HOME)
        dpm.addPersistentPreferredActivity(admin, IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
        }, ComponentName(ctx, HomeActivity::class.java))
        dpm.setGlobalSetting(admin, Settings.Global.AUTO_TIME, "1")
        dpm.setPermissionGrantState(admin, ctx.packageName, android.Manifest.permission.CAMERA,
            DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED)
        screenTimeout(60_000)
        syncAllowed()
    }

    private fun screenTimeout(ms: Int) {
        runCatching { dpm.setSystemSetting(admin, Settings.System.SCREEN_OFF_TIMEOUT, "$ms") }
    }

    /** 固定中に開けるアプリ。外したアプリは、開いていてもシステムが閉じる。 */
    private fun syncAllowed() {
        if (!isOwner || isParent) return
        val pkg = Video.of(decision().app)?.pkg
        val want = listOfNotNull(ctx.packageName, pkg)
        if (dpm.getLockTaskPackages(admin).toSet() != want.toSet()) dpm.setLockTaskPackages(admin, want.toTypedArray())
    }

    private fun enforce() {
        syncAllowed()
        if (!isParent) {
            val d = decision()
            val videoRunning = Video.of(current) != null
            if ((videoRunning && d.app != current) || (current == "game" && d.block != Block.NONE)) {
                current = "home"
                goHome()
            }
        }
        onChange?.invoke()
    }

    fun goHome() = ctx.startActivity(Intent(ctx, HomeActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))

    fun installed(v: Video) = ctx.packageManager.getLaunchIntentForPackage(v.pkg) != null

    fun openVideo(v: Video): Boolean {
        if (decision().app != v.key) return false
        val i = ctx.packageManager.getLaunchIntentForPackage(v.pkg) ?: return false
        syncAllowed()
        val o = ActivityOptions.makeBasic()
        if (isOwner) o.setLockTaskEnabled(true)
        current = v.key
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), o.toBundle())
        return true
    }

    /** 5秒ごとに GuardService から呼ばれる。戻り値は読み上げてほしい文。 */
    fun tick(): String? {
        val now = System.currentTimeMillis()
        val dt = if (lastTick == 0L) 0 else (now - lastTick).coerceIn(0, 10_000)
        lastTick = now
        if (parentUntil != 0L && now >= parentUntil) { enterKid(); return null }
        if (isParent) return null
        val on = ctx.getSystemService(PowerManager::class.java).isInteractive
        if (on && current != "home") addUsed((dt / 1000).toInt())
        capVolume()
        // 何かの拍子に固定が外れていたら、ホームに戻して固定し直す
        if (on && isOwner && hasPin && ctx.getSystemService(ActivityManager::class.java).lockTaskModeState == ActivityManager.LOCK_TASK_MODE_NONE) goHome()
        val g = grant
        if (g != null && now >= g.until) { setGrant(null); return null }
        enforce()
        if (g != null && on && current == g.app && g.until - now < 60_000 && warned != g.id) {
            warned = g.id
            return "あと 1ぷんで おしまいだよ"
        }
        return null
    }

    fun capVolume() {
        if (isParent) return
        val am = ctx.getSystemService(AudioManager::class.java)
        val cap = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * policy.volumeMax / 100
        if (am.getStreamVolume(AudioManager.STREAM_MUSIC) > cap)
            runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, cap, 0) }
    }

    /** 専用化をやめる（親モードから） */
    @Suppress("DEPRECATION")
    fun release() {
        if (!isOwner) return
        enterParent(60)
        dpm.clearPackagePersistentPreferredActivities(admin, ctx.packageName)
        runCatching { dpm.setKeyguardDisabled(admin, false) }
        dpm.setLockTaskPackages(admin, emptyArray())
        dpm.clearDeviceOwnerApp(ctx.packageName)
    }

    // ---- PIN（端末の中だけに、ハッシュで保存） ----
    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp.edit().putString("salt", b64(salt)).putString("pin", b64(hash(pin, salt)))
            .putInt("fails", 0).putLong("pinWait", 0).apply()
    }
    val pinWaitSec: Int get() = ((sp.getLong("pinWait", 0) - System.currentTimeMillis()).coerceIn(0, 600_000) / 1000).toInt()
    fun checkPin(pin: String): Boolean {
        if (pinWaitSec > 0) return false
        val ok = MessageDigest.isEqual(hash(pin, Base64.decode(sp.getString("salt", ""), Base64.NO_WRAP)),
            Base64.decode(sp.getString("pin", ""), Base64.NO_WRAP))
        val fails = if (ok) 0 else sp.getInt("fails", 0) + 1
        sp.edit().putInt("fails", fails).putLong("pinWait", System.currentTimeMillis() + Rules.pinDelay(fails)).apply()
        return ok
    }
    private fun hash(pin: String, salt: ByteArray) = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 60_000, 256)).encoded
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    /** 処理ずみの遠隔命令の番号。同じ命令を二度実行しない。 */
    fun once(kind: String, id: String): Boolean {
        if (sp.getString("done_$kind", "") == id) return false
        sp.edit().putString("done_$kind", id).apply()
        Log.i("Ctl", "remote $kind")
        return true
    }
}
