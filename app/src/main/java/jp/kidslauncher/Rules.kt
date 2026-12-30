package jp.kidslauncher

/** 端末やネットに依存しない判定。テストは RulesTest。 */
data class Policy(
    val volumeMax: Int = 60,       // %
    val dailyLimitMin: Int = 120,  // 0 = 制限なし
    val bedStart: Int = 20 * 60,   // 0時からの分。bedStart == bedEnd なら無効
    val bedEnd: Int = 6 * 60 + 30,
    val locked: Boolean = false,
)

data class Grant(val id: String, val app: String, val until: Long)

enum class Block { NONE, LOCKED, BEDTIME, LIMIT }

data class Decision(val block: Block, val app: String?)

object Rules {
    fun isBedtime(p: Policy, minuteOfDay: Int): Boolean = when {
        p.bedStart == p.bedEnd -> false
        p.bedStart < p.bedEnd -> minuteOfDay in p.bedStart until p.bedEnd
        else -> minuteOfDay >= p.bedStart || minuteOfDay < p.bedEnd
    }

    /**
     * 親がわざわざ出した許可は、就寝時間・1日の上限より優先する。画面ロックだけは常に最優先。
     */
    fun decide(p: Policy, g: Grant?, usedSec: Int, minuteOfDay: Int, now: Long): Decision {
        if (p.locked) return Decision(Block.LOCKED, null)
        if (g != null && now < g.until) return Decision(Block.NONE, g.app)
        if (isBedtime(p, minuteOfDay)) return Decision(Block.BEDTIME, null)
        if (p.dailyLimitMin > 0 && usedSec >= p.dailyLimitMin * 60) return Decision(Block.LIMIT, null)
        return Decision(Block.NONE, null)
    }

    /** 遠隔の許可は「出した時刻」から数える。オフラインの間に切れた許可は、あとで届いても無効。 */
    fun remoteGrant(id: String, app: String, minutes: Int, issuedAt: Long, now: Long): Grant? {
        if (id.isEmpty() || minutes !in 1..240 || issuedAt > now + 5 * 60_000) return null
        val until = issuedAt + minutes * 60_000L
        return if (until > now) Grant(id, app, until) else null
    }

    /** PIN を続けて間違えたときの待ち時間（ミリ秒） */
    fun pinDelay(fails: Int): Long = if (fails < 5) 0 else minOf(30_000L shl minOf(fails - 5, 5), 600_000L)

    fun gameUrlAllowed(url: String): Boolean = url.startsWith(GAME_URL)

    const val GAME_URL = "https://k-okaden.github.io/educational-game/"
}

enum class Video(val key: String, val label: String, val pkg: String, val emoji: String, val color: Int) {
    KIDS("ytkids", "ユーチューブ キッズ", "com.google.android.apps.youtube.kids", "🧸", 0xFFE4572E.toInt()),
    YOUTUBE("youtube", "ユーチューブ", "com.google.android.youtube", "📺", 0xFFC1121F.toInt()),
    UNEXT("unext", "ユーネクスト", "jp.unext.mediaplayer", "🎬", 0xFF1D3557.toInt());

    companion object { fun of(key: String?) = entries.find { it.key == key } }
}
