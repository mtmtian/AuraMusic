/**
 * Auramusic Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.auramusic.app.ui.tv

import android.os.Build
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.auramusic.app.R

private const val UseSerifLyrics = true

@OptIn(ExperimentalTextApi::class)
internal fun tvVariableFont(resource: Int, maxWeight: FontWeight = FontWeight.Black): FontFamily = FontFamily(
    listOf(
        FontWeight.Normal, TvLyricRest, FontWeight.Medium, FontWeight.SemiBold,
        FontWeight.Bold, FontWeight.ExtraBold, FontWeight.Black,
    ).filter { it <= maxWeight }
        .map { weight ->
            Font(
                resource,
                weight = weight,
                variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
            )
        },
)

internal val TvLyricRest = FontWeight(450)
internal val TvLyricCurrent = FontWeight.SemiBold

internal val TvManrope by lazy {
    if (Build.VERSION.SDK_INT >= 26) tvVariableFont(R.font.manrope, FontWeight.ExtraBold) else FontFamily.SansSerif
}

private val LyricCjkStyle by lazy {
    val resource = if (UseSerifLyrics) R.font.tv_lyric_serif_bold else R.font.tv_lyric_sans_bold
    SpanStyle(fontFamily = FontFamily(Font(resource, weight = FontWeight.Bold)), fontWeight = FontWeight.Bold)
}

// Supplementary Han and Hangul use the Android fallback chain.
private val LyricCjkRun = Regex("[\\u2e80-\\u312f\\u31a0-\\u31ef\\u3400-\\u9fff\\uf900-\\ufaff\\uff00-\\uffef]+")

internal fun tvLyricText(text: String) = buildAnnotatedString {
    append(text)
    LyricCjkRun.findAll(text).forEach { run ->
        addStyle(LyricCjkStyle, run.range.first, run.range.last + 1)
    }
}
