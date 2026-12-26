package dev.tvlauncher.home

import android.text.format.DateFormat
import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** The home screen's side margins. */
internal val Edge = 44.dp
internal val CardWidth = 112.dp
internal val CardHeight = 64.dp
internal val CardGap = 13.dp
private val CardShape = RoundedCornerShape(12.dp)
private val PanelShape = RoundedCornerShape(14.dp)
private val Gold = Color(0xFFE9C46A)
private val Panel = Color(0xFF0D1017).copy(alpha = 0.66f)
private val ChipColor = Color(0xFF0D1017).copy(alpha = 0.55f)
private val MoveAccent = Color(0xFF4DA3FF)
private val HomeShadow = Shadow(color = Color.Black.copy(alpha = 0.45f), offset = Offset(0f, 2f), blurRadius = 8f)

/** The home screen shows Western digits, like the design: "6:20", "25 جمادى الآخرة 1448هـ". */
fun latinDigits(text: String): String {
    val out = StringBuilder(text.length)
    for (ch in text) {
        out.append(
            when (ch) {
                in '٠'..'٩' -> '0' + (ch - '٠')
                in '۰'..'۹' -> '0' + (ch - '۰')
                else -> ch
            },
        )
    }
    return out.toString()
}

@Composable
private fun shadowed(): TextStyle = LocalTextStyle.current.copy(shadow = HomeShadow)

// ---- Top right: greeting, clock and dates ----

@Composable
fun ClockBlock(now: Long, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val locale = Locale.getDefault()
    val date = Date(now)
    val is24 = DateFormat.is24HourFormat(context)
    val time = latinDigits(SimpleDateFormat(if (is24) "H:mm" else "h:mm", locale).format(date))
    val marker = if (is24) null else SimpleDateFormat("a", locale).format(date)
    val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val special = remember(today, HijriDate.shift.intValue) {
        DayGreeting.forDay(HijriDate.monthDay(today, zone), today.monthValue, today.dayOfMonth)
    }
    val greeting = stringResource(special?.titleRes ?: if (hour in 4..11) R.string.good_morning else R.string.good_evening)
    val line = stringResource(
        special?.lineRes ?: when (hour) {
            in 4..11 -> R.string.greet_sub_morning
            in 12..16 -> R.string.greet_sub_afternoon
            in 17..23 -> R.string.greet_sub_evening
            else -> R.string.greet_sub_late
        },
    )
    val gregorian = latinDigits(SimpleDateFormat("EEEE d MMMM", locale).format(date))
    val hijri = remember(now / 60_000L, HijriDate.shift.intValue) { latinDigits(HijriDate.format(now, locale)).replace(" هـ", "هـ") }
    val style = shadowed()
    Column(modifier = modifier) {
        Text(text = greeting, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, style = style)
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = line, color = Color.White.copy(alpha = 0.62f), fontSize = 12.5.sp, style = style)
        Spacer(modifier = Modifier.height(33.dp))
        Row {
            Text(
                text = time,
                color = Color.White,
                fontSize = 96.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.alignByBaseline(),
                style = style.copy(
                    lineHeight = 96.sp,
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                ),
            )
            if (marker != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = marker,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Medium,
                    style = style,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
        Text(
            text = if (hijri.isEmpty()) gregorian else "$gregorian · $hijri",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            style = style,
            modifier = Modifier.offset(y = (-12).dp),
        )
    }
}

// ---- Top left: chips and the prayer card ----

/** A small pill that can be focused and pressed. */
@Composable
private fun ChipSurface(onClick: () -> Unit, content: @Composable (focused: Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = Modifier
            .height(26.dp)
            .onFocusChanged { focused = it.isFocused || it.hasFocus },
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = ChipColor,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF111111),
        ),
    ) {
        Box(modifier = Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) { content(focused) }
    }
}

/** The weather now and tomorrow's highest; pressing it opens the city picker. */
@Composable
fun WeatherChip(weather: WeatherNow?, city: City, night: Boolean, onClick: () -> Unit) {
    val locale = Locale.getDefault()
    val text = if (weather == null) {
        city.name(locale)
    } else {
        val now = stringResource(R.string.weather_chip, Math.round(weather.tempC).toString(), stringResource(skyName(weather.sky)))
        val tomorrow = weather.tomorrowMaxC?.let { stringResource(R.string.weather_tomorrow, Math.round(it).toString()) }
        if (tomorrow == null) now else "$now · $tomorrow"
    }
    ChipSurface(onClick = onClick) {
        Row(modifier = Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            WeatherGlyph(weather?.sky ?: Sky.Clear, night, Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(7.dp))
            Text(text = text, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

private fun skyName(sky: Sky): Int = when (sky) {
    Sky.Clear -> R.string.sky_clear
    Sky.PartlyCloudy -> R.string.sky_partly
    Sky.Cloudy -> R.string.sky_cloudy
    Sky.Rain -> R.string.sky_rain
    Sky.Thunder -> R.string.sky_thunder
    Sky.Dust -> R.string.sky_dust
    Sky.Fog -> R.string.sky_fog
}

/** "Connected" or "Offline": shown only, not focusable. */
@Composable
fun NetworkChip(online: Boolean) {
    Row(
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(50))
            .background(ChipColor)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            imageVector = LauncherIcons.Wifi,
            contentDescription = null,
            colorFilter = ColorFilter.tint(if (online) Color(0xFF8FB8FF) else Color.White.copy(alpha = 0.4f)),
            modifier = Modifier.size(15.dp),
        )
        Spacer(modifier = Modifier.width(7.dp))
        Text(
            text = stringResource(if (online) R.string.net_online else R.string.net_offline),
            color = Color.White.copy(alpha = if (online) 1f else 0.6f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/** A round icon chip; its name slides out while it is focused. */
@Composable
fun IconChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    ChipSurface(onClick = onClick) { focused ->
        Row(modifier = Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(
                imageVector = icon,
                contentDescription = label,
                colorFilter = ColorFilter.tint(if (focused) Color(0xFF111111) else Color.White.copy(alpha = 0.9f)),
                modifier = Modifier.size(16.dp),
            )
            AnimatedVisibility(visible = focused, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                Text(
                    text = label,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 6.dp, end = 3.dp),
                )
            }
        }
    }
}

/**
 * The next prayer, its time and how long until it, and the day's five times. In Ramadan the top is the
 * countdown to iftar or imsak instead, and the next prayer is the gold one of the five.
 */
@Composable
fun PrayerCard(now: Long, city: City, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val locale = Locale.getDefault()
    val zone = ZoneId.systemDefault()
    val shift = HijriDate.shift.intValue
    val schedule = remember(now / 60_000L, city.id, zone, shift) { PrayerTimes.schedule(city, now, zone) }
    val fast = remember(now / 60_000L, city.id, zone, shift) { Ramadan.status(city, now, zone) }
    val clock = SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", locale)
    fun clockTime(millis: Long) = latinDigits(clock.format(Date(millis)))
    fun timeOf(index: Int) = clockTime(schedule.times[index])
    val nextIndex = schedule.next.ordinal
    val minutesLeft = fast?.minutesLeft ?: schedule.minutesLeft
    val hours = minutesLeft / 60
    val minutes = minutesLeft % 60
    val isIftar = fast?.event == FastEvent.Iftar
    val title = if (fast != null) {
        stringResource(R.string.fast_title, fast.day.toString(), city.name(locale))
    } else {
        stringResource(R.string.prayer_next_title, city.name(locale))
    }
    val headline = when {
        fast == null -> stringResource(schedule.next.labelRes) + " " + timeOf(nextIndex)
        minutesLeft <= 0 -> stringResource(if (isIftar) R.string.iftar_now else R.string.imsak_now)
        else -> stringResource(if (isIftar) R.string.iftar else R.string.imsak) + " " + clockTime(fast.at)
    }
    val countdown = when {
        minutesLeft <= 0 && fast == null -> stringResource(R.string.prayer_due)
        minutesLeft <= 0 -> stringResource(if (isIftar) R.string.iftar_now_sub else R.string.imsak_now_sub)
        hours == 0 -> stringResource(if (fast != null) R.string.fast_left_minutes else R.string.prayer_after_minutes, minutes.toString())
        else -> stringResource(if (fast != null) R.string.fast_left_hours else R.string.prayer_after_hours, hours.toString(), minutes.toString())
    }
    Column(
        modifier = modifier
            .width(262.dp)
            .clip(PanelShape)
            .background(Panel)
            .padding(start = 17.dp, end = 17.dp, top = 18.dp, bottom = 12.dp),
    ) {
        Text(
            text = title,
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 11.5.sp,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(9.dp))
        Text(
            text = headline,
            color = Color.White,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(7.dp))
        Text(text = countdown, color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        if (fast != null) {
            // How much of the fast, or of the night, has passed.
            Spacer(modifier = Modifier.height(9.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.14f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fast.progress)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(Gold),
                )
            }
        }
        Spacer(modifier = Modifier.height(if (fast != null) 12.dp else 14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .padding(vertical = 11.dp),
        ) {
            Prayer.entries.forEachIndexed { index, prayer ->
                val gold = fast != null && index == nextIndex
                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(prayer.labelRes),
                        color = if (gold) Gold.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.58f),
                        fontSize = 10.5.sp,
                        maxLines = 1,
                    )
                    Text(
                        text = timeOf(index),
                        color = if (gold) Gold else Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

// ---- The cards row ----

/**
 * A colored card with its content in the middle and its name below. Focused: a white frame and a
 * little bigger. Holding OK (or the Menu key) runs [onLongClick] when OK is let go.
 */
@Composable
fun HomeCard(
    label: String,
    gradient: List<Color>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    highlight: Boolean = false,
    onFocused: () -> Unit = {},
    dot: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val press = remember { PressFlag() }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(CardWidth)) {
        Surface(
            onClick = onClick,
            onLongClick = if (onLongClick != null) ({ press.longPressed = true }) else null,
            modifier = modifier
                .size(CardWidth, CardHeight)
                .onFocusChanged {
                    val now = it.isFocused || it.hasFocus
                    if (now) onFocused()
                    focused = now
                }
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    when {
                        onLongClick == null -> false
                        isOkKey(native.keyCode) -> {
                            if (native.action == NativeKeyEvent.ACTION_DOWN && native.repeatCount == 0) {
                                press.longPressed = false
                            } else if (native.action == NativeKeyEvent.ACTION_UP && press.longPressed) {
                                press.longPressed = false
                                onLongClick()
                            }
                            false
                        }
                        native.keyCode == NativeKeyEvent.KEYCODE_MENU -> {
                            if (native.action == NativeKeyEvent.ACTION_UP) onLongClick()
                            true
                        }
                        else -> false
                    }
                },
            shape = ClickableSurfaceDefaults.shape(shape = CardShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = if (highlight) 1.16f else 1.12f),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(
                    border = BorderStroke(2.5.dp, if (highlight) MoveAccent else Color.White),
                    shape = CardShape,
                ),
            ),
            glow = ClickableSurfaceDefaults.glow(
                focusedGlow = Glow(elevationColor = Color.Black.copy(alpha = 0.6f), elevation = 16.dp),
            ),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = gradient.last(),
                contentColor = Color.White,
                focusedContainerColor = gradient.last(),
                focusedContentColor = Color.White,
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(gradient)),
                contentAlignment = Alignment.Center,
            ) {
                content()
                if (dot) SignalDot()
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = if (focused) 1f else 0.72f),
            fontSize = 11.5.sp,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = shadowed(),
        )
    }
}

/** A white line icon in the middle of a card. */
@Composable
fun CardIcon(icon: ImageVector, size: Int = 28) {
    Image(
        imageVector = icon,
        contentDescription = null,
        colorFilter = ColorFilter.tint(Color.White),
        modifier = Modifier.size(size.dp),
    )
}

/** An app's own icon in the middle of its card. */
@Composable
fun CardAppIcon(icon: ImageBitmap?, label: String) {
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = label,
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Text(text = label, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

object CardColors {
    val Play = listOf(Color(0xFF22A69C), Color(0xFF127A72))
    val Photos = listOf(Color(0xFF7F61E6), Color(0xFF5A3EC2))
    val AllApps = listOf(Color(0xFF3D4555), Color(0xFF262C37))
    private val Fallback = listOf(Color(0xFF4A5468), Color(0xFF2E3542))

    // The colors of the apps in the design, and a few more the user has.
    private val known = mapOf(
        "com.google.android.youtube.tv" to listOf(Color(0xFFE5483C), Color(0xFFBF3328)),
        "net.mbc.shahidTV" to listOf(Color(0xFF4FA87F), Color(0xFF2E8060)),
        "com.netflix.ninja" to listOf(Color(0xFF1C1C1C), Color(0xFF0A0A0A)),
        "com.amazon.amazonvideo.livingroom" to listOf(Color(0xFF2A86D6), Color(0xFF1A5FA3)),
        "com.intigral.jawwytv" to listOf(Color(0xFF7A3FC4), Color(0xFF52248F)),
        "com.crunchyroll.crunchyroid" to listOf(Color(0xFFF07A2E), Color(0xFFC85A1A)),
        "tv.twitch.android.app" to listOf(Color(0xFF8F4FF0), Color(0xFF6630C2)),
        "com.kick.mobile" to listOf(Color(0xFF2FA552), Color(0xFF1E7A3B)),
        "com.tcl.browser" to listOf(Color(0xFF4C93DA), Color(0xFF3569B5)),
        "com.tcl.tv" to listOf(Color(0xFF4A6FE3), Color(0xFF3451C2)),
    )

    /** The app's card colors: known ones, otherwise the main color of its icon. */
    fun forApp(packageName: String, icon: ImageBitmap?): List<Color> =
        known[packageName] ?: icon?.let { fromIcon(it) } ?: Fallback

    private fun fromIcon(icon: ImageBitmap): List<Color>? = try {
        val bitmap = icon.asAndroidBitmap()
        var red = 0f
        var green = 0f
        var blue = 0f
        var weight = 0f
        val hsv = FloatArray(3)
        val step = maxOf(1, bitmap.width / 24)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val c = bitmap.getPixel(x, y)
                if ((c ushr 24) > 128) {
                    android.graphics.Color.colorToHSV(c, hsv)
                    // Colorful pixels count most; white and black hardly at all.
                    val w = hsv[1] * hsv[2] + 0.02f
                    red += ((c shr 16) and 0xFF) * w
                    green += ((c shr 8) and 0xFF) * w
                    blue += (c and 0xFF) * w
                    weight += w
                }
                x += step
            }
            y += step
        }
        if (weight <= 0f) {
            null
        } else {
            val average = android.graphics.Color.rgb((red / weight).toInt(), (green / weight).toInt(), (blue / weight).toInt())
            android.graphics.Color.colorToHSV(average, hsv)
            if (hsv[1] < 0.15f) {
                null
            } else {
                hsv[1] = hsv[1].coerceIn(0.35f, 0.8f)
                hsv[2] = 0.7f
                val top = Color(android.graphics.Color.HSVToColor(hsv))
                hsv[2] = 0.52f
                listOf(top, Color(android.graphics.Color.HSVToColor(hsv)))
            }
        }
    } catch (e: Exception) {
        null
    }
}

// ---- The cards at the bottom ----

@Composable
fun BottomCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(70.dp),
        shape = ClickableSurfaceDefaults.shape(shape = PanelShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(border = BorderStroke(2.dp, Color.White.copy(alpha = 0.9f)), shape = PanelShape),
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Panel,
            contentColor = Color.White,
            focusedContainerColor = Color(0xFF1B2130).copy(alpha = 0.9f),
            focusedContentColor = Color.White,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon()
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                // Long occasion names ("Hijri New Year in 200 days") get a slightly smaller title.
                Text(
                    text = title,
                    fontSize = if (title.length > 19) 12.5.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A tinted square with an icon, at the start of a bottom card. */
@Composable
fun IconBox(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(tint.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            imageVector = icon,
            contentDescription = null,
            colorFilter = ColorFilter.tint(tint),
            modifier = Modifier.size(22.dp),
        )
    }
}

/** A small piece of the Sadu weave, for the wall art card. */
@Composable
fun SaduThumb() {
    Canvas(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(8.dp)),
    ) {
        drawIntoCanvas { Sadu.draw(it.nativeCanvas, size.width, size.height, size.height / 9f) }
    }
}

// ---- The hints at the bottom ----

/** "◀▶ to move · OK to open · Back: wall art", or a plain hint while editing. */
@Composable
fun HintBar(text: String?, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (text != null) {
            HintText(text)
        } else {
            KeyCap("◀▶")
            HintText(stringResource(R.string.hint_move))
            Spacer(modifier = Modifier.width(10.dp))
            KeyCap("OK")
            HintText(stringResource(R.string.hint_open))
            Spacer(modifier = Modifier.width(10.dp))
            KeyCap(stringResource(R.string.hint_back))
            HintText(stringResource(R.string.hint_wall))
        }
    }
}

@Composable
private fun KeyCap(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.85f),
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        style = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr),
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.5f),
        fontSize = 10.5.sp,
        maxLines = 1,
        modifier = Modifier.padding(horizontal = 5.dp),
    )
}

/** A small green dot: the PlayStation is on. */
@Composable
fun BoxScope.SignalDot() {
    Box(
        modifier = Modifier
            .align(Alignment.TopEnd)
            .padding(7.dp)
            .size(8.dp)
            .clip(CircleShape)
            .background(Color(0xFF4CE07A)),
    )
}
