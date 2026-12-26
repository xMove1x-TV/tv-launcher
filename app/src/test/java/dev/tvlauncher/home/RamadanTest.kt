package dev.tvlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * Ramadan 1448 by Umm al-Qura: 8 February to 8 March 2027 (29 days). The expected times are from the
 * Aladhan service (Umm al-Qura method) at the app's own coordinates.
 */
class RamadanTest {
    private val zone = ZoneId.of("Asia/Riyadh")
    private val first = LocalDate.of(2027, 2, 8)
    private val last = LocalDate.of(2027, 3, 8)

    // The Hijri calendar is part of Android, so the tests say themselves which days are Ramadan.
    private fun ramadanDay(date: LocalDate): Int? =
        if (date in first..last) ChronoUnit.DAYS.between(first, date).toInt() + 1 else null

    private fun millis(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private fun at(text: String, city: City = Cities.Jeddah) = Ramadan.status(city, millis(text), zone, ::ramadanDay)

    private fun assertNear(expected: String, actual: Long) {
        val minutes = (actual - millis(expected)) / 60_000L
        assertTrue("expected $expected, off by $minutes min", abs(minutes) <= 1)
    }

    @Test
    fun timesMatchTheReference() {
        assertNear("2027-02-08T18:17", at("2027-02-08T12:00")!!.at)
        assertNear("2027-02-22T18:24", at("2027-02-22T12:00")!!.at)
        assertNear("2027-03-08T18:30", at("2027-03-08T12:00")!!.at)
        assertNear("2027-02-22T05:33", at("2027-02-22T01:00")!!.at)
        assertNear("2027-02-08T17:43", at("2027-02-08T12:00", Cities.Riyadh)!!.at)
        assertNear("2027-02-22T17:52", at("2027-02-22T12:00", Cities.Riyadh)!!.at)
        assertNear("2027-02-22T05:04", at("2027-02-22T01:00", Cities.Riyadh)!!.at)
    }

    @Test
    fun nothingBeforeRamadan() {
        assertNull(at("2027-02-06T20:00"))
        assertNull(at("2027-02-07T12:00"))
        assertNull(at("2027-02-07T18:00"))
    }

    @Test
    fun theNightBeforeTheFirstDayCountsToImsak() {
        val status = at("2027-02-07T21:00")!!
        assertEquals(FastEvent.Imsak, status.event)
        assertEquals(1, status.day)
        assertNear("2027-02-08T05:40", status.at)
    }

    @Test
    fun aDayOfRamadan() {
        assertEquals(FastEvent.Imsak, at("2027-02-20T03:00")!!.event)
        val noon = at("2027-02-20T12:00")!!
        assertEquals(FastEvent.Iftar, noon.event)
        assertEquals(13, noon.day)
        assertTrue(noon.progress in 0.4f..0.6f)
        assertEquals((noon.at - millis("2027-02-20T12:00")) / 60_000L, noon.minutesLeft.toLong())

        // At the adhan, and until 15 minutes after it, it is time for iftar; then imsak of the next day.
        val iftar = noon.at
        fun after(minutes: Int) = Ramadan.status(Cities.Jeddah, iftar + minutes * 60_000L, zone, ::ramadanDay)!!
        assertEquals(1, after(-1).minutesLeft)
        assertEquals(FastEvent.Iftar, after(0).event)
        assertEquals(0, after(0).minutesLeft)
        assertEquals(1f, after(0).progress)
        assertEquals(FastEvent.Iftar, after(14).event)
        assertTrue(after(14).minutesLeft <= 0)
        assertEquals(FastEvent.Imsak, after(15).event)
        assertEquals(14, after(15).day)
    }

    @Test
    fun imsakEndsAtFajr() {
        val fajr = at("2027-02-20T03:00")!!.at
        fun after(minutes: Int) = Ramadan.status(Cities.Jeddah, fajr + minutes * 60_000L, zone, ::ramadanDay)!!
        assertEquals(FastEvent.Imsak, after(0).event)
        assertEquals(0, after(0).minutesLeft)
        assertEquals(FastEvent.Iftar, after(1).event)
    }

    @Test
    fun theLastIftarThenNothing() {
        val iftar = at("2027-03-08T12:00")!!
        assertEquals(29, iftar.day)
        assertNotNull(Ramadan.status(Cities.Jeddah, iftar.at + 14 * 60_000L, zone, ::ramadanDay))
        assertNull(Ramadan.status(Cities.Jeddah, iftar.at + 15 * 60_000L, zone, ::ramadanDay))
        assertNull(at("2027-03-09T12:00"))
    }

    @Test
    fun everyMinuteOfTheMonthHasACountdownThatFits() {
        var time = millis("2027-02-07T18:30")
        // Until ten minutes after the last iftar in Riyadh, the earlier of the two.
        val end = millis("2027-03-08T18:09")
        while (time < end) {
            for (city in listOf(Cities.Jeddah, Cities.Riyadh)) {
                val status = Ramadan.status(city, time, zone, ::ramadanDay)!!
                assertTrue(status.minutesLeft in -14..(15 * 60))
                assertTrue(status.progress in 0f..1f)
                assertTrue(status.day in 1..29)
            }
            time += 60_000L
        }
    }

    @Test
    fun greetings() {
        fun on(hijriMonth: Int, hijriDay: Int, month: Int = 4, day: Int = 10) = DayGreeting.forDay(hijriMonth to hijriDay, month, day)
        assertNull(on(8, 29))
        assertEquals(DayGreeting.RamadanStart, on(9, 1))
        assertEquals(DayGreeting.RamadanStart, on(9, 3))
        assertEquals(DayGreeting.Ramadan, on(9, 4))
        assertEquals(DayGreeting.Ramadan, on(9, 20))
        assertEquals(DayGreeting.LastTen, on(9, 21))
        assertEquals(DayGreeting.EidFitr, on(10, 1))
        assertNull(on(10, 4))
        assertEquals(DayGreeting.Arafah, on(12, 9))
        assertEquals(DayGreeting.EidAdha, on(12, 13))
        assertNull(on(12, 14))
        assertEquals(DayGreeting.HijriNewYear, on(1, 1))
        // 22 February 2027 is also 15 Ramadan.
        assertEquals(DayGreeting.FoundingDay, on(9, 15, 2, 22))
        assertEquals(DayGreeting.NationalDay, DayGreeting.forDay(null, 9, 23))
        assertNull(DayGreeting.forDay(null, 4, 10))
    }
}
