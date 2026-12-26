package dev.tvlauncher.home

import android.view.KeyEvent as NativeKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.ZoneId
import java.util.Locale

// The recent apps wait below the screen until they get the focus (down from the bottom cards).
private val RecentsHeight = 134.dp
private val RecentWidth = 124.dp
private val RecentHeight = 70.dp

// Where each part sits, from the top of the screen (960 x 540 dp, as in the design).
private val TopRow = 46.dp
private val ChipsTop = 47.dp
private val PrayerTop = 120.dp
private val AppsTitleTop = 313.dp
private val AppsRowTop = 334.dp
private val RowPadding = 10.dp
private val BottomTop = 441.dp

private val TextShadow = Shadow(color = Color.Black.copy(alpha = 0.5f), offset = Offset(0f, 2f), blurRadius = 10f)

/** Where a card is on screen, kept without causing redraws, for the "grow from the card" open animation. */
private class BoundsHolder {
    var rect: Rect? = null
    var coordinates: LayoutCoordinates? = null
}

/**
 * The home screen, as in the design: the greeting, clock and dates on one side; the chips and the next
 * prayer on the other; a row of colored cards (the favorites, "Let's play", family photos, all apps);
 * four small cards (adhkar, wall art, the next occasion, the family message); and the key hints.
 * Pressing down from the small cards slides the screen up to the recent apps. In edit mode the
 * favorites jiggle; a card being moved follows the arrow keys.
 */
@Composable
fun HomeScreen(
    favorites: List<LaunchableApp>,
    recents: List<LaunchableApp>,
    loaded: Boolean,
    artCache: ArtCache,
    now: Long,
    city: City,
    weather: WeatherNow?,
    night: Boolean,
    online: Boolean,
    familyMessage: Pair<String, Long>?,
    editing: Boolean,
    moving: String?,
    canAddMore: Boolean,
    canOpenInputs: Boolean,
    game: GameBar,
    homeTick: Int,
    focusTarget: String?,
    onFocusTargetHandled: () -> Unit,
    onTileClick: (String, Rect?) -> Unit,
    onTileLongClick: (String) -> Unit,
    onMoveTo: (String, Int) -> Unit,
    onRecentClick: (String, Rect?) -> Unit,
    onSearch: () -> Unit,
    onAllApps: () -> Unit,
    onPhotos: () -> Unit,
    onAdhkar: (Boolean) -> Unit,
    onWallArt: () -> Unit,
    onMessage: () -> Unit,
    onAddApp: () -> Unit,
    onBackground: () -> Unit,
    onCity: () -> Unit,
    onHijri: () -> Unit,
    onDone: () -> Unit,
    onHeroApp: (LaunchableApp) -> Unit,
) {
    var focusedPackage by remember { mutableStateOf<String?>(null) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(pkg: String): FocusRequester = requesters.getOrPut(pkg) { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    var initialFocusDone by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var recentsFocused by remember { mutableStateOf(false) }
    val showRecents = recents.isNotEmpty() && !editing
    val inRecents = recentsFocused && showRecents

    // Cards off screen are not composed, so scroll to a card before focusing it.
    suspend fun focusTile(pkg: String): Boolean {
        val index = favorites.indexOfFirst { it.packageName == pkg }
        if (index < 0) return false
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            listState.scrollToItem(index)
            withFrameNanos { }
        }
        return runCatching { requesterFor(pkg).requestFocus() }.isSuccess
    }

    suspend fun leaveRecents() {
        val last = focusedPackage?.takeIf { pkg -> favorites.any { it.packageName == pkg } }
        (last ?: favorites.firstOrNull()?.packageName)?.let { focusTile(it) }
    }

    // Lets the "from the app" background follow the focused favorite.
    val heroApp = favorites.firstOrNull { it.packageName == (moving ?: focusedPackage) } ?: favorites.firstOrNull()
    LaunchedEffect(heroApp?.packageName) {
        if (heroApp != null) onHeroApp(heroApp)
    }

    // Only moves what is already drawn, so sliding to the recent apps and back is cheap.
    val lift = animateFloatAsState(
        targetValue = if (inRecents) 1f else 0f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "lift",
    )
    val liftPx = with(LocalDensity.current) { RecentsHeight.toPx() }
    val schedule = remember(now / 60_000L, city.id) { PrayerTimes.schedule(city, now, ZoneId.systemDefault()) }
    val morning = Adhkar.isMorning(schedule.next)

    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = -lift.value * liftPx },
        ) {
            // Top, start side (the right in Arabic): greeting, clock and dates.
            ClockBlock(
                now = now,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = Edge, top = TopRow),
            )
            // Top, end side: the chips (or the edit buttons) and the next prayer.
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = Edge, top = ChipsTop),
                horizontalAlignment = Alignment.End,
            ) {
                if (editing) {
                    EditButtons(
                        game = game,
                        showAdd = canAddMore && moving == null,
                        showOthers = moving == null,
                        onAddApp = onAddApp,
                        onBackground = onBackground,
                        onCity = onCity,
                        onHijri = onHijri,
                        onDone = onDone,
                    )
                } else {
                    Chips(
                        weather = weather,
                        city = city,
                        night = night,
                        online = online,
                        canOpenInputs = canOpenInputs,
                        onSearch = onSearch,
                        onCity = onCity,
                    )
                }
            }
            if (loaded) {
                PrayerCard(
                    now = now,
                    city = city,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = Edge, top = PrayerTop),
                )
            }

            // The cards row.
            Text(
                text = stringResource(R.string.your_apps),
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                style = LocalTextStyle.current.copy(shadow = TextShadow),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = Edge, top = AppsTitleTop),
            )
            if (loaded) {
                Appear(
                    durationMillis = 320,
                    fromScale = 0.98f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = AppsRowTop - RowPadding),
                ) {
                    CardsRow(
                        favorites = favorites,
                        listState = listState,
                        artCache = artCache,
                        editing = editing,
                        moving = moving,
                        game = game,
                        requesterFor = { requesterFor(it) },
                        playFocus = playFocus,
                        onFocused = { focusedPackage = it },
                        onTileClick = onTileClick,
                        onTileLongClick = onTileLongClick,
                        onMoveTo = onMoveTo,
                        onPhotos = onPhotos,
                        onAllApps = onAllApps,
                    )
                }
            }

            // The four small cards.
            BottomCards(
                now = now,
                morning = morning,
                familyMessage = familyMessage,
                editing = editing,
                onAdhkar = { onAdhkar(morning) },
                onWallArt = onWallArt,
                onMessage = onMessage,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(start = Edge, end = Edge, top = BottomTop),
            )

            HintBar(
                text = when {
                    moving != null -> stringResource(R.string.move_hint)
                    editing -> stringResource(R.string.edit_hint)
                    inRecents -> stringResource(R.string.recent_hint)
                    else -> null
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp),
            )
        }
        if (showRecents) {
            RecentRow(
                recents = recents,
                artCache = artCache,
                onClick = onRecentClick,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .graphicsLayer { translationY = (1f - lift.value) * liftPx }
                    .onFocusChanged { recentsFocused = it.hasFocus },
            )
        }
    }

    // Back, or the Home button, returns from the recent apps to the favorites.
    BackHandler(enabled = inRecents) { scope.launch { leaveRecents() } }
    LaunchedEffect(homeTick) {
        if (inRecents) leaveRecents()
    }

    LaunchedEffect(loaded, favorites.isNotEmpty()) {
        if (!initialFocusDone && loaded) {
            withFrameNanos { } // wait until the cards are laid out
            if (favorites.isEmpty()) {
                initialFocusDone = runCatching { playFocus.requestFocus() }.isSuccess
            } else {
                val target = focusTarget?.takeIf { t -> favorites.any { it.packageName == t } }
                    ?: favorites.first().packageName
                initialFocusDone = focusTile(target)
                if (focusTarget != null) onFocusTargetHandled()
            }
        }
    }

    // Focus a given card, for example the neighbor of a card that was just removed.
    LaunchedEffect(focusTarget) {
        if (initialFocusDone && focusTarget != null) {
            withFrameNanos { }
            focusTile(focusTarget)
            onFocusTargetHandled()
        }
    }

    // Keep the card being moved focused and on screen.
    LaunchedEffect(moving, favorites) {
        if (moving != null) {
            withFrameNanos { }
            focusTile(moving)
        }
    }
}

/** Weather, connection, and the small round buttons (PlayStation, stop translation, search, inputs, speed up, settings). */
@Composable
private fun Chips(
    weather: WeatherNow?,
    city: City,
    night: Boolean,
    online: Boolean,
    canOpenInputs: Boolean,
    onSearch: () -> Unit,
    onCity: () -> Unit,
) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        WeatherChip(weather = weather, city = city, night = night, onClick = onCity)
        NetworkChip(online = online)
        // One press: straight to the PlayStation's HDMI input.
        IconChip(LauncherIcons.Game, stringResource(R.string.ps_button), { GameMode.openPlayStation(context) })
        // Opens VI Translator's App info page, where Force stop closes it (and its waiting message).
        val hasTranslator = remember { GameMode.hasTranslator(context) }
        if (hasTranslator) {
            IconChip(LauncherIcons.StopCircle, stringResource(R.string.stop_translation), { GameMode.openTranslatorInfo(context) })
        }
        IconChip(LauncherIcons.Search, stringResource(R.string.search), onSearch)
        if (canOpenInputs) {
            IconChip(LauncherIcons.Inputs, stringResource(R.string.inputs), { AppRepository.openInputs(context) })
        }
        IconChip(
            LauncherIcons.Speed,
            stringResource(if (SpeedUp.busy.value) R.string.speed_busy else R.string.speed_up),
            { SpeedUp.run(context) },
        )
        IconChip(LauncherIcons.Settings, stringResource(R.string.settings), { AppRepository.openSettings(context) })
    }
}

/** Edit mode: add an app, the background, the city, the Hijri date's correction, the PlayStation's port, and done. */
@Composable
private fun EditButtons(
    game: GameBar,
    showAdd: Boolean,
    showOthers: Boolean,
    onAddApp: () -> Unit,
    onBackground: () -> Unit,
    onCity: () -> Unit,
    onHijri: () -> Unit,
    onDone: () -> Unit,
) {
    val locale = Locale.getDefault()
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (showAdd) ShortcutButton(text = stringResource(R.string.add_app), onClick = onAddApp)
        if (showOthers) {
            ShortcutButton(text = stringResource(R.string.background), onClick = onBackground)
            ShortcutButton(text = stringResource(R.string.city), onClick = onCity)
            ShortcutButton(
                text = stringResource(
                    when (HijriDate.shift.intValue) {
                        -1 -> R.string.hijri_day_less
                        1 -> R.string.hijri_day_more
                        else -> R.string.hijri_calculated
                    },
                ),
                onClick = onHijri,
            )
            ShortcutButton(
                text = if (game.port in 1..3) {
                    stringResource(R.string.game_port, NumberFormat.getIntegerInstance(locale).format(game.port))
                } else {
                    stringResource(R.string.game_port_auto)
                },
                onClick = game.onPort,
            )
        }
        ShortcutButton(text = stringResource(R.string.done), onClick = onDone)
    }
}

/**
 * The favorites as colored cards, then "Let's play", family photos and all apps. Scrolls sideways.
 * While a favorite is being moved, the arrows move it instead of the focus.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CardsRow(
    favorites: List<LaunchableApp>,
    listState: LazyListState,
    artCache: ArtCache,
    editing: Boolean,
    moving: String?,
    game: GameBar,
    requesterFor: (String) -> FocusRequester,
    playFocus: FocusRequester,
    onFocused: (String) -> Unit,
    onTileClick: (String, Rect?) -> Unit,
    onTileLongClick: (String) -> Unit,
    onMoveTo: (String, Int) -> Unit,
    onPhotos: () -> Unit,
    onAllApps: () -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // One shared animation drives the jiggle of every card; it only redraws, it does not recompose.
    val jiggle: State<Float>? = if (editing) {
        rememberInfiniteTransition(label = "jiggle").animateFloat(
            initialValue = -1.4f,
            targetValue = 1.4f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 140, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "jiggleAngle",
        )
    } else {
        null
    }
    // Read at key-press time, so the move always uses the current order and the current moving card.
    val currentFavorites by rememberUpdatedState(favorites)
    val currentMoving by rememberUpdatedState(moving)
    val currentOnMoveTo by rememberUpdatedState(onMoveTo)

    LazyRow(
        state = listState,
        modifier = Modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { event ->
                val movingPkg = currentMoving ?: return@onPreviewKeyEvent false
                val list = currentFavorites
                val index = list.indexOfFirst { it.packageName == movingPkg }
                if (index < 0) return@onPreviewKeyEvent false
                val native = event.nativeKeyEvent
                val target = moveTarget(native.keyCode, index, list.size, rtl) ?: return@onPreviewKeyEvent false
                if (native.action == NativeKeyEvent.ACTION_DOWN && target != index) {
                    currentOnMoveTo(movingPkg, target)
                }
                true
            },
        contentPadding = PaddingValues(horizontal = Edge, vertical = RowPadding),
        horizontalArrangement = Arrangement.spacedBy(CardGap),
    ) {
        itemsIndexed(favorites, key = { _, app -> app.packageName }) { index, app ->
            FavoriteCard(
                app = app,
                index = index,
                art = rememberArtwork(app, artCache),
                isMoving = app.packageName == moving,
                jiggle = jiggle,
                requester = requesterFor(app.packageName),
                isFirst = index == 0,
                isLast = moving != null && index == favorites.lastIndex,
                onFocused = { onFocused(app.packageName) },
                onClick = { bounds -> onTileClick(app.packageName, bounds) },
                onLongClick = { onTileLongClick(app.packageName) },
            )
        }
        if (moving == null) {
            item(key = "#play") {
                PlayCard(
                    game = game,
                    modifier = Modifier
                        .focusRequester(playFocus)
                        .focusProperties { if (favorites.isEmpty()) start = FocusRequester.Cancel },
                )
            }
            item(key = "#photos") {
                HomeCard(label = stringResource(R.string.family_photos), gradient = CardColors.Photos, onClick = onPhotos) {
                    CardIcon(LauncherIcons.Photo)
                }
            }
            item(key = "#all") {
                HomeCard(
                    label = stringResource(R.string.all_apps),
                    gradient = CardColors.AllApps,
                    onClick = onAllApps,
                    modifier = Modifier.focusProperties { end = FocusRequester.Cancel },
                ) {
                    CardIcon(LauncherIcons.AllApps)
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun FavoriteCard(
    app: LaunchableApp,
    index: Int,
    art: Artwork?,
    isMoving: Boolean,
    jiggle: State<Float>?,
    requester: FocusRequester,
    isFirst: Boolean,
    isLast: Boolean,
    onFocused: () -> Unit,
    onClick: (Rect?) -> Unit,
    onLongClick: () -> Unit,
) {
    val bounds = remember { BoundsHolder() }
    val icon = art?.icon
    val gradient = remember(app.packageName, icon) { CardColors.forApp(app.packageName, icon) }
    val direction = if (index % 2 == 0) 1f else -1f
    HomeCard(
        label = app.label,
        gradient = gradient,
        onClick = { onClick(bounds.rect) },
        onLongClick = onLongClick,
        highlight = isMoving,
        onFocused = onFocused,
        modifier = Modifier
            .focusRequester(requester)
            .focusProperties {
                if (isFirst) start = FocusRequester.Cancel
                if (isLast) end = FocusRequester.Cancel
            }
            .onGloballyPositioned { bounds.rect = it.boundsInWindow() }
            .graphicsLayer {
                rotationZ = if (jiggle != null && !isMoving) jiggle.value * direction else 0f
            },
    ) {
        CardAppIcon(icon = icon, label = app.label)
    }
}

/** "Let's play": starts game mode, or while it is on, shows the play time and goes back to normal. */
@Composable
private fun PlayCard(game: GameBar, modifier: Modifier) {
    val locale = Locale.getDefault()
    val played = game.playedMinutes
    val label = stringResource(
        when {
            game.busy -> R.string.game_busy
            game.active -> R.string.game_card_back
            game.signalPort != null -> R.string.game_card_ps
            else -> R.string.game_card
        },
    )
    HomeCard(
        label = label,
        gradient = CardColors.Play,
        onClick = { if (game.active) game.onNormal() else game.onPlay() },
        modifier = modifier,
        dot = game.signalPort != null && !game.active,
    ) {
        if (game.active && played != null) {
            val number = NumberFormat.getIntegerInstance(locale)
            Row(verticalAlignment = Alignment.CenterVertically) {
                CardIcon(LauncherIcons.Game, size = 22)
                Spacer(modifier = Modifier.size(6.dp))
                Text(
                    text = latinDigits(number.format(played / 60) + ":" + number.format(played % 60).padStart(2, number.format(0).first())),
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        } else {
            CardIcon(LauncherIcons.Game)
        }
    }
}

/** Adhkar, wall art, the next occasion (OK shows the one after), and the family message. */
@Composable
private fun BottomCards(
    now: Long,
    morning: Boolean,
    familyMessage: Pair<String, Long>?,
    editing: Boolean,
    onAdhkar: () -> Unit,
    onWallArt: () -> Unit,
    onMessage: () -> Unit,
    modifier: Modifier,
) {
    val day = now / 3_600_000L
    val occasions = remember(day, HijriDate.shift.intValue) { Occasions.upcoming(now, ZoneId.systemDefault()) }
    var occasion by remember(day) { mutableIntStateOf(0) }
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val cardModifier = Modifier.weight(1f)
        BottomCard(
            title = stringResource(if (morning) R.string.adhkar_morning else R.string.adhkar_evening),
            subtitle = stringResource(R.string.adhkar_sub),
            onClick = { if (!editing) onAdhkar() },
            modifier = cardModifier,
        ) { IconBox(if (morning) LauncherIcons.Sun else LauncherIcons.Moon, Color(0xFFE9C46A)) }
        BottomCard(
            title = stringResource(R.string.wall_art),
            subtitle = stringResource(R.string.wall_art_sub),
            onClick = { if (!editing) onWallArt() },
            modifier = cardModifier,
        ) { WallArtThumb() }
        val current = occasions.getOrNull(occasion % maxOf(1, occasions.size))
        BottomCard(
            title = if (current != null) occasionText(current) else "",
            subtitle = stringResource(R.string.occ_next),
            onClick = { if (occasions.isNotEmpty()) occasion = (occasion + 1) % occasions.size },
            modifier = cardModifier,
        ) { IconBox(LauncherIcons.Calendar, Color(0xFF6FD6B4)) }
        BottomCard(
            title = stringResource(R.string.family_message),
            subtitle = familyMessage?.first?.replace('\n', ' ') ?: stringResource(R.string.family_message_empty),
            onClick = { if (!editing) onMessage() },
            modifier = cardModifier,
        ) { IconBox(LauncherIcons.Message, Color(0xFFA9C1FF)) }
    }
}

/** The apps opened last, as small tiles in one row. The focus stops at both ends of the row. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RecentRow(
    recents: List<LaunchableApp>,
    artCache: ArtCache,
    onClick: (String, Rect?) -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(RecentsHeight)
            .padding(horizontal = Edge),
    ) {
        Text(
            text = stringResource(R.string.recent_apps),
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 15.sp,
            maxLines = 1,
            style = LocalTextStyle.current.copy(shadow = TextShadow),
            modifier = Modifier.height(26.dp),
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            recents.forEachIndexed { index, app ->
                key(app.packageName) {
                    val bounds = remember { BoundsHolder() }
                    AppTile(
                        app = app,
                        art = rememberArtwork(app, artCache),
                        compact = true,
                        // The row slides, so ask where the tile is only when it is opened.
                        onClick = { onClick(app.packageName, bounds.coordinates?.takeIf { it.isAttached }?.boundsInWindow()) },
                        onFocused = {},
                        modifier = Modifier
                            .size(RecentWidth, RecentHeight)
                            .focusProperties {
                                if (index == 0) start = FocusRequester.Cancel
                                if (index == recents.lastIndex) end = FocusRequester.Cancel
                            }
                            .onGloballyPositioned { bounds.coordinates = it },
                    )
                }
            }
        }
    }
}

/**
 * Where the card at [index] should go for an arrow key while it is being moved, or null when the key
 * is not an arrow. In Arabic (right to left) the left arrow moves the card forward.
 */
private fun moveTarget(keyCode: Int, index: Int, count: Int, rtl: Boolean): Int? {
    val forward = if (rtl) NativeKeyEvent.KEYCODE_DPAD_LEFT else NativeKeyEvent.KEYCODE_DPAD_RIGHT
    val backward = if (rtl) NativeKeyEvent.KEYCODE_DPAD_RIGHT else NativeKeyEvent.KEYCODE_DPAD_LEFT
    val target = when (keyCode) {
        forward -> index + 1
        backward -> index - 1
        NativeKeyEvent.KEYCODE_DPAD_DOWN, NativeKeyEvent.KEYCODE_DPAD_UP -> index
        else -> return null
    }
    return target.coerceIn(0, count - 1)
}
