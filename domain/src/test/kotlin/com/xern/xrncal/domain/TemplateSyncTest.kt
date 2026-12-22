package com.xern.xrncal.domain

import java.time.LocalTime
import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Event templates as the phone and the laptop share them. */
class TemplateSyncTest {
    private val origin = "https://dav.example"
    private val gym = EventTemplate(
        "🏋️ Gym | A&B", "$origin/alex/work/", false, 90, 1, "Phòng 3\\2", 0xFF0B8043.toInt(),
        listOf(EventReminder(30), EventReminder(10, email = true)), LocalTime.of(18, 0),
    )
    private val trip = EventTemplate("Trip", "", true, 60, 3)
    private fun titles(list: List<KeptTemplate>?) = list!!.mapNotNull { it.template?.title }

    /** The same text is in the laptop's template-sync.test.ts: what one writes the other reads. */
    private val sample = """
        1
        gym a b|1767225600000|\ud83c\udfcb\ufe0f Gym \u007c A\u0026B|0|90|1|18:00|/alex/work/|#0b8043|Ph\u00f2ng 3\u005c2|30,10e|
        run|1767225599000|
        trip|2|Trip|1|60|3|||||-|
    """.trimIndent()

    @Test
    fun theyAreWrittenAsTheLaptopReadsThemAndReadBack() {
        val list = listOf(KeptTemplate("trip", 2, trip), KeptTemplate("gym a b", 1767225600000, gym), KeptTemplate("run", 1767225599000, null))
        assertEquals(sample, TemplateSync.write(list, origin))
        assertEquals(listOf(list[1], list[2], list[0]), TemplateSync.read(sample, origin))
    }

    @Test
    fun theyHaveTheKeyTheLaptopGivesThem() {
        val keys = listOf("🏋️ Gym", "Họp  NHÓM", "Đá bóng (sân 3)", "🎉", "Straße", "İstanbul").map { TemplateSync.keep(emptyList(), trip.copy(title = it), 1).first().key }
        assertEquals(listOf("gym", "hop nhom", "da bong san 3", "🎉", "straße", "istanbul"), keys)
    }

    @Test
    fun aCalendarNotOnTheServerIsLeftOutAndKeptHere() {
        val here = TemplateSync.keep(emptyList(), trip.copy(calendarId = "phone-only"), 5)
        val text = TemplateSync.write(here, origin)
        assertFalse(text.contains("phone-only"))
        assertEquals(here, TemplateSync.merge(here, TemplateSync.read(text, origin)!!, origin))
    }

    @Test
    fun aDamagedTextIsReadAsFarAsItGoesAndALaterVersionNotAtAll() {
        assertEquals(emptyList<KeptTemplate>(), TemplateSync.read(null, origin))
        assertEquals(2, titles(TemplateSync.read("$sample\nbad|x|Bad|\n|1|\nshort|3|Short|0|60|1|", origin)).size)
        assertNull(TemplateSync.read("2\nwhatever", origin))
    }

    @Test
    fun oneDeletedStaysDeletedAndComesBackWhenSavedAgain() {
        val both = TemplateSync.keep(TemplateSync.keep(emptyList(), gym, 100), trip, 101)
        val deleted = TemplateSync.drop(both, trip, 50) // a clock that is behind
        assertEquals(listOf(gym.title), titles(TemplateSync.merge(both, deleted, origin)))
        assertEquals(listOf(gym.title), titles(TemplateSync.merge(deleted, both, origin)))
        assertEquals(listOf("Trip", gym.title), titles(TemplateSync.merge(deleted, TemplateSync.keep(deleted, trip, 60), origin)))
    }

    @Test
    fun oneATitleNewestFirstAndNoMoreThanAreListed() {
        var list = TemplateSync.keep(TemplateSync.keep(emptyList(), gym, 1), gym.copy(title = "gym a b", minutes = 120), 2)
        assertEquals(listOf("gym a b"), titles(list))
        repeat(EventTemplates.MAX + 5) { list = TemplateSync.keep(list, trip.copy(title = "T$it"), 10L + it) }
        assertEquals(EventTemplates.MAX, titles(list).size)
        assertEquals("T${EventTemplates.MAX + 4}", titles(list).first())
    }

    @Test
    fun everyDeviceEndsTheSameWhateverEachDoes() {
        val random = Random(7)
        repeat(300) {
            val devices = Array(3) { emptyList<KeptTemplate>() }
            var server: String? = null
            fun sync(d: Int): Boolean {
                val there = TemplateSync.read(server, origin)!!
                devices[d] = EventTemplates.decode(EventTemplates.encode(TemplateSync.merge(devices[d], there, origin)))
                val wanted = TemplateSync.write(devices[d], origin)
                if (wanted == TemplateSync.write(there, origin)) return false
                // Now and then another device's write lands on top.
                if (random.nextInt(5) > 0) server = wanted
                return true
            }
            repeat(25) {
                val d = random.nextInt(3)
                val t = trip.copy(title = "Event ${random.nextInt(6)}", minutes = random.nextInt(3) * 30)
                val now = random.nextInt(12).toLong() // clocks that disagree, and the same moment twice
                devices[d] = if (random.nextInt(3) == 0) TemplateSync.drop(devices[d], t, now) else TemplateSync.keep(devices[d], t, now)
                if (random.nextBoolean()) sync(random.nextInt(3))
                if (random.nextInt(20) == 0) server = null
            }
            repeat(60) { i -> sync(i % 3) }
            assertEquals(listOf(false, false, false), listOf(sync(0), sync(1), sync(2)))
            assertEquals(devices[0], devices[1])
            assertEquals(devices[0], devices[2])
        }
    }
}
