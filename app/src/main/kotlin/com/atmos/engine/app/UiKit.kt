package com.atmos.engine.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

@Composable internal fun tr(en: String, ru: String) = if (LocalConfiguration.current.locales[0]?.language == "ru") ru else en

@Composable internal fun Eyebrow(text: String) = Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)

@Composable internal fun NavGlyph(index: Int) {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(21.dp)) {
        val s = size.width / 24f
        val stroke = 1.65f * s
        fun point(x: Float, y: Float) = Offset(x * s, y * s)
        fun line(x: Float, y: Float, a: Float, b: Float) = drawLine(color, point(x, y), point(a, b), stroke, StrokeCap.Round)
        when (index) {
            0 -> {
                val shape = Path().apply { moveTo(3*s, 11*s); lineTo(12*s, 3*s); lineTo(21*s, 11*s); lineTo(19*s, 11*s)
                    lineTo(19*s, 21*s); lineTo(5*s, 21*s); lineTo(5*s, 11*s); close() }
                drawPath(shape, color, style = Stroke(stroke))
            }
            1 -> for (x in listOf(3f, 13f)) for (y in listOf(3f, 13f)) {
                drawRoundRect(color, point(x, y), Size(7.8f*s, 7.8f*s), androidx.compose.ui.geometry.CornerRadius(s), style = Stroke(stroke))
            }
            2 -> {
                val heart = Path().apply { moveTo(12*s, 21*s); cubicTo(10*s, 18*s, 2*s, 15*s, 2*s, 8*s)
                    cubicTo(2*s, 2*s, 9*s, 1*s, 12*s, 7*s); cubicTo(15*s, 1*s, 22*s, 2*s, 22*s, 8*s)
                    cubicTo(22*s, 15*s, 14*s, 18*s, 12*s, 21*s); close() }
                drawPath(heart, color, style = Stroke(stroke))
            }
            else -> for (i in 0..2) {
                val y = 5f + i * 7; val x = if (i == 1) 15f else 8f
                line(3f, y, x-2, y); line(x+2, y, 21f, y)
                drawCircle(color, 2*s, point(x, y), style = Stroke(stroke))
            }
        }
    }
}
