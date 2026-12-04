package dev.tvlauncher.home

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.tan

enum class Prayer(val labelRes: Int) {
    Fajr(R.string.prayer_fajr),
    Dhuhr(R.string.prayer_dhuhr),
    Asr(R.string.prayer_asr),
    Maghrib(R.string.prayer_maghrib),
    Isha(R.string.prayer_isha),
}

/** The five times to show (after Isha they are tomorrow's), which one is next, and how far away it is. */
class PrayerSchedule(val times: List<Long>, val next: Prayer, val minutesLeft: Int)

/**
 * Prayer times by the Umm al-Qura method, calculated offline: Fajr at 18.5°, Isha 90 minutes after
 * Maghrib (120 in Ramadan). Checked against a reference for four Saudi cities: within one minute.
 */
object PrayerTimes {

    fun schedule(city: City, now: Long, zone: ZoneId): PrayerSchedule {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val minute = now / 60_000L
        var times = forDate(city, today, zone)
        var index = times.indexOfFirst { it / 60_000L >= minute }
        if (index < 0) {
            times = forDate(city, today.plusDays(1), zone)
            index = 0
        }
        return PrayerSchedule(times, Prayer.entries[index], (times[index] / 60_000L - minute).toInt())
    }

    /** The times on [date] in the order of [Prayer], as epoch milliseconds on a whole minute. */
    private fun forDate(city: City, date: LocalDate, zone: ZoneId): List<Long> {
        // Midnight UTC of the date, moved to the city's own solar day.
        val jd = date.toEpochDay() + 2440587.5 - city.lon / 360.0

        fun noon(day: Double): Double = wrap(12.0 - sun(jd + day).second, 24.0)

        // Solar time (hours) when the sun is [angle] degrees below the horizon, before or after noon.
        fun at(angle: Double, day: Double, side: Int): Double {
            val declination = Math.toRadians(sun(jd + day).first)
            val lat = Math.toRadians(city.lat)
            val x = (-sin(Math.toRadians(angle)) - sin(declination) * sin(lat)) / (cos(declination) * cos(lat))
            return noon(day) + side * Math.toDegrees(acos(x.coerceIn(-1.0, 1.0))) / 15.0
        }

        var fajr = 5 / 24.0
        var dhuhr = 12 / 24.0
        var asr = 13 / 24.0
        var maghrib = 18 / 24.0
        repeat(2) {
            fajr = at(18.5, fajr, -1) / 24.0
            dhuhr = noon(dhuhr) / 24.0
            // Asr: an object's shadow is as long as the object, plus its shadow at noon.
            val fromZenith = Math.toRadians(abs(city.lat - sun(jd + asr).first))
            asr = at(-Math.toDegrees(atan(1 / (1 + tan(fromZenith)))), asr, 1) / 24.0
            maghrib = at(0.833, maghrib, 1) / 24.0
        }

        val midnightUtcMinutes = date.toEpochDay() * 1440L
        fun toMinutes(day: Double): Long = midnightUtcMinutes + floor((day * 24.0 - city.lon / 15.0) * 60.0 + 0.5).toLong()
        val maghribMinutes = toMinutes(maghrib)
        val ishaMinutes = maghribMinutes + if (HijriDate.isRamadan(date, zone)) 120 else 90
        return listOf(toMinutes(fajr), toMinutes(dhuhr), toMinutes(asr), maghribMinutes, ishaMinutes).map { it * 60_000L }
    }

    /** The sun's declination in degrees and the equation of time in hours, for a Julian date. */
    private fun sun(jd: Double): Pair<Double, Double> {
        val d = jd - 2451545.0
        val g = Math.toRadians(wrap(357.529 + 0.98560028 * d, 360.0))
        val q = wrap(280.459 + 0.98564736 * d, 360.0)
        val l = Math.toRadians(wrap(q + 1.915 * sin(g) + 0.020 * sin(2 * g), 360.0))
        val e = Math.toRadians(23.439 - 0.00000036 * d)
        val rightAscension = wrap(Math.toDegrees(atan2(cos(e) * sin(l), cos(l))) / 15.0, 24.0)
        return Math.toDegrees(asin(sin(e) * sin(l))) to q / 15.0 - rightAscension
    }

    private fun wrap(value: Double, max: Double): Double = value - max * floor(value / max)
}

private val StripShape = RoundedCornerShape(14.dp)
private val CellShape = RoundedCornerShape(11.dp)

/** The countdown to the next prayer, and the five times with the next one highlighted. */
@Composable
fun PrayerStrip(now: Long, city: City, textStyle: TextStyle, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val locale = Locale.getDefault()
    val zone = ZoneId.systemDefault()
    val schedule = remember(now / 60_000L, city.id, zone) { PrayerTimes.schedule(city, now, zone) }
    val clock = SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", locale)
    val number = NumberFormat.getIntegerInstance(locale)

    val nextName = stringResource(schedule.next.labelRes)
    val hours = schedule.minutesLeft / 60
    val minutes = schedule.minutesLeft % 60
    val countdown = when {
        schedule.minutesLeft <= 0 -> stringResource(R.string.prayer_now, nextName)
        hours == 0 -> stringResource(R.string.prayer_in_minutes, nextName, number.format(minutes))
        else -> stringResource(R.string.prayer_in_hours, nextName, number.format(hours), number.format(minutes))
    }

    Column(modifier = modifier) {
        Text(
            text = countdown + "  ·  " + city.name(locale),
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            style = textStyle,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(StripShape)
                .background(Color.Black.copy(alpha = 0.28f))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Prayer.entries.forEachIndexed { index, prayer ->
                val isNext = prayer == schedule.next
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CellShape)
                        .background(if (isNext) Color.White.copy(alpha = 0.22f) else Color.Transparent)
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(prayer.labelRes),
                        color = Color.White.copy(alpha = if (isNext) 1f else 0.7f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                    )
                    Text(
                        text = clock.format(Date(schedule.times[index])),
                        color = Color.White,
                        fontSize = 17.sp,
                        lineHeight = 22.sp,
                        fontWeight = if (isNext) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
