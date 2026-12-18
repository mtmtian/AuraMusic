package com.auramusic.app.ui.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class TvLyricPalette(val stops: List<Color>, val active: Color)

internal fun tvLyricPalette(
    background: Color,
    hue: Float?,
    saturation: Float,
    secondHue: Float? = null,
    secondSaturation: Float? = null,
): TvLyricPalette {
    val light = background.luminance() > 0.5f
    val ink = if (light) TvFocusInk else TvActiveLyric
    val useSecond = saturation < 0.13f && secondHue != null && (secondSaturation ?: 0f) >= 0.13f
    val primaryHue = if (useSecond) secondHue else hue
    val primarySaturation = if (useSecond) secondSaturation ?: 0f else saturation
    if (primaryHue == null || primarySaturation < 0.13f) {
        return TvLyricPalette(listOf(background, background), ink)
    }

    // Both ends are bounded, so every lyric can cross the wash without a text shadow.
    val tint = Color.hsv(primaryHue, primarySaturation.coerceIn(0.52f, 0.78f), 1f)
    val edge = if (light) lerp(background, tint, 0.24f)
        else Color.hsv(primaryHue, primarySaturation.coerceIn(0.56f, 0.76f), 0.34f)
    val gradientHue = if (useSecond) primaryHue else secondHue ?: primaryHue
    val gradientSaturation = if (useSecond) primarySaturation else secondSaturation ?: primarySaturation
    val secondary = Color.hsv(gradientHue, gradientSaturation.coerceIn(0.52f, 0.78f), if (light) 1f else 0.26f)
    val end = lerp(background, secondary, if (light) 0.16f else 0.7f)
    val stops = if (background == Color.Black) listOf(background, background)
        else listOf(edge, lerp(background, edge, 0.44f), end)
    val candidate = if (light) Color.hsv(primaryHue, 0.88f, 0.33f) else lerp(tint, ink, 0.69f)
    val safe = stops.all {
        val a = candidate.luminance()
        val b = it.luminance()
        (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f) >= 5f
    }
    return TvLyricPalette(stops, if (safe) candidate else ink)
}

@Composable
internal fun rememberTvLyricPalette(url: String?, background: Color): TvLyricPalette = key(url) {
    val context = LocalContext.current
    val swatch by produceState<FloatArray?>(null, url) {
        if (url.isNullOrBlank()) return@produceState
        value = try {
            withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(context).data(url).size(64).allowHardware(false).build()
                val bitmap = context.imageLoader.execute(request).image?.toBitmap() ?: return@withContext null
                val palette = androidx.palette.graphics.Palette.from(bitmap).maximumColorCount(8)
                    .clearFilters().generate()
                val swatches = palette.swatches.sortedByDescending { it.population }
                val first = swatches.firstOrNull()?.hsl ?: return@withContext null
                val second = swatches.drop(1).firstOrNull { it.hsl[1] >= 0.13f }?.hsl
                floatArrayOf(first[0], first[1], second?.get(0) ?: first[0], second?.get(1) ?: first[1])
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }
    remember(background, swatch) {
        tvLyricPalette(
            background,
            swatch?.get(0),
            swatch?.get(1) ?: 0f,
            swatch?.get(2),
            swatch?.get(3),
        )
    }
}
