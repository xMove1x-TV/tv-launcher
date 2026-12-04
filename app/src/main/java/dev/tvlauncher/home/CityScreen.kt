package dev.tvlauncher.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import java.util.Locale

private const val CityColumns = 5
private val CityShape = RoundedCornerShape(14.dp)

/** Picks the city used for the weather and the prayer times. OK chooses; Back cancels (handled by the caller). */
@Composable
fun CityScreen(current: City, onChoose: (City) -> Unit) {
    val locale = Locale.getDefault()
    val cities = remember { if (Cities.all.any { it.id == current.id }) Cities.all else listOf(current) + Cities.all }
    val currentFocus = remember { FocusRequester() }
    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(start = ScreenPadding, end = ScreenPadding, top = 32.dp, bottom = 4.dp)) {
            Text(
                text = stringResource(R.string.city_title),
                color = Color.White,
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = stringResource(R.string.city_hint), color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp)
        }
        Column(
            modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            cities.chunked(CityColumns).forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    row.forEach { city ->
                        val selected = city.id == current.id
                        CityButton(
                            name = city.name(locale),
                            selected = selected,
                            onClick = { onChoose(city) },
                            modifier = Modifier
                                .weight(1f)
                                .then(if (selected) Modifier.focusRequester(currentFocus) else Modifier),
                        )
                    }
                    repeat(CityColumns - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { } // wait until the buttons are laid out
        runCatching { currentFocus.requestFocus() }
    }
}

@Composable
private fun CityButton(name: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape = CityShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        border = ClickableSurfaceDefaults.border(
            border = if (selected) {
                Border(border = BorderStroke(2.dp, Color.White.copy(alpha = 0.6f)), shape = CityShape)
            } else {
                Border.None
            },
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Black.copy(alpha = 0.30f),
            contentColor = Color.White.copy(alpha = 0.9f),
            focusedContainerColor = Color.White,
            focusedContentColor = Color(0xFF111111),
        ),
    ) {
        Text(
            text = name,
            fontSize = 18.sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 15.dp),
        )
    }
}
