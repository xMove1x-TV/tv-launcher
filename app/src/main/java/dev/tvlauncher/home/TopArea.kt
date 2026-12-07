package dev.tvlauncher.home

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val SoftShadow = Shadow(color = Color.Black.copy(alpha = 0.45f), offset = Offset(0f, 2f), blurRadius = 10f)

/** Game mode in the top bar: the "Let's play" and "Back to normal" buttons, the play time and the port choice. */
class GameBar(
    val active: Boolean,
    val playedMinutes: Int?,
    val busy: Boolean,
    val port: Int,
    /** The PlayStation's HDMI port while it is on, for the "PlayStation on" notice; else null. */
    val signalPort: Int?,
    val onPlay: () -> Unit,
    val onNormal: () -> Unit,
    val onPort: () -> Unit,
)

/**
 * The top of the home screen: a big thin clock, a greeting, the Gregorian and Hijri (Umm al-Qura)
 * dates, the weather, and the small buttons. In edit mode the buttons become the edit actions.
 */
@Composable
fun TopArea(
    now: Long,
    weather: WeatherNow?,
    night: Boolean,
    editing: Boolean,
    showAdd: Boolean,
    showBackground: Boolean,
    canOpenInputs: Boolean,
    game: GameBar,
    onSearch: () -> Unit,
    onAllApps: () -> Unit,
    onAddApp: () -> Unit,
    onBackground: () -> Unit,
    onCity: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val locale = Locale.getDefault()
    val date = Date(now)
    val time = SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", locale).format(date)
    val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
    val greeting = stringResource(if (hour in 4..11) R.string.good_morning else R.string.good_evening)
    val gregorian = SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(date)
    val hijri = remember(now / 60_000L) { HijriDate.format(now, locale) }
    val shadowed = LocalTextStyle.current.copy(shadow = SoftShadow)

    // "Back to normal" and the PlayStation notice go away once pressed; the focus then goes to the play
    // button instead of jumping to the settings button.
    val playFocus = remember { FocusRequester() }
    var refocusPlay by remember { mutableStateOf(false) }
    LaunchedEffect(game.active) {
        if (refocusPlay) {
            refocusPlay = false
            runCatching { playFocus.requestFocus() }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = ScreenPadding, end = ScreenPadding, top = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = time,
            color = Color.White,
            fontSize = 76.sp,
            fontWeight = FontWeight.ExtraLight,
            style = shadowed,
        )
        Spacer(modifier = Modifier.width(24.dp))
        Column {
            Text(text = greeting, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Medium, style = shadowed)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (hijri.isEmpty()) gregorian else "$gregorian  ·  $hijri",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 17.sp,
                style = shadowed,
            )
        }
        Spacer(modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (editing) {
                    if (showAdd) ShortcutButton(text = stringResource(R.string.add_app), onClick = onAddApp)
                    if (showBackground) {
                        ShortcutButton(text = stringResource(R.string.background), onClick = onBackground)
                        ShortcutButton(text = stringResource(R.string.city), onClick = onCity)
                    }
                    ShortcutButton(text = stringResource(R.string.done), onClick = onDone)
                } else {
                    IconShortcut(
                        LauncherIcons.Game,
                        stringResource(if (game.busy) R.string.game_busy else R.string.game_play),
                        game.onPlay,
                        Modifier.focusRequester(playFocus),
                    )
                    IconShortcut(LauncherIcons.Search, stringResource(R.string.search), onSearch)
                    IconShortcut(LauncherIcons.AllApps, stringResource(R.string.all_apps), onAllApps)
                    if (canOpenInputs) {
                        IconShortcut(LauncherIcons.Inputs, stringResource(R.string.inputs), onClick = { AppRepository.openInputs(context) })
                    }
                    IconShortcut(
                        LauncherIcons.Speed,
                        stringResource(if (SpeedUp.busy.value) R.string.speed_busy else R.string.speed_up),
                        { SpeedUp.run(context) },
                    )
                    IconShortcut(LauncherIcons.Settings, stringResource(R.string.settings), onClick = { AppRepository.openSettings(context) })
                }
            }
            val played = game.playedMinutes
            if (editing && showBackground) {
                // The PlayStation's HDMI port, on its own row: the edit buttons fill the row above.
                Spacer(modifier = Modifier.height(14.dp))
                ShortcutButton(
                    text = if (game.port in 1..3) {
                        stringResource(R.string.game_port, NumberFormat.getIntegerInstance(locale).format(game.port))
                    } else {
                        stringResource(R.string.game_port_auto)
                    },
                    onClick = game.onPort,
                )
            } else if (weather != null || played != null || game.active || game.signalPort != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // "Back to normal" sits here, by the play time: in the row above it pushed the settings button off.
                    if (game.active) {
                        ShortcutButton(
                            text = stringResource(R.string.game_normal),
                            onClick = {
                                refocusPlay = true
                                game.onNormal()
                            },
                        )
                        Spacer(modifier = Modifier.width(18.dp))
                    } else if (game.signalPort != null && !editing) {
                        ShortcutButton(
                            text = stringResource(
                                R.string.game_signal,
                                NumberFormat.getIntegerInstance(locale).format(game.signalPort),
                            ),
                            onClick = {
                                refocusPlay = true
                                game.onPlay()
                            },
                        )
                        Spacer(modifier = Modifier.width(18.dp))
                    }
                    if (played != null) {
                        // The play time, like a clock: "1:05".
                        val number = NumberFormat.getIntegerInstance(locale)
                        Text(
                            text = "🎮 " + number.format(played / 60) + ":" + number.format(played % 60).padStart(2, number.format(0).first()),
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Medium,
                            style = shadowed,
                        )
                        if (weather != null) Spacer(modifier = Modifier.width(22.dp))
                    }
                    if (weather != null) WeatherRow(weather, night, locale, shadowed)
                }
            }
        }
    }
}

@Composable
private fun WeatherRow(weather: WeatherNow, night: Boolean, locale: Locale, shadowed: TextStyle) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        WeatherGlyph(weather.sky, night, Modifier.size(30.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = NumberFormat.getIntegerInstance(locale).format(weather.tempC.roundToInt()) + "°",
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Light,
            style = shadowed,
        )
    }
}

/** A small round icon button; its name slides out only while it is focused. */
@Composable
fun IconShortcut(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        modifier = modifier.onFocusChanged { focused = it.isFocused || it.hasFocus },
        shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(50)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.White.copy(alpha = 0.12f),
            contentColor = Color.White.copy(alpha = 0.9f),
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF111111),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                imageVector = icon,
                contentDescription = label,
                colorFilter = ColorFilter.tint(LocalContentColor.current),
                modifier = Modifier.size(22.dp),
            )
            AnimatedVisibility(
                visible = focused,
                enter = fadeIn() + expandHorizontally(),
                exit = fadeOut() + shrinkHorizontally(),
            ) {
                Text(
                    text = label,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp),
                )
            }
        }
    }
}
