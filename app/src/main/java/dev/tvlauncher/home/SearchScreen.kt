package dev.tvlauncher.home

import android.speech.RecognizerIntent
import android.view.KeyEvent as NativeKeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.LocalTextStyle
import androidx.tv.material3.Text
import java.text.Normalizer

private val FieldShape = RoundedCornerShape(50)

/** Finds apps by name, in Arabic or English. */
object AppSearch {
    // Arabic names people type or say for apps whose own name is in English (and the other way around).
    private val otherNames = mapOf(
        "com.google.android.youtube.tv" to "يوتيوب",
        "com.netflix.ninja" to "نتفلكس نتفليكس",
        "net.mbc.shahidTV" to "شاهد shahid",
        "com.amazon.amazonvideo.livingroom" to "برايم فيديو امازون prime video amazon",
        "com.intigral.jawwytv" to "stc tv جوي اس تي سي",
        "com.thmanyah.shasha.tv" to "ثمانية thmanyah",
        "com.crunchyroll.crunchyroid" to "كرانشي رول كرنشي رول",
        "tv.twitch.android.app" to "تويتش تويج",
        "com.kick.mobile" to "كيك",
        "com.android.vending" to "متجر بلاي قوقل بلاي play store",
        "com.esaba.downloader" to "داونلودر تحميل",
        "app.vitranslator.tv" to "مترجم ترجمة",
    )
    private val marks = Regex("\\p{Mn}+")

    fun filter(apps: List<LaunchableApp>, text: String): List<LaunchableApp> {
        val query = normalize(text)
        if (query.isEmpty()) return apps
        return apps.filter { app ->
            query in normalize(app.label) || otherNames[app.packageName]?.let { query in normalize(it) } == true
        }
    }

    /** Ignores case, Arabic vowel marks, and the different forms of alef, yaa and taa marbuta. */
    private fun normalize(text: String): String =
        marks.replace(Normalizer.normalize(text.trim().lowercase(), Normalizer.Form.NFD), "")
            .replace('ى', 'ي')
            .replace('ة', 'ه')
}

/**
 * Search by typing or by voice. The apps that match show below while typing; the text can also be
 * handed to the TV's own search for shows and videos.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    apps: List<LaunchableApp>,
    artCache: ArtCache,
    onOpen: (LaunchableApp) -> Unit,
    onFocusedApp: (LaunchableApp) -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val fieldFocus = remember { FocusRequester() }
    var fieldFocused by remember { mutableStateOf(false) }
    var okPressed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(TextFieldValue()) }
    val results = remember(query.text, apps) { AppSearch.filter(apps, query.text) }
    val canUseVoice = remember { AppRepository.canUseVoice(context) }
    val canSearchTv = remember { AppRepository.canSearchTv(context) }
    val rowTopPx = with(LocalDensity.current) { GridTopPadding.toPx() }
    val bringIntoView = remember(rowTopPx) { RowAtTop(rowTopPx) }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!heard.isNullOrBlank()) query = TextFieldValue(heard, TextRange(heard.length))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = ScreenPadding, end = ScreenPadding, top = 28.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 22.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboard?.hide()
                        focusManager.moveFocus(FocusDirection.Down)
                    },
                ),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(fieldFocus)
                    .onFocusChanged { fieldFocused = it.isFocused }
                    // With the keyboard closed, the arrows leave the field and OK opens the keyboard again.
                    .onPreviewKeyEvent { event ->
                        val native = event.nativeKeyEvent
                        val down = native.action == NativeKeyEvent.ACTION_DOWN
                        val direction = when (native.keyCode) {
                            NativeKeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
                            NativeKeyEvent.KEYCODE_DPAD_UP -> FocusDirection.Up
                            NativeKeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
                            NativeKeyEvent.KEYCODE_DPAD_RIGHT -> FocusDirection.Right
                            else -> null
                        }
                        when {
                            direction != null -> {
                                if (down) focusManager.moveFocus(direction)
                                true
                            }
                            native.keyCode == NativeKeyEvent.KEYCODE_DPAD_CENTER -> {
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
                            .background(Color.Black.copy(alpha = 0.35f), FieldShape)
                            .border(2.dp, Color.White.copy(alpha = if (fieldFocused) 0.9f else 0.15f), FieldShape)
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.text.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_hint),
                                color = Color.White.copy(alpha = 0.5f),
                                fontSize = 22.sp,
                                maxLines = 1,
                            )
                        }
                        field()
                    }
                },
            )
            if (canUseVoice) {
                IconShortcut(
                    LauncherIcons.Mic,
                    stringResource(R.string.search_voice),
                    onClick = { runCatching { voice.launch(AppRepository.voiceIntent(context.getString(R.string.search_hint))) } },
                )
            }
            if (canSearchTv) {
                ShortcutButton(
                    text = stringResource(R.string.search_tv),
                    onClick = { AppRepository.searchTv(context, query.text.trim()) },
                )
            }
        }
        if (results.isEmpty()) {
            Text(
                text = stringResource(R.string.search_empty),
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 20.sp,
                modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 24.dp),
            )
        } else {
            CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(GridColumns),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, top = GridTopPadding, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    items(results, key = { it.packageName }) { app ->
                        GridItem(
                            app = app,
                            art = rememberArtwork(app, artCache),
                            isHidden = false,
                            requester = remember { FocusRequester() },
                            onClick = { onOpen(app) },
                            onLongClick = null,
                            onFocused = { onFocusedApp(app) },
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { } // wait until the field is laid out
        runCatching { fieldFocus.requestFocus() }
    }
}
