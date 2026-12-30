package jp.kidslauncher

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    private val p = Policy()
    private val noon = 12 * 60

    @Test fun bedtimeCrossesMidnight() {
        assertFalse(Rules.isBedtime(p, 19 * 60 + 59))
        assertTrue(Rules.isBedtime(p, 20 * 60))
        assertTrue(Rules.isBedtime(p, 0))
        assertTrue(Rules.isBedtime(p, 6 * 60 + 29))
        assertFalse(Rules.isBedtime(p, 6 * 60 + 30))
    }
    @Test fun sameStartEndDisablesBedtime() = assertFalse(Rules.isBedtime(p.copy(bedStart = 60, bedEnd = 60), 60))
    @Test fun daytimeRange() {
        val q = p.copy(bedStart = 13 * 60, bedEnd = 15 * 60)
        assertTrue(Rules.isBedtime(q, 14 * 60)); assertFalse(Rules.isBedtime(q, 15 * 60))
    }
    @Test fun limit() {
        assertEquals(Block.NONE, Rules.decide(p, null, 7199, noon, 0).block)
        assertEquals(Block.LIMIT, Rules.decide(p, null, 7200, noon, 0).block)
        assertEquals(Block.NONE, Rules.decide(p.copy(dailyLimitMin = 0), null, 99999, noon, 0).block)
    }
    @Test fun grantOverridesLimitAndBedtimeUntilItEnds() {
        val g = Grant("a", "unext", 1000)
        assertEquals(Decision(Block.NONE, "unext"), Rules.decide(p, g, 9999, 22 * 60, 999))
        assertEquals(Decision(Block.BEDTIME, null), Rules.decide(p, g, 9999, 22 * 60, 1000))
    }
    @Test fun lockBeatsGrant() =
        assertEquals(Decision(Block.LOCKED, null), Rules.decide(p.copy(locked = true), Grant("a", "unext", 1000), 0, noon, 0))
    @Test fun lateRemoteGrantIsIgnored() {
        assertNull(Rules.remoteGrant("a", "youtube", 30, 0, 30 * 60_000L))
        assertEquals(30 * 60_000L, Rules.remoteGrant("a", "youtube", 30, 0, 60_000)!!.until)
        assertNull(Rules.remoteGrant("a", "youtube", 0, 0, 0))
        assertNull(Rules.remoteGrant("a", "youtube", 999, 0, 0))
        assertNull(Rules.remoteGrant("a", "youtube", 30, 10 * 60_000L, 0))
    }
    @Test fun pinDelayGrowsAndCaps() {
        assertEquals(0, Rules.pinDelay(4)); assertEquals(30_000, Rules.pinDelay(5)); assertEquals(600_000, Rules.pinDelay(50))
    }
    @Test fun gameStaysOnItsSite() {
        assertTrue(Rules.gameUrlAllowed("https://k-okaden.github.io/educational-game/games/clock/"))
        assertFalse(Rules.gameUrlAllowed("https://k-okaden.github.io/other/"))
        assertFalse(Rules.gameUrlAllowed("https://k-okaden.github.io.evil.example/educational-game/"))
    }
}
