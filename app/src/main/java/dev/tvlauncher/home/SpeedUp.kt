package dev.tvlauncher.home

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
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

/**
 * The "Speed up" button: closes the apps left running in the background, to free memory on this
 * 2 GB TV. It can only do what Android lets any app do (killBackgroundProcesses): an app on screen,
 * playing in the foreground or bound by the system keeps running. Nothing runs after it is done.
 *
 * System apps are left alone (D:\tv-launcher\apps-list.md: the "careful" and "do not touch" lists),
 * except the viewing apps of its "safe" list that are still installed. A few user apps keep running:
 * the translators that show over other apps, and the VPN.
 */
object SpeedUp {
    private const val TAG = "TvLauncherSpeed"

    /** System apps that may be closed: the viewing apps on the "safe" list. */
    private val SystemApps = setOf(
        "com.google.android.youtube.tv",
        "com.netflix.ninja",
        "com.amazon.amazonvideo.livingroom",
    )

    /** User apps that keep running. */
    private val Keep = setOf(GameMode.VI_TRANSLATOR, "com.translacat.tv", "com.tailscale.ipn")

    /** Under this, the memory was already free: nothing worth reporting. */
    private const val SMALL_MB = 10L

    val busy = mutableStateOf(false)

    // Only for the moment after the button is pressed.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun run(context: Context) {
        if (busy.value) return
        val app = context.applicationContext
        busy.value = true
        scope.launch {
            try {
                showBigMessage(app, withContext(Dispatchers.IO) { speedUp(app) })
            } catch (e: Throwable) {
                Log.e(TAG, "speed up failed", e)
            } finally {
                busy.value = false
            }
        }
    }

    private suspend fun speedUp(context: Context): String {
        val manager = context.getSystemService(ActivityManager::class.java) ?: return context.getString(R.string.speed_failed)
        val before = freeMb(manager)
        val keep = Keep + context.packageName + listOfNotNull(keyboard(context))
        val targets = context.packageManager.getInstalledApplications(0).filter { info ->
            info.enabled && info.packageName !in keep &&
                ((info.flags and ApplicationInfo.FLAG_SYSTEM) == 0 || info.packageName in SystemApps)
        }
        for (app in targets) {
            try {
                manager.killBackgroundProcesses(app.packageName)
            } catch (e: Exception) {
                Log.w(TAG, "${app.packageName}: $e")
            }
        }
        // The memory comes back as the processes end.
        delay(1_500L)
        val after = freeMb(manager)
        val freed = after - before
        Log.i(TAG, "closed the background apps among ${targets.size}: free memory $before -> $after MB")
        val number = NumberFormat.getIntegerInstance(Locale.getDefault())
        return if (freed >= SMALL_MB) {
            context.getString(R.string.speed_done, number.format(freed), number.format(after))
        } else {
            context.getString(R.string.speed_already, number.format(after))
        }
    }

    private fun freeMb(manager: ActivityManager): Long =
        ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }.availMem / (1024 * 1024)

    /** The keyboard in use: closing it would only make it start again. */
    private fun keyboard(context: Context): String? =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
}
