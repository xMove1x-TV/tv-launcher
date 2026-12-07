package dev.tvlauncher.home

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateFormat
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.tv.material3.LocalTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The game wallpapers for the screensaver and the wall art, and the picture behind the home screen.
 * They are copied to the TV with adb (D:\tv-launcher\media), not built into the app:
 * - /sdcard/Android/data/dev.tvlauncher.home/files/wallpapers: 1920x1080 JPEG pictures.
 * - /sdcard/Android/data/dev.tvlauncher.home/files/home/home.jpg: the home background (1920x1080,
 *   already strongly blurred, darkened and with a fine grain: D:\tv-launcher\tools\make-home-bg.ps1).
 */
object Wallpapers {
    private val extensions = setOf("jpg", "jpeg", "png", "webp")

    fun folder(context: Context): File? = context.getExternalFilesDir("wallpapers")

    fun list(context: Context): List<File> =
        folder(context)?.listFiles()
            ?.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in extensions }
            .orEmpty()

    /** The home background, if it was copied to the TV. Set once by the activity. */
    @Volatile
    var homeFile: File? = null
        private set

    fun init(context: Context) {
        homeFile = context.getExternalFilesDir("home")?.let { File(it, "home.jpg") }
    }

    /** A picture no bigger than [maxW] x [maxH] (by halving). Call it off the main thread. */
    fun load(file: File, maxW: Int = 1920, maxH: Int = 1080): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxW && bounds.outHeight / (sample * 2) >= maxH) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Throwable) {
        null
    }

    /** A small copy for the wall art card: one of the pictures, about 120 pixels wide. */
    fun thumb(context: Context): ImageBitmap? {
        val file = list(context).randomOrNull() ?: return null
        val bitmap = load(file, 120, 68) ?: return null
        return bitmap.asImageBitmap()
    }
}

private class Slide(val id: Int, val image: ImageBitmap)

/**
 * The wallpapers in a random order, 20 seconds each, slowly zooming, with a soft cross-fade.
 * Shows [fallback] when there are no pictures. Only two pictures are in memory at a time.
 */
@Composable
fun WallpaperSlideshow(clock: Boolean, fallback: @Composable () -> Unit) {
    val context = LocalContext.current
    val files = remember { Wallpapers.list(context) }
    if (files.isEmpty()) {
        fallback()
        return
    }
    var slide by remember { mutableStateOf<Slide?>(null) }
    LaunchedEffect(files) {
        val queue = ArrayDeque<File>()
        var last: File? = null
        var id = 0
        while (true) {
            if (queue.isEmpty()) {
                // A new random order, never starting with the picture just shown.
                val order = files.shuffled().toMutableList()
                if (order.size > 1 && order.first() == last) order.add(order.removeAt(0))
                queue.addAll(order)
            }
            val file = queue.removeFirst()
            last = file
            val image = withContext(Dispatchers.IO) { Wallpapers.load(file)?.asImageBitmap() }
            if (image != null) {
                slide = Slide(id++, image)
                delay(SLIDE_MS)
            }
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Crossfade(targetState = slide, animationSpec = tween(FADE_MS), label = "wallpaper") { shown ->
            if (shown != null) SlowZoom(shown)
        }
        if (clock) CornerClock(modifier = Modifier.align(Alignment.BottomEnd))
    }
}

private const val SLIDE_MS = 20_000L
private const val FADE_MS = 1_600

/** Zooms in slowly, drifting to one side or the other, for the whole time the picture is shown. */
@Composable
private fun SlowZoom(slide: Slide) {
    val zoom = remember(slide.id) { Animatable(1f) }
    LaunchedEffect(slide.id) {
        zoom.animateTo(1.10f, tween((SLIDE_MS + FADE_MS).toInt(), easing = LinearEasing))
    }
    val drift = if (slide.id % 2 == 0) 1f else -1f
    Image(
        bitmap = slide.image,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val z = zoom.value
                scaleX = z
                scaleY = z
                translationX = drift * (z - 1f) * size.width * 0.3f
            },
    )
}

private val ClockShadow = Shadow(color = Color.Black.copy(alpha = 0.8f), offset = Offset(0f, 2f), blurRadius = 8f)

/** The time, small, in a corner. */
@Composable
private fun CornerClock(modifier: Modifier) {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    val pattern = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm"
    Text(
        text = latinDigits(SimpleDateFormat(pattern, Locale.getDefault()).format(Date(now))),
        color = Color.White.copy(alpha = 0.85f),
        fontSize = 22.sp,
        fontWeight = FontWeight.Medium,
        style = LocalTextStyle.current.copy(shadow = ClockShadow),
        modifier = modifier.padding(horizontal = 28.dp, vertical = 20.dp),
    )
}

/** The wall art card's picture: one of the wallpapers, or the Sadu weave when there are none. */
@Composable
fun WallArtThumb() {
    val context = LocalContext.current
    val thumb by produceState<ImageBitmap?>(initialValue = null) {
        value = withContext(Dispatchers.IO) { Wallpapers.thumb(context) }
    }
    val image = thumb
    if (image == null) {
        SaduThumb()
    } else {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    }
}
