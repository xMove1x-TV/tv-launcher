package dev.tvlauncher.home

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.tv.TvContract
import android.net.Uri
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

private const val TAG = "TvLauncherGame"

/**
 * TCL's own TV library (com.tcl.tvmanager, an optional library in the manifest). It exists only on
 * TCL TVs, so it is called by reflection, and every call may fail: a failure only skips that setting.
 */
private class TclTv(context: Context) {
    private val app = context.applicationContext
    private val managers = HashMap<String, Any?>()

    private fun manager(name: String): Any? = managers.getOrPut(name) {
        try {
            Class.forName("com.tcl.tvmanager.$name").getMethod("getInstance", Context::class.java).invoke(null, app)
        } catch (e: Throwable) {
            Log.w(TAG, "$name unavailable: ${rootCause(e)}")
            null
        }
    }

    /** Calls [method] (found by name and number of arguments). A failure is logged and returned. */
    fun call(managerName: String, method: String, vararg args: Any?): Result<Any?> {
        val target = manager(managerName) ?: return Result.failure(IllegalStateException("$managerName unavailable"))
        return invoke(target, managerName, method, args)
    }

    /**
     * Calls the layer under the managers (com.tcl.tosapi.atv, for example TvVideoApi): its setters
     * return TCL's result code, which the managers drop.
     */
    fun api(className: String, method: String, vararg args: Any?): Result<Any?> {
        val target = managers.getOrPut("api.$className") {
            try {
                Class.forName("com.tcl.tosapi.atv.$className").getMethod("getInstance").invoke(null)
            } catch (e: Throwable) {
                Log.w(TAG, "$className unavailable: ${rootCause(e)}")
                null
            }
        } ?: return Result.failure(IllegalStateException("$className unavailable"))
        return invoke(target, className, method, args)
    }

    private fun invoke(target: Any, owner: String, method: String, args: Array<out Any?>): Result<Any?> = try {
        val m = target.javaClass.methods.first { it.name == method && it.parameterTypes.size == args.size }
        Result.success(m.invoke(target, *args))
    } catch (e: Throwable) {
        Log.w(TAG, "$owner.$method failed: ${rootCause(e)}")
        Result.failure(e)
    }

    fun enumOf(className: String, name: String): Any? = try {
        Class.forName("com.tcl.tvmanager.vo.$className").enumConstants?.firstOrNull { (it as Enum<*>).name == name }
    } catch (e: Throwable) {
        null
    }

    private fun rootCause(e: Throwable): String = generateSequence(e) { it.cause }.last().toString()

    companion object {
        const val PICTURE = "TTvPictureManager"
        const val COMMON = "TTvCommonManager"
        const val CEC = "TTvCecManager"
        const val FUNCTION = "TTvFunctionManager"
    }
}

/** What the launcher shows for game mode. */
data class GameStatus(
    /** The game settings are on: "back to normal" can put the saved ones back. */
    val active: Boolean = false,
    /** When the play time started, or null when it is not counting (for example after the TV slept). */
    val startedAt: Long? = null,
    val busy: Boolean = false,
    /** The PlayStation's HDMI port chosen by the user, or 0 to find it automatically. */
    val port: Int = 0,
)

/**
 * "Let's play": turns the PlayStation on over HDMI-CEC when it can, switches to its HDMI input, says
 * whether TCL's Game mode switch is on, turns the processing that adds delay (MEMC, noise reduction)
 * off, then opens VI Translator. "Back to normal" puts the saved settings back. A play timer reminds to take a break
 * after two hours. Nothing runs in the background: only a one-off alarm for the reminder.
 */
object GameMode {
    private const val PREFS = "game"
    private const val KEY_ACTIVE = "active"
    private const val KEY_PORT_USED = "port_used"
    private const val KEY_PORT_CHOICE = "port_choice"
    private const val KEY_GAME_MODE = "before_game_mode"
    private const val KEY_MEMC = "before_memc"
    private const val KEY_NOISE = "before_noise"
    private const val KEY_PICTURE_MODE = "before_picture_mode"
    private const val KEY_PICTURE_SET = "game_picture_mode"
    private const val KEY_FILM = "before_film"
    private const val KEY_TLINK = "before_tlink"
    private const val KEY_START_WALL = "start_wall"
    private const val KEY_START_ELAPSED = "start_elapsed"
    private const val KEY_START_UPTIME = "start_uptime"
    private const val KEY_LAST_REPORT = "last_report"

    const val VI_TRANSLATOR = "app.vitranslator.tv"
    private const val TV_APP = "com.tcl.tv"
    private const val REMIND_AFTER_MS = 2 * 60 * 60_000L
    private const val REMIND_AGAIN_MS = 30 * 60_000L
    private val PlayStationName = Regex("(?i)play ?station|^ps ?[2-5]\\b|^ps[2-5]")

    /** Shown by the launcher; updated after every change. */
    val status = mutableStateOf(GameStatus())

    // Only for the few seconds after a button is pressed, so they finish even when the TV app is in front.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Reads the saved state. The play time stops counting if the TV slept or restarted since it started. */
    fun refresh(context: Context) {
        val p = prefs(context)
        if (p.contains(KEY_START_WALL) && sleptSinceStart(p)) {
            stopTimer(context)
        }
        status.value = status.value.copy(
            active = p.getBoolean(KEY_ACTIVE, false),
            startedAt = if (p.contains(KEY_START_WALL)) p.getLong(KEY_START_WALL, 0L) else null,
            port = p.getInt(KEY_PORT_CHOICE, 0),
        )
    }

    /** Auto, then HDMI 1, 2 and 3. */
    fun nextPortChoice(context: Context) {
        val next = (prefs(context).getInt(KEY_PORT_CHOICE, 0) + 1) % 4
        prefs(context).edit().putInt(KEY_PORT_CHOICE, next).apply()
        refresh(context)
        checkSignal(context)
    }

    /**
     * The "PlayStation" button: switches straight to its HDMI input (the port chosen in edit mode, or
     * HDMI 1 on "auto"). Nothing else changes: no picture settings, no timer.
     */
    fun openPlayStation(context: Context) {
        val choice = prefs(context).getInt(KEY_PORT_CHOICE, 0)
        val port = if (choice in 1..3) choice else 1
        val inputs = hdmiInputs(context)
        Log.i(TAG, "PlayStation button: HDMI $port (${inputs[port]})")
        if (!openHdmi(context, inputs[port])) {
            showBigMessage(context, context.getString(R.string.ps_failed, number(port)))
        }
    }

    /** Whether VI Translator is installed, for the "Stop translation" button. */
    fun hasTranslator(context: Context): Boolean =
        runCatching { context.packageManager.getApplicationInfo(VI_TRANSLATOR, 0) }.isSuccess

    /**
     * The "Stop translation" button. Android lets only system apps close another app, and VI Translator
     * has no way in for other apps, so this opens its App info page with a hint: Force stop there closes the
     * app and its message on the screen ("Waiting for VI Translator..."), and keeps the pairing, which is in
     * the app's data. Opening VI Translator again starts the translations again.
     */
    fun openTranslatorInfo(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", VI_TRANSLATOR, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
            showBigMessage(context, context.getString(R.string.stop_translation_hint))
        } catch (e: Exception) {
            Log.w(TAG, "VI Translator's App info page could not be opened", e)
        }
    }

    /** The PlayStation's HDMI port while Android sees it connected, for the "PlayStation on" notice; else null. */
    val signalPort = mutableStateOf<Int?>(null)

    /**
     * Follows the state of the HDMI inputs while the launcher is on screen: Android tells when it
     * changes, so nothing polls and nothing runs in the background. Returns what stops it.
     */
    fun watchSignal(context: Context): () -> Unit {
        val app = context.applicationContext
        val manager = app.getSystemService(TvInputManager::class.java) ?: return {}
        val callback = object : TvInputManager.TvInputCallback() {
            override fun onInputStateChanged(inputId: String, state: Int) = checkSignal(app)
        }
        checkSignal(app)
        val registered = runCatching { manager.registerCallback(callback, Handler(Looper.getMainLooper())) }.isSuccess
        return { if (registered) manager.unregisterCallback(callback) }
    }

    /** The chosen port, or on "auto" the first HDMI port with a connected device. */
    private fun checkSignal(context: Context) {
        val manager = context.getSystemService(TvInputManager::class.java) ?: return
        val inputs = hdmiInputs(context)
        val choice = prefs(context).getInt(KEY_PORT_CHOICE, 0)
        val ports = if (choice in 1..3) listOf(choice) else inputs.keys.sorted()
        val port = ports.firstOrNull { n ->
            val id = inputs[n] ?: return@firstOrNull false
            runCatching { manager.getInputState(id) }.getOrNull() == TvInputManager.INPUT_STATE_CONNECTED
        }
        if (port != signalPort.value) Log.i(TAG, "HDMI signal on port: $port")
        signalPort.value = port
    }

    fun play(context: Context) {
        if (status.value.busy) return
        val app = context.applicationContext
        status.value = status.value.copy(busy = true)
        scope.launch {
            try {
                playNow(app)
            } catch (e: Throwable) {
                Log.e(TAG, "play failed", e)
            } finally {
                status.value = status.value.copy(busy = false)
                refresh(app)
            }
        }
    }

    fun backToNormal(context: Context) {
        if (status.value.busy) return
        val app = context.applicationContext
        status.value = status.value.copy(busy = true)
        scope.launch {
            try {
                backToNormalNow(app)
            } catch (e: Throwable) {
                Log.e(TAG, "back to normal failed", e)
            } finally {
                status.value = status.value.copy(busy = false)
                refresh(app)
            }
        }
    }

    private suspend fun playNow(context: Context) {
        val p = prefs(context)
        val tcl = TclTv(context)
        val alreadyActive = p.getBoolean(KEY_ACTIVE, false)
        val report = ArrayList<String>()
        val edit = p.edit()

        // HDMI-CEC (TCL calls it T-Link) is needed to turn the PlayStation on. It is turned on only for the
        // game, and "back to normal" turns it off again if it was off. The TV looks for devices while
        // the input switches, so nothing waits for it here.
        val firstDevices = withContext(Dispatchers.IO) {
            val tlinkBefore = tcl.call(TclTv.CEC, "isTLinkEnable").getOrNull() as? Boolean
            if (!alreadyActive) {
                edit.clear().putBoolean(KEY_ACTIVE, true).putInt(KEY_PORT_CHOICE, p.getInt(KEY_PORT_CHOICE, 0))
                if (tlinkBefore != null) edit.putBoolean(KEY_TLINK, tlinkBefore)
                edit.commit()
            }
            Log.i(TAG, "T-Link before: $tlinkBefore")
            if (tlinkBefore == false) {
                tcl.call(TclTv.CEC, "setTLinkEnable", true)
                // Also shows whether the TV takes changes from this app at all.
                Log.i(TAG, "T-Link after turning it on: " + tcl.call(TclTv.CEC, "isTLinkEnable").getOrNull())
            }
            cecDevices(tcl)
        }
        var playStation = firstDevices.firstOrNull { PlayStationName.containsMatchIn(it.name) }

        val port = choosePort(context, tcl, p, playStation)
        val inputs = hdmiInputs(context)
        Log.i(TAG, "HDMI inputs: " + inputs.entries.joinToString { "${it.key}=${it.value}" } + "; using HDMI $port")

        // Switch to the PlayStation's input. The picture settings belong to each input, so they are
        // changed after the switch.
        if (!openHdmi(context, inputs[port])) report += context.getString(R.string.game_input_failed)
        withContext(Dispatchers.IO) {
            waitForSource(tcl, port)
            waitForPicture(tcl)
        }

        withContext(Dispatchers.IO) {
            val gameBefore = tcl.call(TclTv.PICTURE, "getPictureGameMode").getOrNull() as? Boolean
            val gameSupport = tcl.call(TclTv.PICTURE, "isSupportGameMode").getOrNull() as? Int
            val modeBefore = (tcl.call(TclTv.PICTURE, "getPictureMode").getOrNull() as? Enum<*>)?.name
            val memcSupported = tcl.call(TclTv.PICTURE, "isMemcSupport").getOrNull() as? Boolean
            val memcBefore = (tcl.call(TclTv.PICTURE, "getMemcLevel").getOrNull() as? Enum<*>)?.name
            val noiseBefore = (tcl.call(TclTv.PICTURE, "getPictureNoiseReduction").getOrNull() as? Enum<*>)?.name
            val filmBefore = tcl.call(TclTv.PICTURE, "getPictureFilmModeEnable").getOrNull() as? Boolean
            val source = tcl.enumOf("EnTCLInputSource", "EN_TCL_HDMI$port")
            val edid = source?.let { tcl.call(TclTv.COMMON, "getHdmiEdidVer", it).getOrNull() }
            Log.i(
                TAG,
                "before: gameMode=$gameBefore (support=$gameSupport), pictureMode=$modeBefore, " +
                    "memc=$memcBefore (support=$memcSupported), noise=$noiseBefore, film=$filmBefore, edid=$edid",
            )
            // Each setting's old value is saved before it changes, once per game: a second press (say,
            // once the PlayStation is on) saves only what the first one did not change.
            val pictureKeys = listOf(KEY_GAME_MODE, KEY_PICTURE_MODE, KEY_MEMC, KEY_NOISE, KEY_FILM)
            val hadPicture = pictureKeys.any { p.contains(it) }
            val fresh = HashSet<String>()
            val e = p.edit()
            if (gameBefore != null && !p.contains(KEY_GAME_MODE)) e.putBoolean(KEY_GAME_MODE, gameBefore).also { fresh += KEY_GAME_MODE }
            if (modeBefore != null && !p.contains(KEY_PICTURE_MODE)) e.putString(KEY_PICTURE_MODE, modeBefore).also { fresh += KEY_PICTURE_MODE }
            if (memcBefore != null && memcSupported == true && !p.contains(KEY_MEMC)) e.putString(KEY_MEMC, memcBefore).also { fresh += KEY_MEMC }
            if (noiseBefore != null && !p.contains(KEY_NOISE)) e.putString(KEY_NOISE, noiseBefore).also { fresh += KEY_NOISE }
            if (filmBefore != null && !p.contains(KEY_FILM)) e.putBoolean(KEY_FILM, filmBefore).also { fresh += KEY_FILM }
            if (!hadPicture) e.putInt(KEY_PORT_USED, port)
            e.commit()

            // TCL's "Game mode" switch (TCL settings > System > Game mode). This TV takes it only from TCL's
            // own settings, so it is only read and shown here; while it is on, TCL hides the picture modes.
            val gameSwitch = tcl.enumOf("EnTCLSpecialMode", "EN_TCL_GAME_MODE")
                ?.let { tcl.call(TclTv.FUNCTION, "getSpecialModeEnable", it).getOrNull() as? Boolean }
            Log.i(TAG, "TCL Game mode switch: $gameSwitch")
            if (gameSwitch != null) {
                report += context.getString(if (gameSwitch) R.string.game_switch_on else R.string.game_switch_off)
            } else {
                // No such switch: TCL's picture Game Mode where the TV has one; otherwise the "Game" picture
                // mode, in its HDR10 or HLG form when the picture is HDR. Dolby Vision has none.
                var gameOn = gameSupport != 0 &&
                    tcl.call(TclTv.PICTURE, "setPictureGameMode", true).getOrNull() == true &&
                    tcl.call(TclTv.PICTURE, "getPictureGameMode").getOrNull() == true
                val hdr = modeBefore != null && (modeBefore.startsWith("EN_TCL_HDR") || modeBefore.startsWith("EN_TCL_HLG") ||
                    modeBefore.startsWith("EN_TCL_DOBLY"))
                if (!gameOn && modeBefore != null) {
                    val target = when {
                        modeBefore.startsWith("EN_TCL_HDR10_") -> "EN_TCL_HDR10_GAME"
                        modeBefore.startsWith("EN_TCL_HLG_") -> "EN_TCL_HLG_GAME"
                        hdr -> null
                        else -> "EN_TCL_GAME"
                    }
                    gameOn = modeBefore == target || target != null && setPictureMode(tcl, target)
                    if (gameOn && target != null && KEY_PICTURE_MODE in fresh && modeBefore != target) {
                        p.edit().putString(KEY_PICTURE_SET, target).commit()
                    }
                }
                report += context.getString(
                    when {
                        gameOn -> R.string.game_ok_mode
                        hdr -> R.string.game_no_mode_hdr
                        else -> R.string.game_no_mode
                    },
                )
            }

            // The setters answer "true" even when the TV ignores them, so every result is read back.
            // (The Game picture mode may already have turned MEMC and noise reduction off.)
            if (filmBefore == true) tcl.call(TclTv.PICTURE, "setPictureFilmModeEnable", false)
            val filmAfter = tcl.call(TclTv.PICTURE, "getPictureFilmModeEnable").getOrNull() as? Boolean
            if (filmBefore == true && filmAfter == false) report += context.getString(R.string.game_ok_film)

            var memcAfter: String? = null
            if (memcSupported == true) {
                if (enumName(tcl, "getMemcLevel") != "EN_TCL_MEMC_CLOSE") {
                    tcl.enumOf("EnTCLMemcLevel", "EN_TCL_MEMC_CLOSE")?.let { tcl.call(TclTv.PICTURE, "setMemcLevel", it) }
                }
                memcAfter = enumName(tcl, "getMemcLevel")
                report += context.getString(
                    if (memcAfter == "EN_TCL_MEMC_CLOSE") R.string.game_ok_memc else R.string.game_no_memc_change,
                )
            } else {
                report += context.getString(R.string.game_no_memc)
            }

            if (enumName(tcl, "getPictureNoiseReduction") != "EN_TCL_NOISE_REDUCTION_OFF") {
                tcl.enumOf("EnTCLPictureNoiseReductionMode", "EN_TCL_NOISE_REDUCTION_OFF")
                    ?.let { tcl.call(TclTv.PICTURE, "setPictureNoiseReduction", it) }
            }
            val noiseAfter = enumName(tcl, "getPictureNoiseReduction")
            report += context.getString(
                if (noiseAfter == "EN_TCL_NOISE_REDUCTION_OFF") R.string.game_ok_noise else R.string.game_no_noise,
            )
            report += context.getString(R.string.game_no_allm)
            Log.i(TAG, "after: " + pictureState(tcl))

            // Keep only what really changed, so "back to normal" puts back just that, and does not
            // switch to the PlayStation's input when there is nothing to put back.
            val gameAfter = tcl.call(TclTv.PICTURE, "getPictureGameMode").getOrNull() as? Boolean
            val unchanged = HashSet<String>()
            if (gameAfter == null || gameAfter == gameBefore) unchanged += KEY_GAME_MODE
            if (!p.contains(KEY_PICTURE_SET)) unchanged += KEY_PICTURE_MODE
            if (filmAfter == null || filmAfter == filmBefore) unchanged += KEY_FILM
            if (memcAfter == null || memcAfter == memcBefore) unchanged += KEY_MEMC
            if (noiseAfter == null || noiseAfter == noiseBefore) unchanged += KEY_NOISE
            val cleanup = p.edit()
            fresh.filter { it in unchanged }.forEach { cleanup.remove(it) }
            cleanup.commit()
        }

        // By now the TV has had a few seconds to find the HDMI-CEC devices; give it a little longer.
        if (playStation == null) {
            val found = withContext(Dispatchers.IO) {
                var devices = cecDevices(tcl)
                waitFor(6_000L) {
                    devices = cecDevices(tcl)
                    devices.any { PlayStationName.containsMatchIn(it.name) }
                }
                Log.i(
                    TAG,
                    "CEC devices: " + devices.joinToString { "${it.name}(num=${it.num}, port=${it.port}, type=${it.type})" } +
                        "; T-Link now " + tcl.call(TclTv.CEC, "isTLinkEnable").getOrNull(),
                )
                devices.firstOrNull { PlayStationName.containsMatchIn(it.name) }
            }
            playStation = found
        }
        if (playStation != null) {
            val ps = playStation
            val on = withContext(Dispatchers.IO) { tcl.call(TclTv.CEC, "cecPowerOnDeviceByNum", ps.num).isSuccess }
            report.add(0, context.getString(if (on) R.string.game_cec_on else R.string.game_cec_failed))
            if (ps.port in 1..4 && ps.port != port) {
                report.add(1, context.getString(R.string.game_cec_other_port, number(ps.port)))
            }
        } else {
            report.add(0, context.getString(R.string.game_cec_missing))
        }

        if (!p.contains(KEY_START_WALL)) startTimer(context)
        val text = context.getString(R.string.game_report_on, number(port)) + "\n" + report.joinToString("\n")
        p.edit().putString(KEY_LAST_REPORT, text).apply()
        Log.i(TAG, text.replace('\n', '|'))
        showBigMessage(context, text)

        // VI Translator last, so it opens over the game; Back returns to the game.
        delay(1_500L)
        if (!AppRepository.launch(context, VI_TRANSLATOR)) Log.w(TAG, "VI Translator could not be opened")
    }

    private suspend fun backToNormalNow(context: Context) {
        val p = prefs(context)
        val minutes = playedMinutes(context)
        if (!p.getBoolean(KEY_ACTIVE, false)) {
            stopTimer(context)
            return
        }
        val tcl = TclTv(context)
        val port = p.getInt(KEY_PORT_USED, 1)
        val hasPicture = p.contains(KEY_GAME_MODE) || p.contains(KEY_PICTURE_MODE) || p.contains(KEY_MEMC) ||
            p.contains(KEY_NOISE) || p.contains(KEY_FILM)
        var failed = false

        // The picture settings belong to the PlayStation's input, so that input must be the current one.
        val current = withContext(Dispatchers.IO) { (tcl.call(TclTv.COMMON, "getCurrentInputSource").getOrNull() as? Enum<*>)?.name }
        Log.i(TAG, "back to normal: current source $current, game port HDMI $port")
        var switched = false
        if (hasPicture && current != "EN_TCL_HDMI$port") {
            switched = openHdmi(context, hdmiInputs(context)[port])
            withContext(Dispatchers.IO) {
                waitForSource(tcl, port)
                waitForPicture(tcl)
            }
        }

        withContext(Dispatchers.IO) {
            // Only what game mode changed is put back.
            if (p.contains(KEY_GAME_MODE)) {
                val before = p.getBoolean(KEY_GAME_MODE, false)
                if (tcl.call(TclTv.PICTURE, "getPictureGameMode").getOrNull() != before) {
                    failed = failed or (tcl.call(TclTv.PICTURE, "setPictureGameMode", before).getOrNull() != true)
                }
            }
            // The picture mode goes back only while it is still the Game mode set here: when the signal
            // changed between SDR and HDR, the TV is on another list of modes, and the user may have
            // picked another mode by hand.
            val before = p.getString(KEY_PICTURE_MODE, null)
            val set = p.getString(KEY_PICTURE_SET, null)
            if (before != null && set != null) {
                val now = enumName(tcl, "getPictureMode")
                if (now == set) {
                    failed = failed or !setPictureMode(tcl, before)
                } else {
                    Log.i(TAG, "picture mode is $now, not $set: left as it is")
                    // Another mode on the same list was picked by hand; on the other list it could not go back.
                    failed = failed or !sameRange(now, set)
                }
            }
            if (p.contains(KEY_FILM)) {
                val before = p.getBoolean(KEY_FILM, false)
                if (tcl.call(TclTv.PICTURE, "getPictureFilmModeEnable").getOrNull() != before) {
                    failed = failed or (tcl.call(TclTv.PICTURE, "setPictureFilmModeEnable", before).getOrNull() != true)
                }
            }
            p.getString(KEY_MEMC, null)?.let { name ->
                if (enumName(tcl, "getMemcLevel") != name) {
                    val level = tcl.enumOf("EnTCLMemcLevel", name)
                    failed = failed or (level == null || tcl.call(TclTv.PICTURE, "setMemcLevel", level).getOrNull() != true)
                }
            }
            p.getString(KEY_NOISE, null)?.let { name ->
                if (enumName(tcl, "getPictureNoiseReduction") != name) {
                    val mode = tcl.enumOf("EnTCLPictureNoiseReductionMode", name)
                    failed = failed or (mode == null || tcl.call(TclTv.PICTURE, "setPictureNoiseReduction", mode).getOrNull() != true)
                }
            }
            if (p.contains(KEY_TLINK) && !p.getBoolean(KEY_TLINK, true)) {
                failed = failed or tcl.call(TclTv.CEC, "setTLinkEnable", false).isFailure
            }
            Log.i(TAG, "restored: " + pictureState(tcl) + ", tlink=${tcl.call(TclTv.CEC, "isTLinkEnable").getOrNull()}, failed=$failed")
        }

        stopTimer(context)
        // Keep the user's port choice; forget the rest.
        val choice = p.getInt(KEY_PORT_CHOICE, 0)
        p.edit().clear().putInt(KEY_PORT_CHOICE, choice).commit()

        val played = minutes?.let { formatDuration(context, it) }
        val text = buildString {
            append(context.getString(R.string.game_restored))
            if (played != null) append("\n").append(context.getString(R.string.game_played, played))
            if (failed) append("\n").append(context.getString(R.string.game_restore_failed))
        }
        showBigMessage(context, text)
        if (switched) {
            delay(1_200L)
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Sets the picture mode and waits up to two seconds to see it; then tries TCL's longer form once. */
    private suspend fun setPictureMode(tcl: TclTv, name: String): Boolean {
        val mode = tcl.enumOf("EnTCLPictureMode", name) as? Enum<*> ?: return false
        // What TTvPictureManager does, but keeping TCL's answer for the log.
        val code = tcl.api("TvVideoApi", "setPictureMode", mode.ordinal)
        if (code.isFailure) tcl.call(TclTv.PICTURE, "setPictureMode", mode)
        Log.i(TAG, "setPictureMode($name = ${mode.ordinal}) -> ${code.getOrNull()}")
        if (waitFor(2_000L) { enumName(tcl, "getPictureMode") == name }) return true
        val current = tcl.enumOf("EnTCLSourceType", "EN_TCL_SRC_TYPE_CURRENT") as? Enum<*>
        val video = tcl.enumOf("EnTCLVideoMode", "EN_TCL_VIDEO_2D") as? Enum<*>
        val save = tcl.enumOf("EnTCLActCtrl", "EN_TCL_ACT_EXEC_SAVE") as? Enum<*>
        if (current == null || video == null || save == null) return false
        val longCode = tcl.api("TvVideoApi", "setPictureMode", current.ordinal, video.ordinal, mode.ordinal, save.ordinal)
        if (longCode.isFailure) tcl.call(TclTv.PICTURE, "setPictureMode", current, video, mode, save)
        Log.i(TAG, "setPictureMode($name) did not take; the long form -> ${longCode.getOrNull()}")
        return waitFor(2_000L) { enumName(tcl, "getPictureMode") == name }
    }

    /** Both SDR modes, or both from the same HDR list. */
    private fun sameRange(a: String?, b: String?): Boolean {
        fun range(m: String?) = when {
            m == null -> null
            m.startsWith("EN_TCL_HDR10_") -> "hdr10"
            m.startsWith("EN_TCL_HLG_") -> "hlg"
            m.startsWith("EN_TCL_DOBLY") || m == "EN_TCL_HDR" -> "other"
            else -> "sdr"
        }
        return range(a) != null && range(a) == range(b)
    }

    /**
     * Waits until the HDMI signal is stable and the TV has picked its picture mode (it moves to the HDR
     * list about a second after the signal), so a new mode is not undone straight away.
     */
    private suspend fun waitForPicture(tcl: TclTv) {
        val main = tcl.enumOf("EnTCLWindow", "EN_TCL_MAIN") ?: return
        var signal: String? = null
        val settled = waitFor(8_000L) {
            val now = (tcl.call(TclTv.COMMON, "getSignalStatus", main).getOrNull() as? Enum<*>)?.name
            if (now != signal) Log.i(TAG, "signal: $now")
            signal = now
            now == "EN_TCL_STABLE" || now == "EN_TCL_NO_SIGNAL" || now == "EN_TCL_UNSUPPORTED"
        }
        var last = enumName(tcl, "getPictureMode")
        var sameSince = SystemClock.elapsedRealtime()
        val end = sameSince + 5_000L
        while (SystemClock.elapsedRealtime() < end) {
            delay(300L)
            val now = enumName(tcl, "getPictureMode")
            if (now != last) {
                Log.i(TAG, "picture mode moved: $last -> $now")
                last = now
                sameSince = SystemClock.elapsedRealtime()
            } else if (SystemClock.elapsedRealtime() - sameSince >= 1_500L) {
                break
            }
        }
        val source = tcl.call(TclTv.COMMON, "getCurrentInputSource").getOrNull()
        Log.i(TAG, "signal $signal (settled=$settled), video ${videoInfo(tcl)}, source $source, picture mode $last")
    }

    /** The picture's size and frame rate from TCL, for the log. */
    private fun videoInfo(tcl: TclTv): String {
        val info = tcl.call(TclTv.COMMON, "getVideoInfo").getOrNull() ?: return "?"
        fun field(name: String): Any? = try {
            info.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(info)
        } catch (e: Throwable) {
            null
        }
        return "${field("hResolution")}x${field("vResolution")}@${field("frameRate")}"
    }

    /** The name of the enum a picture getter returns, or null. */
    private fun enumName(tcl: TclTv, method: String): String? = (tcl.call(TclTv.PICTURE, method).getOrNull() as? Enum<*>)?.name

    private fun pictureState(tcl: TclTv): String {
        return "gameMode=${tcl.call(TclTv.PICTURE, "getPictureGameMode").getOrNull()}, pictureMode=${enumName(tcl, "getPictureMode")}, " +
            "memc=${enumName(tcl, "getMemcLevel")}, noise=${enumName(tcl, "getPictureNoiseReduction")}, " +
            "film=${tcl.call(TclTv.PICTURE, "getPictureFilmModeEnable").getOrNull()}"
    }

    // ---- The PlayStation's input ----

    private class CecDevice(val num: Int, val name: String, val port: Int, val type: Int)

    private fun cecDevices(tcl: TclTv): List<CecDevice> {
        val list = tcl.call(TclTv.CEC, "getCecDeviceInfo").getOrNull() as? List<*> ?: return emptyList()
        return list.filterNotNull().map { d ->
            fun field(name: String): Any? = try {
                d.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(d)
            } catch (e: Throwable) {
                null
            }
            val physical = field("devPhyAddr") as? Int ?: 0
            CecDevice(
                num = field("devNum") as? Int ?: -1,
                name = (field("devName") as? String).orEmpty().trim(),
                port = (physical shr 12) and 0xF,
                type = field("devType") as? Int ?: -1,
            )
        }
    }

    /** The user's choice; else the PlayStation found over CEC; else the input named "Game"; else the last HDMI input used. */
    private suspend fun choosePort(context: Context, tcl: TclTv, p: SharedPreferences, playStation: CecDevice?): Int {
        val choice = p.getInt(KEY_PORT_CHOICE, 0)
        if (choice in 1..3) return choice
        if (playStation != null && playStation.port in 1..4) return playStation.port
        return withContext(Dispatchers.IO) {
            val game = tcl.enumOf("EnTCLSourceName", "EN_TCL_SOURCE_NAME_GAME")
            val named = (1..4).firstOrNull { n ->
                val source = tcl.enumOf("EnTCLInputSource", "EN_TCL_HDMI$n") ?: return@firstOrNull false
                game != null && tcl.call(TclTv.COMMON, "getInputSourceName", source).getOrNull() == game
            }
            val last = (tcl.call(TclTv.COMMON, "getLastestSavedSource").getOrNull() as? Enum<*>)?.name
                ?.removePrefix("EN_TCL_HDMI")?.toIntOrNull()
            named ?: last?.takeIf { it in 1..4 } ?: hdmiInputs(context).keys.firstOrNull() ?: 1
        }
    }

    /** The TV's HDMI inputs by port number. TCL names them "HDMI 1" and so on; otherwise they are in id order. */
    private fun hdmiInputs(context: Context): Map<Int, String> {
        val manager = context.getSystemService(TvInputManager::class.java) ?: return emptyMap()
        val hdmi = try {
            manager.tvInputList.filter { it.type == TvInputInfo.TYPE_HDMI }
        } catch (e: Exception) {
            emptyList()
        }
        val byLabel = HashMap<Int, String>()
        for (input in hdmi) {
            val digit = input.loadLabel(context)?.toString()?.firstOrNull { it.isDigit() }?.digitToIntOrNull()
            if (digit != null && digit !in byLabel) byLabel[digit] = input.id
        }
        if (byLabel.size == hdmi.size) return byLabel.toSortedMap()
        val ordered = hdmi.sortedBy { it.id.substringAfterLast("HW", "").toLongOrNull() ?: Long.MAX_VALUE }
        return ordered.mapIndexed { index, input -> index + 1 to input.id }.toMap()
    }

    /** Opens the input in the TV app (com.tcl.tv on this TV), the standard Android TV way. */
    private fun openHdmi(context: Context, inputId: String?): Boolean {
        if (inputId == null) return false
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(TvContract.buildChannelUriForPassthroughInput(inputId), TvContract.Channels.CONTENT_ITEM_TYPE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.setPackage(TV_APP).resolveActivity(context.packageManager) == null) intent.setPackage(null)
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "could not open $inputId: $e")
            false
        }
    }

    private suspend fun waitForSource(tcl: TclTv, port: Int) {
        // Without TCL's library there is nothing to wait for: just give the TV app a moment.
        if (tcl.call(TclTv.COMMON, "getCurrentInputSource").isFailure) {
            delay(2_500L)
            return
        }
        val ok = waitFor(8_000L) {
            (tcl.call(TclTv.COMMON, "getCurrentInputSource").getOrNull() as? Enum<*>)?.name == "EN_TCL_HDMI$port"
        }
        // Give the TV a moment to finish switching before the picture settings change.
        delay(if (ok) 800L else 2_000L)
    }

    private suspend fun waitFor(timeoutMs: Long, check: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (check()) return true
            delay(400L)
        }
        return check()
    }

    // ---- Play time and the break reminder ----

    private fun startTimer(context: Context) {
        val now = System.currentTimeMillis()
        prefs(context).edit()
            .putLong(KEY_START_WALL, now)
            .putLong(KEY_START_ELAPSED, SystemClock.elapsedRealtime())
            .putLong(KEY_START_UPTIME, SystemClock.uptimeMillis())
            .commit()
        scheduleReminder(context, now + REMIND_AFTER_MS)
    }

    private fun stopTimer(context: Context) {
        prefs(context).edit().remove(KEY_START_WALL).remove(KEY_START_ELAPSED).remove(KEY_START_UPTIME).commit()
        context.getSystemService(AlarmManager::class.java)?.cancel(reminderIntent(context))
    }

    /** True if the TV restarted, or slept (standby stops the uptime clock but not the elapsed one). */
    private fun sleptSinceStart(p: SharedPreferences): Boolean {
        val elapsed = SystemClock.elapsedRealtime() - p.getLong(KEY_START_ELAPSED, 0L)
        val uptime = SystemClock.uptimeMillis() - p.getLong(KEY_START_UPTIME, 0L)
        return elapsed < 0 || uptime < 0 || elapsed - uptime > 2 * 60_000L
    }

    /** Minutes played without a break, or null when the timer is not running. */
    fun playedMinutes(context: Context): Int? {
        val p = prefs(context)
        if (!p.contains(KEY_START_WALL)) return null
        if (sleptSinceStart(p)) {
            stopTimer(context)
            return null
        }
        return ((System.currentTimeMillis() - p.getLong(KEY_START_WALL, 0L)) / 60_000L).toInt().coerceAtLeast(0)
    }

    private fun reminderIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, GameReminderReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    // Not a wake-up alarm: a sleeping TV is not woken for it.
    fun scheduleReminder(context: Context, at: Long) {
        context.getSystemService(AlarmManager::class.java)?.setExact(AlarmManager.RTC, at, reminderIntent(context))
    }

    internal fun onReminder(context: Context) {
        val minutes = playedMinutes(context) ?: return
        val power = context.getSystemService(PowerManager::class.java)
        if (power != null && !power.isInteractive) {
            stopTimer(context)
            return
        }
        val text = context.getString(R.string.game_break_title, formatDuration(context, minutes)) + "\n" +
            context.getString(R.string.game_break_text)
        Log.i(TAG, "break reminder after $minutes min")
        // Three toasts in a row: about ten seconds over the game.
        repeat(3) { showBigMessage(context, text) }
        scheduleReminder(context, System.currentTimeMillis() + REMIND_AGAIN_MS)
    }

    fun formatDuration(context: Context, minutes: Int): String {
        val hours = minutes / 60
        val rest = minutes % 60
        return if (hours == 0) {
            context.getString(R.string.game_minutes, number(rest))
        } else {
            context.getString(R.string.game_hours_minutes, number(hours), number(rest))
        }
    }

    private fun number(n: Int): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(n)
}

/** The break reminder's alarm. It only runs for a moment when the alarm goes off. */
class GameReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GameMode.onReminder(context.applicationContext)
    }
}
