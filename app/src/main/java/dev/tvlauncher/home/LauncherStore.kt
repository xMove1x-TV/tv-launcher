package dev.tvlauncher.home

import android.content.Context
import java.time.LocalDate

/** Saves the launcher's choices in SharedPreferences: the ordered favorites, the hidden apps and the background. */
class LauncherStore(context: Context) {

    private val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    fun saveFavorites(packages: List<String>) {
        prefs.edit().putString(KEY_FAVORITES, packages.joinToString("\n")).apply()
    }

    fun loadBackground(): BackgroundStyle {
        // Each redesign sets its background once (the weather, then the Sadu weave, then the user's
        // picture); after that the user's choice is kept.
        if (!prefs.getBoolean(KEY_PHOTO_BACKGROUND, false)) {
            prefs.edit()
                .putBoolean(KEY_REDESIGN_1, true)
                .putBoolean(KEY_REDESIGN_2, true)
                .putBoolean(KEY_PHOTO_BACKGROUND, true)
                .putString(KEY_BACKGROUND, BackgroundStyle.Photo.id)
                .apply()
            return BackgroundStyle.Photo
        }
        return BackgroundStyle.fromId(prefs.getString(KEY_BACKGROUND, null))
    }

    /** The last weather fetched, so the background is right at once after a restart, even offline. */
    fun loadWeather(): WeatherNow? {
        // "temperature|sky|time|city|tomorrow's highest". Older readings without a city are dropped and
        // fetched again; without tomorrow's they are kept.
        val parts = prefs.getString(KEY_WEATHER, null)?.split('|') ?: return null
        if (parts.size != 4 && parts.size != 5) return null
        val temp = parts[0].toDoubleOrNull() ?: return null
        val sky = Sky.entries.firstOrNull { it.name == parts[1] } ?: return null
        val at = parts[2].toLongOrNull() ?: return null
        return WeatherNow(temp, sky, at, parts[3], parts.getOrNull(4)?.toDoubleOrNull())
    }

    fun saveWeather(weather: WeatherNow) {
        prefs.edit()
            .putString(
                KEY_WEATHER,
                "${weather.tempC}|${weather.sky.name}|${weather.fetchedAt}|${weather.cityId}|${weather.tomorrowMaxC ?: ""}",
            )
            .apply()
    }

    fun saveBackground(style: BackgroundStyle) {
        prefs.edit().putString(KEY_BACKGROUND, style.id).apply()
    }

    /** The family message on the home screen and when it was written, or null. */
    fun loadFamilyMessage(): Pair<String, Long>? {
        val text = prefs.getString(KEY_MESSAGE, null)?.takeIf { it.isNotBlank() } ?: return null
        return text to prefs.getLong(KEY_MESSAGE + "_at", 0L)
    }

    fun saveFamilyMessage(text: String) {
        prefs.edit().putString(KEY_MESSAGE, text.trim()).putLong(KEY_MESSAGE + "_at", System.currentTimeMillis()).apply()
    }

    /**
     * The user's correction of the Hijri date (-1, 0 or 1). It is forgotten after 40 days: it is set for one
     * month's moon sighting, and must not make the next months wrong.
     */
    fun loadHijriShift(): Int {
        val age = LocalDate.now().toEpochDay() - prefs.getLong(KEY_HIJRI_SHIFT + "_at", 0L)
        return if (age in 0..40) prefs.getInt(KEY_HIJRI_SHIFT, 0).coerceIn(-1, 1) else 0
    }

    fun saveHijriShift(shift: Int) {
        prefs.edit().putInt(KEY_HIJRI_SHIFT, shift).putLong(KEY_HIJRI_SHIFT + "_at", LocalDate.now().toEpochDay()).apply()
    }

    /** The city the user picked, or the one for the TV's time zone. */
    fun loadCity(): City = Cities.byId(prefs.getString(KEY_CITY, null)) ?: Cities.default()

    fun saveCity(city: City) {
        prefs.edit().putString(KEY_CITY, city.id).apply()
    }

    /** The apps opened from the launcher, latest first. */
    fun loadRecents(): List<String> = readList(KEY_RECENTS).orEmpty()

    fun addRecent(packageName: String) {
        val next = (listOf(packageName) + loadRecents().filter { it != packageName }).take(MAX_RECENTS)
        prefs.edit().putString(KEY_RECENTS, next.joinToString("\n")).apply()
    }

    fun loadHidden(): Set<String> = readList(KEY_HIDDEN)?.toSet().orEmpty()

    fun saveHidden(packages: Set<String>) {
        prefs.edit().putString(KEY_HIDDEN, packages.sorted().joinToString("\n")).apply()
    }

    /**
     * The favorites to show, as package names: installed, not hidden, at most [MAX].
     * On the very first run it starts from [DEFAULTS] (the apps kept on this TV) and tops up to [MIN].
     */
    fun resolveFavorites(apps: List<LaunchableApp>, hidden: Set<String>): List<String> {
        val installed = apps.map { it.packageName }.toSet()
        val saved = readList(KEY_FAVORITES)
        var result = (saved ?: DEFAULTS).distinct().filter { it in installed && it !in hidden }.take(MAX)
        if (saved == null && apps.isNotEmpty()) {
            if (result.size < MIN) {
                val extra = apps.map { it.packageName }.filter { it !in result && it !in hidden }
                result = result + extra.take(MIN - result.size)
            }
            saveFavorites(result)
        }
        return result
    }

    private fun readList(key: String): List<String>? =
        prefs.getString(key, null)?.split('\n')?.filter { it.isNotBlank() }

    companion object {
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_HIDDEN = "hidden"
        private const val KEY_BACKGROUND = "background"
        private const val KEY_PHOTO_BACKGROUND = "photo_background"
        private const val KEY_REDESIGN_1 = "redesign_1"
        private const val KEY_REDESIGN_2 = "redesign_2"
        private const val KEY_MESSAGE = "family_message"
        private const val KEY_WEATHER = "weather"
        private const val KEY_CITY = "city"
        private const val KEY_HIJRI_SHIFT = "hijri_shift"
        private const val KEY_RECENTS = "recents"

        // A few more than fit on screen, in case some are removed or hidden.
        private const val MAX_RECENTS = 12
        const val MIN = 6
        const val MAX = 12

        val DEFAULTS = listOf(
            "com.google.android.youtube.tv",
            "com.netflix.ninja",
            "net.mbc.shahidTV",
            "com.amazon.amazonvideo.livingroom",
            "com.intigral.jawwytv",
            "com.thmanyah.shasha.tv",
            "com.crunchyroll.crunchyroid",
            "tv.twitch.android.app",
            "com.kick.mobile",
            "com.shadeed.leostore",
        )
    }
}
