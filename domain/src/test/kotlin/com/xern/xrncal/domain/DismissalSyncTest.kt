package com.xern.xrncal.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Dismissed reminders as the phone and the laptop share them. */
class DismissalSyncTest {
    private val day = 86_400_000L

    /** 2026-01-01T00:06:40Z. */
    private val now = 1767226000000L

    /** The same text is in the laptop's dismissal-sync.test.ts: what one writes the other reads. */
    private val sample = """
        1
        gym-1@example.org|1767227400000|1767225900000|
        h\u1ecdp \u007c A\u0026B|20260102|1767225900000|
        \ud83c\udfcb-1|1767312000000|1767139200000|
    """.trimIndent()
    private val list = listOf(
        Dismissal("gym-1@example.org", "1767227400000", 1767225900000),
        Dismissal("họp | A&B", "20260102", 1767225900000),
        Dismissal("\ud83c\udfcb-1", "1767312000000", 1767139200000),
    )

    @Test
    fun theyAreWrittenAsTheLaptopReadsThemAndReadBack() {
        assertEquals(sample, DismissalSync.write(list))
        assertEquals(list, DismissalSync.read(sample))
        // In that order whatever order they come in.
        assertEquals(list, DismissalSync.merge(list.reversed()))
    }

    @Test
    fun aTimedDateIsNamedByItsMomentAndAnAllDayOneByItsDay() {
        val start = Instant.parse("2026-01-01T00:30:00Z")
        assertEquals("1767227400000", DismissalSync.start(start, false, LocalDate.parse("2026-01-01")))
        assertEquals("20260102", DismissalSync.start(start, true, LocalDate.parse("2026-01-02")))
    }

    @Test
    fun aDamagedTextIsReadAsFarAsItGoesAndALaterVersionNotAtAll() {
        assertEquals(emptyList<Dismissal>(), DismissalSync.read(null))
        assertEquals(list, DismissalSync.read("$sample\nbad|x|5|\n|1767227400000|5|\nbad|20261301|5|\nbad|5|\nbad|1767227400000|soon|"))
        assertEquals(list, DismissalSync.read(sample.replace("\n", "\r\n")))
        assertNull(DismissalSync.read("2\nwhatever"))
    }

    @Test
    fun theLaterOfTwoForOneDateIsKept() {
        val gym = list[0]
        val later = gym.copy(at = gym.at + 1)
        assertEquals(DismissalSync.Exchange(listOf(later), null), DismissalSync.exchange(listOf(gym), listOf(later), now))
        assertEquals(DismissalSync.Exchange(listOf(later), DismissalSync.write(listOf(later))), DismissalSync.exchange(listOf(later), listOf(gym), now))
    }

    @Test
    fun theyGoOnceTheStartAndTheDismissalAreThreeDaysPastAndNothingIsWrittenToBeRidOfThem() {
        fun at(start: Long, dismissed: Long) = Dismissal("a", start.toString(), dismissed)
        val old = at(now - 3 * day - 1, now - 3 * day - 1)
        val lately = at(now - 3 * day - 1, now - day)
        val ahead = at(now + day, now - 5 * day)
        assertEquals(DismissalSync.Exchange(emptyList(), null), DismissalSync.exchange(listOf(old), emptyList(), now))
        assertEquals(DismissalSync.Exchange(listOf(ahead), null), DismissalSync.exchange(emptyList(), listOf(old, ahead), now))
        assertEquals(DismissalSync.write(listOf(lately, ahead)), DismissalSync.exchange(listOf(lately), listOf(old, ahead), now).wanted)
    }

    @Test
    fun noMoreThanThe300LatestAreKeptAndOneThereIsNoRoomForIsNotSentAgainAndAgain() {
        var kept = emptyList<Dismissal>()
        for (i in 0 until 305) kept = DismissalSync.add(kept, Dismissal("e$i", now.toString(), now + i))
        assertEquals(300, kept.size)
        assertEquals("e304" to "e5", kept.first().uid to kept.last().uid)
        assertEquals(DismissalSync.Exchange(kept, null), DismissalSync.exchange(listOf(Dismissal("early", now.toString(), now)), kept, now))
    }

    @Test
    fun everyDeviceEndsTheSameNothingLostAndQuietWithinTwoRoundsWhateverTheClocksSay() {
        val random = Random(11)
        repeat(2000) { history ->
            // Now and then room for a few only, so that being full is tried too.
            val max = if (history % 4 == 0) 4 else 300
            val skew = longArrayOf(0, (random.nextInt(5) - 2) * day)
            val devices = Array(2) { emptyList<Dismissal>() }
            val made = mutableListOf<Dismissal>()
            var server: String? = null
            var time = now
            fun sync(d: Int, lost: Boolean = false): Boolean {
                val (kept, wanted) = DismissalSync.exchange(devices[d], DismissalSync.read(server)!!, time + skew[d], max)
                devices[d] = kept
                if (wanted != null && !lost) server = wanted
                return wanted != null
            }
            repeat(25) {
                time += random.nextInt(day.toInt())
                val d = random.nextInt(2)
                val start = if (random.nextInt(3) == 0) DismissalSync.start(Instant.EPOCH, true, Instant.ofEpochMilli(time + random.nextInt(4) * day).atZone(ZoneOffset.UTC).toLocalDate())
                else (now + random.nextInt(8) * day).toString()
                val one = Dismissal("event ${random.nextInt(6)}", start, time + skew[d])
                devices[d] = DismissalSync.add(devices[d], one, max)
                made += one
                // Now and then another write lands on top.
                if (random.nextBoolean()) sync(random.nextInt(2), lost = random.nextInt(6) == 0)
                if (random.nextInt(15) == 0) server = null
            }
            repeat(2) {
                sync(0)
                sync(1)
            }
            assertEquals(listOf(false, false, false, false), listOf(sync(0), sync(1), sync(0), sync(1)))
            if (max == 4) return@repeat

            val all = DismissalSync.exchange(made, emptyList(), time + skew.max()).kept
            for (device in devices.toList() + listOf(DismissalSync.read(server)!!)) {
                val at = device.associate { it.key to it.at }
                for (d in all) assertEquals(d.at, at[d.key])
            }
        }
    }
}
