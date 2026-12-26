package dev.tvlauncher.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.icu.util.IslamicCalendar
import android.icu.util.TimeZone
import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale

// ---- Occasions ----

enum class Occasion(val labelRes: Int) {
    Ramadan(R.string.occ_ramadan),
    EidFitr(R.string.occ_eid_fitr),
    Arafah(R.string.occ_arafah),
    EidAdha(R.string.occ_eid_adha),
    HijriNewYear(R.string.occ_hijri_new_year),
    FoundingDay(R.string.occ_founding),
    NationalDay(R.string.occ_national),
}

class OccasionDate(val occasion: Occasion, val days: Int)

/** The coming Islamic (Umm al-Qura) and Saudi occasions, nearest first. Offline. */
object Occasions {
    fun upcoming(now: Long, zone: ZoneId): List<OccasionDate> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val out = ArrayList<OccasionDate>()
        try {
            val calendar = IslamicCalendar(TimeZone.getTimeZone(zone.id))
            calendar.calculationType = IslamicCalendar.CalculationType.ISLAMIC_UMALQURA
            val shift = HijriDate.shift.intValue.toLong()
            calendar.timeInMillis = today.plusDays(shift).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
            val year = calendar.get(android.icu.util.Calendar.YEAR)
            fun next(month: Int, day: Int): Int? {
                for (y in year..year + 1) {
                    calendar.clear()
                    calendar.set(y, month, day, 12, 0)
                    val date = Instant.ofEpochMilli(calendar.timeInMillis).atZone(zone).toLocalDate().minusDays(shift)
                    val days = ChronoUnit.DAYS.between(today, date).toInt()
                    if (days >= 0) return days
                }
                return null
            }
            next(IslamicCalendar.RAMADAN, 1)?.let { out += OccasionDate(Occasion.Ramadan, it) }
            next(IslamicCalendar.SHAWWAL, 1)?.let { out += OccasionDate(Occasion.EidFitr, it) }
            next(IslamicCalendar.DHU_AL_HIJJAH, 9)?.let { out += OccasionDate(Occasion.Arafah, it) }
            next(IslamicCalendar.DHU_AL_HIJJAH, 10)?.let { out += OccasionDate(Occasion.EidAdha, it) }
            next(IslamicCalendar.MUHARRAM, 1)?.let { out += OccasionDate(Occasion.HijriNewYear, it) }
        } catch (e: Exception) {
            // Without the Hijri calendar only the Gregorian days are shown.
        }
        fun gregorian(month: Int, day: Int): Int {
            var date = LocalDate.of(today.year, month, day)
            if (date.isBefore(today)) date = date.plusYears(1)
            return ChronoUnit.DAYS.between(today, date).toInt()
        }
        out += OccasionDate(Occasion.FoundingDay, gregorian(2, 22))
        out += OccasionDate(Occasion.NationalDay, gregorian(9, 23))
        return out.sortedBy { it.days }
    }
}

@Composable
fun occasionText(item: OccasionDate): String {
    val name = stringResource(item.occasion.labelRes)
    return when (item.days) {
        0 -> stringResource(R.string.occ_today, name)
        1 -> stringResource(R.string.occ_tomorrow, name)
        2 -> stringResource(R.string.occ_two_days, name)
        in 3..10 -> stringResource(R.string.occ_days_few, name, item.days.toString())
        else -> stringResource(R.string.occ_days, name, item.days.toString())
    }
}

// ---- Adhkar ----

class Dhikr(val text: String, val count: Int)

object Adhkar {
    /** Morning from Fajr until Asr; evening after that. */
    fun isMorning(next: Prayer): Boolean = next == Prayer.Dhuhr || next == Prayer.Asr

    fun list(morning: Boolean): List<Dhikr> {
        val out = ArrayList<Dhikr>()
        out += if (morning) {
            Dhikr(
                "أصبحنا وأصبح الملك لله، والحمد لله، لا إله إلا الله وحده لا شريك له، له الملك وله الحمد وهو على كل شيء قدير، " +
                    "رب أسألك خير ما في هذا اليوم وخير ما بعده، وأعوذ بك من شر ما في هذا اليوم وشر ما بعده، " +
                    "رب أعوذ بك من الكسل وسوء الكبر، رب أعوذ بك من عذاب في النار وعذاب في القبر",
                1,
            )
        } else {
            Dhikr(
                "أمسينا وأمسى الملك لله، والحمد لله، لا إله إلا الله وحده لا شريك له، له الملك وله الحمد وهو على كل شيء قدير، " +
                    "رب أسألك خير ما في هذه الليلة وخير ما بعدها، وأعوذ بك من شر ما في هذه الليلة وشر ما بعدها، " +
                    "رب أعوذ بك من الكسل وسوء الكبر، رب أعوذ بك من عذاب في النار وعذاب في القبر",
                1,
            )
        }
        out += if (morning) {
            Dhikr("اللهم بك أصبحنا، وبك أمسينا، وبك نحيا، وبك نموت، وإليك النشور", 1)
        } else {
            Dhikr("اللهم بك أمسينا، وبك أصبحنا، وبك نحيا، وبك نموت، وإليك المصير", 1)
        }
        out += Dhikr(
            "اللهم أنت ربي لا إله إلا أنت، خلقتني وأنا عبدك، وأنا على عهدك ووعدك ما استطعت، أعوذ بك من شر ما صنعت، " +
                "أبوء لك بنعمتك علي، وأبوء بذنبي فاغفر لي، فإنه لا يغفر الذنوب إلا أنت",
            1,
        )
        if (!morning) out += Dhikr("أعوذ بكلمات الله التامات من شر ما خلق", 3)
        out += Dhikr("بسم الله الذي لا يضر مع اسمه شيء في الأرض ولا في السماء وهو السميع العليم", 3)
        out += Dhikr("رضيت بالله ربا، وبالإسلام دينا، وبمحمد صلى الله عليه وسلم نبيا", 3)
        out += Dhikr("حسبي الله لا إله إلا هو، عليه توكلت وهو رب العرش العظيم", 7)
        out += Dhikr("يا حي يا قيوم برحمتك أستغيث، أصلح لي شأني كله، ولا تكلني إلى نفسي طرفة عين", 1)
        out += Dhikr("سبحان الله وبحمده", 100)
        return out
    }
}

/** The adhkar as a list; OK on one counts it down, and it dims when done. */
@Composable
fun AdhkarScreen(morning: Boolean) {
    val items = remember(morning) { Adhkar.list(morning) }
    val left = remember(morning) { mutableStateListOf<Int>().apply { addAll(items.map { it.count }) } }
    val firstFocus = remember { FocusRequester() }
    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = stringResource(if (morning) R.string.adhkar_morning else R.string.adhkar_evening),
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = Edge, end = Edge, top = 28.dp, bottom = 4.dp),
        )
        Text(
            text = stringResource(R.string.adhkar_hint),
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = Edge),
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Edge, end = Edge, top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(items) { index, dhikr ->
                val remaining = left[index]
                Surface(
                    onClick = { if (left[index] > 0) left[index] = left[index] - 1 },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier),
                    shape = ClickableSurfaceDefaults.shape(shape = RoundedCornerShape(14.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(2.dp, Color.White.copy(alpha = 0.9f)), shape = RoundedCornerShape(14.dp)),
                    ),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color(0xFF0D1017).copy(alpha = 0.7f),
                        contentColor = Color.White,
                        focusedContainerColor = Color(0xFF1B2130).copy(alpha = 0.92f),
                        focusedContentColor = Color.White,
                    ),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = dhikr.text,
                            color = Color.White.copy(alpha = if (remaining == 0) 0.4f else 1f),
                            fontSize = 19.sp,
                            lineHeight = 30.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(18.dp))
                        Text(
                            text = if (remaining == 0) "✓" else remaining.toString(),
                            color = if (remaining == 0) Color(0xFF7BD88F) else Color(0xFFE9C46A),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(48.dp),
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }
}

// ---- Wall art ----

/**
 * The game wallpapers in a random order (the same as the screensaver), or the Sadu weave when there are
 * none. OK or Back goes home.
 */
@Composable
fun WallArtScreen(onExit: () -> Unit) {
    val focus = remember { FocusRequester() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focus)
            .onKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (isOkKey(native.keyCode)) {
                    if (native.action == NativeKeyEvent.ACTION_UP) onExit()
                    true
                } else {
                    false
                }
            }
            .focusable(),
    ) {
        WallpaperSlideshow(clock = false, fallback = { SaduWall() })
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
    }
}

/** The Sadu weave on the whole screen. */
@Composable
fun SaduWall() {
    Canvas(modifier = Modifier.fillMaxSize().background(Color(0xFF1A1313))) {
        drawIntoCanvas { Sadu.draw(it.nativeCanvas, size.width, size.height, size.height / 22f) }
    }
}

// ---- Family photos ----

object FamilyPhotos {
    private val extensions = setOf("jpg", "jpeg", "png", "webp")

    fun folder(context: android.content.Context): File? = context.getExternalFilesDir("family")

    fun list(context: android.content.Context): List<File> =
        folder(context)?.listFiles()
            ?.filter { it.isFile && it.extension.lowercase(Locale.ROOT) in extensions }
            ?.sortedBy { it.name.lowercase(Locale.ROOT) }
            .orEmpty()

    /** A photo no bigger than the screen, turned the right way up. Call it off the main thread. */
    fun load(file: File, maxW: Int = 1920, maxH: Int = 1080): ImageBitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxW || bounds.outHeight / (sample * 2) >= maxH) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        var bitmap = BitmapFactory.decodeFile(file.path, options)
        val degrees = runCatching {
            when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)
        if (bitmap != null && degrees != 0f) {
            val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)
            if (turned != bitmap) bitmap.recycle()
            bitmap = turned
        }
        bitmap?.asImageBitmap()
    } catch (e: Throwable) {
        null
    }
}

/** A slideshow of the photos in the app's "family" folder: a new one every 8 seconds, or with the arrows. */
@Composable
fun FamilyPhotosScreen() {
    val context = LocalContext.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val photos = remember { FamilyPhotos.list(context) }
    val path = remember { FamilyPhotos.folder(context)?.absolutePath.orEmpty().replace("/storage/emulated/0/", "/sdcard/") }
    var index by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val shown by produceState<ImageBitmap?>(initialValue = null, index, photos) {
        value = if (photos.isEmpty()) null else withContext(Dispatchers.IO) { FamilyPhotos.load(photos[index % photos.size]) }
    }
    LaunchedEffect(index, photos.size) {
        if (photos.size > 1) {
            delay(8_000)
            index = (index + 1) % photos.size
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (photos.isEmpty()) 0f else 1f))
            .focusRequester(focus)
            .onKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (photos.size < 2 || native.action != NativeKeyEvent.ACTION_DOWN) return@onKeyEvent false
                val forward = if (rtl) NativeKeyEvent.KEYCODE_DPAD_LEFT else NativeKeyEvent.KEYCODE_DPAD_RIGHT
                val backward = if (rtl) NativeKeyEvent.KEYCODE_DPAD_RIGHT else NativeKeyEvent.KEYCODE_DPAD_LEFT
                when (native.keyCode) {
                    forward -> { index = (index + 1) % photos.size; true }
                    backward -> { index = (index - 1 + photos.size) % photos.size; true }
                    else -> false
                }
            }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        if (photos.isEmpty()) {
            Column(
                modifier = Modifier
                    .padding(Edge)
                    .background(Color(0xFF0D1017).copy(alpha = 0.72f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 36.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = stringResource(R.string.photos_empty_title), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = stringResource(R.string.photos_empty_text),
                    color = Color.White.copy(alpha = 0.75f),
                    fontSize = 16.sp,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = path,
                    color = Color.White,
                    fontSize = 15.sp,
                    style = LocalTextStyle.current.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                )
            }
        } else {
            Crossfade(targetState = shown, animationSpec = tween(600), label = "photo") { image ->
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Text(
                text = stringResource(R.string.photos_hint),
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 12.sp,
                style = LocalTextStyle.current.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
            )
        }
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focus.requestFocus() }
    }
}

// ---- Family message ----

/** The last family message, big, and a field to write a new one with the TV keyboard. */
@Composable
fun FamilyMessageScreen(message: Pair<String, Long>?, onSave: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldFocus = remember { FocusRequester() }
    val boxFocus = remember { FocusRequester() }
    var boxFocused by remember { mutableStateOf(false) }
    var fieldFocused by remember { mutableStateOf(false) }
    var okPressed by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val locale = Locale.getDefault()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Edge, vertical = 32.dp),
    ) {
        Text(text = stringResource(R.string.family_message), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(18.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF0D1017).copy(alpha = 0.7f), RoundedCornerShape(18.dp))
                .border(2.dp, Color.White.copy(alpha = if (boxFocused) 0.5f else 0f), RoundedCornerShape(18.dp))
                .focusRequester(boxFocus)
                .onFocusChanged { boxFocused = it.isFocused }
                .focusable()
                .padding(horizontal = 32.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (message == null) {
                Text(text = stringResource(R.string.family_message_empty), color = Color.White.copy(alpha = 0.6f), fontSize = 24.sp)
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = message.first,
                        color = Color.White,
                        fontSize = 34.sp,
                        lineHeight = 50.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                    if (message.second > 0L) {
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = stringResource(
                                R.string.message_written,
                                latinDigits(SimpleDateFormat("EEEE d MMMM · h:mm a", locale).format(Date(message.second))),
                            ),
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 14.sp,
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(18.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 20.sp),
            cursorBrush = SolidColor(Color.White),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    keyboard?.hide()
                    if (text.isNotBlank()) {
                        onSave(text)
                        text = ""
                    }
                },
            ),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(fieldFocus)
                .onFocusChanged { fieldFocused = it.isFocused }
                // With the keyboard closed, OK opens it; the arrows do nothing else here.
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    val down = native.action == NativeKeyEvent.ACTION_DOWN
                    when (native.keyCode) {
                        NativeKeyEvent.KEYCODE_DPAD_UP, NativeKeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (down) focusManager.moveFocus(if (native.keyCode == NativeKeyEvent.KEYCODE_DPAD_UP) FocusDirection.Up else FocusDirection.Down)
                            true
                        }
                        NativeKeyEvent.KEYCODE_DPAD_CENTER -> {
                            if (down) {
                                okPressed = true
                            } else if (okPressed) {
                                okPressed = false
                                keyboard?.show()
                            }
                            true
                        }
                        else -> false
                    }
                },
            decorationBox = { field ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .border(2.dp, Color.White.copy(alpha = if (fieldFocused) 0.9f else 0.15f), RoundedCornerShape(50))
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (text.isEmpty()) {
                        Text(text = stringResource(R.string.message_hint), color = Color.White.copy(alpha = 0.5f), fontSize = 20.sp, maxLines = 1)
                    }
                    field()
                }
            },
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = stringResource(R.string.message_how), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
    }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { boxFocus.requestFocus() }
    }
}
