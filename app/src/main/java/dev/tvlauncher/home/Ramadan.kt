package dev.tvlauncher.home

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** What someone who is fasting waits for: Maghrib during the day, Fajr during the night. */
enum class FastEvent { Iftar, Imsak }

/**
 * The next iftar or imsak: when ([at], epoch milliseconds), how long until it (zero or less: it is now),
 * which day of Ramadan is being fasted, and how much of the fast (or of the night) has passed, 0 to 1.
 */
class FastStatus(val event: FastEvent, val at: Long, val minutesLeft: Int, val day: Int, val progress: Float)

/**
 * The Ramadan countdown, offline, from the same Umm al-Qura times as the prayer card. Imsak is the Fajr
 * adhan itself, with no minutes added before it.
 */
object Ramadan {
    /** How long "time for iftar" stays before the countdown to imsak starts. */
    const val IFTAR_SHOWN_MINUTES = 15L

    /** Null outside Ramadan. From the Maghrib before the first day until just after the last iftar. */
    fun status(
        city: City,
        now: Long,
        zone: ZoneId,
        ramadanDay: (LocalDate) -> Int? = { HijriDate.ramadanDay(it, zone) },
    ): FastStatus? {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val minute = now / 60_000L

        fun fajr(date: LocalDate) = PrayerTimes.forDate(city, date, zone)[Prayer.Fajr.ordinal] / 60_000L
        fun maghrib(date: LocalDate) = PrayerTimes.forDate(city, date, zone)[Prayer.Maghrib.ordinal] / 60_000L
        fun until(event: FastEvent, from: Long, to: Long, day: Int) = FastStatus(
            event = event,
            at = to * 60_000L,
            minutesLeft = (to - minute).toInt(),
            day = day,
            progress = ((minute - from).toFloat() / (to - from)).coerceIn(0f, 1f),
        )

        val fajrToday = fajr(today)
        val maghribToday = maghrib(today)
        ramadanDay(today)?.let { day ->
            if (minute <= fajrToday) return until(FastEvent.Imsak, maghrib(today.minusDays(1)), fajrToday, day)
            if (minute < maghribToday + IFTAR_SHOWN_MINUTES) return until(FastEvent.Iftar, fajrToday, maghribToday, day)
        }
        if (minute < maghribToday) return null
        val tomorrow = today.plusDays(1)
        return ramadanDay(tomorrow)?.let { until(FastEvent.Imsak, maghribToday, fajr(tomorrow), it) }
    }
}

/** The greeting of a special day, in place of "good morning" and the line under it. */
enum class DayGreeting(val titleRes: Int, val lineRes: Int) {
    RamadanStart(R.string.greet_ramadan_start, R.string.greet_ramadan_start_sub),
    Ramadan(R.string.greet_ramadan, R.string.greet_ramadan_sub),
    LastTen(R.string.greet_ramadan, R.string.greet_last_ten_sub),
    EidFitr(R.string.greet_eid, R.string.greet_eid_fitr_sub),
    Arafah(R.string.occ_arafah, R.string.greet_arafah_sub),
    EidAdha(R.string.greet_eid, R.string.greet_happy_year),
    HijriNewYear(R.string.greet_hijri_new_year, R.string.greet_happy_year),
    FoundingDay(R.string.occ_founding, R.string.greet_founding_sub),
    NationalDay(R.string.greet_national, R.string.greet_national_sub);

    companion object {
        /** The greeting for a Hijri month and day (1 is Muharram; null when unknown) and a Gregorian one. */
        fun forDay(hijri: Pair<Int, Int>?, month: Int, day: Int): DayGreeting? {
            val (hijriMonth, hijriDay) = hijri ?: (0 to 0)
            return when {
                hijriMonth == 10 && hijriDay in 1..3 -> EidFitr
                hijriMonth == 12 && hijriDay == 9 -> Arafah
                hijriMonth == 12 && hijriDay in 10..13 -> EidAdha
                hijriMonth == 1 && hijriDay == 1 -> HijriNewYear
                month == 2 && day == 22 -> FoundingDay
                month == 9 && day == 23 -> NationalDay
                hijriMonth == 9 && hijriDay <= 3 -> RamadanStart
                hijriMonth == 9 && hijriDay > 20 -> LastTen
                hijriMonth == 9 -> Ramadan
                else -> null
            }
        }
    }
}
