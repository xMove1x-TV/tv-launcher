package dev.tvlauncher.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

private enum class Screen { Home, AllApps, AddFavorite, Background, City, Search, Adhkar, WallArt, Photos, Message }

private const val RecentsShown = 6

/** The options menu for one app: from edit mode on the home screen, or by holding OK in "All apps". */
private class MenuRequest(val app: LaunchableApp, val fromHome: Boolean)

private class Loaded(
    val apps: List<LaunchableApp>,
    val favorites: List<String>,
    val hidden: Set<String>,
    val recents: List<String>,
)

@Composable
fun LauncherApp(refreshTick: Int, homeTick: Int, visible: Boolean) {
    MaterialTheme(colorScheme = darkColorScheme()) {
        // Tajawal everywhere.
        CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(fontFamily = Tajawal)) {
            Launcher(refreshTick, homeTick, visible)
        }
    }
}

/** The time now, updated at the start of every minute, and at once when the launcher shows again. */
@Composable
private fun rememberNow(visible: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(visible) {
        now = System.currentTimeMillis()
        while (true) {
            val t = System.currentTimeMillis()
            delay(60_000L - t % 60_000L + 200L)
            now = System.currentTimeMillis()
        }
    }
    return now
}

@Composable
private fun Launcher(refreshTick: Int, homeTick: Int, visible: Boolean) {
    val context = LocalContext.current
    val view = LocalView.current
    val store = remember { LauncherStore(context.applicationContext) }
    val artCache = remember { ArtCache(context.applicationContext) }
    val canOpenInputs = remember { AppRepository.canOpenInputs(context) }

    // Weather and time of day.
    var city by remember { mutableStateOf(store.loadCity()) }
    var weather by remember { mutableStateOf(store.loadWeather()) }
    val now = rememberNow(visible)
    val usableWeather = WeatherService.usable(weather, now, city)
    val minuteOfDay = remember(now) {
        Calendar.getInstance().apply { timeInMillis = now }.let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
    }
    val sun = remember(now / 3_600_000L, city.id) { SunTimes.today(city) }
    val part = dayPart(minuteOfDay, sun.first, sun.second)
    val scene = sceneFor(usableWeather, part)

    // Every 30 minutes, and only while the launcher is on screen: nothing runs in the background.
    // Right after the TV starts, Wi-Fi may not be connected yet, so the first failures are retried soon.
    LaunchedEffect(visible, city.id) {
        if (!visible) return@LaunchedEffect
        var failures = 0
        while (true) {
            if (WeatherService.needsRefresh(weather, System.currentTimeMillis(), city)) {
                val fresh = withContext(Dispatchers.IO) { WeatherService.fetch(city) }
                if (fresh != null) {
                    weather = fresh
                    store.saveWeather(fresh)
                    failures = 0
                } else {
                    failures++
                }
            }
            delay(if (failures == 0) 60_000L else if (failures <= 4) 15_000L else 5 * 60_000L)
        }
    }

    // Game mode: its state is read again whenever the launcher shows, and the play time follows the clock.
    val gameStatus = GameMode.status.value
    LaunchedEffect(visible) {
        if (visible) GameMode.refresh(context)
    }
    // Whether the PlayStation is on, only while the launcher is on screen.
    DisposableEffect(visible) {
        val stop = if (visible) GameMode.watchSignal(context) else ({})
        onDispose { stop() }
    }
    val playedMinutes = remember(now, gameStatus.startedAt) {
        if (gameStatus.startedAt == null) null else GameMode.playedMinutes(context)
    }
    val gameBar = GameBar(
        active = gameStatus.active,
        playedMinutes = playedMinutes,
        busy = gameStatus.busy,
        port = gameStatus.port,
        signalPort = GameMode.signalPort.value,
        onPlay = { GameMode.play(context) },
        onNormal = { GameMode.backToNormal(context) },
        onPort = { GameMode.nextPortChoice(context) },
    )

    var apps by remember { mutableStateOf<List<LaunchableApp>?>(null) }
    var favorites by remember { mutableStateOf<List<String>>(emptyList()) }
    var hidden by remember { mutableStateOf<Set<String>>(emptySet()) }
    var recents by remember { mutableStateOf<List<String>>(emptyList()) }
    var screen by remember { mutableStateOf(Screen.Home) }
    var editing by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf<MenuRequest?>(null) }
    var showHidden by remember { mutableStateOf(false) }
    var homeFocus by remember { mutableStateOf<String?>(null) }
    var gridFocus by remember { mutableStateOf<String?>(null) }
    var background by remember { mutableStateOf(store.loadBackground()) }
    var previewBackground by remember { mutableStateOf<BackgroundStyle?>(null) }
    var backdropApp by remember { mutableStateOf<LaunchableApp?>(null) }
    var familyMessage by remember { mutableStateOf(store.loadFamilyMessage()) }
    var adhkarMorning by remember { mutableStateOf(false) }
    // Read again every minute and whenever the launcher shows; a cheap call, nothing runs in the background.
    val online = remember(now, visible) { AppRepository.isOnline(context) }

    LaunchedEffect(refreshTick) {
        val loaded = withContext(Dispatchers.IO) {
            val list = AppRepository.queryApps(context)
            val hiddenNow = store.loadHidden()
            val favs = store.resolveFavorites(list, hiddenNow)
            // Load the favorites' pictures before showing them, so the home screen does not pop in.
            val byPackage = list.associateBy { it.packageName }
            for (pkg in favs) byPackage[pkg]?.let { artCache.load(it) }
            Loaded(list, favs, hiddenNow, store.loadRecents())
        }
        apps = loaded.apps
        hidden = loaded.hidden
        recents = loaded.recents
        if (moving == null) favorites = loaded.favorites
    }

    val allApps = apps.orEmpty()
    val byPackage = remember(allApps) { allApps.associateBy { it.packageName } }
    val favoriteApps = remember(favorites, byPackage) { favorites.mapNotNull { byPackage[it] } }
    val visibleApps = remember(allApps, hidden) { allApps.filter { it.packageName !in hidden } }
    val recentApps = remember(recents, byPackage, hidden) {
        recents.filter { it !in hidden }.mapNotNull { byPackage[it] }.take(RecentsShown)
    }

    // The background on screen: the one being tried in the picker, otherwise the saved one.
    val shownBackground = previewBackground ?: background

    fun saveFavorites(list: List<String>) {
        favorites = list
        store.saveFavorites(list)
    }

    // The recent apps on screen change when the launcher shows again, not while the app is opening.
    fun openApp(pkg: String, bounds: Rect? = null) {
        if (AppRepository.launch(context, pkg, view, bounds)) store.addRecent(pkg)
    }

    fun dropMovingTile() {
        moving = null
        store.saveFavorites(favorites)
    }

    fun openHomeMenu(pkg: String) {
        val app = byPackage[pkg] ?: return
        menu = MenuRequest(app, fromHome = true)
    }

    // Only "from the app" needs to know the focused app, so the other backgrounds cause no extra work.
    fun followApp(app: LaunchableApp) {
        if (shownBackground == BackgroundStyle.FromApp) backdropApp = app
    }

    // The Home button always lands on the home screen, with edit mode and any menu closed (like Apple TV).
    LaunchedEffect(homeTick) {
        if (homeTick == 0) return@LaunchedEffect
        if (moving != null) dropMovingTile()
        editing = false
        menu = null
        previewBackground = null
        screen = Screen.Home
    }

    BackHandler(enabled = true) {
        when {
            screen == Screen.Background -> {
                previewBackground = null // cancel: back to the saved background
                screen = Screen.Home
            }
            screen != Screen.Home -> {
                screen = Screen.Home
            }
            moving != null -> dropMovingTile()
            editing -> {
                editing = false
            }
            else -> screen = Screen.WallArt // Back on the home screen shows the wall art.
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LauncherBackground(
            style = shownBackground,
            app = backdropApp ?: favoriteApps.firstOrNull(),
            artCache = artCache,
            scene = scene,
        )
        // Each screen fades in softly when it opens.
        key(screen) {
            Appear(modifier = Modifier.fillMaxSize()) {
                when (screen) {
                    Screen.Home -> HomeScreen(
                        favorites = favoriteApps,
                        recents = recentApps,
                        loaded = apps != null,
                        artCache = artCache,
                        now = now,
                        city = city,
                        weather = usableWeather,
                        night = part == DayPart.Night,
                        online = online,
                        familyMessage = familyMessage,
                        editing = editing,
                        moving = moving,
                        canAddMore = favorites.size < LauncherStore.MAX,
                        canOpenInputs = canOpenInputs,
                        game = gameBar,
                        homeTick = homeTick,
                        focusTarget = homeFocus,
                        onFocusTargetHandled = { homeFocus = null },
                        onTileClick = { pkg, bounds ->
                            when {
                                moving != null -> dropMovingTile()
                                editing -> openHomeMenu(pkg)
                                else -> {
                                    // The app opens growing out of its tile.
                                    openApp(pkg, bounds)
                                }
                            }
                        },
                        onTileLongClick = { pkg ->
                            when {
                                moving != null -> Unit
                                editing -> openHomeMenu(pkg)
                                else -> {
                                    editing = true
                                }
                            }
                        },
                        onMoveTo = { pkg, target ->
                            val list = favorites.toMutableList()
                            if (list.remove(pkg)) {
                                list.add(target.coerceIn(0, list.size), pkg)
                                favorites = list // saved when the tile is dropped
                            }
                        },
                        onRecentClick = { pkg, bounds -> openApp(pkg, bounds) },
                        onSearch = { screen = Screen.Search },
                        onAllApps = { screen = Screen.AllApps },
                        onPhotos = { screen = Screen.Photos },
                        onAdhkar = { morning ->
                            adhkarMorning = morning
                            screen = Screen.Adhkar
                        },
                        onWallArt = { screen = Screen.WallArt },
                        onMessage = { screen = Screen.Message },
                        onAddApp = { screen = Screen.AddFavorite },
                        onBackground = { screen = Screen.Background },
                        onCity = { screen = Screen.City },
                        onHijri = {
                            val next = when (HijriDate.shift.intValue) {
                                0 -> -1
                                -1 -> 1
                                else -> 0
                            }
                            HijriDate.shift.intValue = next
                            store.saveHijriShift(next)
                        },
                        onDone = {
                            if (moving != null) dropMovingTile()
                            editing = false
                        },
                        onHeroApp = { followApp(it) },
                    )
                    Screen.AllApps -> AppGridScreen(
                        title = stringResource(R.string.all_apps),
                        hint = stringResource(R.string.all_apps_hint),
                        apps = if (showHidden) allApps else visibleApps,
                        hidden = hidden,
                        artCache = artCache,
                        emptyText = stringResource(R.string.no_apps),
                        focusTarget = gridFocus,
                        onFocusTargetHandled = { gridFocus = null },
                        onClick = { app -> openApp(app.packageName) },
                        onLongClick = { app ->
                            menu = MenuRequest(app, fromHome = false)
                        },
                        onFocusedApp = { followApp(it) },
                        headerAction = {
                            if (hidden.isNotEmpty()) {
                                ShortcutButton(
                                    text = if (showHidden) {
                                        stringResource(R.string.hide_hidden)
                                    } else {
                                        stringResource(R.string.show_hidden, hidden.size)
                                    },
                                    onClick = { showHidden = !showHidden },
                                )
                            }
                        },
                    )
                    Screen.AddFavorite -> AppGridScreen(
                        title = stringResource(R.string.add_title),
                        hint = stringResource(R.string.add_hint, favorites.size, LauncherStore.MAX),
                        apps = visibleApps.filter { it.packageName !in favorites },
                        hidden = emptySet(),
                        artCache = artCache,
                        emptyText = stringResource(R.string.no_apps_to_add),
                        focusTarget = null,
                        onFocusTargetHandled = {},
                        onClick = { app ->
                            if (favorites.size < LauncherStore.MAX && app.packageName !in favorites) {
                                saveFavorites(favorites + app.packageName)
                                homeFocus = app.packageName
                            }
                            screen = Screen.Home
                        },
                        onLongClick = null,
                        onFocusedApp = { followApp(it) },
                    )
                    Screen.Background -> BackgroundScreen(
                        current = background,
                        sampleApp = backdropApp ?: favoriteApps.firstOrNull(),
                        artCache = artCache,
                        scene = scene,
                        onPreview = { style ->
                            previewBackground = style
                        },
                        onChoose = { style ->
                            background = style
                            store.saveBackground(style)
                            previewBackground = null
                            screen = Screen.Home
                        },
                    )
                    Screen.City -> CityScreen(
                        current = city,
                        onChoose = { chosen ->
                            city = chosen
                            store.saveCity(chosen)
                            screen = Screen.Home
                        },
                    )
                    Screen.Search -> SearchScreen(
                        apps = visibleApps,
                        artCache = artCache,
                        onOpen = { app -> openApp(app.packageName) },
                        onFocusedApp = { followApp(it) },
                    )
                    Screen.Adhkar -> AdhkarScreen(morning = adhkarMorning)
                    Screen.WallArt -> WallArtScreen(onExit = { screen = Screen.Home })
                    Screen.Photos -> FamilyPhotosScreen()
                    Screen.Message -> FamilyMessageScreen(
                        message = familyMessage,
                        onSave = { text ->
                            store.saveFamilyMessage(text)
                            familyMessage = store.loadFamilyMessage()
                        },
                    )
                }
            }
        }
    }

    val moveText = stringResource(R.string.move)
    val removeText = stringResource(R.string.remove_favorite)
    val addText = stringResource(R.string.add_favorite)
    val hideText = stringResource(R.string.hide_app)
    val unhideText = stringResource(R.string.unhide_app)
    val cancelText = stringResource(R.string.cancel)

    val request = menu
    if (request != null) {
        val pkg = request.app.packageName
        val options = ArrayList<MenuOption>()
        if (request.fromHome) {
            options += MenuOption(moveText) {
                menu = null
                moving = pkg
            }
            options += MenuOption(removeText) {
                val index = favorites.indexOf(pkg)
                val next = favorites - pkg
                saveFavorites(next)
                homeFocus = next.getOrNull(index) ?: next.lastOrNull()
                menu = null
            }
        } else {
            if (pkg in favorites) {
                options += MenuOption(removeText) {
                    saveFavorites(favorites - pkg)
                    menu = null
                }
            } else if (favorites.size < LauncherStore.MAX) {
                options += MenuOption(addText) {
                    saveFavorites(favorites + pkg)
                    menu = null
                }
            }
            if (pkg in hidden) {
                options += MenuOption(unhideText) {
                    val next = hidden - pkg
                    hidden = next
                    store.saveHidden(next)
                    if (next.isEmpty()) showHidden = false // the toggle disappears, so start fresh next time
                    menu = null
                }
            } else {
                options += MenuOption(hideText) {
                    val shown = if (showHidden) allApps else visibleApps
                    val index = shown.indexOfFirst { it.packageName == pkg }
                    val next = hidden + pkg
                    hidden = next
                    store.saveHidden(next)
                    // A hidden app also leaves the favorites.
                    if (pkg in favorites) saveFavorites(favorites - pkg)
                    if (!showHidden) {
                        val remaining = shown.filter { it.packageName != pkg }
                        gridFocus = (remaining.getOrNull(index) ?: remaining.lastOrNull())?.packageName
                    }
                    menu = null
                }
            }
        }
        options += MenuOption(cancelText) { menu = null }
        OptionsDialog(title = request.app.label, options = options, onDismiss = { menu = null })
    }
}
