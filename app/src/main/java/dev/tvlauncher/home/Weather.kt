package dev.tvlauncher.home

import android.icu.text.DateFormat
import android.icu.util.Calendar
import android.icu.util.IslamicCalendar
import android.icu.util.ULocale
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** A place for the weather and the prayer times. */
class City(val id: String, val nameAr: String, val nameEn: String, val lat: Double, val lon: Double) {
    fun name(locale: Locale): String = if (locale.language == "ar") nameAr else nameEn
}

object Cities {
    val Jeddah = City("jeddah", "جدة", "Jeddah", 21.5433, 39.1728)
    val Riyadh = City("riyadh", "الرياض", "Riyadh", 24.7136, 46.6753)

    /** The cities in the picker. */
    val all = listOf(
        Jeddah,
        City("makkah", "مكة المكرمة", "Makkah", 21.4225, 39.8262),
        City("madinah", "المدينة المنورة", "Madinah", 24.4686, 39.6142),
        Riyadh,
        City("dammam", "الدمام", "Dammam", 26.4207, 50.0888),
        City("khobar", "الخبر", "Khobar", 26.2172, 50.1971),
        City("ahsa", "الأحساء", "Al Ahsa", 25.3833, 49.5867),
        City("jubail", "الجبيل", "Jubail", 27.0046, 49.6460),
        City("taif", "الطائف", "Taif", 21.2703, 40.4158),
        City("yanbu", "ينبع", "Yanbu", 24.0895, 38.0618),
        City("tabuk", "تبوك", "Tabuk", 28.3998, 36.5715),
        City("buraydah", "بريدة", "Buraydah", 26.3260, 43.9750),
        City("hail", "حائل", "Hail", 27.5114, 41.7208),
        City("abha", "أبها", "Abha", 18.2164, 42.5053),
        City("khamis", "خميس مشيط", "Khamis Mushait", 18.3000, 42.7333),
        City("jazan", "جازان", "Jazan", 16.8892, 42.5511),
        City("najran", "نجران", "Najran", 17.5656, 44.2289),
        City("baha", "الباحة", "Al Baha", 20.0129, 41.4677),
        City("arar", "عرعر", "Arar", 30.9753, 41.0381),
        City("sakaka", "سكاكا", "Sakaka", 29.9697, 40.2064),
    )

    // Until the user picks a city, it comes from the TV's time zone.
    // Asia/Riyadh covers all of Saudi Arabia; the user lives in Jeddah.
    private val byZone = mapOf(
        "Asia/Riyadh" to Jeddah,
        "Asia/Dubai" to City("dubai", "دبي", "Dubai", 25.2048, 55.2708),
        "Asia/Kuwait" to City("kuwait", "الكويت", "Kuwait City", 29.3759, 47.9774),
        "Asia/Qatar" to City("doha", "الدوحة", "Doha", 25.2854, 51.5310),
        "Asia/Bahrain" to City("manama", "المنامة", "Manama", 26.2285, 50.5860),
        "Asia/Muscat" to City("muscat", "مسقط", "Muscat", 23.5880, 58.3829),
        "Africa/Cairo" to City("cairo", "القاهرة", "Cairo", 30.0444, 31.2357),
    )

    fun default(): City = byZone[TimeZone.getDefault().id] ?: Jeddah

    fun byId(id: String?): City? = all.firstOrNull { it.id == id }
}

enum class Sky { Clear, PartlyCloudy, Cloudy, Rain, Thunder, Dust, Fog }

enum class DayPart { Morning, Afternoon, Sunset, Night }

/** The weather as last fetched from Open-Meteo for the city with [cityId], with tomorrow's highest temperature. */
class WeatherNow(
    val tempC: Double,
    val sky: Sky,
    val fetchedAt: Long,
    val cityId: String,
    val tomorrowMaxC: Double? = null,
)

/** What the weather background shows: the sky and the time of day. */
data class WeatherScene(val sky: Sky, val part: DayPart) {
    val id: String get() = sky.name + "_" + part.name
}

/**
 * Open-Meteo (free, no key) is the only thing in the launcher that uses the internet.
 * Without internet nothing is shown as an error: the background simply follows the time of day.
 */
object WeatherService {
    private const val REFRESH_MS = 30 * 60_000L
    private const val USABLE_MS = 3 * 60 * 60_000L

    // WMO weather codes have no dust. Open-Meteo's dust reading is always high over the desert (Riyadh's
    // median was over 3000 µg/m³ on clear days), so dust is told apart by low visibility instead:
    // normally about 17 km in Riyadh, below 5 km only a few hours a week.
    private const val DUSTY_VISIBILITY_M = 5_000.0

    /** True when there is no weather yet, it is 30 minutes old, or it belongs to another city. */
    fun needsRefresh(weather: WeatherNow?, now: Long, city: City): Boolean =
        weather == null || weather.cityId != city.id || now - weather.fetchedAt > REFRESH_MS ||
            // A reading saved before tomorrow's highest was fetched: get a new one soon.
            (weather.tomorrowMaxC == null && now - weather.fetchedAt > 5 * 60_000L)

    /**
     * The weather if it is for [city] and recent enough to show; anything else is ignored.
     * [now] only moves once a minute, so a reading that was just fetched can be slightly newer than it.
     */
    fun usable(weather: WeatherNow?, now: Long, city: City): WeatherNow? =
        weather?.takeIf { it.cityId == city.id && now - it.fetchedAt <= USABLE_MS }

    /** The current weather, or null when there is no internet. Call it off the main thread. */
    fun fetch(city: City): WeatherNow? = try {
        val json = JSONObject(
            get(
                "https://api.open-meteo.com/v1/forecast?latitude=${city.lat}&longitude=${city.lon}" +
                    "&current=temperature_2m,weather_code,visibility&daily=temperature_2m_max&forecast_days=2&timezone=auto",
            ),
        )
        val current = json.getJSONObject("current")
        var sky = skyFor(current.getInt("weather_code"))
        val visibility = current.optDouble("visibility", Double.NaN)
        if ((sky == Sky.Clear || sky == Sky.PartlyCloudy || sky == Sky.Cloudy) && visibility < DUSTY_VISIBILITY_M) {
            sky = Sky.Dust
        }
        val tomorrow = json.optJSONObject("daily")?.optJSONArray("temperature_2m_max")?.optDouble(1, Double.NaN)
        WeatherNow(
            current.getDouble("temperature_2m"),
            sky,
            System.currentTimeMillis(),
            city.id,
            tomorrow?.takeIf { !it.isNaN() },
        )
    } catch (e: Exception) {
        null
    }

    private fun skyFor(code: Int): Sky = when (code) {
        0, 1 -> Sky.Clear
        2 -> Sky.PartlyCloudy
        45, 48 -> Sky.Fog
        in 51..67, in 80..82 -> Sky.Rain
        95, 96, 99 -> Sky.Thunder
        else -> Sky.Cloudy // 3 = overcast; snow is shown as clouds
    }

    private fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        try {
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}

/** Sunrise and sunset, calculated offline (NOAA formulas), in minutes after local midnight. */
object SunTimes {
    fun today(city: City, zone: ZoneId = ZoneId.systemDefault()): Pair<Int, Int> {
        val date = LocalDate.now(zone)
        val offsetMinutes = zone.rules.getOffset(date.atStartOfDay(zone).toInstant()).totalSeconds / 60
        val g = 2 * PI / 365.0 * (date.dayOfYear - 1)
        val equationOfTime = 229.18 * (
            0.000075 + 0.001868 * cos(g) - 0.032077 * sin(g) - 0.014615 * cos(2 * g) - 0.040849 * sin(2 * g)
            )
        val declination = 0.006918 - 0.399912 * cos(g) + 0.070257 * sin(g) - 0.006758 * cos(2 * g) +
            0.000907 * sin(2 * g) - 0.002697 * cos(3 * g) + 0.00148 * sin(3 * g)
        val lat = Math.toRadians(city.lat)
        val cosHourAngle = cos(Math.toRadians(90.833)) / (cos(lat) * cos(declination)) - tan(lat) * tan(declination)
        val hourAngle = Math.toDegrees(acos(cosHourAngle.coerceIn(-1.0, 1.0)))
        val sunrise = 720 - 4 * (city.lon + hourAngle) - equationOfTime + offsetMinutes
        val sunset = 720 - 4 * (city.lon - hourAngle) - equationOfTime + offsetMinutes
        return sunrise.roundToInt() to sunset.roundToInt()
    }
}

fun dayPart(minuteOfDay: Int, sunrise: Int, sunset: Int): DayPart = when {
    minuteOfDay < sunrise - 30 || minuteOfDay >= sunset + 40 -> DayPart.Night
    minuteOfDay < sunrise + 240 -> DayPart.Morning
    minuteOfDay < sunset - 90 -> DayPart.Afternoon
    else -> DayPart.Sunset
}

/** No weather data (no internet): a clear sky that follows the time of day. */
fun sceneFor(weather: WeatherNow?, part: DayPart): WeatherScene {
    val sky = weather?.sky ?: Sky.Clear
    return if (part == DayPart.Night) {
        WeatherScene(if (sky == Sky.Clear) Sky.Clear else Sky.Cloudy, DayPart.Night)
    } else {
        WeatherScene(sky, part)
    }
}

/** The Hijri date by the Umm al-Qura calendar, for example "٢٥ جمادى الأولى ١٤٤٨ هـ". */
object HijriDate {
    /**
     * Days added to the calculated date: -1, 0 or 1. The user sets it in edit mode when the moon sighting
     * differs from the Umm al-Qura calendar. Read from the settings whenever the launcher shows.
     */
    val shift = mutableIntStateOf(0)

    /** The Hijri month (1 is Muharram, 9 is Ramadan) and day of a date, or null without the calendar. */
    fun monthDay(date: LocalDate, zone: ZoneId): Pair<Int, Int>? = try {
        val calendar = IslamicCalendar()
        calendar.calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
        calendar.timeInMillis = date.plusDays(shift.intValue.toLong()).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        calendar.get(Calendar.MONTH) + 1 to calendar.get(Calendar.DAY_OF_MONTH)
    } catch (e: Exception) {
        null
    }

    /** The day of Ramadan (1 to 30), or null on any other date. */
    fun ramadanDay(date: LocalDate, zone: ZoneId): Int? = monthDay(date, zone)?.takeIf { it.first == 9 }?.second

    /** In Ramadan, Isha is two hours after Maghrib. */
    fun isRamadan(date: LocalDate, zone: ZoneId): Boolean = ramadanDay(date, zone) != null

    fun format(millis: Long, locale: Locale): String = try {
        val uLocale = ULocale.forLocale(locale).setKeywordValue("calendar", "islamic-umalqura")
        val calendar = IslamicCalendar(uLocale)
        calendar.calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
        val formatter = DateFormat.getInstanceForSkeleton("dMMMMy", uLocale)
        formatter.calendar = calendar
        formatter.format(Date(millis + shift.intValue * 86_400_000L))
    } catch (e: Exception) {
        ""
    }
}
