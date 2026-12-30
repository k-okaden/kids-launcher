package jp.kidslauncher

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import java.io.File

/** Android 標準の絵文字。ドコモの端末では、何も指定しないとドコモの絵文字が使われる */
val EMOJI_FONT = File("/system/fonts/NotoColorEmoji.ttf")
private val emojiFace: Typeface? by lazy {
    runCatching {
        Typeface.CustomFallbackBuilder(FontFamily.Builder(Font.Builder(EMOJI_FONT).build()).build())
            .setSystemFallback("sans-serif").build()
    }.getOrNull()
}

@Suppress("DEPRECATION")
fun immersive(a: Activity) {
    a.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
}

class HomeActivity : Activity() {
    private lateinit var root: FrameLayout
    private val h = Handler(Looper.getMainLooper())
    private var shown = ""
    private var pinPad = false
    private val dp get() = resources.displayMetrics.density
    private val ink = 0xFF4A3B2A.toInt()
    private val openPin = Runnable { pinPad = true; render() }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        root = FrameLayout(this)
        setContentView(root)
        GuardService.start(this)
    }

    override fun onResume() {
        super.onResume()
        Ctl.current = if (Ctl.isParent) "parent" else "home"
        Ctl.onChange = { h.post { render() } }
        shown = ""
        render()
    }
    override fun onPause() { super.onPause(); Ctl.onChange = null; pinPad = false; h.removeCallbacks(openPin) }
    @Deprecated("") override fun onBackPressed() { if (pinPad) { pinPad = false; render() } }

    private fun lockTask() {
        if (!Ctl.isOwner) return
        val locked = getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        if (!Ctl.isParent && !locked) runCatching { startLockTask() }
    }

    private fun render() {
        if (isFinishing) return
        lockTask()
        val d = Ctl.decision()
        val key = when {
            !Ctl.hasPin -> "setup"
            Ctl.isParent -> "parent|${Remote.status}|${Remote.code}|${Ctl.grant}|${Ctl.policy}|${Ctl.isOwner}"
            pinPad -> "pin"
            else -> "kid|$d"
        }
        if (key == shown) return
        shown = key
        root.removeAllViews()
        if (Ctl.isParent) window.decorView.systemUiVisibility = 0 else immersive(this)
        when {
            !Ctl.hasPin -> pinView("保護者用PINを決めてください（4〜8桁）", confirm = true) { Ctl.setPin(it); Ctl.enterParent(); null }
            Ctl.isParent -> parentView()
            pinPad -> pinView("保護者用PIN", confirm = false) {
                if (Ctl.pinWaitSec > 0) "${Ctl.pinWaitSec}秒 待ってください"
                else if (Ctl.checkPin(it)) { pinPad = false; Ctl.enterParent(); null } else "PINが違います"
            }
            else -> kidView(d)
        }
    }

    // ---------- こども ----------
    private fun kidView(d: Decision) {
        root.setBackgroundColor(if (d.block == Block.NONE) 0xFFFFF6E5.toInt() else 0xFF22304F.toInt())
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(px(32), px(32), px(32), px(32)) }
        if (d.block == Block.NONE) {
            row.addView(tile("🧱", "あそびのひろば", 0xFFFFB627.toInt(), ink) {
                startActivity(Intent(this, GameActivity::class.java))
            }, LinearLayout.LayoutParams(px(460), px(360)).apply { setMargins(px(16), 0, px(16), 0) })
            Video.of(d.app)?.let { v ->
                row.addView(tile(v.emoji, v.label, v.color, Color.WHITE) {
                    if (!Ctl.openVideo(v)) toast("この アプリは まだ はいっていないよ")
                }, LinearLayout.LayoutParams(px(360), px(360)).apply { setMargins(px(16), 0, px(16), 0) })
            }
        } else {
            val (e, t) = when (d.block) {
                Block.BEDTIME -> "🌙" to "おやすみの じかんだよ"
                Block.LIMIT -> "🌟" to "きょうは おしまい\nまた あした あそぼうね"
                else -> "🍵" to "いまは おやすみちゅう"
            }
            row.orientation = LinearLayout.VERTICAL
            row.addView(text(e, 110f, Color.WHITE).apply { typeface = emojiFace }); row.addView(text(t, 40f, Color.WHITE))
        }
        root.addView(row, FrameLayout.LayoutParams(-1, -1))
        // 右上のすみを3秒長押し → PIN
        root.addView(View(this).apply {
            contentDescription = "保護者"
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> h.postDelayed(openPin, 3000)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> h.removeCallbacks(openPin)
                }
                true
            }
        }, FrameLayout.LayoutParams(px(88), px(88), Gravity.TOP or Gravity.END))
    }

    private fun tile(emoji: String, label: String, bg: Int, fg: Int, go: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
        background = round(bg, 40); elevation = 6 * dp; contentDescription = label
        addView(text(emoji, 110f, fg).apply { typeface = emojiFace }); addView(text(label, 32f, fg))
        setOnClickListener { go() }
    }

    // ---------- PIN ----------
    private fun pinView(title: String, confirm: Boolean, done: (String) -> String?) {
        root.setBackgroundColor(0xFFF2F4F8.toInt())
        var input = ""; var first: String? = null
        val head = text(title, 24f, ink)
        val dots = text(" ", 40f, ink)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        fun show() { dots.text = "●".repeat(input.length).ifEmpty { " " } }
        fun ok() {
            if (input.length !in 4..8) { head.text = "4〜8桁で入力してください"; input = ""; show(); return }
            if (confirm && first == null) { first = input; input = ""; head.text = "もう一度入力してください"; show(); return }
            if (confirm && first != input) { first = null; input = ""; head.text = "一致しません。最初から入力してください"; show(); return }
            done(input)?.let { head.text = it }
            input = ""; show()
        }
        col.addView(head); col.addView(dots)
        for (r in listOf("123", "456", "789", "×0✓")) col.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER
            for (c in r) addView(Button(this@HomeActivity).apply {
                text = "$c"; textSize = 28f
                setOnClickListener {
                    when (c) {
                        '×' -> if (input.isEmpty() && !confirm) { pinPad = false; render() } else { input = ""; show() }
                        '✓' -> ok()
                        else -> if (input.length < 8) { input += c; show() }
                    }
                }
            }, LinearLayout.LayoutParams(px(104), px(88)))
        })
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        if (!confirm) h.postDelayed({ if (pinPad) { pinPad = false; render() } }, 60_000)
    }

    // ---------- 親 ----------
    private fun parentView() {
        root.setBackgroundColor(0xFFF2F4F8.toInt())
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(32), px(24), px(32), px(24)) }
        fun head(t: String) = col.addView(text(t, 18f, ink).apply { gravity = Gravity.START; setPadding(0, px(18), 0, px(4)) })
        fun row(vararg b: Pair<String, () -> Unit>) = col.addView(LinearLayout(this).apply {
            for ((t, f) in b) addView(Button(this@HomeActivity).apply { text = t; isAllCaps = false; setOnClickListener { f() } },
                LinearLayout.LayoutParams(0, px(64), 1f))
        })
        val p = Ctl.policy
        col.addView(text("親モード", 28f, ink).apply { gravity = Gravity.START })
        col.addView(text("画面を消すか30分たつと、こどもモードに戻ります。", 15f, ink).apply { gravity = Gravity.START })
        row("こどもモードに戻す" to { Ctl.enterKid() })

        head("動画を見せる" + (Ctl.grant?.let { "（許可中：${Video.of(it.app)?.label} ${java.text.SimpleDateFormat("H:mm", java.util.Locale.JAPAN).format(it.until)}まで）" } ?: ""))
        for (v in Video.entries) {
            if (!Ctl.installed(v)) row("${v.label}を入れる（Playストア）" to { store(v) })
            else row(*listOf(30, 60, 120).map { m -> "${v.label} ${m}分" to {
                Ctl.setGrant(Grant("local-${System.currentTimeMillis()}", v.key, System.currentTimeMillis() + m * 60_000L)); Ctl.enterKid()
            } }.toTypedArray())
        }
        if (Ctl.grant != null) row("許可を取り消す" to { Ctl.setGrant(null) })

        head("制限")
        col.addView(text("1日 ${if (p.dailyLimitMin == 0) "制限なし" else "${p.dailyLimitMin}分"}（今日 ${Ctl.usedSec / 60}分）／おやすみ ${hm(p.bedStart)}〜${hm(p.bedEnd)}／音量 ${p.volumeMax}%まで" +
            (if (p.locked) "／ロック中" else "") + (if (Remote.linked) "\n変更は管理画面から行います。" else ""), 15f, ink).apply { gravity = Gravity.START })
        if (!Remote.linked) {
            fun step(m: Int, by: Int) = (m + by + 1440) % 1440
            row("1日 −30分" to { Ctl.setPolicy(p.copy(dailyLimitMin = maxOf(0, p.dailyLimitMin - 30))) },
                "1日 +30分" to { Ctl.setPolicy(p.copy(dailyLimitMin = minOf(720, p.dailyLimitMin + 30))) },
                "音量 −10%" to { Ctl.setPolicy(p.copy(volumeMax = maxOf(0, p.volumeMax - 10))) },
                "音量 +10%" to { Ctl.setPolicy(p.copy(volumeMax = minOf(100, p.volumeMax + 10))) })
            row("おやすみ開始 −30分" to { Ctl.setPolicy(p.copy(bedStart = step(p.bedStart, -30))) },
                "おやすみ開始 +30分" to { Ctl.setPolicy(p.copy(bedStart = step(p.bedStart, 30))) },
                "おやすみ終了 −30分" to { Ctl.setPolicy(p.copy(bedEnd = step(p.bedEnd, -30))) },
                "おやすみ終了 +30分" to { Ctl.setPolicy(p.copy(bedEnd = step(p.bedEnd, 30))) })
        }
        if (p.locked) row("この端末でロックを解除" to { Ctl.setPolicy(p.copy(locked = false)) })

        head("遠隔操作：${Remote.status}")
        if (Remote.code.isNotEmpty()) col.addView(text("管理画面に出る番号が ${Remote.code} なら承認してください", 18f, ink).apply { gravity = Gravity.START })

        head("端末")
        row("Androidの設定" to { startActivity(Intent(Settings.ACTION_SETTINGS)) }, "アプリを開く" to { pickApp() },
            "PINを変える" to { root.removeAllViews(); pinView("新しいPIN（4〜8桁）", true) { Ctl.setPin(it); toast("PINを変えました"); shown = ""; render(); null } })
        if (Ctl.isOwner) row("こども専用をやめる" to {
            AlertDialog.Builder(this).setMessage("こども専用の制限をすべて外し、普通のタブレットに戻します。もう一度専用にするにはパソコンが必要です。")
                .setPositiveButton("やめる") { _, _ -> Ctl.release(); shown = ""; render() }.setNegativeButton("キャンセル", null).show()
        }) else col.addView(text("⚠️ まだロックされていません（専用化の設定前）", 15f, 0xFFB00020.toInt()).apply { gravity = Gravity.START })
        root.addView(ScrollView(this).apply { addView(col) }, FrameLayout.LayoutParams(-1, -1))
    }

    private fun pickApp() {
        val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName }.map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }.sortedBy { it.first }
        AlertDialog.Builder(this).setTitle("アプリを開く").setItems(apps.map { it.first }.toTypedArray()) { _, i ->
            packageManager.getLaunchIntentForPackage(apps[i].second)?.let { startActivity(it) }
        }.show()
    }
    private fun store(v: Video) = runCatching {
        startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=${v.pkg}")))
    }.onFailure { toast("Playストアを開けません") }.let { }

    private fun hm(m: Int) = "%d:%02d".format(m / 60, m % 60)
    private fun px(v: Int) = (v * dp).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun round(c: Int, r: Int) = GradientDrawable().apply { setColor(c); cornerRadius = r * dp }
    private fun text(s: String, sp: Float, c: Int) = TextView(this).apply { text = s; textSize = sp; setTextColor(c); gravity = Gravity.CENTER }
}
