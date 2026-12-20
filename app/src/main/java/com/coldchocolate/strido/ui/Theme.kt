package com.coldchocolate.strido.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object K {
    val Ink = Color(0xFF0B0C10)
    val Ink2 = Color(0xFF16181F)
    val Line = Color(0xFF2C2F39)
    val Paper = Color(0xFFF2F1EC)
    val Soft = Color(0xFFB6BAC4)
    val Dim = Color(0xFF8C91A0)
    val Volt = Color(0xFFFFD21F)
    val VoltInk = Color(0xFF17150A)
    val Good = Color(0xFF4ADE80)
    val Warn = Color(0xFFFFB020)
    val Bad = Color(0xFFFF6B6B)
}

@Composable
fun StridoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = K.Volt, onPrimary = K.VoltInk,
            background = K.Ink, onBackground = K.Paper,
            surface = K.Ink2, onSurface = K.Paper,
        ),
        content = content,
    )
}

@Composable
fun Eyebrow(text: String, color: Color = K.Volt) =
    Text(text.uppercase(), color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)

@Composable
fun Body(text: String, color: Color = K.Soft, size: TextUnit = 14.sp, modifier: Modifier = Modifier) =
    Text(text, color = color, fontSize = size, lineHeight = size * 1.4f, modifier = modifier)

@Composable
fun Card(modifier: Modifier = Modifier, border: Color = K.Line, pad: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(K.Ink2)
            .border(BorderStroke(1.5.dp, border), RoundedCornerShape(16.dp))
            .padding(pad),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
fun KButton(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    enabled: Boolean = true,
    height: Dp = 46.dp,
    fontSize: TextUnit = 14.sp,
    hPad: Dp = 14.dp,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> K.Line
        primary -> K.Volt
        else -> Color.Transparent
    }
    val fg = when {
        !enabled -> K.Dim
        primary -> K.VoltInk
        else -> K.Paper
    }
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(BorderStroke(1.5.dp, if (primary && enabled) K.Volt else K.Line), RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = hPad),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontWeight = FontWeight.Bold, fontSize = fontSize, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
fun Pill(text: String, bg: Color, fg: Color = K.VoltInk) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

fun qualityColor(score: Int) = when {
    score >= 75 -> K.Good
    score >= 50 -> K.Warn
    else -> K.Bad
}

@Composable
fun KV(k: String, v: String, unit: String = "", accent: Color = K.Paper, extra: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(k, color = K.Soft, fontSize = 14.sp, modifier = Modifier.weight(1f))
        // Share the row with the label so a long value (for example the permission list) wraps in
        // place instead of squeezing the label into a one-character-per-line column.
        Text(v, color = accent, fontSize = 18.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End, modifier = Modifier.weight(1f))
        if (unit.isNotEmpty()) Text(" $unit", color = K.Soft, fontSize = 13.sp)
        if (extra != null) { Box(Modifier.width(8.dp)); extra() }
    }
}
