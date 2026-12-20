package com.xern.xrncal.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.xern.xrncal.R
import com.xern.xrncal.data.DayWeather
import com.xern.xrncal.data.Weather
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The days ahead, read each time the app comes to the front. */
@Composable
fun rememberWeather(): Map<LocalDate, DayWeather> {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var days by remember { mutableStateOf(emptyMap<LocalDate, DayWeather>()) }
    LifecycleResumeEffect(Unit) {
        val reading = scope.launch { days = withContext(Dispatchers.IO) { Weather.read(context) } }
        onPauseOrDispose { reading.cancel() }
    }
    return days
}

/** The picture of a WMO weather code by day; null for one that isn't known. */
fun weatherPicture(code: Int?): Int? = when (code) {
    0, 1 -> R.drawable.wx_clear
    2 -> R.drawable.wx_partly
    3 -> R.drawable.wx_cloud
    45, 48 -> R.drawable.wx_fog
    in 51..57 -> R.drawable.wx_drizzle
    61, 63, 66 -> R.drawable.wx_rain
    65, 67, 82 -> R.drawable.wx_heavy
    80, 81 -> R.drawable.wx_showers
    in 71..77, 85, 86 -> R.drawable.wx_snow
    in 95..99 -> R.drawable.wx_storm
    else -> null
}

/** A figure in a column of its own, so that they line up from day to day. */
@Composable
private fun Figure(text: String?, color: Color) = Text(text.orEmpty(), Modifier.widthIn(min = 25.dp), style = type(13, color = color), textAlign = TextAlign.End, maxLines = 1)

/** A day's weather at the right of its header: the picture, the high, and the low fainter. */
@Composable
fun WeatherMark(w: DayWeather, modifier: Modifier = Modifier) {
    val ink = LocalInk.current
    fun degrees(t: Double) = "${t.roundToInt()}°"
    val said = listOfNotNull(w.high?.let { "High ${degrees(it)}" }, w.low?.let { "low ${degrees(it)}" }).joinToString(", ")
    Row(modifier.clearAndSetSemantics { contentDescription = said }, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        weatherPicture(w.code)?.let { Image(painterResource(it), null, Modifier.size(17.dp)) }
        Figure(w.high?.let(::degrees), ink.text)
        Figure(w.low?.let(::degrees), ink.muted)
    }
}
